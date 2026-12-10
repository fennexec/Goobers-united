package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkDevice;
import dev.nextech.api.network.NetworkRole;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Decides which live devices take part in the network (M5.1, docs/NETWORK_SYSTEM.md §17). A device
 * is <em>admitted</em> only when its host is live, it exposes the network capability, and its
 * declaration is valid and matches the engine's record: registered the first time, unchanged, or
 * reconfigured successfully. The integration brings a device online only while it is admitted and
 * live. Every lookup or declaration failure keeps the device out (fail closed) and leaves its
 * stored configuration as it was.
 *
 * <p>The integration {@link #enqueue}s a device id whenever its host is bound or unbound, which also
 * revokes its admission, and {@link #run}s admission once per tick in the network phase, after
 * removals and before availability is applied.
 *
 * <p><b>Queue.</b> Ids wait in two sorted sets: the round being processed and the next round. An id
 * already waiting is not added again, and an id that arrives while its round is being processed
 * waits for the next round, so every id is held at most once (the queue never holds more ids than
 * devices were bound or unbound), order is by {@link DeviceId} within a round, and new low ids
 * cannot starve the others. No id is ever dropped: a dropped id would leave a live device off the
 * network.
 *
 * <p><b>Budget (hard bound).</b> Each check that reaches a declaration costs one unit of the budget
 * (reading the capability, then registering, comparing or reconfiguring). <em>Every</em> check,
 * cheap or not (not live, no capability, a failed lookup), counts towards a second limit of
 * {@link #CHEAP_PER_UNIT} times the budget. Both limits cover the queue and the sweep together, so
 * one {@link #run} makes at most {@code budget} declaration checks and at most
 * {@code 8 × budget} checks in all (32 768 at the maximum). The budget is clamped to
 * [{@link #MIN_BUDGET}, {@link #MAX_BUDGET}] whatever is asked. What is not processed carries over
 * to the next tick in the same order.
 *
 * <p><b>Re-check sweep.</b> A declaration is read when the host is bound, but a capability may
 * start failing or answer differently later without a new binding. So every device whose live host
 * exposed the capability is <em>watched</em> and re-checked in turn: up to {@link #SWEEP_PER_TICK}
 * per tick, in {@link DeviceId} order, continuing where the previous tick stopped, from
 * {@code min(16, budget / 8)} budget units reserved for it plus whatever the queue left. An unchanged
 * device stays admitted and keeps its handlers; a changed declaration is reconfigured like a
 * rebound one; a failure revokes the admission and the device goes offline in the same tick; a
 * device whose check succeeds again is admitted again without a rebind. With {@code n} watched
 * devices, each is re-checked at least every {@code ceil(n / 16)} ticks while the queue leaves the
 * reserve free (at a budget below 8 there is no reserve and the sweep uses only what the queue left).
 * It looks at no more than {@code 16 × 8} ids per tick, including those it skips because they are
 * queued or were just processed.
 *
 * <p>Pure Java; the integration supplies the world through {@link Hosts} and the quarantine store
 * through {@link QuarantineReserver}. Use from the server thread only.
 */
public final class NetworkAdmission {
	/** Default admissions per tick. */
	public static final int DEFAULT_BUDGET = 256;
	/** Smallest budget. */
	public static final int MIN_BUDGET = 1;
	/** Hard upper bound of the budget, whatever is configured. */
	public static final int MAX_BUDGET = 4096;
	/** Cheap checks allowed per budget unit. */
	public static final int CHEAP_PER_UNIT = 8;
	/** Watched devices re-checked per tick at most (§ re-check sweep in the class comment). */
	public static final int SWEEP_PER_TICK = 16;
	/** Problems listed per report (the counts include all of them). */
	public static final int MAX_LISTED_PROBLEMS = 64;

	/** What the integration knows about hosts. Implementations must not load chunks. */
	public interface Hosts {
		/**
		 * Returns whether the device's host is loaded and active.
		 *
		 * @param id the device
		 * @return {@code true} if live
		 */
		boolean isLive(DeviceId id);

		/**
		 * Returns the live host's network capability.
		 *
		 * @param id the device
		 * @return the capability, or empty if the host is not live or does not expose it
		 */
		Optional<NetworkDevice> capability(DeviceId id);
	}

	/** Reserves room for the settings a reconfiguration sets aside, before the engine changes. */
	public interface QuarantineReserver {
		/**
		 * Reserves room for {@code plan.quarantine()}.
		 *
		 * @param plan a {@link ReconfigurePlan.Status#CHANGE} plan
		 * @return the reservation, or empty if there is not enough room (nothing is reserved then)
		 */
		Optional<Reservation> reserve(ReconfigurePlan plan);
	}

	/** Room reserved for one reconfiguration's settings. */
	public interface Reservation {
		/** Stores the settings. Called only after the engine applied the change; must not fail. */
		void commit();

		/** Releases the room; nothing is stored. */
		void cancel();
	}

	/** What admission did with one device. */
	public enum Outcome {
		/** Registered with the network for the first time; admitted. */
		REGISTERED,
		/** Already registered with the same declaration; admitted. */
		ADMITTED,
		/** Registered with another declaration; reconfigured and admitted. */
		RECONFIGURED,
		/** The host is not live; nothing to admit. */
		NOT_LIVE,
		/** The live host does not expose the network capability; not a network device. */
		NO_CAPABILITY,
		/** The live host does not expose the capability, but the network has a record for it: kept offline and reported. */
		NETWORK_ORPHAN,
		/** Looking up the host or its declaration failed (exception or null): not admitted. */
		LOOKUP_FAILED,
		/** The declaration is invalid: not admitted; a stored record is unchanged. */
		INVALID_DECLARATION,
		/** The engine refused to register the device (for example its device limit): not admitted. */
		REFUSED,
		/** There is no room to keep what a reconfiguration would set aside: not reconfigured, not admitted. */
		QUARANTINE_FULL,
		/** The reconfiguration failed and was rolled back: not admitted. */
		RECONFIGURE_FAILED;

		/**
		 * Returns whether the outcome needs attention (it is reported).
		 *
		 * @return {@code true} for orphans, failures and refusals
		 */
		public boolean problem() {
			return switch (this) {
				case REGISTERED, ADMITTED, RECONFIGURED, NOT_LIVE, NO_CAPABILITY -> false;
				default -> true;
			};
		}
	}

	/**
	 * One device that needs attention.
	 *
	 * @param device  the device
	 * @param outcome what happened
	 * @param detail  a short explanation
	 */
	public record Problem(DeviceId device, Outcome outcome, String detail) {
	}

	/**
	 * What one {@link #run} did.
	 *
	 * @param processed      ids taken from the queue
	 * @param rechecked      watched devices re-checked by the sweep
	 * @param budgetUsed     budget units used
	 * @param cheapUsed      cheap checks made
	 * @param remaining      ids still waiting
	 * @param counts         outcomes by kind
	 * @param problems       the first {@link #MAX_LISTED_PROBLEMS} problems
	 * @param settings       settings set aside by reconfigurations
	 */
	public record Report(int processed, int rechecked, int budgetUsed, int cheapUsed, int remaining, Map<Outcome, Integer> counts, List<Problem> problems,
			int settings) {
		/**
		 * Copies the collections.
		 */
		public Report {
			counts = Map.copyOf(counts);
			problems = List.copyOf(problems);
		}

		/**
		 * Returns how many devices had an outcome.
		 *
		 * @param outcome the outcome
		 * @return the count
		 */
		public int count(Outcome outcome) {
			return counts.getOrDefault(outcome, 0);
		}
	}

	private final NetworkEngine engine;
	private final NetworkLifecycle lifecycle;
	private final Hosts hosts;
	private final QuarantineReserver reserver;
	private final Listener listener;
	private long listenerFailures;
	private TreeSet<DeviceId> current = new TreeSet<>();
	private TreeSet<DeviceId> next = new TreeSet<>();
	private final Set<DeviceId> admitted = new HashSet<>();
	/** Devices whose live host exposed the capability: re-checked by the sweep until forgotten. */
	private final TreeSet<DeviceId> watched = new TreeSet<>();
	private DeviceId sweepCursor;
	private int lastSweepVisits;

	/**
	 * Creates admission for one engine.
	 *
	 * @param engine    the engine
	 * @param lifecycle the lifecycle bridge of the same engine (told about every device processed)
	 * @param hosts     the host lookups
	 * @param reserver  the quarantine store
	 */
	public NetworkAdmission(NetworkEngine engine, NetworkLifecycle lifecycle, Hosts hosts, QuarantineReserver reserver) {
		this(engine, lifecycle, hosts, reserver, id -> {
		});
	}

	/**
	 * Creates admission for one engine, telling {@code listener} about every device whose current binding
	 * needs its handlers installed again (M5.2, additive): one processed from the queue that ends
	 * admitted (a fresh binding), and one the sweep admits anew, registers or reconfigures. The listener
	 * runs after the decision is recorded, inside the engine batch; an exception it throws is caught and
	 * counted ({@link #listenerFailures()}) and changes nothing here.
	 *
	 * @param engine    the engine
	 * @param lifecycle the lifecycle bridge of the same engine
	 * @param hosts     the host lookups
	 * @param reserver  the quarantine store
	 * @param listener  told about devices that need installation
	 */
	public NetworkAdmission(NetworkEngine engine, NetworkLifecycle lifecycle, Hosts hosts, QuarantineReserver reserver, Listener listener) {
		this.engine = Objects.requireNonNull(engine, "engine");
		this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
		this.hosts = Objects.requireNonNull(hosts, "hosts");
		this.reserver = Objects.requireNonNull(reserver, "reserver");
		this.listener = Objects.requireNonNull(listener, "listener");
	}

	/** Told about devices whose current binding needs its handlers installed (M5.2). */
	@FunctionalInterface
	public interface Listener {
		/**
		 * The device was admitted with a fresh binding, registered, reconfigured or admitted again.
		 *
		 * @param id the device
		 */
		void needsInstallation(DeviceId id);
	}

	/**
	 * Returns how many times the {@link Listener} threw.
	 *
	 * @return the count
	 */
	public long listenerFailures() {
		return listenerFailures;
	}

	private void notifyListener(DeviceId id) {
		try {
			listener.needsInstallation(id);
		} catch (RuntimeException e) {
			listenerFailures++;
		}
	}

	/**
	 * Clamps a requested budget to [{@link #MIN_BUDGET}, {@link #MAX_BUDGET}].
	 *
	 * @param requested the requested budget
	 * @return the budget used
	 */
	public static int clampBudget(long requested) {
		return (int) Math.max(MIN_BUDGET, Math.min(MAX_BUDGET, requested));
	}

	/**
	 * Queues a device for admission and revokes its current admission (its host was bound or
	 * unbound). Safe to call from inside registry and chunk callbacks: it only records the id.
	 *
	 * @param id the device
	 */
	public void enqueue(DeviceId id) {
		Objects.requireNonNull(id, "id");
		admitted.remove(id);
		if (!current.contains(id)) {
			next.add(id);
		}
	}

	/**
	 * Forgets a device whose record was deleted.
	 *
	 * @param id the device
	 */
	public void forget(DeviceId id) {
		admitted.remove(id);
		watched.remove(id);
		current.remove(id);
		next.remove(id);
	}

	/**
	 * Returns whether a device is admitted (its current binding passed admission).
	 *
	 * @param id the device
	 * @return {@code true} if admitted
	 */
	public boolean isAdmitted(DeviceId id) {
		return admitted.contains(id);
	}

	/**
	 * Returns the number of ids waiting.
	 *
	 * @return the count
	 */
	public int pending() {
		return current.size() + next.size();
	}

	/** Ids the sweep looked at in the last {@link #run}, skipped ones included (tests). */
	int lastSweepVisitsForTest() {
		return lastSweepVisits;
	}

	/**
	 * Returns the number of devices the sweep re-checks.
	 *
	 * @return the count
	 */
	public int watchedCount() {
		return watched.size();
	}

	/**
	 * Returns the number of admitted devices.
	 *
	 * @return the count
	 */
	public int admittedCount() {
		return admitted.size();
	}

	/**
	 * Processes waiting ids within a budget, in one engine batch.
	 *
	 * @param requestedBudget the budget (clamped)
	 * @return what was done
	 */
	public Report run(int requestedBudget) {
		int budget = clampBudget(requestedBudget);
		int cheapLimit = budget * CHEAP_PER_UNIT;
		int reserve = Math.min(SWEEP_PER_TICK, budget / CHEAP_PER_UNIT);
		RunState state = new RunState();
		if (current.isEmpty() && next.isEmpty() && watched.isEmpty()) {
			return state.report(0);
		}
		engine.batch(() -> {
			while (state.budget < budget - reserve && state.cheap < cheapLimit - reserve) {
				if (current.isEmpty()) {
					if (next.isEmpty()) {
						break;
					}
					TreeSet<DeviceId> swap = current;
					current = next;
					next = swap;
				}
				DeviceId id = current.pollFirst();
				state.processed++;
				state.done.add(id);
				state.count(id, check(id, state, true));
				if (admitted.contains(id)) {
					notifyListener(id);
				}
			}
			sweep(state, budget, cheapLimit);
		});
		return state.report(pending());
	}

	/**
	 * Re-checks up to {@link #SWEEP_PER_TICK} watched devices, continuing in {@link DeviceId} order
	 * from where the last tick stopped, within what is left of the hard limits. A device queued or
	 * processed this tick is skipped. Only a change of admission is acted on (and reported).
	 */
	private void sweep(RunState state, int budget, int cheapLimit) {
		int visits = Math.min(watched.size(), SWEEP_PER_TICK * CHEAP_PER_UNIT); // skipped ids are bounded too
		lastSweepVisits = 0;
		for (int visited = 0; visited < visits && state.rechecked < SWEEP_PER_TICK && state.budget < budget && state.cheap < cheapLimit; visited++) {
			lastSweepVisits++;
			DeviceId id = sweepCursor == null ? null : watched.higher(sweepCursor);
			if (id == null) {
				if (watched.isEmpty()) {
					return;
				}
				id = watched.first();
			}
			sweepCursor = id;
			if (current.contains(id) || next.contains(id) || state.done.contains(id)) {
				continue;
			}
			state.rechecked++;
			boolean was = admitted.contains(id);
			Outcome outcome = check(id, state, false);
			boolean now = admitted.contains(id);
			if (was != now) {
				lifecycle.liveChanged(id); // availability follows the new admission in this tick
			}
			if (now && (!was || outcome == Outcome.REGISTERED || outcome == Outcome.RECONFIGURED)) {
				notifyListener(id);
			}
			if ((was && !now) || outcome == Outcome.REGISTERED || outcome == Outcome.RECONFIGURED) {
				state.count(id, outcome);
			} else {
				state.detail = "";
			}
		}
	}

	/**
	 * Checks one device. {@code rebind}: it was queued (its host was bound or unbound), so its
	 * availability is re-evaluated and the handlers of its previous binding are removed. Otherwise it
	 * is a re-check by the sweep, which leaves an unchanged device and its handlers alone.
	 */
	private Outcome check(DeviceId id, RunState state, boolean rebind) {
		state.cheap++;
		if (rebind) {
			lifecycle.liveChanged(id); // availability is re-evaluated after admission, whatever happens here
		}
		boolean live;
		Optional<NetworkDevice> capability;
		try {
			live = hosts.isLive(id);
			capability = live ? Objects.requireNonNull(hosts.capability(id), "capability lookup returned null") : Optional.empty();
		} catch (RuntimeException e) {
			state.detail = "host lookup failed: " + e;
			return refuse(id, Outcome.LOOKUP_FAILED);
		}
		if (!live) {
			return Outcome.NOT_LIVE; // nothing to admit; a host that leaves is queued again anyway
		}
		if (capability.isEmpty()) {
			if (engine.isRegistered(id)) {
				state.detail = "the live host does not expose nextech:network_device; the network record is kept offline";
				return refuse(id, Outcome.NETWORK_ORPHAN);
			}
			watched.remove(id);
			return refuse(id, Outcome.NO_CAPABILITY);
		}
		watched.add(id);
		state.budget++;
		NetworkRole role;
		List<InterfaceSpec> specs;
		try {
			role = Objects.requireNonNull(capability.get().role(), "role() returned null");
			specs = List.copyOf(Objects.requireNonNull(capability.get().interfaces(), "interfaces() returned null"));
		} catch (RuntimeException e) {
			state.detail = "declaration failed: " + e;
			return refuse(id, Outcome.LOOKUP_FAILED);
		}
		if (!engine.isRegistered(id)) {
			NetworkConfigResult result = engine.register(id, role, specs);
			if (result == NetworkConfigResult.OK) {
				admitted.add(id);
				return Outcome.REGISTERED;
			}
			state.detail = "register: " + result;
			return refuse(id, result == NetworkConfigResult.INVALID_INTERFACES ? Outcome.INVALID_DECLARATION : Outcome.REFUSED);
		}
		if (rebind) {
			engine.unlistenAll(id); // a fresh binding: no handler of the previous one survives (§17.3 S4)
		}
		ReconfigurePlan plan = engine.planReconfigure(id, role, specs);
		switch (plan.status()) {
			case UNCHANGED -> {
				admitted.add(id);
				return Outcome.ADMITTED;
			}
			case INVALID_INTERFACES -> {
				state.detail = "declaration " + role + " " + specs + " is invalid; the stored record is unchanged";
				return refuse(id, Outcome.INVALID_DECLARATION);
			}
			case UNKNOWN_DEVICE -> {
				state.detail = "not registered";
				return refuse(id, Outcome.REFUSED);
			}
			case CHANGE -> {
				return reconfigure(id, plan, state);
			}
		}
		throw new IllegalStateException("unreachable");
	}

	private Outcome refuse(DeviceId id, Outcome outcome) {
		admitted.remove(id);
		return outcome;
	}

	private Outcome reconfigure(DeviceId id, ReconfigurePlan plan, RunState state) {
		Optional<Reservation> reserved;
		try {
			reserved = Objects.requireNonNull(reserver.reserve(plan), "reserve returned null");
		} catch (RuntimeException e) {
			state.detail = "quarantine reservation failed: " + e;
			return refuse(id, Outcome.RECONFIGURE_FAILED);
		}
		if (reserved.isEmpty()) {
			state.detail = "no room to quarantine " + plan.quarantine().size() + " settings; the stored record is unchanged";
			return refuse(id, Outcome.QUARANTINE_FULL);
		}
		Reservation reservation = reserved.get();
		ReconfigureResult result = null;
		try {
			// The settings are stored inside the engine transaction: if storing fails, the change is rolled back.
			result = engine.commitReconfigure(plan, reservation::commit);
		} catch (RuntimeException e) {
			result = ReconfigureResult.failed(e.toString());
		} finally {
			if (result == null || !result.applied()) {
				reservation.cancel(); // also when an Error propagates
			}
		}
		if (!result.applied()) {
			state.detail = "reconfiguration " + result.status() + result.failure().map(f -> ": " + f).orElse("");
			return refuse(id, Outcome.RECONFIGURE_FAILED);
		}
		state.settings += plan.quarantine().size();
		admitted.add(id);
		return Outcome.RECONFIGURED;
	}

	private static final class RunState {
		int processed;
		int rechecked;
		int budget;
		int cheap;
		int settings;
		String detail = "";
		final Set<DeviceId> done = new HashSet<>();
		final EnumMap<Outcome, Integer> counts = new EnumMap<>(Outcome.class);
		final List<Problem> problems = new ArrayList<>();

		void count(DeviceId id, Outcome outcome) {
			counts.merge(outcome, 1, Integer::sum);
			if (outcome.problem() && problems.size() < MAX_LISTED_PROBLEMS) {
				problems.add(new Problem(id, outcome, detail));
			}
			detail = "";
		}

		Report report(int remaining) {
			return new Report(processed, rechecked, budget, cheap, remaining, counts, problems, settings);
		}
	}
}
