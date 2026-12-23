package dev.nextech.mod.laptop;

import java.util.function.Predicate;
import dev.nextech.mod.device.Features;
import dev.nextech.mod.automation.FeatureRef;
import dev.nextech.api.feature.Feature;
import dev.nextech.api.device.DeviceId;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.automation.Automation;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.automation.Condition;
import dev.nextech.mod.content.energy.EnergyDeviceTypes;
import dev.nextech.mod.content.energy.RedstoneControl;
import dev.nextech.mod.content.network.NetworkKind;
import dev.nextech.mod.content.network.TerminalBlock;
import dev.nextech.mod.content.network.TerminalState;
import dev.nextech.mod.laptop.AppView.Button;
import dev.nextech.mod.laptop.AppView.Span;
import dev.nextech.mod.laptop.AppView.Tone;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Redstone Automation: a player's automations (an operator sees and manages all), and a page to
 * create or edit one. What starts it: once at a game time, every so many ticks, a signal received by
 * a terminal on a channel, or a battery's charge crossing a percentage. What it does: a terminal sends
 * a redstone signal on a channel with a pulse length, a power switch is turned on or off, a generator
 * enabled or disabled, a battery set to a mode, a switch or generator set to follow redstone a way, or
 * a laptop sent an alert (its inbox, and its owner's chat when online).
 *
 * <p>The page's choices (automation, trigger, source, target, direction, which list is being picked
 * from) live in the player's session as a draft; nothing is trusted from the client: on Save the
 * source and target are looked up again among this laptop's devices the player may configure, and
 * every number is range-checked. Edit, on/off and delete need the automation's owner or an operator.
 */
public final class RedstoneAutomationApp implements LaptopApp {
	/** App id. */
	public static final String ID = "automation";

	@Override
	public String id() {
		return ID;
	}

	@Override
	public String title() {
		return "Automate";
	}

	@Override
	public String icon() {
		return AppIcons.AUTOMATE;
	}

	/** What the list being picked from is. */
	private enum Pick {
		NONE, SOURCE, TARGET, CONDITION
	}

	/** One of the draft's condition slots: its kind (empty: none), source and percentage (battery, fuel). */
	private record Cond(Optional<Condition.Kind> kind, Optional<UUID> source, int threshold, Optional<FeatureRef> feature) {
		Cond(Optional<Condition.Kind> kind, Optional<UUID> source, int threshold) {
			this(kind, source, threshold, Optional.empty());
		}

		static final Cond NONE = new Cond(Optional.empty(), Optional.empty(), 20);

		static Cond of(Optional<Condition> c) {
			return c.map(x -> new Cond(Optional.of(x.kind()), x.source().map(DeviceId::uuid), x.kind().percent() ? x.threshold() : 20, x.feature())).orElse(NONE);
		}

		static Cond decode(String kind, String source, String threshold, Optional<FeatureRef> feature) {
			return new Cond(kind.equals("-") ? Optional.empty() : Optional.of(Condition.Kind.valueOf(kind)), Draft.id(source), Integer.parseInt(threshold), feature);
		}

		String[] encode() {
			return new String[]{kind.map(Enum::name).orElse("-"), source.map(UUID::toString).orElse("-"), Integer.toString(threshold)};
		}
	}

	/** Condition view slot letters in the encoded draft: the edit page, "If" (1) and "And if" (2). */
	private static final String SLOTS = "ECD";

	/**
	 * The edit page's choices. {@code cond} is the "If" condition, {@code cond2} the "And if" one;
	 * {@code slot} is the condition view open on one of them (1, 2) or the edit page (0).
	 */
	private record Draft(Optional<UUID> automation, Optional<UUID> target, Automation.Mode mode, Optional<UUID> source,
			Automation.Direction direction, Pick pick, Automation.Action action, Automation.Change change, long delay, Cond cond, Cond cond2, int slot,
			Optional<FeatureRef> trigger) {
		Draft(Optional<UUID> automation, Optional<UUID> target, Automation.Mode mode, Optional<UUID> source, Automation.Direction direction, Pick pick,
				Automation.Action action, Automation.Change change, long delay, Cond cond) {
			this(automation, target, mode, source, direction, pick, action, change, delay, cond, Cond.NONE, 0, Optional.empty());
		}

		String encode() {
			List<String> parts = new java.util.ArrayList<>(List.of("edit", automation.map(UUID::toString).orElse("new"),
					target.map(UUID::toString).orElse("-"), mode.name(), source.map(UUID::toString).orElse("-"), direction.name(), pick.name(),
					action.kind().name(), Boolean.toString(action.on()), action.battery().name(), action.redstone().name(), change.name(),
					Long.toString(delay)));
			parts.addAll(List.of(cond.encode()));
			parts.add(String.valueOf(SLOTS.charAt(slot)));
			parts.addAll(List.of(cond2.encode()));
			parts.addAll(List.of(ref(action.feature()), ref(trigger), ref(cond.feature()), ref(cond2.feature())));
			return String.join("|", parts);
		}

		/** @return the slot the condition view edits ("If" unless "And if" is open) */
		Cond open() {
			return slot == 2 ? cond2 : cond;
		}

		/** @return a copy with the open slot ("If" from the edit page) set, the condition view showing it */
		Draft withOpen(Cond value, Pick newPick) {
			int at = slot == 2 ? 2 : 1;
			return new Draft(automation, target, mode, source, direction, newPick, action, change, delay, at == 1 ? value : cond,
					at == 2 ? value : cond2, at, trigger);
		}

		/** @return a copy showing the edit page (0) or the condition view on a slot (1, 2) */
		Draft withSlot(int value) {
			return new Draft(automation, target, mode, source, direction, Pick.NONE, action, change, delay, cond, cond2, value, trigger);
		}

		static Optional<Draft> decode(String selection) {
			if (selection == null || !selection.startsWith("edit|")) {
				return Optional.empty();
			}
			String[] p = selection.split("\\|");
			try {
				return Optional.of(new Draft(id(p[1]), id(p[2]), Automation.Mode.valueOf(p[3]), id(p[4]), Automation.Direction.valueOf(p[5]),
						Pick.valueOf(p[6]), new Automation.Action(Automation.ActionKind.valueOf(p[7]), Boolean.parseBoolean(p[8]),
								p.length > 9 ? StorageMode.valueOf(p[9]) : StorageMode.BOTH,
								p.length > 10 ? RedstoneControl.valueOf(p[10]) : RedstoneControl.IGNORE, "", p.length > 23 ? ref(p[20]) : Optional.empty()),
						p.length > 11 ? Automation.Change.valueOf(p[11]) : Automation.Change.ANY,
						p.length > 12 ? Long.parseLong(p[12]) : 0,
						p.length > 15 ? Cond.decode(p[13], p[14], p[15], p.length > 23 ? ref(p[22]) : Optional.empty()) : Cond.NONE,
						p.length > 19 ? Cond.decode(p[17], p[18], p[19], p.length > 23 ? ref(p[23]) : Optional.empty()) : Cond.NONE,
						p.length > 16 ? Math.max(0, SLOTS.indexOf(p[16])) : 0, p.length > 23 ? ref(p[21]) : Optional.empty()));
			} catch (RuntimeException e) {
				return Optional.empty();
			}
		}

		private static String ref(Optional<FeatureRef> f) {
			return f.map(x -> x.feature() + "=" + x.value()).orElse("-");
		}

		private static Optional<FeatureRef> ref(String s) {
			int at = s.indexOf('=');
			return at < 0 ? Optional.empty() : Optional.of(new FeatureRef(s.substring(0, at), s.substring(at + 1))).filter(FeatureRef::valid);
		}

		Draft withTrigger(Optional<FeatureRef> value) {
			return new Draft(automation, target, mode, source, direction, pick, action, change, delay, cond, cond2, slot, value);
		}

		static Optional<UUID> id(String s) {
			return s.equals("-") || s.equals("new") ? Optional.empty() : Optional.of(UUID.fromString(s));
		}

		Draft with(Optional<UUID> newTarget, Automation.Mode newMode, Optional<UUID> newSource, Automation.Direction newDirection, Pick newPick) {
			return new Draft(automation, newTarget, newMode, newSource, newDirection, newPick, action, change, delay, cond, cond2, slot, trigger);
		}

		Draft withAction(Optional<UUID> newTarget, Automation.Action newAction, Pick newPick) {
			return new Draft(automation, newTarget, mode, source, direction, newPick, newAction, change, delay, cond, cond2, slot, trigger);
		}

		Draft withChange(Automation.Change newChange) {
			return new Draft(automation, target, mode, source, direction, pick, action, newChange, delay, cond, cond2, slot, trigger);
		}

		Draft withDelay(long newDelay) {
			return new Draft(automation, target, mode, source, direction, pick, action, change, newDelay, cond, cond2, slot, trigger);
		}
	}

	/** The features of a device, by its record, that pass a test (none if it is gone). */
	private static List<Feature> features(Optional<UUID> device, Predicate<Feature> which) {
		return device.flatMap(id -> NexTechRuntime.devices().flatMap(d -> d.find(new DeviceId(id)))).map(i -> Features.of(i.typeId())).orElse(List.of())
				.stream().filter(which).toList();
	}

	/** The chosen feature of a device, if it has it. */
	private static Optional<Feature> chosen(Optional<UUID> device, Optional<FeatureRef> ref) {
		return ref.flatMap(x -> features(device, f -> f.id().equals(x.feature())).stream().findFirst());
	}

	/** The feature after the chosen one ({@code step} 1), or the chosen one if the device has it, else its first; with its first value. */
	private static Optional<FeatureRef> pickFeature(Optional<UUID> device, Predicate<Feature> which, Optional<FeatureRef> now, int step) {
		List<Feature> all = features(device, which);
		if (all.isEmpty()) {
			return Optional.empty();
		}
		int at = 0;
		for (int i = 0; i < all.size(); i++) {
			if (now.isPresent() && all.get(i).id().equals(now.get().feature())) {
				at = i + step;
				if (step == 0 && (all.get(i).values().contains(now.get().value()) || all.get(i).values().isEmpty())) {
					return now;
				}
			}
		}
		Feature f = all.get(at % all.size());
		return Optional.of(new FeatureRef(f.id(), f.values().isEmpty() ? "" : f.values().getFirst()));
	}

	/** Lines of value buttons, four to a line, the first line led by {@code spans}. */
	private static void values(AppView.Builder view, List<Span> spans, List<Button> buttons) {
		for (int i = 0; i == 0 || i < buttons.size(); i += AppView.MAX_BUTTONS) {
			view.line(i == 0 ? spans : List.of(new Span("", Tone.DIM)), buttons.subList(i, Math.min(buttons.size(), i + AppView.MAX_BUTTONS)));
		}
	}

	static String button(String value) {
		String label = Feature.label(value);
		return Character.toUpperCase(label.charAt(0)) + label.substring(1);
	}

	private static String featureNow(Optional<UUID> device, Optional<FeatureRef> ref) {
		String now = device.flatMap(id -> NexTechRuntime.devices().flatMap(d -> d.liveHost(new DeviceId(id))))
				.flatMap(h -> chosen(device, ref).map(f -> Features.now(h, f))).orElse("");
		return now.isEmpty() ? "" : " (now " + now + ")";
	}

	/** What a feature trigger waits for, after the device's name. */
	private static String featureChange(DeviceId source, FeatureRef ref, int threshold, Automation.Direction direction) {
		String name = Feature.label(ref.feature());
		Optional<Feature> f = chosen(Optional.of(source.uuid()), Optional.of(ref));
		if (f.isEmpty()) {
			return ": " + name + " (not there now)";
		}
		return ": " + switch (f.get().kind()) {
			case LEVEL -> name + (direction == Automation.Direction.FALLING ? " falls to " : " rises to ") + threshold + "%";
			case EVENT -> name;
			default -> name + (ref.value().isEmpty() ? " changes" : " becomes " + Feature.label(ref.value()));
		};
	}

	private static Optional<Automations> service() {
		return Automations.get();
	}

	private static boolean mayManage(AppSession session, Automation a) {
		return a.owner().equals(session.player().getUUID()) || session.player().hasPermissions(2);
	}

	/** This laptop's devices of a type that the player may configure: the only ones offered or accepted. */
	private static List<DeviceInfo> devicesOf(AppSession session, Automations service, NamespacedId type) {
		return devicesOf(session, service, Set.of(type));
	}

	/** This laptop's devices of these types that the player may configure: the only ones offered or accepted. */
	private static List<DeviceInfo> devicesOf(AppSession session, Automations service, Set<NamespacedId> types) {
		List<DeviceInfo> out = new ArrayList<>();
		for (DeviceInfo info : Site.devices(session.laptop())) {
			if (types.contains(info.typeId()) && service.mayConfigure(session.player().getUUID(), session.player().nameAndId().name(), info)) {
				out.add(info);
			}
		}
		return out;
	}

	/** One cell for each bank (the chosen one, else the nearest), as the bank action takes any member; other cells as they are. */
	private static List<DeviceInfo> onePerBank(List<DeviceInfo> cells, Optional<UUID> chosen) {
		Optional<EnergyWorld> world = NexTechRuntime.energy();
		if (world.isEmpty()) {
			return cells;
		}
		java.util.Map<Object, DeviceInfo> out = new java.util.LinkedHashMap<>();
		for (DeviceInfo d : cells) {
			Object key = world.get().bank(d.id()).<Object>map(EnergyWorld.BankView::gridId).orElse(d.id());
			if (chosen.filter(d.id().uuid()::equals).isPresent()) {
				out.put(key, d);
			} else {
				out.putIfAbsent(key, d);
			}
		}
		return List.copyOf(out.values());
	}

	private static Set<NamespacedId> sourceTypes(Automation.Mode mode) {
		return Automations.sourceTypes(mode);
	}

	/** What an event automation watches, in words. */
	private static String sourceWord(Automation.Mode mode) {
		return switch (mode) {
			case ON_BATTERY -> "battery";
			case ON_SWITCH -> "power switch";
			case ON_BREAKER -> "circuit breaker";
			case ON_PRESENCE -> "presence sensor";
			case ON_FEATURE -> "device";
			default -> "terminal";
		};
	}

	/** A switch's or breaker's filter, in words: " opens", " trips or resets"… */
	private static String change(Automation.Mode mode, Automation.Change change) {
		if (mode == Automation.Mode.ON_PRESENCE) {
			return switch (change) {
				case ANY -> ": someone arrives or all leave";
				case OPEN -> ": everyone has left";
				case CLOSE -> ": someone arrives";
			};
		}
		boolean sw = mode == Automation.Mode.ON_SWITCH;
		return switch (change) {
			case ANY -> sw ? " opens or closes" : " trips or resets";
			case OPEN -> sw ? " opens" : " trips";
			case CLOSE -> sw ? " closes" : " resets";
		};
	}

	private static NamespacedId terminal() {
		return NetworkKind.TERMINAL.type().id();
	}

	// ------------------------------------------------------------------ view

	@Override
	public AppView view(AppSession session) {
		Optional<Automations> service = service();
		if (service.isEmpty()) {
			return AppView.builder("Redstone Automation").text("Automations are not running.", Tone.BAD).build();
		}
		Optional<Draft> draft = Draft.decode(session.selection());
		AppView.Builder view = draft.isPresent() ? edit(session, service.get(), draft.get()) : list(session, service.get());
		return view.feedback(session.feedback(), session.feedbackOk()).build();
	}

	private static AppView.Builder list(AppSession session, Automations service) {
		AppView.Builder view = AppView.builder("Redstone Automation");
		long now = service.now();
		List<Automation> mine = service.of(session.player().getUUID());
		view.line(List.of(new Span("Game time " + now, Tone.DIM), new Span("   " + mine.size() + "/" + Automations.MAX_PER_OWNER + " yours", Tone.DIM)),
				List.of(new Button("New", "new", mine.size() < Automations.MAX_PER_OWNER)));
		if (mine.isEmpty()) {
			view.text("No automations yet. New: a terminal sends a redstone signal on a channel, on a schedule or on an event.", Tone.TEXT);
		}
		for (Automation a : mine) {
			row(view, session, service, a, now);
		}
		if (session.player().hasPermissions(2)) {
			List<Automation> others = service.all().stream().filter(a -> !a.owner().equals(session.player().getUUID())).toList();
			if (!others.isEmpty()) {
				view.heading("Other players' (operator)");
				for (Automation a : others) {
					row(view, session, service, a, now);
				}
			}
		}
		return view;
	}

	/** A short description of what starts an automation. */
	private static String trigger(Automation a) {
		return switch (a.mode()) {
			case ONCE -> "once";
			case REPEAT -> "every " + ticks(a.interval());
			case ON_SIGNAL -> a.trigger().map(t -> "on signal ch " + t.channel() + " at " + where(t.source())).orElse("on signal");
			case ON_BATTERY -> a.trigger().map(t -> "when " + where(t.source()) + (t.direction() == Automation.Direction.FALLING ? " falls to " : " rises to ")
					+ t.threshold() + "%").orElse("on battery");
			case ON_SWITCH, ON_BREAKER, ON_PRESENCE -> a.trigger().map(t -> "when " + where(t.source()) + change(a.mode(), t.change().orElse(Automation.Change.ANY)))
					.orElse("on a transition");
			case ON_FEATURE -> a.trigger().map(t -> "when " + where(t.source()) + t.feature().map(f -> featureChange(t.source(), f, t.threshold(), t.direction())).orElse(""))
					.orElse("on a device");
		};
	}

	/** A condition in words: "Power Switch 1 2 3 is closed", "Battery 1 2 3 at least 20%". */
	private static String condition(Condition.Kind kind, Optional<UUID> source, int threshold, Optional<FeatureRef> feature) {
		if (!kind.needsSource()) {
			return kind == Condition.Kind.DAY ? "it is day" : "it is night";
		}
		String dev = source.map(id -> where(new DeviceId(id))).orElse("(choose a " + switch (kind.family()) {
			case "SWITCH" -> "power switch";
			case "BATTERY" -> "battery";
			case "PRESENCE" -> "presence sensor";
			case "BREAKER" -> "circuit breaker";
			case "FEATURE" -> "device";
			default -> "generator";
		} + ")");
		return dev + switch (kind) {
			case SWITCH_OPEN -> " is open";
			case SWITCH_CLOSED -> " is closed";
			case BATTERY_AT_LEAST -> " at least " + threshold + "%";
			case BATTERY_BELOW -> " below " + threshold + "%";
			case PRESENCE_SOMEONE -> " sees someone";
			case PRESENCE_NOBODY -> " sees nobody";
			case BREAKER_TRIPPED -> " is tripped";
			case BREAKER_CLOSED -> " is closed";
			case FUEL_AT_LEAST -> " fuel at least " + threshold + "%";
			case FUEL_BELOW -> " fuel below " + threshold + "%";
			case DAY, NIGHT -> "";
			case FEATURE_IS -> ": " + feature.map(f -> Feature.label(f.feature()) + " is " + Feature.label(f.value())).orElse("(choose)");
			case FEATURE_AT_LEAST -> ": " + feature.map(f -> Feature.label(f.feature())).orElse("") + " at least " + threshold + "%";
			case FEATURE_BELOW -> ": " + feature.map(f -> Feature.label(f.feature())).orElse("") + " below " + threshold + "%";
		};
	}

	/** Steps of the delay editor, ticks: none, 1 s … 1 h. */
	static final long[] DELAY_STEPS = {0, 20, 40, 100, 200, 600, 1200, 2400, 6000, 12000, 36000, Automation.MAX_DELAY};

	/** A delay in words: "no delay", "30 s (600 t)". */
	private static String delay(long ticks) {
		return ticks == 0 ? "no delay (at once)" : PowerMonitorApp.time(ticks / 20) + " (" + ticks + " t)";
	}

	private static void row(AppView.Builder view, AppSession session, Automations service, Automation a, long now) {
		boolean may = mayManage(session, a);
		// line 1: what starts it (and whose), with the buttons; line 2: its state and what it does; line 3: the last run
		int waiting = service.pendingOf(a.id());
		view.line(List.of(new Span(a.mode().event() ? "⚡ " : "◷ ", a.mode().event() ? Tone.ACCENT : Tone.DIM), new Span(trigger(a), Tone.TEXT),
				new Span(a.delay() > 0 ? ", then " + PowerMonitorApp.time(a.delay() / 20) + (waiting > 0 ? " (" + waiting + " waiting)" : "") : "",
						Tone.ACCENT),
				new Span(a.owner().equals(session.player().getUUID()) ? "" : "  (" + a.ownerName() + ")", Tone.DIM)),
				List.of(new Button("Edit", "edit:" + a.id(), may), new Button(a.enabled() ? "Off" : "On", (a.enabled() ? "off:" : "on:") + a.id(),
						may && a.state() == Automation.State.SCHEDULED), new Button("Del", "delete:" + a.id(), may)));
		String state;
		Tone tone;
		if (a.state() == Automation.State.DONE) {
			state = "done";
			tone = Tone.DIM;
		} else if (a.state() == Automation.State.MISSED) {
			state = "missed";
			tone = Tone.WARN;
		} else if (!a.enabled()) {
			state = "off";
			tone = Tone.DIM;
		} else if (a.mode().event()) {
			state = a.mode() == Automation.Mode.ON_BATTERY ? service.armed(a.id()).map(x -> x ? "armed" : "waiting to re-arm").orElse("waiting for the battery")
					: "listening";
			tone = Tone.GOOD;
		} else {
			state = "next in " + ticks(Math.max(0, a.next() - now)) + " (tick " + a.next() + ")";
			tone = Tone.GOOD;
		}
		Automation.Action act = a.act();
		if (act.kind() == Automation.ActionKind.REDSTONE || act.kind() == Automation.ActionKind.MESSAGE || act.kind() == Automation.ActionKind.BATTERY_BANK
				|| act.kind() == Automation.ActionKind.FEATURE) {
			// the mode or text on a line of its own: with the target and the device's state now it would not fit
			view.line(List.of(new Span("   " + state, tone), new Span("  → ", Tone.DIM), new Span(where(a.target()), Tone.TEXT)));
			view.line(List.of(new Span("   " + does(act), Tone.ACCENT), new Span(act.kind() == Automation.ActionKind.FEATURE
					? featureNow(Optional.of(a.target().uuid()), act.feature()) : now(a.target(), act.kind()), Tone.DIM)));
		} else {
			view.line(act.kind() == Automation.ActionKind.PULSE
					? List.of(new Span("   " + state, tone), new Span("  → ", Tone.DIM), new Span(where(a.target()), Tone.TEXT),
							new Span(" ch " + a.channel(), Tone.ACCENT), new Span(", " + a.pulse() + " t", Tone.DIM))
					: List.of(new Span("   " + state, tone), new Span("  → ", Tone.DIM), new Span(where(a.target()), Tone.TEXT),
							new Span(": " + does(act), Tone.ACCENT), new Span(now(a.target(), act.kind()), Tone.DIM)));
		}
		// its conditions, a line each: "if …", then "and if …" (both must hold)
		List<Condition> conditions = a.conditions();
		for (int k = 0; k < conditions.size(); k++) {
			Condition c = conditions.get(k);
			view.line(List.of(new Span(k == 0 ? "   if " : "   and if ", Tone.DIM),
					new Span(condition(c.kind(), c.source().map(DeviceId::uuid), c.threshold(), c.feature()), Tone.ACCENT)));
		}
		if (a.runs() > 0) {
			view.line(List.of(new Span("   last: " + a.last() + " (" + a.runs() + " runs)", a.last().startsWith("skipped") ? Tone.WARN : Tone.DIM)));
		}
	}

	/** "Terminal x y z", "Power Switch x y z"…, from the device record (never loaded). */
	private static String where(DeviceId id) {
		Optional<DeviceInfo> info = NexTechRuntime.devices().flatMap(d -> d.find(id));
		if (info.isEmpty()) {
			return "(missing device)";
		}
		return PowerMonitorApp.name(info.get()) + " " + Site.where(info.get().location()) + (info.get().status() == DeviceStatus.STOWED ? " (carried)" : info.get().status() == DeviceStatus.DORMANT ? " (unloaded)" : "");
	}

	/**
	 * What an action's target is now, if it is loaded, else "": for a redstone action how it follows
	 * redstone (" (now ignored)"), otherwise its state.
	 */
	private static String now(DeviceId id, Automation.ActionKind kind) {
		if (kind == Automation.ActionKind.BATTERY_BANK) {
			return bankNow(id);
		}
		if (kind != Automation.ActionKind.REDSTONE) {
			return now(id);
		}
		return NexTechRuntime.devices().flatMap(d -> d.liveHost(id)).map(h -> h.getBlockState())
				.filter(st -> st.hasProperty(RedstoneControl.PROPERTY))
				.map(st -> " (now " + st.getValue(RedstoneControl.PROPERTY).label() + ")").orElse("");
	}

	/** The bank a cell is in now (" (bank of 6, now normal)"), or why a bank action would be skipped now; "" if it is not loaded. */
	private static String bankNow(DeviceId id) {
		Optional<EnergyWorld> world = NexTechRuntime.energy().filter(w -> w.node(id).isPresent());
		if (world.isEmpty()) {
			return "";
		}
		EnergyWorld.BankTarget bank = world.get().bankForAction(id);
		if (bank.refusal() != null) {
			return " (" + bank.refusal() + ")";
		}
		return " (" + (bank.members().size() == 1 ? "1 cell" : "bank of " + bank.members().size()) + ", now " + DeviceManagerApp.bankMode(bank.members()) + ")";
	}

	/** What a battery trigger or condition reads: " (reads its bank of 6)", or "" for a cell read by itself. */
	private static String reads(DeviceId id) {
		return NexTechRuntime.energy().map(w -> switch (w.groupStatus(id)) {
			case COMPLETE -> " (reads its " + dev.nextech.mod.energy.BankDescriber.tag(w, id) + ")";
			case PARTIAL -> " (waits: bank partly unloaded)";
			case OVERSIZED, OWNERSHIP_UNKNOWN, PENDING -> " (reads this cell: " + dev.nextech.mod.energy.BankDescriber.tag(w, id) + ")";
			case SINGLE, NOT_A_BATTERY -> "";
		}).orElse("");
	}

	/** A switch's or generator's state now, if it is loaded (" (now on)"), else "". */
	private static String now(DeviceId id) {
		return NexTechRuntime.devices().flatMap(d -> d.liveHost(id)).map(h -> {
			if (h instanceof dev.nextech.mod.content.energy.PowerSwitchBlockEntity sw) {
				return sw.switchClosed() ? " (now on)" : " (now off)";
			}
			if (h instanceof dev.nextech.mod.content.energy.GeneratorBlockEntity g) {
				return g.isEnabled() ? " (now enabled)" : " (now disabled)";
			}
			Optional<dev.nextech.api.machine.Machine> machine = h.capabilities().get(dev.nextech.api.capability.NexTechCapabilities.MACHINE);
			if (machine.isPresent()) {
				return machine.get().isEnabled() ? " (now on)" : " (now off)";
			}
			if (h instanceof dev.nextech.mod.content.energy.CircuitBreakerBlockEntity) {
				return NexTechRuntime.energy().map(w -> w.breakerState(id, dev.nextech.mod.content.energy.CircuitBreakerBlockEntity.STATE).tripped()
						? " (now tripped)" : " (now closed)").orElse("");
			}
			if (h instanceof dev.nextech.mod.content.network.LaptopBlockEntity l) {
				return l.isOn() ? " (now on)" : " (now off)";
			}
			if (h instanceof dev.nextech.mod.content.energy.BatteryBlockEntity b) {
				return " (now " + dev.nextech.mod.content.energy.BatteryBlockEntity.label(b.mode()) + ")";
			}
			return "";
		}).orElse("");
	}

	/** What an action does, for the list. */
	private static String does(Automation.Action action) {
		return switch (action.kind()) {
			case PULSE -> "pulse";
			case SWITCH -> action.on() ? "turn on" : "turn off";
			case GENERATOR -> action.on() ? "enable" : "disable";
			case MACHINE -> action.on() ? "switch on" : "switch off";
			case BATTERY -> "set " + dev.nextech.mod.content.energy.BatteryBlockEntity.label(action.battery());
			case BATTERY_BANK -> "set whole bank " + dev.nextech.mod.content.energy.BatteryBlockEntity.label(action.battery());
			case REDSTONE -> "redstone: " + action.redstone().label();
			case MESSAGE -> "message \"" + action.text() + "\"";
			case BREAKER -> action.on() ? "reset" : "trip";
			case FEATURE -> action.feature().map(f -> Feature.label(f.feature()) + ": " + Feature.label(f.value())).orElse("");
		};
	}

	private static String ticks(long t) {
		if (t >= 1200 && t % 20 == 0) {
			return t + " t (" + PowerMonitorApp.time(t / 20) + ")";
		}
		return t >= 20 && t % 20 == 0 ? t + " t (" + t / 20 + " s)" : t + " t";
	}

	private static AppView.Builder edit(AppSession session, Automations service, Draft draft) {
		Optional<Automation> existing = draft.automation().flatMap(service::find);
		if (draft.slot() != 0) {
			return conditionView(session, service, draft);
		}
		AppView.Builder view = AppView.builder(existing.isPresent() ? "Edit automation" : "New automation");
		long now = service.now();
		Automation.Mode mode = draft.mode();
		view.line(List.of(new Span("Trigger", Tone.DIM)), List.of(
				new Button("Once", "mode:ONCE", mode != Automation.Mode.ONCE), new Button("Repeat", "mode:REPEAT", mode != Automation.Mode.REPEAT),
				new Button("Signal", "mode:ON_SIGNAL", mode != Automation.Mode.ON_SIGNAL),
				new Button("Battery", "mode:ON_BATTERY", mode != Automation.Mode.ON_BATTERY)));
		view.line(List.of(new Span("", Tone.DIM)), List.of(
				new Button("Switch", "mode:ON_SWITCH", mode != Automation.Mode.ON_SWITCH),
				new Button("Breaker", "mode:ON_BREAKER", mode != Automation.Mode.ON_BREAKER),
				new Button("Presence", "mode:ON_PRESENCE", mode != Automation.Mode.ON_PRESENCE),
				// only with a mod that adds such devices
				new Button("Device", "mode:ON_FEATURE", mode != Automation.Mode.ON_FEATURE))
				.subList(0, Automations.sourceTypes(Automation.Mode.ON_FEATURE).isEmpty() ? 3 : 4));
		if (draft.pick() != Pick.NONE) {
			boolean source = draft.pick() == Pick.SOURCE;
			Set<NamespacedId> type = source ? sourceTypes(mode) : Automations.targetTypes(draft.action().kind());
			String what = switch (draft.action().kind()) {
				case PULSE -> "Pick the terminal that sends";
				case SWITCH -> "Pick the power switch";
				case GENERATOR -> "Pick the generator";
				case MACHINE -> "Pick the machine";
				case BATTERY -> "Pick the battery to set";
				case BATTERY_BANK -> "Pick a cell of the battery bank";
				case REDSTONE -> "Pick the switch, generator or machine";
				case MESSAGE -> "Pick the laptop to alert";
				case BREAKER -> "Pick the circuit breaker";
				case FEATURE -> "Pick the device";
			};
			view.line(List.of(new Span(source ? "Pick the " + sourceWord(mode) + " to watch"
					: what, Tone.HEADING)), List.of(new Button("Cancel", "pick:NONE", true)));
			List<DeviceInfo> options = devicesOf(session, service, type);
			if (options.isEmpty()) {
				view.text("None near this laptop that you may configure.", Tone.WARN);
			}
			Optional<UUID> chosen = source ? draft.source() : draft.target();
			if (!source && draft.action().kind() == Automation.ActionKind.BATTERY_BANK) {
				view.text("The whole bank of the cell you pick, as it is when the action runs.", Tone.DIM);
				options = onePerBank(options, chosen);
			}
			for (DeviceInfo d : options) {
				boolean on = chosen.filter(d.id().uuid()::equals).isPresent();
				view.line(List.of(new Span(on ? "▶ " : "  ", Tone.GOOD), new Span(where(d.id()), on ? Tone.GOOD : Tone.TEXT),
						new Span(source ? now(d.id()) + reads(d.id()) : now(d.id(), draft.action().kind()), Tone.DIM)),
						List.of(new Button("Use", (source ? "source:" : "target:") + d.id().uuid(), !on)));
			}
			return view;
		}
		if (mode.event()) {
			List<Button> buttons = new ArrayList<>();
			buttons.add(new Button("Pick", "pick:SOURCE", true));
			if (mode == Automation.Mode.ON_BATTERY) {
				buttons.add(new Button(draft.direction() == Automation.Direction.FALLING ? "Falls to" : "Rises to", "direction:"
						+ (draft.direction() == Automation.Direction.FALLING ? "RISING" : "FALLING"), true));
			}
			view.line(List.of(new Span("From ", Tone.DIM), new Span(draft.source().map(id -> where(new DeviceId(id))).orElse("choose a "
					+ sourceWord(mode)), draft.source().isPresent() ? Tone.TEXT : Tone.WARN),
					new Span(mode == Automation.Mode.ON_BATTERY ? draft.source().map(id -> reads(new DeviceId(id))).orElse("") : "", Tone.DIM)), buttons);
			if (mode.transition()) {
				boolean sw = mode == Automation.Mode.ON_SWITCH;
				boolean presence = mode == Automation.Mode.ON_PRESENCE;
				Automation.Change c = draft.change();
				view.line(List.of(new Span(presence ? "When" : "When it", Tone.DIM), new Span(change(mode, c), Tone.ACCENT)), List.of(
						new Button("Any", "change:ANY", c != Automation.Change.ANY),
						new Button(presence ? "Leaves" : sw ? "Opens" : "Trips", "change:OPEN", c != Automation.Change.OPEN),
						new Button(presence ? "Enters" : sw ? "Closes" : "Resets", "change:CLOSE", c != Automation.Change.CLOSE)));
			}
		}
		Optional<Feature> watched = mode == Automation.Mode.ON_FEATURE ? chosen(draft.source(), draft.trigger()) : Optional.empty();
		if (watched.isPresent()) {
			Feature f = watched.get();
			FeatureRef ref = draft.trigger().orElseThrow();
			List<Button> buttons = new ArrayList<>();
			if (features(draft.source(), Feature::observable).size() > 1) {
				buttons.add(new Button("Next ▸", "tfeat:next", true));
			}
			if (f.kind() == Feature.Kind.LEVEL) {
				buttons.add(new Button(draft.direction() == Automation.Direction.FALLING ? "Falls to" : "Rises to", "direction:"
						+ (draft.direction() == Automation.Direction.FALLING ? "RISING" : "FALLING"), true));
			} else if (f.kind() == Feature.Kind.STATE) {
				buttons.add(new Button("Any", "tval:", !ref.value().isEmpty()));
				f.values().forEach(v -> buttons.add(new Button(button(v), "tval:" + v, !v.equals(ref.value()))));
			}
			String what = switch (f.kind()) {
				case LEVEL -> f.label();
				case EVENT -> f.label() + " happens";
				default -> f.label() + (ref.value().isEmpty() ? " changes" : " becomes " + Feature.label(ref.value()));
			};
			values(view, List.of(new Span("When ", Tone.DIM), new Span(what, Tone.ACCENT)), buttons);
		}
		Automation.Action action = draft.action();
		boolean pulse = action.kind() == Automation.ActionKind.PULSE;
		List<Button> to = new ArrayList<>();
		Automation.ActionKind nextKind = Automation.ActionKind.values()[(action.kind().ordinal() + 1) % Automation.ActionKind.values().length];
		if (nextKind == Automation.ActionKind.FEATURE && Automations.targetTypes(nextKind).isEmpty()) {
			nextKind = Automation.ActionKind.PULSE; // no mod adds such devices
		}
		to.add(new Button(switch (action.kind()) {
			case PULSE -> "Pulse";
			case SWITCH -> "Switch";
			case GENERATOR -> "Gen";
			case MACHINE -> "Machine";
			case BATTERY -> "Battery";
			case BATTERY_BANK -> "Bank";
			case REDSTONE -> "Redstone";
			case MESSAGE -> "Message";
			case BREAKER -> "Breaker";
			case FEATURE -> "Device";
		} + " ▸", "action:" + nextKind.name(), true));
		boolean bank = action.kind() == Automation.ActionKind.BATTERY_BANK;
		boolean battery = action.kind() == Automation.ActionKind.BATTERY || bank;
		boolean redstone = action.kind() == Automation.ActionKind.REDSTONE;
		boolean message = action.kind() == Automation.ActionKind.MESSAGE;
		boolean feature = action.kind() == Automation.ActionKind.FEATURE;
		if (!pulse && !battery && !redstone && !message && !feature) {
			boolean brk = action.kind() == Automation.ActionKind.BREAKER;
			to.add(new Button(brk ? (action.on() ? "Reset" : "Trip") : action.on() ? "On" : "Off", "state:" + (action.on() ? "off" : "on"), true));
		}
		to.add(new Button("Pick", "pick:TARGET", true));
		to.add(new Button("Back", "back", true));
		String choose = switch (action.kind()) {
			case PULSE -> "choose a terminal";
			case SWITCH -> "choose a power switch";
			case GENERATOR -> "choose a generator";
			case MACHINE -> "choose a machine";
			case BATTERY -> "choose a battery";
			case BATTERY_BANK -> "choose a cell of the bank";
			case REDSTONE -> "choose a switch, generator or machine";
			case MESSAGE -> "choose a laptop";
			case BREAKER -> "choose a circuit breaker";
			case FEATURE -> "choose a device";
		};
		view.line(List.of(new Span("To ", Tone.DIM), new Span(draft.target().map(id -> where(new DeviceId(id))).orElse(choose),
				draft.target().isPresent() ? Tone.TEXT : Tone.WARN), new Span(pulse || redstone || message || bank || feature ? "" : ": " + does(action), Tone.ACCENT),
				new Span(bank ? draft.target().map(id -> bankNow(new DeviceId(id))).orElse("") : battery || redstone ? ""
						: draft.target().map(id -> now(new DeviceId(id))).orElse(""), Tone.DIM)), to);
		if (battery) {
			// the battery's mode now goes here: the "To" line's buttons leave no room for it
			StorageMode m = action.battery();
			// "this cell" where it has a bank: the Bank action is the one for all of them
			boolean inBank = !bank && draft.target().map(DeviceId::new).flatMap(id -> NexTechRuntime.energy().flatMap(w -> w.bank(id))).isPresent();
			view.line(List.of(new Span(bank ? "Set whole bank to" : inBank ? "Set this cell to" : "Set to", Tone.DIM),
					new Span(bank ? "" : draft.target().map(id -> now(new DeviceId(id))).orElse(""), Tone.DIM)), List.of(
					new Button("Normal", "bmode:BOTH", m != StorageMode.BOTH),
					new Button("Charge", "bmode:INPUT_ONLY", m != StorageMode.INPUT_ONLY),
					new Button("Discharge", "bmode:OUTPUT_ONLY", m != StorageMode.OUTPUT_ONLY),
					new Button("Off", "bmode:DISABLED", m != StorageMode.DISABLED)));
		}
		Optional<Feature> told = feature ? chosen(draft.target(), action.feature()) : Optional.empty();
		if (told.isPresent()) {
			String value = action.feature().orElseThrow().value();
			List<Button> buttons = new ArrayList<>();
			if (features(draft.target(), Feature::controllable).size() > 1) {
				buttons.add(new Button("Next ▸", "afeat:next", true));
			}
			told.get().values().forEach(v -> buttons.add(new Button(button(v), "aval:" + v, !v.equals(value))));
			values(view, List.of(new Span(told.get().kind() == Feature.Kind.COMMAND ? "Do " : "Set ", Tone.DIM), new Span(does(action), Tone.ACCENT),
					new Span(featureNow(draft.target(), action.feature()), Tone.DIM)), buttons);
		}
		if (redstone) {
			// set, never cycled: the mode chosen here is the mode the device gets
			RedstoneControl r = action.redstone();
			view.line(List.of(new Span("Set ", Tone.DIM), new Span(r.label(), Tone.ACCENT),
					new Span(draft.target().map(id -> now(new DeviceId(id), action.kind())).orElse(""), Tone.DIM)),
					List.of(new Button("Ignore", "rmode:IGNORE", r != RedstoneControl.IGNORE),
							new Button("On", "rmode:ON_WHEN_POWERED", r != RedstoneControl.ON_WHEN_POWERED),
							new Button("Off", "rmode:OFF_WHEN_POWERED", r != RedstoneControl.OFF_WHEN_POWERED)));
			view.text("On: on while powered. Off: off while powered. Ignore: no effect.", Tone.DIM);
		}
		if (message) {
			view.text("To the laptop's inbox (if it is on) and your chat (if online).", Tone.DIM);
		}
		// the action's delay: steps, checked again on the server
		long d = draft.delay();
		long shorter = 0;
		long longer = Automation.MAX_DELAY;
		for (long step : DELAY_STEPS) {
			if (step < d) {
				shorter = step;
			}
		}
		for (int k = DELAY_STEPS.length - 1; k >= 0; k--) {
			if (DELAY_STEPS[k] > d) {
				longer = DELAY_STEPS[k];
			}
		}
		// the conditions: "If …" and, when there are two, "and if …" (both must hold)
		List<Cond> set = java.util.stream.Stream.of(draft.cond(), draft.cond2()).filter(x -> x.kind().isPresent()).toList();
		view.line(List.of(new Span("If ", Tone.DIM), set.isEmpty() ? new Span("always (no condition)", Tone.TEXT) : conditionSpan(set.get(0))),
				List.of(new Button("Condition", "cond:open", true)));
		if (set.size() > 1) {
			view.line(List.of(new Span("and if ", Tone.DIM), conditionSpan(set.get(1))));
		}
		view.line(List.of(new Span("Delay ", Tone.DIM), new Span(delay(d), d > 0 ? Tone.ACCENT : Tone.TEXT)), List.of(
				new Button("−", "delay:" + shorter, d > 0), new Button("+", "delay:" + longer, d < Automation.MAX_DELAY)));
		boolean same = existing.isPresent() && existing.get().mode() == mode;
		String param = switch (mode) {
			case REPEAT -> same ? Long.toString(existing.get().interval()) : "200";
			case ONCE -> same && existing.get().next() > now ? "+" + (existing.get().next() - now) : "+200";
			case ON_SIGNAL -> same ? existing.get().trigger().map(t -> Integer.toString(t.channel())).orElse("0") : "0";
			case ON_BATTERY -> same ? existing.get().trigger().map(t -> Integer.toString(t.threshold())).orElse("25") : "25";
			case ON_FEATURE -> same ? existing.get().trigger().map(t -> Integer.toString(t.threshold())).orElse("25") : "25";
			case ON_SWITCH, ON_BREAKER, ON_PRESENCE -> "";
		};
		String label = switch (mode) {
			case REPEAT -> "Every (ticks)";
			case ONCE -> "At tick / +ticks";
			case ON_SIGNAL -> "In ch (0-15)";
			case ON_BATTERY, ON_FEATURE -> "Threshold %";
			case ON_SWITCH, ON_BREAKER, ON_PRESENCE -> "";
		};
		if (pulse) {
			view.field("channel", "Out ch (0-" + (TerminalState.CHANNELS - 1) + ")", existing.map(a -> Integer.toString(a.channel())).orElse("0"), 2);
		}
		if (message) {
			view.field("text", "Text (1-" + Automation.MAX_MESSAGE + ")", existing.map(Automation::act)
					.filter(x -> x.kind() == Automation.ActionKind.MESSAGE).map(Automation.Action::text).orElse(""), Automation.MAX_MESSAGE);
		}
		if (!mode.transition() && (mode != Automation.Mode.ON_FEATURE || watched.filter(f -> f.kind() == Feature.Kind.LEVEL).isPresent())) {
			view.field("time", label, param, 9); // a switch or breaker trigger has no number
		}
		if (pulse) {
			view.field("pulse", "Pulse (1-" + TerminalBlock.MAX_PULSE_TICKS + " t)",
					existing.map(a -> Integer.toString(a.pulse())).orElse(Integer.toString(Automation.DEFAULT_PULSE)), 3);
		}
		view.formButton("Save", "save", draft.target().isPresent() && (!mode.event() || draft.source().isPresent())
				&& (mode != Automation.Mode.ON_FEATURE || watched.isPresent()) && (!feature || told.isPresent()));
		return view;
	}

	/** A draft condition in words, warning while its device is still to be chosen. */
	private static Span conditionSpan(Cond c) {
		Condition.Kind kind = c.kind().orElseThrow();
		return new Span(condition(kind, c.source(), c.threshold(), c.feature()), c.source().isPresent() || !kind.needsSource() ? Tone.ACCENT : Tone.WARN);
	}

	/**
	 * The condition view: the "If" or "And if" slot (both must hold) being edited: none
	 * or a condition, its source (only devices the player may configure), its state.
	 */
	private static AppView.Builder conditionView(AppSession session, Automations service, Draft draft) {
		AppView.Builder view = AppView.builder("Condition");
		Cond c = draft.open();
		Optional<Condition.Kind> k = c.kind();
		String family = k.map(Condition.Kind::family).orElse("NONE");
		if (draft.pick() == Pick.CONDITION && k.isPresent() && k.get().needsSource()) {
			view.line(List.of(new Span("Pick the device to check", Tone.HEADING)), List.of(new Button("Cancel", "pick:NONE", true)));
			List<DeviceInfo> options = devicesOf(session, service, k.get().sourceTypes());
			if (options.isEmpty()) {
				view.text("None near this laptop that you may configure.", Tone.WARN);
			}
			for (DeviceInfo d : options) {
				boolean on = c.source().filter(d.id().uuid()::equals).isPresent();
				view.line(List.of(new Span(on ? "▶ " : "  ", Tone.GOOD), new Span(where(d.id()), on ? Tone.GOOD : Tone.TEXT),
						new Span(now(d.id()) + reads(d.id()), Tone.DIM)),
						List.of(new Button("Use", "csource:" + d.id().uuid(), !on)));
			}
			return view;
		}
		// one line for the slots (the page has room for six beside the percentage field): which is edited, the other a click away
		boolean first = draft.slot() != 2;
		view.line(List.of(new Span("Editing ", Tone.DIM), new Span(first ? "If" : "And if", Tone.GOOD), new Span(" (both must hold)", Tone.DIM)),
				List.of(new Button("If", "cslot:1", !first), new Button("And if", "cslot:2", first), new Button("Done", "cond:done", true)));
		view.line(List.of(new Span("Check", Tone.DIM)), List.of(new Button("None", "ctype:NONE", k.isPresent()),
				new Button("Switch", "ctype:SWITCH", !family.equals("SWITCH")), new Button("Battery", "ctype:BATTERY", !family.equals("BATTERY")),
				new Button("Presence", "ctype:PRESENCE", !family.equals("PRESENCE"))));
		view.line(List.of(new Span("", Tone.DIM)), List.of(new Button("Breaker", "ctype:BREAKER", !family.equals("BREAKER")),
				new Button("Generator", "ctype:GENERATOR", !family.equals("GENERATOR")), new Button("Time", "ctype:TIME", !family.equals("TIME")),
				new Button("Device", "ctype:FEATURE", !family.equals("FEATURE")))
				.subList(0, Condition.Kind.FEATURE_IS.sourceTypes().isEmpty() ? 3 : 4));
		if (k.isPresent()) {
			Condition.Kind kind = k.get();
			if (kind.needsSource()) {
				view.line(List.of(new Span("Device ", Tone.DIM), new Span(c.source().map(id -> where(new DeviceId(id))).orElse("choose one"),
						c.source().isPresent() ? Tone.TEXT : Tone.WARN), new Span(c.source().map(id -> reads(new DeviceId(id))).orElse(""), Tone.DIM)),
						List.of(new Button("Pick", "pick:CONDITION", true)));
			}
			switch (family) {
				case "SWITCH" -> view.line(List.of(new Span("Must be ", Tone.DIM), new Span(kind == Condition.Kind.SWITCH_CLOSED ? "closed" : "open", Tone.ACCENT)),
						List.of(new Button("Open", "cstate:SWITCH_OPEN", kind != Condition.Kind.SWITCH_OPEN),
								new Button("Closed", "cstate:SWITCH_CLOSED", kind != Condition.Kind.SWITCH_CLOSED)));
				case "PRESENCE" -> view.line(List.of(new Span("Must see ", Tone.DIM),
						new Span(kind == Condition.Kind.PRESENCE_SOMEONE ? "someone" : "nobody", Tone.ACCENT)),
						List.of(new Button("Someone", "cstate:PRESENCE_SOMEONE", kind != Condition.Kind.PRESENCE_SOMEONE),
								new Button("Nobody", "cstate:PRESENCE_NOBODY", kind != Condition.Kind.PRESENCE_NOBODY)));
				case "BREAKER" -> view.line(List.of(new Span("Must be ", Tone.DIM), new Span(kind == Condition.Kind.BREAKER_TRIPPED ? "tripped" : "closed",
						Tone.ACCENT)), List.of(new Button("Tripped", "cstate:BREAKER_TRIPPED", kind != Condition.Kind.BREAKER_TRIPPED),
						new Button("Closed", "cstate:BREAKER_CLOSED", kind != Condition.Kind.BREAKER_CLOSED)));
				case "TIME" -> view.line(List.of(new Span("Must be ", Tone.DIM), new Span(kind == Condition.Kind.DAY ? "day" : "night", Tone.ACCENT),
						new Span(" (where its target is)", Tone.DIM)),
						List.of(new Button("Day", "cstate:DAY", kind != Condition.Kind.DAY), new Button("Night", "cstate:NIGHT", kind != Condition.Kind.NIGHT)));
				case "FEATURE" -> {
					Optional<Feature> f = chosen(c.source(), c.feature());
					if (f.isPresent()) {
						FeatureRef ref = c.feature().orElseThrow();
						boolean level = f.get().kind() == Feature.Kind.LEVEL;
						List<Button> buttons = new ArrayList<>();
						if (features(c.source(), Feature::readable).size() > 1) {
							buttons.add(new Button("Next ▸", "cfeat:next", true));
						}
						if (level) {
							buttons.add(new Button("At least", "cstate:FEATURE_AT_LEAST", kind != Condition.Kind.FEATURE_AT_LEAST));
							buttons.add(new Button("Below", "cstate:FEATURE_BELOW", kind != Condition.Kind.FEATURE_BELOW));
						} else {
							f.get().values().forEach(v -> buttons.add(new Button(button(v), "cval:" + v, !v.equals(ref.value()))));
						}
						values(view, List.of(new Span(f.get().label() + " ", Tone.DIM), new Span(level ? (kind == Condition.Kind.FEATURE_AT_LEAST
								? "at least " : "below ") + c.threshold() + "%" : "is " + Feature.label(ref.value()), Tone.ACCENT),
								new Span(featureNow(c.source(), c.feature()), Tone.DIM)), buttons);
						if (level) {
							view.field("percent", "Percent (1-100)", Integer.toString(c.threshold()), 3);
							view.formButton("Set %", "cpercent", true);
						}
					}
				}
				default -> {
					boolean fuel = family.equals("GENERATOR");
					boolean atLeast = kind == Condition.Kind.BATTERY_AT_LEAST || kind == Condition.Kind.FUEL_AT_LEAST;
					view.line(List.of(new Span(fuel ? "Fuel " : "Charge ", Tone.DIM), new Span((atLeast ? "at least " : "below ") + c.threshold() + "%",
							Tone.ACCENT)), List.of(new Button("At least", "cstate:" + (fuel ? "FUEL_AT_LEAST" : "BATTERY_AT_LEAST"), !atLeast),
							new Button("Below", "cstate:" + (fuel ? "FUEL_BELOW" : "BATTERY_BELOW"), atLeast)));
					view.field("percent", "Percent (1-100)", Integer.toString(c.threshold()), 3);
					view.formButton("Set %", "cpercent", true);
				}
			}
			view.text("Read when the action runs; unloaded or missing = not met.", Tone.DIM);
		}
		return view;
	}

	// ------------------------------------------------------------------ actions

	@Override
	public void act(AppSession session, String action, Map<String, String> fields) {
		Optional<Automations> service = service();
		if (service.isEmpty()) {
			session.feedback("Automations are not running", false);
			return;
		}
		Automations s = service.get();
		Optional<Draft> draft = Draft.decode(session.selection());
		if (action.equals("back")) {
			session.select(null);
			session.clearFeedback();
		} else if (action.equals("new")) {
			if (s.of(session.player().getUUID()).size() >= Automations.MAX_PER_OWNER) {
				session.feedback("You have " + Automations.MAX_PER_OWNER + " automations already", false);
				return;
			}
			session.select(new Draft(Optional.empty(), Optional.empty(), Automation.Mode.REPEAT, Optional.empty(), Automation.Direction.FALLING,
					Pick.TARGET, Automation.Action.PULSE, Automation.Change.ANY, 0, Cond.NONE).encode());
			session.clearFeedback();
		} else if (action.startsWith("edit:") || action.startsWith("on:") || action.startsWith("off:") || action.startsWith("delete:")) {
			manage(session, s, action);
		} else if (draft.isPresent() && action.startsWith("mode:")) {
			try {
				Automation.Mode mode = Automation.Mode.valueOf(action.substring(5));
				Draft d = draft.get();
				boolean keepSource = d.mode().event() && mode.event() && sourceTypes(mode).equals(sourceTypes(d.mode()));
				Optional<UUID> src = keepSource ? d.source() : Optional.empty();
				session.select(d.with(d.target(), mode, src, d.direction(), mode.event() && src.isEmpty() ? Pick.SOURCE : Pick.NONE).encode());
			} catch (IllegalArgumentException e) {
				session.feedback("Unknown trigger", false);
			}
		} else if (draft.isPresent() && action.startsWith("pick:")) {
			try {
				Draft d = draft.get();
				session.select(d.with(d.target(), d.mode(), d.source(), d.direction(), Pick.valueOf(action.substring(5))).encode());
			} catch (IllegalArgumentException e) {
				session.feedback("Unknown list", false);
			}
		} else if (draft.isPresent() && action.startsWith("action:")) {
			try {
				Draft d = draft.get();
				Automation.ActionKind kind = Automation.ActionKind.valueOf(action.substring(7));
				// the old target is kept only if the new action works on its type; otherwise pick one
				boolean sameType = d.target().flatMap(t -> NexTechRuntime.devices().flatMap(m -> m.find(new DeviceId(t))))
						.filter(i -> Automations.targetTypes(kind).contains(i.typeId())).isPresent();
				session.select(d.withAction(sameType ? d.target() : Optional.empty(),
						new Automation.Action(kind, d.action().on(), d.action().battery(), d.action().redstone(), "",
								kind == Automation.ActionKind.FEATURE && sameType ? pickFeature(d.target(), Feature::controllable, d.action().feature(), 0)
										: Optional.empty()), sameType ? d.pick() : Pick.TARGET).encode());
			} catch (IllegalArgumentException e) {
				session.feedback("Unknown action", false);
			}
		} else if (draft.isPresent() && (action.equals("state:on") || action.equals("state:off"))) {
			Draft d = draft.get();
			session.select(d.withAction(d.target(), new Automation.Action(d.action().kind(), action.equals("state:on"), d.action().battery(),
					d.action().redstone()), d.pick()).encode());
		} else if (draft.isPresent() && action.startsWith("bmode:") && (draft.get().action().kind() == Automation.ActionKind.BATTERY
				|| draft.get().action().kind() == Automation.ActionKind.BATTERY_BANK)) {
			StorageMode m;
			try {
				m = StorageMode.valueOf(action.substring(6));
			} catch (IllegalArgumentException e) {
				session.feedback("Unknown battery mode", false);
				return;
			}
			Draft d = draft.get();
			boolean bank = d.action().kind() == Automation.ActionKind.BATTERY_BANK; // stays what it was: cell or bank
			session.select(d.withAction(d.target(), bank ? Automation.Action.bank(m) : Automation.Action.battery(m), d.pick()).encode());
		} else if (draft.isPresent() && action.startsWith("rmode:") && draft.get().action().kind() == Automation.ActionKind.REDSTONE) {
			RedstoneControl m;
			try {
				m = RedstoneControl.valueOf(action.substring(6));
			} catch (IllegalArgumentException e) {
				session.feedback("Unknown redstone mode", false);
				return;
			}
			Draft d = draft.get();
			session.select(d.withAction(d.target(), Automation.Action.redstone(m), d.pick()).encode());
		} else if (draft.isPresent() && draft.get().mode() == Automation.Mode.ON_FEATURE && (action.equals("tfeat:next") || action.startsWith("tval:"))) {
			Draft d = draft.get();
			Optional<FeatureRef> ref = action.equals("tfeat:next") ? pickFeature(d.source(), Feature::observable, d.trigger(), 1)
					: valued(d.source(), d.trigger(), action.substring(5), true);
			setFeature(session, ref, x -> d.withTrigger(ref));
		} else if (draft.isPresent() && draft.get().action().kind() == Automation.ActionKind.FEATURE && (action.equals("afeat:next") || action.startsWith("aval:"))) {
			Draft d = draft.get();
			Optional<FeatureRef> ref = action.equals("afeat:next") ? pickFeature(d.target(), Feature::controllable, d.action().feature(), 1)
					: valued(d.target(), d.action().feature(), action.substring(5), false);
			setFeature(session, ref, x -> d.withAction(d.target(), Automation.Action.feature(x), d.pick()));
		} else if (draft.isPresent() && draft.get().open().kind().filter(k -> k.family().equals("FEATURE")).isPresent()
				&& (action.equals("cfeat:next") || action.startsWith("cval:"))) {
			Draft d = draft.get();
			Cond c = d.open();
			Optional<FeatureRef> ref = action.equals("cfeat:next") ? pickFeature(c.source(), Feature::readable, c.feature(), 1)
					: valued(c.source(), c.feature(), action.substring(5), false);
			setFeature(session, ref, x -> d.withOpen(featureCond(c.source(), x, c.threshold()), Pick.NONE));
		} else if (draft.isPresent() && action.startsWith("change:") && draft.get().mode().transition()) {
			try {
				session.select(draft.get().withChange(Automation.Change.valueOf(action.substring(7))).encode());
			} catch (IllegalArgumentException e) {
				session.feedback("Unknown change", false);
			}
		} else if (draft.isPresent() && (action.equals("cond:open") || action.equals("cond:done"))) {
			Draft d = draft.get();
			session.select(d.withSlot(action.equals("cond:open") ? 1 : 0).encode());
			session.clearFeedback();
		} else if (draft.isPresent() && (action.equals("cslot:1") || action.equals("cslot:2"))) {
			session.select(draft.get().withSlot(action.equals("cslot:1") ? 1 : 2).encode());
			session.clearFeedback();
		} else if (draft.isPresent() && action.startsWith("ctype:")) {
			Draft d = draft.get();
			Cond c = d.open();
			Optional<Condition.Kind> kind = switch (action.substring(6)) {
				case "NONE" -> Optional.empty();
				case "SWITCH" -> Optional.of(Condition.Kind.SWITCH_CLOSED);
				case "BATTERY" -> Optional.of(Condition.Kind.BATTERY_AT_LEAST);
				case "PRESENCE" -> Optional.of(Condition.Kind.PRESENCE_SOMEONE);
				case "BREAKER" -> Optional.of(Condition.Kind.BREAKER_TRIPPED);
				case "GENERATOR" -> Optional.of(Condition.Kind.FUEL_AT_LEAST);
				case "TIME" -> Optional.of(Condition.Kind.NIGHT);
				case "FEATURE" -> Optional.of(Condition.Kind.FEATURE_IS);
				default -> null;
			};
			if (kind == null) {
				session.feedback("Unknown condition", false);
				return;
			}
			boolean sameType = kind.isPresent() && c.kind().filter(x -> x.family().equals(kind.get().family())).isPresent();
			Cond next = new Cond(sameType ? c.kind() : kind, sameType ? c.source() : Optional.empty(), c.threshold(),
					sameType ? c.feature() : Optional.empty());
			boolean pick = kind.isPresent() && kind.get().needsSource() && next.source().isEmpty();
			session.select(d.withOpen(next, pick ? Pick.CONDITION : Pick.NONE).encode());
			session.clearFeedback();
		} else if (draft.isPresent() && action.startsWith("cstate:")) {
			Draft d = draft.get();
			Condition.Kind kind;
			try {
				kind = Condition.Kind.valueOf(action.substring(7));
			} catch (IllegalArgumentException e) {
				session.feedback("Unknown condition state", false);
				return;
			}
			if (d.open().kind().filter(x -> x.family().equals(kind.family())).isEmpty()) {
				session.feedback("That state is for another kind of device", false);
				return;
			}
			if (kind.family().equals("FEATURE") && chosen(d.open().source(), d.open().feature())
					.filter(f -> (f.kind() == Feature.Kind.LEVEL) == kind.percent()).isEmpty()) {
				session.feedback("That state is for another kind of feature", false);
				return;
			}
			session.select(d.withOpen(new Cond(Optional.of(kind), d.open().source(), d.open().threshold(), d.open().feature()), Pick.NONE).encode());
		} else if (draft.isPresent() && action.equals("cpercent")) {
			Draft d = draft.get();
			Integer percent = integer(fields.get("percent"));
			if (percent == null || percent < 1 || percent > 100 || d.open().kind().filter(Condition.Kind::percent).isEmpty()) {
				session.feedback("A condition's percentage is 1 to 100", false);
				return;
			}
			session.select(d.withOpen(new Cond(d.open().kind(), d.open().source(), percent, d.open().feature()), Pick.NONE).encode());
			session.clearFeedback();
		} else if (draft.isPresent() && action.startsWith("csource:")) {
			Draft d = draft.get();
			Optional<Condition.Kind> kind = d.open().kind();
			Optional<UUID> id = parse(action.substring(8)).filter(u -> kind.isPresent() && kind.get().needsSource()
					&& devicesOf(session, s, kind.get().sourceTypes()).stream().anyMatch(i -> i.id().uuid().equals(u)));
			if (id.isEmpty()) {
				session.feedback("That device is not one you may use from this laptop", false);
				return;
			}
			Optional<FeatureRef> ref = kind.get().family().equals("FEATURE") ? pickFeature(id, Feature::readable, d.open().feature(), 0) : Optional.empty();
			session.select(d.withOpen(ref.isPresent() ? featureCond(id, ref.get(), d.open().threshold()) : new Cond(kind, id, d.open().threshold()),
					Pick.NONE).encode());
			session.clearFeedback();
		} else if (draft.isPresent() && action.startsWith("delay:")) {
			Long value = number(action.substring(6));
			if (value == null || value < 0 || value > Automation.MAX_DELAY) {
				session.feedback("A delay is 0 to " + Automation.MAX_DELAY + " ticks (1 h)", false);
				return;
			}
			session.select(draft.get().withDelay(value).encode());
		} else if (draft.isPresent() && action.startsWith("direction:")) {
			try {
				Draft d = draft.get();
				session.select(d.with(d.target(), d.mode(), d.source(), Automation.Direction.valueOf(action.substring(10)), d.pick()).encode());
			} catch (IllegalArgumentException e) {
				session.feedback("Unknown direction", false);
			}
		} else if (draft.isPresent() && (action.startsWith("target:") || action.startsWith("source:"))) {
			boolean source = action.startsWith("source:");
			Draft d = draft.get();
			Set<NamespacedId> type = source ? sourceTypes(d.mode()) : Automations.targetTypes(d.action().kind());
			Optional<UUID> id = parse(action.substring(7)).filter(u -> devicesOf(session, s, type).stream().anyMatch(i -> i.id().uuid().equals(u)));
			if (id.isEmpty() || source && !d.mode().event()) {
				session.feedback("That device is not one you may use from this laptop", false);
				return;
			}
			Optional<UUID> target = source ? d.target() : id;
			Optional<UUID> src = source ? id : d.source();
			// after the sender, an event automation still needs its source: show that list next
			Pick next = !source && d.mode().event() && src.isEmpty() ? Pick.SOURCE : Pick.NONE;
			Draft changed = d.with(target, d.mode(), src, d.direction(), next);
			if (source && d.mode() == Automation.Mode.ON_FEATURE) {
				changed = changed.withTrigger(pickFeature(src, Feature::observable, d.trigger(), 0));
			} else if (!source && d.action().kind() == Automation.ActionKind.FEATURE) {
				Optional<FeatureRef> ref = pickFeature(target, Feature::controllable, d.action().feature(), 0);
				changed = ref.isPresent() ? changed.withAction(target, Automation.Action.feature(ref.get()), next) : changed;
			}
			session.select(changed.encode());
			session.clearFeedback();
		} else if (draft.isPresent() && action.equals("save")) {
			save(session, s, draft.get(), fields);
		} else {
			session.feedback("Unknown action", false);
		}
	}

	/** The chosen feature with another value of its own ("" only where {@code any} change is meant), or empty. */
	private static Optional<FeatureRef> valued(Optional<UUID> device, Optional<FeatureRef> ref, String value, boolean any) {
		return chosen(device, ref).filter(f -> f.values().contains(value) || any && value.isEmpty() && f.kind() == Feature.Kind.STATE)
				.map(f -> new FeatureRef(f.id(), value));
	}

	/** A condition on a feature, of the kind that fits it. */
	private static Cond featureCond(Optional<UUID> source, FeatureRef ref, int threshold) {
		return new Cond(Optional.of(ref.value().isEmpty() ? Condition.Kind.FEATURE_AT_LEAST : Condition.Kind.FEATURE_IS), source, threshold, Optional.of(ref));
	}

	private static void setFeature(AppSession session, Optional<FeatureRef> ref, java.util.function.Function<FeatureRef, Draft> change) {
		if (ref.isEmpty()) {
			session.feedback("That device has no such feature", false);
			return;
		}
		session.select(change.apply(ref.get()).encode());
		session.clearFeedback();
	}

	private static void manage(AppSession session, Automations s, String action) {
		Optional<Automation> a = parse(action.substring(action.indexOf(':') + 1)).flatMap(s::find);
		if (a.isEmpty()) {
			session.feedback("That automation does not exist", false);
			return;
		}
		if (!mayManage(session, a.get())) {
			session.feedback("Only its owner or an operator can change this automation", false);
			return;
		}
		if (action.startsWith("edit:")) {
			Automation x = a.get();
			session.select(new Draft(Optional.of(x.id()), Optional.of(x.target().uuid()), x.mode(), x.trigger().map(t -> t.source().uuid()),
					x.trigger().map(Automation.Trigger::direction).orElse(Automation.Direction.FALLING), Pick.NONE, x.act(),
					x.trigger().flatMap(Automation.Trigger::change).orElse(Automation.Change.ANY), x.delay(), Cond.of(x.condition()),
					Cond.of(x.andCondition()), 0, x.trigger().flatMap(Automation.Trigger::feature)).encode());
			session.clearFeedback();
		} else if (action.startsWith("delete:")) {
			s.delete(a.get().id());
			session.feedback("Automation deleted", true);
		} else {
			boolean on = action.startsWith("on:");
			if (a.get().state() != Automation.State.SCHEDULED) {
				session.feedback("It has finished; edit it to schedule it again", false);
				return;
			}
			Automation after = s.setEnabled(a.get().id(), on).orElseThrow();
			session.feedback(on ? (after.state() == Automation.State.MISSED ? "Its time passed while it was off: missed" : "On") : "Off",
					after.state() != Automation.State.MISSED);
		}
	}

	private static void save(AppSession session, Automations s, Draft draft, Map<String, String> fields) {
		Optional<Automation> existing = Optional.empty();
		if (draft.automation().isPresent()) {
			existing = s.find(draft.automation().get());
			if (existing.isEmpty() || !mayManage(session, existing.get())) {
				session.select(null);
				session.feedback("That automation is gone or not yours", false);
				return;
			}
		}
		Automation.Mode mode = draft.mode();
		Automation.Action act = draft.action();
		boolean pulseAction = act.kind() == Automation.ActionKind.PULSE;
		Optional<DeviceInfo> target = draft.target().flatMap(id -> devicesOf(session, s, Automations.targetTypes(act.kind())).stream()
				.filter(i -> i.id().uuid().equals(id)).findFirst());
		if (target.isEmpty()) {
			session.feedback("Choose a " + switch (act.kind()) {
				case PULSE -> "terminal";
				case SWITCH -> "power switch";
				case GENERATOR -> "generator";
				case MACHINE -> "machine";
				case BATTERY -> "battery";
				case BATTERY_BANK -> "battery bank cell";
				case REDSTONE -> "power switch, generator or machine";
				case MESSAGE -> "laptop";
				case BREAKER -> "circuit breaker";
				case FEATURE -> "device";
			}
					+ " you may configure from this laptop", false);
			return;
		}
		Optional<DeviceInfo> source = Optional.empty();
		if (mode.event()) {
			source = draft.source().flatMap(id -> devicesOf(session, s, sourceTypes(mode)).stream().filter(i -> i.id().uuid().equals(id)).findFirst());
			if (source.isEmpty()) {
				session.feedback("Choose a " + sourceWord(mode) + " you may configure to watch", false);
				return;
			}
		}
		if (act.kind() == Automation.ActionKind.FEATURE && chosen(draft.target(), act.feature())
				.filter(f -> f.controllable() && f.values().contains(act.feature().get().value())).isEmpty()) {
			session.feedback("Choose what the device should do", false);
			return;
		}
		if (draft.delay() < 0 || draft.delay() > Automation.MAX_DELAY) {
			session.feedback("A delay is 0 to " + Automation.MAX_DELAY + " ticks (1 h)", false);
			return;
		}
		// both condition slots, checked again here as the condition view did: the device by id, of its type, one the player may configure
		List<Optional<Condition>> conditions = new java.util.ArrayList<>();
		for (int slot = 1; slot <= 2; slot++) {
			Cond c = slot == 1 ? draft.cond() : draft.cond2();
			if (c.kind().isEmpty()) {
				conditions.add(Optional.empty());
				continue;
			}
			Condition.Kind kind = c.kind().get();
			Condition made;
			if (kind.needsSource()) {
				Optional<DeviceInfo> src = c.source().flatMap(id -> devicesOf(session, s, kind.sourceTypes()).stream()
						.filter(i -> i.id().uuid().equals(id)).findFirst());
				if (src.isEmpty()) {
					session.feedback("Choose a device you may configure for the " + (slot == 1 ? "condition" : "\"and if\" condition"), false);
					return;
				}
				Optional<Feature> f = kind.family().equals("FEATURE") ? chosen(c.source(), c.feature())
						.filter(x -> x.kind() == Feature.Kind.LEVEL ? kind.percent() : !kind.percent() && x.values().contains(c.feature().get().value())) : Optional.empty();
				if (f.isEmpty() && kind.family().equals("FEATURE")) {
					session.feedback("Choose what the condition checks on its device", false);
					return;
				}
				made = new Condition(kind, Optional.of(src.get().id()), kind.percent() ? c.threshold() : 0, f.isPresent() ? c.feature() : Optional.empty());
			} else {
				made = Condition.time(kind == Condition.Kind.DAY);
			}
			if (made.problem() != null) {
				session.feedback("A condition's percentage is 1 to 100", false);
				return;
			}
			conditions.add(Optional.of(made));
		}
		Automation.Action chosen = act;
		if (act.kind() == Automation.ActionKind.MESSAGE) {
			// the text comes with the form, never from the draft
			String text = fields.getOrDefault("text", "").strip();
			if (!Automation.validMessage(text)) {
				session.feedback("A message is 1 to " + Automation.MAX_MESSAGE + " characters, without formatting codes", false);
				return;
			}
			chosen = Automation.Action.message(text);
		}
		Integer channel = pulseAction ? integer(fields.get("channel")) : Integer.valueOf(0);
		if (channel == null || channel < 0 || channel >= TerminalState.CHANNELS) {
			session.feedback("A channel is 0 to " + (TerminalState.CHANNELS - 1), false);
			return;
		}
		Integer pulse = pulseAction ? integer(fields.get("pulse")) : Integer.valueOf(Automation.DEFAULT_PULSE);
		if (pulse == null || pulse < 1 || pulse > TerminalBlock.MAX_PULSE_TICKS) {
			session.feedback("A pulse is 1 to " + TerminalBlock.MAX_PULSE_TICKS + " ticks", false);
			return;
		}
		long now = s.now();
		String time = fields.getOrDefault("time", "").strip();
		long interval = 0;
		long next = -1;
		Optional<Automation.Trigger> trigger = Optional.empty();
		switch (mode) {
			case REPEAT -> {
				Long value = number(time);
				if (value == null || value < Automation.MIN_INTERVAL || value > Automation.MAX_INTERVAL) {
					session.feedback("Repeat every " + Automation.MIN_INTERVAL + " to " + Automation.MAX_INTERVAL + " ticks", false);
					return;
				}
				interval = value;
				next = now + interval;
			}
			case ONCE -> {
				boolean relative = time.startsWith("+");
				Long value = number(relative ? time.substring(1) : time);
				long at = value == null ? -1 : relative ? now + value : value;
				if (value == null || at <= now || at > now + Automation.MAX_AHEAD) {
					session.feedback("Once: a later game tick (now " + now + "), or +ticks from now (up to " + Automation.MAX_AHEAD + ")", false);
					return;
				}
				next = at;
			}
			case ON_SIGNAL -> {
				Integer in = integer(time);
				if (in == null || in < 0 || in >= TerminalState.CHANNELS) {
					session.feedback("The incoming channel is 0 to " + (TerminalState.CHANNELS - 1), false);
					return;
				}
				trigger = Optional.of(new Automation.Trigger(source.orElseThrow().id(), in, 50, Automation.Direction.FALLING));
			}
			case ON_BATTERY -> {
				Integer percent = integer(time);
				if (percent == null || percent < 1 || percent > 99) {
					session.feedback("The threshold is 1 to 99 %", false);
					return;
				}
				trigger = Optional.of(new Automation.Trigger(source.orElseThrow().id(), 0, percent, draft.direction()));
			}
			case ON_FEATURE -> {
				Optional<Feature> f = chosen(draft.source(), draft.trigger());
				boolean level = f.filter(x -> x.kind() == Feature.Kind.LEVEL).isPresent();
				Integer percent = level ? integer(time) : Integer.valueOf(50);
				if (f.isEmpty() || !f.get().observable() || percent == null || percent < 1 || percent > 99) {
					session.feedback(level ? "The threshold is 1 to 99 %" : "Choose what the trigger watches on its device", false);
					return;
				}
				trigger = Optional.of(Automation.Trigger.feature(source.orElseThrow().id(), draft.trigger().orElseThrow(), percent, draft.direction()));
			}
			case ON_SWITCH, ON_BREAKER, ON_PRESENCE -> trigger = Optional.of(Automation.Trigger.transition(source.orElseThrow().id(), draft.change()));
		}
		UUID owner = existing.map(Automation::owner).orElse(session.player().getUUID());
		String name = existing.map(Automation::ownerName).orElse(session.player().nameAndId().name());
		Automation a = new Automation(existing.map(Automation::id).orElseGet(UUID::randomUUID), owner, name, new DeviceId(target.get().id().uuid()),
				channel, mode, interval, pulse, true, Automation.State.SCHEDULED, next,
				existing.map(Automation::runs).orElse(0), existing.map(Automation::lastRun).orElse(-1L), existing.map(Automation::last).orElse(""), trigger,
				pulseAction ? Optional.empty() : Optional.of(chosen), // a pulse is stored as no action, as before schema 3
				draft.delay(), conditions.get(0), conditions.get(1));
		if (s.put(a).isEmpty()) {
			session.feedback("Too many automations (" + Automations.MAX_PER_OWNER + " each)", false);
			return;
		}
		session.select(null);
		// a bank that cannot be set right now may be whole again when the rule runs: saved, and said
		String bankNote = act.kind() != Automation.ActionKind.BATTERY_BANK ? "" : NexTechRuntime.energy().filter(w -> w.node(a.target()).isPresent())
				.map(w -> w.bankForAction(a.target()).refusal()).map(r -> " (skipped while: " + r + ")").orElse("");
		session.feedback((existing.isPresent() ? "Saved" : "Created") + (mode.event() ? ": " + trigger(a) : ": next run at tick " + next) + bankNote, true);
	}

	private static Optional<UUID> parse(String text) {
		try {
			return Optional.of(UUID.fromString(text));
		} catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}

	private static Integer integer(String text) {
		Long value = number(text);
		return value == null || value > Integer.MAX_VALUE || value < Integer.MIN_VALUE ? null : (int) (long) value;
	}

	private static Long number(String text) {
		if (text == null || text.isBlank() || text.strip().length() > 12) {
			return null;
		}
		try {
			return Long.parseLong(text.strip());
		} catch (NumberFormatException e) {
			return null;
		}
	}
}
