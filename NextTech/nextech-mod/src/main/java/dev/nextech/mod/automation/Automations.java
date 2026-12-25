package dev.nextech.mod.automation;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.feature.Feature;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.network.NetworkKind;
import dev.nextech.mod.content.network.TerminalBlockEntity;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.Features;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.NameAndId;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Runs the world's redstone automations on the server, whatever laptops or players do.
 *
 * <p><b>When.</b> An index ordered by next run time holds the enabled, scheduled automations; each
 * server tick (NETWORK phase) runs those that are due, at most {@link #MAX_PER_TICK}, the rest the
 * next tick. A run first moves the automation to its next time (or ends a one-shot), so it runs once
 * per due time. A repeating automation that fell behind (a backlog, or game time jumped) is not
 * replayed: its next run is the next interval from now.
 *
 * <p><b>Target.</b> Checked again at every run: the target's device record must exist and still be a
 * terminal, its chunk loaded (nothing is ever loaded for it), and the automation's owner must still
 * be allowed to configure it (its owner, or an operator now). If any of that fails, or the terminal
 * has no power or network, the run is <b>skipped</b> (never deferred) and the reason recorded; a
 * one-shot that is skipped is <b>missed</b> and does not run again. A replaced terminal has a new
 * device id, so an automation never acts on a different device.
 *
 * <p><b>Persistence.</b> {@link AutomationSavedData}, saved with the world. Game time is saved with
 * the world too, so a restart neither skips nor repeats runs; after a crash, a run since the last
 * autosave may happen again.
 */
public final class Automations {
	/** Most automations run per server tick. */
	public static final int MAX_PER_TICK = 32;
	/** Most automations one player may have. */
	public static final int MAX_PER_OWNER = 16;
	/** Most automations in a world. */
	public static final int MAX_TOTAL = 1024;

	private static @Nullable Automations current;

	private final MinecraftServer server;
	private final AutomationSavedData data;
	private final TreeSet<Automation> index = new TreeSet<>(Comparator.comparingLong(Automation::next).thenComparing(Automation::id));

	/** Most events waiting; more are dropped (and counted). */
	public static final int MAX_EVENTS = 256;
	/** Most events handled per tick; the rest wait for the next. */
	public static final int EVENTS_PER_TICK = 64;
	/** Event automations listening, by source device. */
	private final Map<DeviceId, List<UUID>> watchers = new HashMap<>();
	/** Event automations whose trigger fired, to run this tick or the next (FIFO). */
	/** The listening ON_FEATURE automations, by id: a subset of those in {@link #watchers}. */
	private final TreeSet<UUID> featureWatchers = new TreeSet<>();
	private final Map<String, OwnFeature> ownFeatures = new HashMap<>();
	private final ArrayDeque<UUID> queue = new ArrayDeque<>();
	/** Signal messages already taken as events this tick (duplicate callbacks are ignored). */
	private final Set<Long> seenMessages = new HashSet<>();
	private long seenTick = -1;
	/** Battery triggers' edge state (memory only: a fresh baseline after every start, edit and gap). */
	private final Map<UUID, Edge> edges = new HashMap<>();
	private long droppedEvents;
	private long coolingEvents;
	/**
	 * Switch states an automation's own action has just set (device → closed, and the game time): the
	 * transition the grid reports for it next is the action's direct effect, not an event (as signals
	 * sent by automations start no automation). Memory only; a mark older than a few ticks is dropped.
	 */
	private final Map<DeviceId, long[]> ownChanges = new HashMap<>();
	private long ownTransitions;

	/** Most delayed actions waiting in a world. */
	public static final int MAX_PENDING = 1024;
	/** Most delayed actions waiting for one player's automations. */
	public static final int MAX_PENDING_PER_OWNER = 64;
	/** Delayed actions waiting, in the order they run (due tick, then number). */
	private final TreeSet<PendingAction> pendingIndex = new TreeSet<>(PendingAction.ORDER);
	private long cancelledPending;
	/** Ticks an own-change mark is kept (the grid applies a switch change in the next TOPOLOGY phase). */
	private static final long OWN_CHANGE_TICKS = 3;

	/** A battery trigger's state: armed (ready to fire on the crossing) and when the battery was last seen. */
	/** Battery-trigger rule evaluations since the start (tests: one per watching rule per tick, §12 F1). */
	private long batteryEvaluations;

	/** @return battery-trigger rule evaluations since the server started */
	public long batteryEvaluations() {
		return batteryEvaluations;
	}

	private static final class Edge {
		boolean armed;
		long seen;
		/** What the last battery reading described (§9); another group means a fresh baseline. */
		String group = "";
	}

	private Automations(MinecraftServer server, AutomationSavedData data) {
		this.server = server;
		this.data = data;
		for (Automation a : data.all()) {
			watch(a);
			if (a.due()) {
				index.add(a);
			}
		}
		pendingIndex.addAll(data.pending()); // saved with their due ticks: a restart neither resets nor repeats them
		NexTechLog.MAIN.info("Redstone automations: {} ({} scheduled, {} unreadable kept aside)", data.all().size(), index.size(), data.quarantined());
	}

	/** Starts with the overworld's data (server start). */
	public static void start(MinecraftServer server) {
		current = new Automations(server, server.overworld().getDataStorage().computeIfAbsent(AutomationSavedData.TYPE));
	}

	/** Stops (server stopped). */
	public static void stop() {
		current = null;
	}

	/** @return the running service */
	public static Optional<Automations> get() {
		return Optional.ofNullable(current);
	}

	/** @return game time, the clock of all automations */
	public long now() {
		return server.overworld().getGameTime();
	}

	// ------------------------------------------------------------------ queries

	/** @return all automations */
	public List<Automation> all() {
		return data.all();
	}

	/**
	 * Finds one.
	 *
	 * @param id its id
	 * @return it
	 */
	public Optional<Automation> find(UUID id) {
		return Optional.ofNullable(data.get(id));
	}

	/** @return a player's automations */
	public List<Automation> of(UUID owner) {
		return data.all().stream().filter(a -> a.owner().equals(owner)).toList();
	}

	// ------------------------------------------------------------------ changes (validated by the caller: the app)

	/**
	 * Adds or replaces an automation, rescheduling it.
	 *
	 * @param a the automation (its {@link Automation#problem} must be null)
	 * @return the stored automation, or empty if a limit is reached
	 */
	public Optional<Automation> put(Automation a) {
		if (a.problem() != null) {
			throw new IllegalArgumentException(a.problem());
		}
		boolean isNew = data.get(a.id()) == null;
		if (isNew && (data.all().size() >= MAX_TOTAL || of(a.owner()).size() >= MAX_PER_OWNER)) {
			return Optional.empty();
		}
		Automation old = data.get(a.id());
		if (old != null) {
			index.remove(old);
			unwatch(old);
			// edited, switched on or off: what was waiting belonged to the old settings, so it never runs
			cancelPending(a.id());
		}
		data.put(a);
		watch(a);
		edges.remove(a.id()); // created, edited or switched on: a fresh baseline, never an immediate trigger
		if (a.due()) {
			index.add(a);
		}
		return Optional.of(a);
	}

	private void watch(Automation a) {
		if (a.listening()) {
			watchers.computeIfAbsent(a.trigger().orElseThrow().source(), s -> new ArrayList<>()).add(a.id());
			if (a.mode() == Automation.Mode.ON_FEATURE) {
				featureWatchers.add(a.id());
			}
		}
	}

	private void unwatch(Automation a) {
		featureWatchers.remove(a.id());
		a.trigger().ifPresent(t -> {
			List<UUID> list = watchers.get(t.source());
			if (list != null) {
				list.remove(a.id());
				if (list.isEmpty()) {
					watchers.remove(t.source());
				}
			}
		});
		edges.remove(a.id());
	}

	/**
	 * Enables or disables one. Enabling a repeating one starts a fresh interval from now; enabling a
	 * one-shot whose time passed while it was disabled marks it missed.
	 *
	 * @param id      the automation
	 * @param enabled the new state
	 * @return it, changed
	 */
	public Optional<Automation> setEnabled(UUID id, boolean enabled) {
		Automation a = data.get(id);
		if (a == null) {
			return Optional.empty();
		}
		Automation next = a.withEnabled(enabled);
		if (enabled && !a.enabled() && a.state() == Automation.State.SCHEDULED) {
			long now = now();
			if (a.mode() == Automation.Mode.REPEAT) {
				next = next.withNext(now + a.interval());
			} else if (a.mode() == Automation.Mode.ONCE && a.next() <= now) {
				next = new Automation(a.id(), a.owner(), a.ownerName(), a.target(), a.channel(), a.mode(), a.interval(), a.pulse(), true,
						Automation.State.MISSED, -1, a.runs(), a.lastRun(), "missed: its time passed while it was off", a.trigger(), a.action(), a.delay());
			}
		}
		put(next);
		return Optional.of(next);
	}

	/**
	 * Deletes one.
	 *
	 * @param id the automation
	 */
	public void delete(UUID id) {
		Automation a = data.get(id);
		if (a != null) {
			index.remove(a);
			unwatch(a);
			cancelPending(id);
			data.remove(id);
		}
	}

	// ------------------------------------------------------------------ delayed actions

	private void cancelPending(UUID automation) {
		List<PendingAction> gone = pendingIndex.stream().filter(p -> p.automation().equals(automation)).toList();
		for (PendingAction p : gone) {
			pendingIndex.remove(p);
			data.removePending(p.seq());
			cancelledPending++;
		}
	}

	/** @return the delayed actions waiting, in the order they run */
	public List<PendingAction> pending() {
		return List.copyOf(pendingIndex);
	}

	/**
	 * Delayed actions waiting for one automation.
	 *
	 * @param automation the automation
	 * @return how many
	 */
	public int pendingOf(UUID automation) {
		return (int) pendingIndex.stream().filter(p -> p.automation().equals(automation)).count();
	}

	/** @return delayed actions removed before they ran (their automation was edited, switched off or deleted) */
	public long cancelledPending() {
		return cancelledPending;
	}

	/**
	 * A delayed automation fired: its source is checked now (as for an immediate run) and its action
	 * waits for {@code now + delay}, within the world-wide and per-owner limits.
	 *
	 * @return the result text ("skipped: …" if nothing waits)
	 */
	private String fire(Automation a, long now) {
		try {
			String source = sourceProblem(a);
			if (source != null) {
				return source;
			}
			String full = limitProblem(pendingIndex, a.owner(), MAX_PENDING, MAX_PENDING_PER_OWNER);
			if (full != null) {
				return full;
			}
			PendingAction p = new PendingAction(data.nextSeq(), a.id(), a.owner(), now, now + a.delay(), a.target(), a.action(), a.channel(), a.pulse());
			data.addPending(p);
			pendingIndex.add(p);
			return "action waits until tick " + p.due();
		} catch (RuntimeException e) {
			NexTechLog.MAIN.error("Redstone automation {} failed", a.id(), e);
			return "skipped: error (see the server log)";
		}
	}

	/**
	 * Whether one more delayed action may wait: the owner's own limit first (it says why), then the
	 * world's (the backstop).
	 *
	 * @param waiting  what waits now
	 * @param owner    the automation's owner
	 * @param world    the world-wide limit
	 * @param perOwner the per-owner limit
	 * @return why not ("skipped: …"), or null
	 */
	public static @Nullable String limitProblem(java.util.Collection<PendingAction> waiting, UUID owner, int world, int perOwner) {
		if (waiting.stream().filter(p -> p.owner().equals(owner)).count() >= perOwner) {
			return "skipped: its owner has " + perOwner + " delayed actions waiting";
		}
		if (waiting.size() >= world) {
			return "skipped: too many delayed actions waiting (" + world + ")";
		}
		return null;
	}

	/**
	 * Runs one due delayed action: only if its automation still exists, is on and has the same target and
	 * action; then the target is checked and the action done exactly as an immediate one (own-change and
	 * automation-signal marks included). A one-shot whose action is skipped is missed.
	 */
	private void runPending(PendingAction p, long now) {
		pendingIndex.remove(p);
		data.removePending(p.seq());
		Automation a = data.get(p.automation());
		if (a == null || !a.enabled() || !p.matches(a)) {
			cancelledPending++;
			return;
		}
		String result;
		try {
			int[] count = new int[1];
			result = targetRun(a, count);
			if (result == null) {
				result = "sent to " + count[0] + " terminal" + (count[0] == 1 ? "" : "s");
			}
		} catch (RuntimeException e) {
			NexTechLog.MAIN.error("Redstone automation {} failed", a.id(), e);
			result = "skipped: error (see the server log)";
		}
		String text = result + " (delayed, at tick " + now + ")";
		Automation.State state = a.mode() == Automation.Mode.ONCE && result.startsWith("skipped") ? Automation.State.MISSED : a.state();
		Automation after = a.withResult(text.length() > 128 ? text.substring(0, 128) : text, state);
		index.remove(a);
		data.put(after);
		if (after.due()) {
			index.add(after);
		}
	}

	// ------------------------------------------------------------------ events

	/**
	 * A terminal received a redstone signal and acted on it (TerminalBlockEntity#onSignal: a SIGNAL
	 * message on its own channel, not sent by an automation). Event automations with this terminal as
	 * source and this incoming channel are queued, in id order. One message is one event, however often
	 * it is reported.
	 *
	 * @param source    the receiving terminal
	 * @param channel   the channel
	 * @param messageId the delivered message's id
	 */
	public void signalReceived(DeviceId source, int channel, long messageId) {
		List<UUID> list = watchers.get(source);
		if (list == null) {
			return;
		}
		long now = now();
		if (seenTick != now) {
			seenMessages.clear();
			seenTick = now;
		}
		if (!seenMessages.add(messageId)) {
			return;
		}
		for (UUID id : list.stream().sorted().toList()) {
			Automation a = data.get(id);
			if (a != null && a.listening() && a.mode() == Automation.Mode.ON_SIGNAL && a.trigger().orElseThrow().channel() == channel) {
				enqueue(id);
			}
		}
	}

	/**
	 * A battery's charge as the energy world has it this tick (BatteryBlockEntity#mirror, SYNC phase).
	 * Battery automations watching it fire on a crossing: falling, from above the threshold to at or
	 * below it, re-armed when the charge is above threshold + {@link Automation#HYSTERESIS} again;
	 * rising, the other way. The first reading after a start, an edit, switching it on, or a gap of
	 * more than a tick (the battery was unloaded or out of the grid) only sets the baseline: if the
	 * charge is already past the threshold the trigger waits to re-arm, so nothing fires by surprise.
	 *
	 * @param source   the battery
	 * @param stored   its energy, FE
	 * @param capacity its capacity, FE
	 */
	public void batteryObserved(DeviceId source, long stored, long capacity) {
		batteryObserved(source, stored, capacity, "cell");
	}

	/**
	 * Whether any automation watches a device (a map lookup; EnergyWorld observes only watched batteries).
	 *
	 * @param source a device
	 * @return whether it is watched
	 */
	public boolean watches(DeviceId source) {
		return watchers.containsKey(source);
	}

	/**
	 * A battery reading as {@link #batteryObserved(DeviceId, long, long)}, with what the values describe
	 * (docs/BATTERY_BANKS.md §9): a cell, a bank of given members, an oversized group's cell. When that changes
	 * (merge, split, a member loading or unloading, a status change) the edge state is cleared, so the reading
	 * is a fresh baseline and never a crossing.
	 *
	 * @param source   the watched cell
	 * @param stored   FE the reading covers
	 * @param capacity FE the reading covers
	 * @param group    what the values describe (opaque, session-local)
	 */
	public void batteryObserved(DeviceId source, long stored, long capacity, String group) {
		List<UUID> list = watchers.get(source);
		if (list == null || capacity <= 0) {
			return;
		}
		long now = now();
		for (UUID id : list.stream().sorted().toList()) {
			Automation a = data.get(id);
			if (a == null || !a.listening() || a.mode() != Automation.Mode.ON_BATTERY) {
				continue;
			}
			batteryEvaluations++;
			threshold(a, stored, capacity, group, now);
		}
	}

	/** One reading of an amount against an automation's threshold: queues it when crossed, once until re-armed. */
	private void threshold(Automation a, long stored, long capacity, String group, long now) {
		UUID id = a.id();
		Automation.Trigger t = a.trigger().orElseThrow();
		boolean falling = t.direction() == Automation.Direction.FALLING;
		// exact: stored/capacity against percent/100, without rounding
		boolean beyond = falling ? stored * 100 <= (long) t.threshold() * capacity : stored * 100 >= (long) t.threshold() * capacity;
		boolean rearm = falling ? stored * 100 > (long) (t.threshold() + Automation.HYSTERESIS) * capacity
				: stored * 100 < (long) (t.threshold() - Automation.HYSTERESIS) * capacity;
		Edge e = edges.get(id);
		if (e == null || now - e.seen > 1 || !group.equals(e.group)) {
			e = new Edge();
			e.armed = !beyond; // baseline
			e.group = group;
			edges.put(id, e);
		} else if (e.armed && beyond) {
			e.armed = false;
			enqueue(id);
		} else if (!e.armed && rearm) {
			e.armed = true;
		}
		e.seen = now;
	}

	// ------------------------------------------------------------------ device features (M14)

	/**
	 * Looks at every watched feature of a loaded device, once a tick: devices report nothing by themselves but
	 * events. The first look after (un)loading, editing or switching on is only the baseline.
	 */
	private void observeFeatures(long now) {
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		if (featureWatchers.isEmpty() || devices.isEmpty()) {
			return;
		}
		for (UUID id : List.copyOf(featureWatchers)) {
			Automation a = data.get(id);
			if (a == null || !a.listening()) {
				continue;
			}
			Automation.Trigger t = a.trigger().orElseThrow();
			FeatureRef ref = t.feature().orElseThrow();
			Optional<DeviceHostBlockEntity> host = devices.get().liveHost(t.source());
			Optional<Feature> feature = host.flatMap(h -> Features.find(h.deviceType().id(), ref.feature()));
			if (feature.isEmpty() || !feature.get().readable()) {
				continue;
			}
			if (feature.get().kind() == Feature.Kind.LEVEL) {
				Features.level(host.get(), feature.get()).ifPresent(level -> threshold(a, level, 100, "level", now));
				continue;
			}
			String value = Features.state(host.get(), feature.get()).orElse(null);
			if (value == null) {
				continue;
			}
			Edge e = edges.get(id);
			if (e == null || now - e.seen > 1) {
				e = new Edge();
				edges.put(id, e);
			} else if (!value.equals(e.group) && (ref.value().isEmpty() || ref.value().equals(value))) {
				OwnFeature own = ownFeatures.get(t.source() + "/" + ref.feature());
				if (own != null && own.value().equals(value) && now - own.tick() <= OWN_CHANGE_TICKS) {
					ownTransitions++; // the direct effect of an automation's action: it starts no automation
				} else {
					enqueue(id);
				}
			}
			e.group = value;
			e.seen = now;
		}
	}

	/** A value an automation's action set, and when. */
	private record OwnFeature(String value, long tick) {
	}

	/**
	 * A device announced one of its events.
	 *
	 * @param source  the device
	 * @param feature the event's id
	 * @return whether it is a loaded device that declares the event
	 */
	public boolean announced(DeviceId source, String feature) {
		boolean known = NexTechRuntime.devices().flatMap(d -> d.liveHost(source)).flatMap(h -> Features.find(h.deviceType().id(), feature))
				.filter(f -> f.kind() == Feature.Kind.EVENT).isPresent();
		if (!known) {
			return false;
		}
		for (UUID id : watchers.getOrDefault(source, List.of()).stream().sorted().toList()) {
			Automation a = data.get(id);
			if (a != null && a.listening() && a.mode() == Automation.Mode.ON_FEATURE
					&& a.trigger().orElseThrow().feature().orElseThrow().feature().equals(feature)) {
				enqueue(id);
			}
		}
		return true;
	}

	/**
	 * A power switch's state changed for the grid (EnergyWorld, TOPOLOGY phase: by hand, redstone,
	 * command, the Device Manager or an automation; never when a switch is loaded, placed or rebuilt).
	 * Switch automations watching it whose filter matches are queued, in id order, unless an
	 * automation's own action caused it.
	 *
	 * @param source the switch
	 * @param closed its state now
	 */
	public void switchChanged(DeviceId source, boolean closed) {
		transition(source, closed, Automation.Mode.ON_SWITCH);
	}

	/**
	 * A presence sensor's reading changed between "nobody" and "someone" (PresenceSensorBlockEntity,
	 * never at a baseline: placement, load, power restored). Presence automations watching it whose
	 * filter matches are queued, in id order. No action moves players, so no action can cause one.
	 *
	 * @param source  the sensor
	 * @param present someone is there now
	 */
	public void presenceChanged(DeviceId source, boolean present) {
		transition(source, present, Automation.Mode.ON_PRESENCE);
	}

	/**
	 * A circuit breaker tripped or reset (EnergyWorld: an overload, by hand, a command, an automatic
	 * reset). Breaker automations watching it whose filter matches are queued, in id order.
	 *
	 * @param source  the breaker
	 * @param tripped its state now
	 */
	public void breakerChanged(DeviceId source, boolean tripped) {
		transition(source, !tripped, Automation.Mode.ON_BREAKER);
	}

	private void transition(DeviceId source, boolean closedNow, Automation.Mode mode) {
		long now = now();
		long[] own = ownChanges.remove(source);
		if (own != null && (own[0] == 1) == closedNow && now - own[1] <= OWN_CHANGE_TICKS) {
			ownTransitions++;
			return; // the direct effect of an automation's action: it starts no automation
		}
		List<UUID> list = watchers.get(source);
		if (list == null) {
			return;
		}
		for (UUID id : list.stream().sorted().toList()) {
			Automation a = data.get(id);
			if (a != null && a.listening() && a.mode() == mode && a.trigger().orElseThrow().change().filter(c -> c.matches(closedNow)).isPresent()) {
				enqueue(id);
			}
		}
	}

	/** Marks a switch state set by an automation's own action (see {@link #ownChanges}). */
	private void ownChange(DeviceId device, boolean closed) {
		ownChanges.put(device, new long[] {closed ? 1 : 0, now()});
		if (ownChanges.size() > 256) {
			long now = now();
			ownChanges.values().removeIf(v -> now - v[1] > OWN_CHANGE_TICKS);
		}
	}

	/** @return switch transitions not taken as events because an automation's own action caused them */
	public long ownTransitions() {
		return ownTransitions;
	}

	private void enqueue(UUID id) {
		if (queue.size() >= MAX_EVENTS) {
			if (droppedEvents++ % 100 == 0) {
				NexTechLog.MAIN.warn("Redstone automations: event queue full ({}); {} events dropped so far", MAX_EVENTS, droppedEvents);
			}
			return;
		}
		queue.addLast(id);
	}

	/** @return events dropped because the queue was full */
	public long droppedEvents() {
		return droppedEvents;
	}

	/** @return events ignored because their automation ran less than {@link Automation#EVENT_GAP} ticks before */
	public long coolingEvents() {
		return coolingEvents;
	}

	/** @return events waiting */
	public int queuedEvents() {
		return queue.size();
	}

	/**
	 * Whether a battery trigger is armed now (tests, the app).
	 *
	 * @param id the automation
	 * @return armed, not armed, or empty before its first reading
	 */
	public Optional<Boolean> armed(UUID id) {
		return Optional.ofNullable(edges.get(id)).map(e -> e.armed);
	}

	// ------------------------------------------------------------------ running

	/**
	 * NETWORK phase: runs triggered event automations (at most {@link #EVENTS_PER_TICK} events), then
	 * scheduled ones that are due; {@link #MAX_PER_TICK} runs in all.
	 */
	public void tick() {
		long now = now();
		int done = 0;
		observeFeatures(now);
		// delayed actions first (they have waited), then events, then schedules: MAX_PER_TICK runs in all
		while (done < MAX_PER_TICK && !pendingIndex.isEmpty() && pendingIndex.first().due() <= now) {
			runPending(pendingIndex.first(), now);
			done++;
		}
		for (int handled = 0; handled < EVENTS_PER_TICK && done < MAX_PER_TICK && !queue.isEmpty(); handled++) {
			Automation a = data.get(queue.pollFirst());
			if (a == null || !a.listening()) {
				continue;
			}
			if (a.lastRun() >= 0 && now - a.lastRun() < Automation.EVENT_GAP) {
				coolingEvents++;
				continue;
			}
			done++;
			// the gap counts from the trigger: a delayed automation waits at most one action per second per automation
			String result = a.delay() > 0 ? fire(a, now) : execute(a);
			data.put(a.ran(now, result, Automation.State.SCHEDULED, -1));
		}
		for (; done < MAX_PER_TICK && !index.isEmpty() && index.first().next() <= now; done++) {
			Automation a = index.pollFirst();
			Automation current = data.get(a.id());
			if (current != null) {
				a = current; // the stored copy (a delayed result may have changed its text since it was indexed)
			}
			String result;
			boolean sent;
			try {
				int[] count = new int[1];
				result = a.delay() > 0 ? fire(a, now) : runOnce(a, count);
				if (result == null) {
					result = "sent to " + count[0] + " terminal" + (count[0] == 1 ? "" : "s");
				}
				sent = !result.startsWith("skipped");
			} catch (RuntimeException e) {
				NexTechLog.MAIN.error("Redstone automation {} failed", a.id(), e);
				result = "skipped: error (see the server log)";
				sent = false;
			}
			Automation after;
			if (a.mode() == Automation.Mode.ONCE) {
				after = a.ran(now, result, sent ? Automation.State.DONE : Automation.State.MISSED, -1);
			} else {
				long next = a.next() + a.interval();
				after = a.ran(now, result, Automation.State.SCHEDULED, next > now ? next : now + a.interval());
			}
			data.put(after);
			if (after.due()) {
				index.add(after);
			}
		}
	}

	/** Runs an event automation: its result text. */
	private String execute(Automation a) {
		try {
			int[] count = new int[1];
			String result = runOnce(a, count);
			return result == null ? "sent to " + count[0] + " terminal" + (count[0] == 1 ? "" : "s") : result;
		} catch (RuntimeException e) {
			NexTechLog.MAIN.error("Redstone automation {} failed", a.id(), e);
			return "skipped: error (see the server log)";
		}
	}

	/** Sends the signal, or returns why not (null: sent). */
	private @Nullable String runOnce(Automation a, int[] count) {
		String source = sourceProblem(a);
		return source != null ? source : targetRun(a, count);
	}

	/** An event automation's source checked again (null: fine, or not an event automation). */
	private @Nullable String sourceProblem(Automation a) {
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		if (devices.isEmpty()) {
			return "skipped: the device registry is not running";
		}
		if (a.mode().event()) {
			// the source, again: the same device (by id), still of its kind, loaded, and the owner's to configure
			Automation.Trigger t = a.trigger().orElseThrow();
			Optional<DeviceInfo> source = devices.get().find(t.source());
			if (source.isEmpty() || !sourceTypes(a.mode()).contains(source.get().typeId())) {
				return "skipped: source missing";
			}
			if (source.get().status() != DeviceStatus.ACTIVE || devices.get().liveHost(t.source()).isEmpty()) {
				return "skipped: source unloaded";
			}
			if (!mayConfigure(a.owner(), a.ownerName(), source.get())) {
				return "skipped: its owner may no longer configure the source";
			}
		}
		return null;
	}

	/** Checks the target and does the action (null: a pulse sent). */
	private @Nullable String targetRun(Automation a, int[] count) {
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		if (devices.isEmpty()) {
			return "skipped: the device registry is not running";
		}
		// the target, by id: of the action's kind, loaded (never loaded for it), and the owner's to configure
		Automation.Action action = a.act();
		Optional<DeviceInfo> info = devices.get().find(a.target());
		if (info.isEmpty() || !targetTypes(action.kind()).contains(info.get().typeId())) {
			return "skipped: target missing";
		}
		if (info.get().status() == DeviceStatus.DORMANT) {
			return "skipped: target unloaded";
		}
		if (info.get().status() == DeviceStatus.STOWED && !devices.get().isHeld(a.target())) {
			return "skipped: target is being carried";
		}
		Optional<dev.nextech.mod.device.DeviceHostBlockEntity> host = devices.get().liveHost(a.target()); // ACTIVE, or a laptop in the hand
		if (host.isEmpty()) {
			return "skipped: target missing";
		}
		if (!mayConfigure(a.owner(), a.ownerName(), info.get())) {
			return "skipped: its owner may no longer configure the target";
		}
		// the conditions, now (immediately before the action, also when a delay ends): read only
		String unmet = conditionsProblem(a, devices.get(), host.get().getLevel());
		if (unmet != null) {
			return unmet;
		}
		return switch (action.kind()) {
			case PULSE -> {
				if (!(host.get() instanceof TerminalBlockEntity terminal)) {
					yield "skipped: target missing";
				}
				// marked as sent by an automation: it pulses the receivers but starts no event automation
				yield switch (terminal.sendSignal(a.channel(), a.pulse(), n -> count[0] = n, true)) {
					case SENT -> null;
					case NO_POWER -> "skipped: target has no power";
					case NOT_ON_NETWORK -> "skipped: target not on a network";
				};
			}
			case SWITCH -> {
				if (!(host.get() instanceof dev.nextech.mod.content.energy.PowerSwitchBlockEntity sw) || sw.getLevel() == null) {
					yield "skipped: target missing";
				}
				// the players' and /nextech energy switch path: the block state is the switch; the grid follows next TOPOLOGY phase
				boolean changed = dev.nextech.mod.content.energy.PowerSwitchBlock.setClosed(sw.getLevel(), sw.getBlockPos(), action.on());
				if (changed) {
					ownChange(a.target(), action.on());
				}
				yield (changed ? "switch turned " : "switch already ") + (action.on() ? "on" : "off");
			}
			case GENERATOR -> {
				if (!(host.get() instanceof dev.nextech.mod.content.energy.GeneratorBlockEntity generator) || !generator.ready()) {
					yield "skipped: target missing";
				}
				boolean changed = generator.setEnabled(action.on());
				yield (changed ? "generator " : "generator already ") + (action.on() ? "enabled" : "disabled")
						+ (action.on() && !generator.started() ? " (not started: start it by hand)" : "");
			}
			case MACHINE -> {
				dev.nextech.api.machine.Machine machine = host.get().capabilities().get(dev.nextech.api.capability.NexTechCapabilities.MACHINE).orElse(null);
				if (machine == null) {
					yield "skipped: target missing";
				}
				yield (machine.setEnabled(action.on()) ? "machine switched " : "machine already ") + (action.on() ? "on" : "off");
			}
			case FEATURE -> {
				FeatureRef ref = action.feature().orElseThrow();
				Optional<Feature> feature = Features.find(info.get().typeId(), ref.feature());
				if (feature.isEmpty()) {
					yield "skipped: the device has no " + Feature.label(ref.feature()) + " now";
				}
				dev.nextech.api.feature.FeatureResult result = Features.set(host.get(), feature.get(), ref.value());
				if (result.done() && feature.get().kind() == Feature.Kind.STATE) {
					ownFeatures.values().removeIf(o -> now() - o.tick() > OWN_CHANGE_TICKS);
					ownFeatures.put(a.target() + "/" + ref.feature(), new OwnFeature(ref.value(), now()));
				}
				yield result.done() ? result.text() : "skipped: " + result.text();
			}
			case BATTERY -> {
				if (!(host.get() instanceof dev.nextech.mod.content.energy.BatteryBlockEntity battery)
						|| battery.capabilities().get(dev.nextech.api.capability.NexTechCapabilities.ENERGY_STORAGE).isEmpty()) {
					yield "skipped: target missing";
				}
				// the battery's own setter (Device Manager, sneak-use): the grid follows next POWER phase; the charge is untouched
				String label = dev.nextech.mod.content.energy.BatteryBlockEntity.label(action.battery());
				yield battery.setMode(action.battery()) ? "battery set to " + label : "battery already " + label;
			}
			case BATTERY_BANK -> {
				Optional<dev.nextech.mod.energy.EnergyWorld> world = NexTechRuntime.energy();
				if (!(host.get() instanceof dev.nextech.mod.content.energy.BatteryBlockEntity) || world.isEmpty()) {
					yield "skipped: target missing";
				}
				// the member's bank now (never a stored membership): COMPLETE only, every member configurable; modes only
				dev.nextech.mod.energy.BankModes.Result r = dev.nextech.mod.energy.BankModes.set(world.get(), devices.get(), a.target(),
						action.battery(), m -> mayConfigure(a.owner(), a.ownerName(), m));
				yield r.done() ? r.text() : "skipped: " + r.text();
			}
			case REDSTONE -> {
				// the setter of sneak-use and the Device Manager: the current input applies at once, nothing else changes
				net.minecraft.world.level.Level level = host.get().getLevel();
				String label = action.redstone().label();
				if (level == null) {
					yield "skipped: target missing";
				}
				if (host.get() instanceof dev.nextech.mod.content.energy.PowerSwitchBlockEntity sw) {
					boolean before = sw.switchClosed();
					boolean changed = dev.nextech.mod.content.energy.PowerSwitchBlock.setRedstone(level, sw.getBlockPos(), action.redstone());
					if (sw.switchClosed() != before) {
						ownChange(a.target(), sw.switchClosed()); // the input applied at once by the action
					}
					yield (changed ? "redstone set to " : "redstone already ") + label + " (switch " + (sw.switchClosed() ? "on" : "off") + ")";
				}
				if (host.get() instanceof dev.nextech.mod.content.energy.GeneratorBlockEntity generator && generator.ready()) {
					boolean changed = dev.nextech.mod.content.energy.GeneratorBlock.setRedstone(level, generator.getBlockPos(), action.redstone());
					yield (changed ? "redstone set to " : "redstone already ") + label + " (generator " + (generator.isEnabled() ? "enabled" : "disabled") + ")";
				}
				dev.nextech.api.machine.Machine machine = host.get().capabilities().get(dev.nextech.api.capability.NexTechCapabilities.MACHINE).orElse(null);
				if (machine != null) {
					boolean changed = machine.setRedstone(dev.nextech.api.machine.RedstoneMode.valueOf(action.redstone().name()));
					yield (changed ? "redstone set to " : "redstone already ") + label + " (machine " + (machine.isEnabled() ? "on" : "off") + ")";
				}
				yield "skipped: target missing";
			}
			case MESSAGE -> {
				if (!(host.get() instanceof dev.nextech.mod.content.network.LaptopBlockEntity laptop)) {
					yield "skipped: target missing";
				}
				if (!laptop.isOn()) {
					yield "skipped: the laptop is off";
				}
				boolean replaced = laptop.alert(a.id(), action.text());
				// its owner, if online, hears it wherever they are (only them: the text is theirs)
				net.minecraft.server.level.ServerPlayer player = server.getPlayerList().getPlayer(a.owner());
				if (player != null) {
					player.sendSystemMessage(net.minecraft.network.chat.Component.literal("[" + laptop.hostname() + "] " + action.text())
							.withStyle(net.minecraft.ChatFormatting.GOLD));
				}
				yield replaced ? "message delivered (replaced its earlier copy)" : "message delivered";
			}
			case BREAKER -> {
				Optional<dev.nextech.mod.energy.EnergyWorld> world = NexTechRuntime.energy();
				if (!(host.get() instanceof dev.nextech.mod.content.energy.CircuitBreakerBlockEntity) || world.isEmpty()) {
					yield "skipped: target missing";
				}
				// the path of a hand and of /nextech energy breaker; marked first: the transition is reported at once,
				// and as this action's own effect it starts no automation
				ownChange(a.target(), action.on());
				dev.nextech.mod.energy.EnergyWorld.ActionResult result = action.on() ? world.get().resetBreaker(a.target())
						: world.get().tripBreaker(a.target());
				if (result != dev.nextech.mod.energy.EnergyWorld.ActionResult.DONE) {
					ownChanges.remove(a.target());
				}
				yield switch (result) {
					case DONE -> action.on() ? "breaker reset" : "breaker tripped";
					case UNCHANGED -> action.on() ? "breaker already closed" : "breaker already tripped";
					case NOT_A_BREAKER -> "skipped: target not in the grid";
				};
			}
		};
	}

	/**
	 * The device type an event automation's source must be.
	 *
	 * @param mode an event mode
	 * @return the type id
	 */
	public static Set<NamespacedId> sourceTypes(Automation.Mode mode) {
		return switch (mode) {
			case ON_BATTERY -> Set.of(dev.nextech.mod.content.energy.EnergyDeviceTypes.BATTERY.id());
			case ON_SWITCH -> Set.of(dev.nextech.mod.content.energy.EnergyDeviceTypes.POWER_SWITCH.id());
			case ON_BREAKER -> Set.of(dev.nextech.mod.content.energy.EnergyDeviceTypes.CIRCUIT_BREAKER.id());
			case ON_PRESENCE -> Set.of(dev.nextech.mod.content.energy.EnergyDeviceTypes.PRESENCE_SENSOR.id());
			case ON_FEATURE -> Features.types(Feature::observable);
			default -> Set.of(NetworkKind.TERMINAL.type().id());
		};
	}

	/**
	 * Evaluates an automation's conditions now ("if" and "and if": AND), each with {@link #conditionProblem}.
	 * Every configured condition is read (read only); the action runs only if all are available and hold.
	 * If any is unavailable the result is that one's "condition unavailable" (an unavailable condition is
	 * never taken as true, and never hidden behind another that is not met), otherwise the first "not
	 * met". With one condition the result is exactly that condition's; with two it names the slot:
	 * "skipped: condition not met (and if: switch open)".
	 *
	 * @return null if every condition holds (or there is none), otherwise why the action is skipped
	 */
	private @Nullable String conditionsProblem(Automation a, DeviceManager devices, net.minecraft.world.level.@Nullable Level targetLevel) {
		boolean both = a.condition().isPresent() && a.andCondition().isPresent();
		String unavailable = null;
		String notMet = null;
		for (int slot = 0; slot < 2; slot++) {
			Optional<Condition> c = slot == 0 ? a.condition() : a.andCondition();
			if (c.isEmpty()) {
				continue;
			}
			String problem = conditionProblem(a, c.get(), devices, targetLevel);
			if (problem == null) {
				continue;
			}
			if (both) {
				problem = slotted(problem, slot == 0 ? "if" : "and if");
			}
			if (problem.startsWith(UNAVAILABLE)) {
				unavailable = unavailable == null ? problem : unavailable;
			} else {
				notMet = notMet == null ? problem : notMet;
			}
		}
		return unavailable != null ? unavailable : notMet;
	}

	/** How every unavailable condition's result begins. */
	private static final String UNAVAILABLE = "skipped: condition unavailable";

	/** "skipped: condition not met (switch open)" → "skipped: condition not met (and if: switch open)". */
	static String slotted(String problem, String slot) {
		int open = problem.indexOf('(');
		return open < 0 ? problem + " (" + slot + ")" : problem.substring(0, open + 1) + slot + ": " + problem.substring(open + 1);
	}

	/**
	 * Evaluates a condition now, read only: its source by id, of its type, loaded (never loaded for it)
	 * and the automation owner's to configure, then its state. An unavailable source never counts as true.
	 *
	 * @return null if it holds, otherwise why the action is skipped
	 */
	private @Nullable String conditionProblem(Automation a, Condition c, DeviceManager devices, net.minecraft.world.level.@Nullable Level targetLevel) {
		if (!c.kind().needsSource()) {
			// the time of day where the automation acts: its (loaded, just checked) target's level; nothing stored about it
			if (!(targetLevel instanceof net.minecraft.server.level.ServerLevel level)) {
				return "skipped: condition unavailable (no world for the time of day)";
			}
			boolean day = Condition.isDay(level.dimensionType().fixedTime(), level.getDayTime());
			boolean want = c.kind() == Condition.Kind.DAY;
			return day == want ? null : "skipped: condition not met (" + (day ? "day" : "night") + ")";
		}
		DeviceId id = c.source().orElseThrow();
		Optional<DeviceInfo> info = devices.find(id);
		if (info.isEmpty() || !c.kind().sourceTypes().contains(info.get().typeId())) {
			return "skipped: condition unavailable (source missing)";
		}
		if (info.get().status() == DeviceStatus.DORMANT) {
			return "skipped: condition unavailable (source unloaded)";
		}
		Optional<dev.nextech.mod.device.DeviceHostBlockEntity> host = devices.liveHost(id);
		if (info.get().status() != DeviceStatus.ACTIVE || host.isEmpty()) {
			return "skipped: condition unavailable (source missing)";
		}
		if (!mayConfigure(a.owner(), a.ownerName(), info.get())) {
			return "skipped: condition unavailable (source not its owner's)";
		}
		switch (c.kind()) {
			case SWITCH_OPEN, SWITCH_CLOSED -> {
				if (!(host.get() instanceof dev.nextech.mod.content.energy.PowerSwitchBlockEntity sw)) {
					return "skipped: condition unavailable (source missing)";
				}
				boolean want = c.kind() == Condition.Kind.SWITCH_CLOSED;
				return sw.switchClosed() == want ? null : "skipped: condition not met (switch " + (sw.switchClosed() ? "closed" : "open") + ")";
			}
			case BATTERY_AT_LEAST, BATTERY_BELOW -> {
				Optional<dev.nextech.api.energy.EnergyStorage> storage = host.get().capabilities()
						.get(dev.nextech.api.capability.NexTechCapabilities.ENERGY_STORAGE);
				if (!(host.get() instanceof dev.nextech.mod.content.energy.BatteryBlockEntity) || storage.isEmpty() || storage.get().capacity() <= 0) {
					return "skipped: condition unavailable (battery not ready)";
				}
				// the member's current group (docs/BATTERY_BANKS.md §5.2, §9): bank totals when COMPLETE, the cell's
				// own values when single, OVERSIZED or of unknown ownership, unavailable when PARTIAL
				Optional<dev.nextech.mod.energy.EnergyWorld> world = NexTechRuntime.energy();
				long stored = storage.get().stored();
				long capacity = storage.get().capacity();
				String what = "battery";
				if (world.isPresent() && world.get().node(id).isPresent()) {
					Optional<dev.nextech.mod.energy.EnergyWorld.BatteryReading> r = world.get().batteryReading(id);
					if (r.isEmpty()) {
						return "skipped: condition unavailable (bank partly unloaded)";
					}
					stored = r.get().stored();
					capacity = r.get().capacity();
					if (r.get().group().startsWith("bank ")) {
						what = "bank of " + r.get().cells() + " cells";
					}
				}
				return c.percentHolds(stored, capacity) ? null
						: "skipped: condition not met (" + what + " " + stored * 100 / capacity + "%)";
			}
			case PRESENCE_SOMEONE, PRESENCE_NOBODY -> {
				if (!(host.get() instanceof dev.nextech.mod.content.energy.PresenceSensorBlockEntity sensor)) {
					return "skipped: condition unavailable (source missing)";
				}
				Optional<Boolean> reading = sensor.reading();
				if (reading.isEmpty()) {
					return "skipped: condition unavailable (sensor off or not reading yet)";
				}
				boolean want = c.kind() == Condition.Kind.PRESENCE_SOMEONE;
				return reading.get() == want ? null : "skipped: condition not met (" + (reading.get() ? "someone there" : "nobody there") + ")";
			}
			case BREAKER_TRIPPED, BREAKER_CLOSED -> {
				Optional<dev.nextech.mod.energy.EnergyWorld> world = NexTechRuntime.energy();
				if (!(host.get() instanceof dev.nextech.mod.content.energy.CircuitBreakerBlockEntity) || world.isEmpty()) {
					return "skipped: condition unavailable (source missing)";
				}
				// its saved trip state, the one the grid applies and trips/resets write
				boolean tripped = world.get().breakerState(id, dev.nextech.mod.content.energy.CircuitBreakerBlockEntity.STATE).tripped();
				boolean want = c.kind() == Condition.Kind.BREAKER_TRIPPED;
				return tripped == want ? null : "skipped: condition not met (breaker " + (tripped ? "tripped" : "closed") + ")";
			}
			case FUEL_AT_LEAST, FUEL_BELOW -> {
				if (!(host.get() instanceof dev.nextech.mod.content.energy.GeneratorBlockEntity generator) || !generator.ready()) {
					return "skipped: condition unavailable (generator not ready)";
				}
				// stored fuel (FE) against its fixed store, whatever it produces now or whether it is enabled
				long fuel = generator.fuel();
				long capacity = generator.capacity();
				return c.percentHolds(fuel, capacity) ? null : "skipped: condition not met (fuel " + fuel * 100 / capacity + "%)";
			}
			case FEATURE_IS, FEATURE_AT_LEAST, FEATURE_BELOW -> {
				FeatureRef ref = c.feature().orElseThrow();
				Optional<Feature> feature = Features.find(info.get().typeId(), ref.feature());
				String now = feature.map(f -> Features.now(host.get(), f)).orElse("");
				if (now.isEmpty() || (feature.get().kind() == Feature.Kind.LEVEL) != c.kind().percent()) {
					return "skipped: condition unavailable (" + Feature.label(ref.feature()) + " unknown now)";
				}
				boolean holds = c.kind().percent() ? c.percentHolds(Features.level(host.get(), feature.get()).orElse(0), 100)
						: now.equals(Feature.label(ref.value()));
				return holds ? null : "skipped: condition not met (" + Feature.label(ref.feature()) + " " + now + ")";
			}
			default -> {
				return "skipped: condition unavailable";
			}
		}
	}

	/** @return every registered device type that declares the machine capability, an addon's included */
	public static java.util.Set<NamespacedId> machineTypes() {
		return dev.nextech.api.NexTechApi.get().deviceTypes().entries().stream()
				.filter(t -> t.declares(dev.nextech.api.capability.NexTechCapabilities.MACHINE)).map(dev.nextech.api.device.DeviceType::id)
				.collect(java.util.stream.Collectors.toUnmodifiableSet());
	}

	/**
	 * The device types an action works on.
	 *
	 * @param kind the action
	 * @return the type ids
	 */
	public static java.util.Set<NamespacedId> targetTypes(Automation.ActionKind kind) {
		return switch (kind) {
			case PULSE -> java.util.Set.of(NetworkKind.TERMINAL.type().id());
			case SWITCH -> java.util.Set.of(dev.nextech.mod.content.energy.EnergyDeviceTypes.POWER_SWITCH.id());
			case GENERATOR -> java.util.Set.of(dev.nextech.mod.content.energy.EnergyDeviceTypes.GENERATOR.id());
			case BATTERY, BATTERY_BANK -> java.util.Set.of(dev.nextech.mod.content.energy.EnergyDeviceTypes.BATTERY.id());
			case MACHINE -> machineTypes();
			case REDSTONE -> {
				java.util.Set<NamespacedId> all = new java.util.HashSet<>(machineTypes());
				all.add(dev.nextech.mod.content.energy.EnergyDeviceTypes.POWER_SWITCH.id());
				all.add(dev.nextech.mod.content.energy.EnergyDeviceTypes.GENERATOR.id());
				yield all;
			}
			case FEATURE -> Features.types(Feature::controllable);
			case MESSAGE -> java.util.Set.of(NetworkKind.LAPTOP.type().id());
			case BREAKER -> java.util.Set.of(dev.nextech.mod.content.energy.EnergyDeviceTypes.CIRCUIT_BREAKER.id());
		};
	}

	/**
	 * The configuration rule of devices (NetworkBlockEntity#mayConfigure), for a player who may be
	 * offline: an operator (level 2), or the device's recorded owner.
	 *
	 * @param player the player's id
	 * @param name   their name (for the operator list)
	 * @param device the device record
	 * @return whether they may configure it
	 */
	public boolean mayConfigure(UUID player, String name, DeviceInfo device) {
		return device.owner().filter(player::equals).isPresent() || isOperator(player, name);
	}

	/**
	 * Whether a player is an operator now (level 2), online or not.
	 *
	 * @param player their id
	 * @param name   their name
	 * @return whether they are
	 */
	public boolean isOperator(UUID player, String name) {
		return server.getProfilePermissions(new NameAndId(player, name)) >= 2;
	}
}
