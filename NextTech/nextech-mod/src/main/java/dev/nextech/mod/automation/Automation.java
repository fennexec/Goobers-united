package dev.nextech.mod.automation;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.api.device.DeviceId;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.mod.content.energy.RedstoneControl;
import dev.nextech.mod.content.network.TerminalBlock;
import dev.nextech.mod.content.network.TerminalState;
import net.minecraft.core.UUIDUtil;

import java.util.Optional;
import java.util.UUID;

/**
 * One redstone automation: at a game time, or every so many ticks, its target terminal sends a
 * redstone signal on a channel (as a redstone pulse into that terminal would), and every reachable
 * terminal on the channel gives a pulse of {@code pulse} ticks.
 *
 * <p>An event automation ({@link Mode#ON_SIGNAL}, {@link Mode#ON_BATTERY}) runs instead when its
 * {@link Trigger} fires (see {@link Automations}); it has no time ({@code next} is -1).
 *
 * <p>Times are absolute game time ({@code ServerLevel#getGameTime} of the overworld): it only moves
 * forward while the world runs, and {@code /time set} (time of day) does not change it.
 *
 * @param id        its identity
 * @param owner     who created it (manages it, with operators)
 * @param ownerName their name when it was created (for operator checks and display)
 * @param target    the sending terminal's device id (never a position)
 * @param channel   0 to 15
 * @param mode      once or repeating
 * @param interval  repeating: ticks between runs; once: unused (0)
 * @param pulse     pulse length at the receivers, ticks
 * @param enabled   whether it runs
 * @param state     scheduled, done or missed (once)
 * @param next      the game time of the next run, or -1 for none
 * @param runs      how many runs have happened (sent or skipped)
 * @param lastRun   game time of the last run, or -1
 * @param last      what the last run did
 * @param trigger   what starts an event automation ({@link Mode#ON_SIGNAL}, {@link Mode#ON_BATTERY}); empty for schedules
 * @param action    what it does to {@code target}; empty: a redstone pulse (all automations before schema 3)
 * @param delay     ticks between its trigger firing and its action running, 0 (immediately, as before
 *                  schema 10) to {@link #MAX_DELAY}; a delayed action waits as a {@link PendingAction}
 * @param condition    the condition that must hold when the action runs ("if"); empty: none (schema 11)
 * @param andCondition a second condition that must hold as well ("and if"); empty: none (schema 13). With
 *                     both, the action runs only if both are available and hold (AND; there is no OR)
 */
public record Automation(UUID id, UUID owner, String ownerName, DeviceId target, int channel, Mode mode, long interval, int pulse,
		boolean enabled, State state, long next, int runs, long lastRun, String last, Optional<Trigger> trigger, Optional<Action> action, long delay,
		Optional<Condition> condition, Optional<Condition> andCondition) {
	/** Longest action delay, ticks (one hour). */
	public static final long MAX_DELAY = 72_000;

	/**
	 * An automation without a delay (its action runs when its trigger fires).
	 *
	 * @param id        its identity
	 * @param owner     its owner
	 * @param ownerName their name
	 * @param target    the target device
	 * @param channel   PULSE: the channel
	 * @param mode      the trigger mode
	 * @param interval  REPEAT: ticks
	 * @param pulse     PULSE: ticks
	 * @param enabled   whether it runs
	 * @param state     its state
	 * @param next      next time
	 * @param runs      runs so far
	 * @param lastRun   last run time
	 * @param last      last result
	 * @param trigger   event trigger
	 * @param action    action
	 */
	public Automation(UUID id, UUID owner, String ownerName, DeviceId target, int channel, Mode mode, long interval, int pulse,
			boolean enabled, State state, long next, int runs, long lastRun, String last, Optional<Trigger> trigger, Optional<Action> action) {
		this(id, owner, ownerName, target, channel, mode, interval, pulse, enabled, state, next, runs, lastRun, last, trigger, action, 0);
	}

	/** An automation without a condition (as before schema 11). */
	public Automation(UUID id, UUID owner, String ownerName, DeviceId target, int channel, Mode mode, long interval, int pulse,
			boolean enabled, State state, long next, int runs, long lastRun, String last, Optional<Trigger> trigger, Optional<Action> action, long delay) {
		this(id, owner, ownerName, target, channel, mode, interval, pulse, enabled, state, next, runs, lastRun, last, trigger, action, delay,
				Optional.empty());
	}

	/** An automation with at most one condition (as before schema 13). */
	public Automation(UUID id, UUID owner, String ownerName, DeviceId target, int channel, Mode mode, long interval, int pulse,
			boolean enabled, State state, long next, int runs, long lastRun, String last, Optional<Trigger> trigger, Optional<Action> action, long delay,
			Optional<Condition> condition) {
		this(id, owner, ownerName, target, channel, mode, interval, pulse, enabled, state, next, runs, lastRun, last, trigger, action, delay,
				condition, Optional.empty());
	}

	/** Requires the condition holders. */
	public Automation {
		java.util.Objects.requireNonNull(condition, "condition");
		java.util.Objects.requireNonNull(andCondition, "andCondition");
	}

	/** @return the configured conditions in order ("if", then "and if"): none, one or two, all of which must hold */
	public java.util.List<Condition> conditions() {
		return java.util.stream.Stream.of(condition, andCondition).flatMap(Optional::stream).toList();
	}
	/** Shortest repeat interval, ticks (one second). */
	public static final long MIN_INTERVAL = 20;
	/** Longest repeat interval, ticks (ten Minecraft days). */
	public static final long MAX_INTERVAL = 240_000;
	/** How far ahead a one-shot may be set, ticks (a hundred Minecraft days). */
	public static final long MAX_AHEAD = 2_400_000;
	/** Default pulse length, ticks (the terminal's own pulse). */
	public static final int DEFAULT_PULSE = TerminalBlock.PULSE_TICKS;

	/** Least ticks between two runs of one event automation (one second). */
	public static final long EVENT_GAP = 20;
	/** Hysteresis of battery thresholds, percentage points: a trigger re-arms this far back past its threshold. */
	public static final int HYSTERESIS = 2;

	/** What starts it. */
	public enum Mode {
		/** Once, at a game time. */
		ONCE,
		/** Every {@code interval} ticks. */
		REPEAT,
		/** When its source terminal receives a signal on the trigger's channel. */
		ON_SIGNAL,
		/** When its source battery's charge crosses the trigger's threshold. */
		ON_BATTERY,
		/** When its source power switch opens or closes (the trigger's change filter). */
		ON_SWITCH,
		/** When its source circuit breaker trips or resets (the trigger's change filter). */
		ON_BREAKER,
		/** When someone arrives at its source presence sensor (CLOSE), everyone has left (OPEN), or either. */
		ON_PRESENCE,
		/** When a device\'s own feature changes, crosses a level or announces an event (M14). */
		ON_FEATURE;

		/** @return whether events start it (rather than game time) */
		public boolean event() {
			return this != ONCE && this != REPEAT;
		}

		/** @return whether its trigger watches a switch or breaker transition (needs a change filter) */
		public boolean transition() {
			return this == ON_SWITCH || this == ON_BREAKER || this == ON_PRESENCE;
		}
	}

	/**
	 * Which transitions of a switch, breaker or presence sensor start an automation: a switch opens
	 * (OPEN) or closes (CLOSE); a breaker trips (OPEN: the circuit opens) or resets (CLOSE); a presence
	 * sensor goes from someone to nobody (OPEN: everyone left) or from nobody to someone (CLOSE: someone
	 * arrived). In each case CLOSE is "the state became true".
	 */
	public enum Change {
		/** Either way. */
		ANY,
		/** A switch opens; a breaker trips; everyone has left a presence sensor. */
		OPEN,
		/** A switch closes; a breaker resets; someone arrives at a presence sensor. */
		CLOSE;

		/**
		 * Whether a transition matches.
		 *
		 * @param closedNow the state after it: switch closed, breaker not tripped
		 * @return whether it starts the automation
		 */
		public boolean matches(boolean closedNow) {
			return this == ANY || (this == CLOSE) == closedNow;
		}
	}

	/** What an automation does. */
	public enum ActionKind {
		/** The target terminal sends a redstone signal on {@code channel} with a {@code pulse}-tick pulse. */
		PULSE,
		/** The target power switch is turned on (closed) or off (open). */
		SWITCH,
		/** The target generator is enabled or disabled. */
		GENERATOR,
		/** The target battery is set to a storage mode (normal, charge only, discharge only, off). */
		BATTERY,
		/** The target power switch or generator is set to follow redstone a given way (ignore, on or off while powered). */
		REDSTONE,
		/** The target laptop gets a short text in its inbox (an alert); its owner is told in chat if online. */
		MESSAGE,
		/** The target circuit breaker is reset ({@code on}) or tripped, as by hand. */
		BREAKER,
		/**
		 * Every cell of the target battery's bank is set to a storage mode (docs/BATTERY_BANKS.md §9). The target
		 * is one member cell; the bank is resolved when the action runs (never stored), and the action runs only
		 * on a COMPLETE bank whose every member the automation's owner may configure.
		 */
		BATTERY_BANK,
		/** The target {@link dev.nextech.api.machine.Machine}, NexTech's own or an addon's, is switched on or off. */
		MACHINE,
		/** Set a device's own feature, or tell it to do something (M14). */
		FEATURE
	}

	/** Longest alert text of a MESSAGE action. */
	public static final int MAX_MESSAGE = 48;

	/**
	 * Whether a MESSAGE text is valid: 1 to {@link #MAX_MESSAGE} characters, no control characters or
	 * formatting codes, no leading or trailing spaces.
	 *
	 * @param text the text
	 * @return whether it may be stored
	 */
	public static boolean validMessage(String text) {
		return !text.isEmpty() && text.length() <= MAX_MESSAGE && text.equals(text.strip())
				&& text.codePoints().noneMatch(c -> Character.isISOControl(c) || c == '§');
	}

	/**
	 * What an automation does to its target.
	 *
	 * @param kind     the kind
	 * @param on       SWITCH: closed (on) or open (off); GENERATOR: enabled or disabled; BREAKER: reset (on) or trip; otherwise unused
	 * @param battery  BATTERY, BATTERY_BANK: the mode it sets; otherwise unused (BOTH)
	 * @param redstone REDSTONE: how the target is to follow redstone; otherwise unused (IGNORE)
	 * @param text     MESSAGE: the alert text; otherwise unused ("")
	 */
	public record Action(ActionKind kind, boolean on, StorageMode battery, RedstoneControl redstone, String text, Optional<FeatureRef> feature) {
		/** The redstone pulse, as every automation before schema 3 did. */
		public static final Action PULSE = new Action(ActionKind.PULSE, true);

		/** Names only: an unknown kind or mode is a decoding error (the entry is quarantined), never a guess. */
		static <E extends Enum<E>> Codec<E> named(Class<E> type) {
			return Codec.STRING.comapFlatMap(s -> {
				try {
					return DataResult.success(Enum.valueOf(type, s));
				} catch (IllegalArgumentException e) {
					return DataResult.error(() -> "unknown " + type.getSimpleName() + ": " + s);
				}
			}, Enum::name);
		}

		/** As stored: {@code redstone_mode} is written for REDSTONE only and {@code text} for MESSAGE only, each required there. */
		private record Stored(ActionKind kind, boolean on, StorageMode battery, Optional<RedstoneControl> redstone, Optional<String> text,
				Optional<FeatureRef> feature) {
		}

		static final Codec<Action> CODEC = RecordCodecBuilder.<Stored>create(i -> i.group(
				named(ActionKind.class).fieldOf("kind").forGetter(Stored::kind),
				Codec.BOOL.optionalFieldOf("on", true).forGetter(Stored::on),
				named(StorageMode.class).optionalFieldOf("battery_mode", StorageMode.BOTH).forGetter(Stored::battery),
				named(RedstoneControl.class).optionalFieldOf("redstone_mode").forGetter(Stored::redstone),
				Codec.STRING.optionalFieldOf("text").forGetter(Stored::text),
				FeatureRef.CODEC.optionalFieldOf("feature").forGetter(Stored::feature)
		).apply(i, Stored::new)).flatXmap(
				s -> {
					if (s.kind() == ActionKind.REDSTONE && s.redstone().isEmpty()) {
						return DataResult.error(() -> "a redstone action without a redstone_mode");
					}
					if (s.kind() == ActionKind.MESSAGE && (s.text().isEmpty() || !validMessage(s.text().get()))) {
						return DataResult.error(() -> "a message action without a valid text");
					}
					if (s.kind() == ActionKind.FEATURE && s.feature().filter(f -> !f.value().isEmpty()).isEmpty()) {
						return DataResult.error(() -> "a feature action without a feature and value");
					}
					return DataResult.success(new Action(s.kind(), s.on(), s.battery(), s.redstone().orElse(RedstoneControl.IGNORE),
							s.kind() == ActionKind.MESSAGE ? s.text().orElseThrow() : "", s.kind() == ActionKind.FEATURE ? s.feature() : Optional.empty()));
				},
				a -> DataResult.success(new Stored(a.kind(), a.on(), a.battery(),
						a.kind() == ActionKind.REDSTONE ? Optional.of(a.redstone()) : Optional.empty(),
						a.kind() == ActionKind.MESSAGE ? Optional.of(a.text()) : Optional.empty(), a.feature())));

		/**
		 * A pulse, switch or generator action.
		 *
		 * @param kind the kind
		 * @param on   on/off, enabled/disabled
		 */
		public Action(ActionKind kind, boolean on) {
			this(kind, on, StorageMode.BOTH);
		}

		/**
		 * A pulse, switch, generator or battery action.
		 *
		 * @param kind    the kind
		 * @param on      on/off, enabled/disabled
		 * @param battery BATTERY: the mode
		 */
		public Action(ActionKind kind, boolean on, StorageMode battery) {
			this(kind, on, battery, RedstoneControl.IGNORE, "");
		}

		/**
		 * Any action but a message.
		 *
		 * @param kind     the kind
		 * @param on       on/off, enabled/disabled
		 * @param battery  BATTERY: the mode
		 * @param redstone REDSTONE: the mode
		 */
		public Action(ActionKind kind, boolean on, StorageMode battery, RedstoneControl redstone) {
			this(kind, on, battery, redstone, "");
		}

		/**
		 * Sets a battery's mode.
		 *
		 * @param mode the mode
		 * @return the action
		 */
		public static Action battery(StorageMode mode) {
			return new Action(ActionKind.BATTERY, true, mode);
		}

		/**
		 * Sets the mode of every cell of a battery bank (the target is one member).
		 *
		 * @param mode the mode
		 * @return the action
		 */
		public static Action bank(StorageMode mode) {
			return new Action(ActionKind.BATTERY_BANK, true, mode);
		}

		/**
		 * Sets how a power switch or generator follows redstone.
		 *
		 * @param mode the mode
		 * @return the action
		 */
		public static Action redstone(RedstoneControl mode) {
			return new Action(ActionKind.REDSTONE, true, StorageMode.BOTH, mode);
		}

		/**
		 * Sends an alert to a laptop.
		 *
		 * @param text the text ({@link #validMessage})
		 * @return the action
		 */
		public static Action message(String text) {
			return new Action(ActionKind.MESSAGE, true, StorageMode.BOTH, RedstoneControl.IGNORE, text);
		}

		/**
		 * Any action but a feature's.
		 *
		 * @param kind     the kind
		 * @param on       on/off, enabled/disabled
		 * @param battery  BATTERY: the mode
		 * @param redstone REDSTONE: the mode
		 * @param text     MESSAGE: the text
		 */
		public Action(ActionKind kind, boolean on, StorageMode battery, RedstoneControl redstone, String text) {
			this(kind, on, battery, redstone, text, Optional.empty());
		}

		/**
		 * Sets a device's feature, or tells it to do something.
		 *
		 * @param feature the feature and the value
		 * @return the action
		 */
		public static Action feature(FeatureRef feature) {
			return new Action(ActionKind.FEATURE, true, StorageMode.BOTH, RedstoneControl.IGNORE, "", Optional.of(feature));
		}

		/** Requires the modes and a text. */
		public Action {
			java.util.Objects.requireNonNull(kind, "kind");
			java.util.Objects.requireNonNull(battery, "battery");
			java.util.Objects.requireNonNull(redstone, "redstone");
			java.util.Objects.requireNonNull(text, "text");
			java.util.Objects.requireNonNull(feature, "feature");
		}
	}

	/** @return what it does (a pulse when none is stored) */
	public Action act() {
		return action.orElse(Action.PULSE);
	}

	/** Which way a battery threshold is crossed. */
	public enum Direction {
		/** From above the threshold to at or below it. */
		FALLING,
		/** From below the threshold to at or above it. */
		RISING
	}

	/**
	 * What starts an event automation.
	 *
	 * @param source    the source terminal or battery (device id)
	 * @param channel   ON_SIGNAL: the incoming channel, 0 to 15
	 * @param threshold ON_BATTERY: percent, 1 to 99
	 * @param direction ON_BATTERY: falling below or rising above
	 * @param change    ON_SWITCH, ON_BREAKER: which transitions (required there); otherwise empty
	 */
	public record Trigger(DeviceId source, int channel, int threshold, Direction direction, Optional<Change> change, Optional<FeatureRef> feature) {
		static final Codec<Trigger> CODEC = RecordCodecBuilder.create(i -> i.group(
				UUIDUtil.STRING_CODEC.xmap(DeviceId::new, DeviceId::uuid).fieldOf("source").forGetter(Trigger::source),
				Codec.INT.optionalFieldOf("channel", 0).forGetter(Trigger::channel),
				Codec.INT.optionalFieldOf("threshold", 50).forGetter(Trigger::threshold),
				Codec.STRING.xmap(Direction::valueOf, Direction::name).optionalFieldOf("direction", Direction.FALLING).forGetter(Trigger::direction),
				Action.named(Change.class).optionalFieldOf("change").forGetter(Trigger::change),
				FeatureRef.CODEC.optionalFieldOf("feature").forGetter(Trigger::feature)
		).apply(i, Trigger::new));

		/**
		 * A signal or battery trigger (no change filter).
		 *
		 * @param source    the source
		 * @param channel   ON_SIGNAL: the channel
		 * @param threshold ON_BATTERY: percent
		 * @param direction ON_BATTERY: the direction
		 */
		public Trigger(DeviceId source, int channel, int threshold, Direction direction) {
			this(source, channel, threshold, direction, Optional.empty(), Optional.empty());
		}

		/**
		 * A switch or breaker trigger.
		 *
		 * @param source the switch or breaker
		 * @param change which transitions
		 * @return the trigger
		 */
		public static Trigger transition(DeviceId source, Change change) {
			return new Trigger(source, 0, 50, Direction.FALLING, Optional.of(change), Optional.empty());
		}

		/**
		 * A trigger on a device's feature.
		 *
		 * @param source    the device
		 * @param feature   a state with the value it must become ("": any change), a level or an event (value "")
		 * @param threshold a level: percent
		 * @param direction a level: falling or rising
		 * @return the trigger
		 */
		public static Trigger feature(DeviceId source, FeatureRef feature, int threshold, Direction direction) {
			return new Trigger(source, 0, threshold, direction, Optional.empty(), Optional.of(feature));
		}

		/** Requires a source. */
		public Trigger {
			java.util.Objects.requireNonNull(source, "source");
			java.util.Objects.requireNonNull(change, "change");
			java.util.Objects.requireNonNull(feature, "feature");
		}
	}

	/** Where it stands. */
	public enum State {
		/** Waiting for {@code next}. */
		SCHEDULED,
		/** A one-shot that ran. */
		DONE,
		/** A one-shot whose target was not available when it was due. */
		MISSED
	}

	/** The sixteen fields before schema 10 (a codec group holds sixteen at most); {@code delay} is paired on below. */
	private static final com.mojang.serialization.MapCodec<Automation> BASE = RecordCodecBuilder.<Automation>mapCodec(i -> i.group(
			UUIDUtil.STRING_CODEC.fieldOf("id").forGetter(Automation::id),
			UUIDUtil.STRING_CODEC.fieldOf("owner").forGetter(Automation::owner),
			Codec.string(0, 16).optionalFieldOf("owner_name", "").forGetter(Automation::ownerName),
			UUIDUtil.STRING_CODEC.xmap(DeviceId::new, DeviceId::uuid).fieldOf("target").forGetter(Automation::target),
			Codec.INT.fieldOf("channel").forGetter(Automation::channel),
			Action.named(Mode.class).fieldOf("mode").forGetter(Automation::mode),
			Codec.LONG.optionalFieldOf("interval", 0L).forGetter(Automation::interval),
			Codec.INT.fieldOf("pulse").forGetter(Automation::pulse),
			Codec.BOOL.fieldOf("enabled").forGetter(Automation::enabled),
			Codec.STRING.xmap(State::valueOf, State::name).fieldOf("state").forGetter(Automation::state),
			Codec.LONG.fieldOf("next").forGetter(Automation::next),
			Codec.INT.optionalFieldOf("runs", 0).forGetter(Automation::runs),
			Codec.LONG.optionalFieldOf("last_run", -1L).forGetter(Automation::lastRun),
			Codec.string(0, 128).optionalFieldOf("last", "").forGetter(Automation::last),
			Trigger.CODEC.optionalFieldOf("trigger").forGetter(Automation::trigger),
			Action.CODEC.optionalFieldOf("action").forGetter(Automation::action)
	).apply(i, Automation::new));

	/** Fields after the sixteen: {@code delay} (schema 10), {@code condition} (schema 11), {@code and_condition} (schema 13). */
	private record Extras(long delay, Optional<Condition> condition, Optional<Condition> andCondition) {
	}

	private static final com.mojang.serialization.MapCodec<Extras> EXTRAS = RecordCodecBuilder.mapCodec(i -> i.group(
			Codec.LONG.optionalFieldOf("delay", 0L).forGetter(Extras::delay),
			Condition.CODEC.optionalFieldOf("condition").forGetter(Extras::condition),
			Condition.CODEC.optionalFieldOf("and_condition").forGetter(Extras::andCondition)
	).apply(i, Extras::new));

	/**
	 * Codec (schema 13): base fields, optional delay (0), condition and second condition (none); a bad
	 * condition in either slot fails the entry (it is quarantined, never run without it).
	 */
	public static final Codec<Automation> CODEC = com.mojang.serialization.Codec.mapPair(BASE, EXTRAS)
			.xmap(p -> p.getFirst().withDelay(p.getSecond().delay()).withCondition(p.getSecond().condition())
							.withAndCondition(p.getSecond().andCondition()),
					a -> com.mojang.datafixers.util.Pair.of(a, new Extras(a.delay(), a.condition(), a.andCondition())))
			.codec().validate(Automation::validate);

	/** @return a copy with this condition (empty: none) */
	public Automation withCondition(Optional<Condition> value) {
		return new Automation(id, owner, ownerName, target, channel, mode, interval, pulse, enabled, state, next, runs, lastRun, last, trigger, action,
				delay, value, andCondition);
	}

	/** @return a copy with this second ("and if") condition (empty: none) */
	public Automation withAndCondition(Optional<Condition> value) {
		return new Automation(id, owner, ownerName, target, channel, mode, interval, pulse, enabled, state, next, runs, lastRun, last, trigger, action,
				delay, condition, value);
	}

	private static DataResult<Automation> validate(Automation a) {
		String problem = a.problem();
		return problem == null ? DataResult.success(a) : DataResult.error(() -> problem);
	}

	/** @return what is wrong with the settings, or null (also checks stored data) */
	public String problem() {
		if (delay < 0 || delay > MAX_DELAY) {
			return "delay out of range: " + delay;
		}
		for (Condition c : conditions()) {
			if (c.problem() != null) {
				return c.problem();
			}
		}
		if (act().kind() == ActionKind.MESSAGE && !validMessage(act().text())) {
			return "message text invalid";
		}
		if (channel < 0 || channel >= TerminalState.CHANNELS) {
			return "channel out of range: " + channel;
		}
		if (pulse < 1 || pulse > TerminalBlock.MAX_PULSE_TICKS) {
			return "pulse out of range: " + pulse;
		}
		if (mode == Mode.REPEAT && (interval < MIN_INTERVAL || interval > MAX_INTERVAL)) {
			return "interval out of range: " + interval;
		}
		if (mode.event()) {
			if (trigger.isEmpty()) {
				return "an event automation without a trigger";
			}
			if (mode == Mode.ON_SIGNAL && (trigger.get().channel() < 0 || trigger.get().channel() >= TerminalState.CHANNELS)) {
				return "incoming channel out of range: " + trigger.get().channel();
			}
			if (mode == Mode.ON_FEATURE && trigger.get().feature().isEmpty()) {
				return "a feature trigger without a feature";
			}
			if ((mode == Mode.ON_BATTERY || mode == Mode.ON_FEATURE) && (trigger.get().threshold() < 1 || trigger.get().threshold() > 99)) {
				return "threshold out of range: " + trigger.get().threshold();
			}
			if (mode.transition() && trigger.get().change().isEmpty()) {
				return "a switch or breaker trigger without a change filter";
			}
			if (state != State.SCHEDULED) {
				return "an event automation is never done";
			}
		} else if (state == State.SCHEDULED && next < 0) {
			return "scheduled without a time";
		}
		return null;
	}

	/** @return whether it is waiting for its time (schedules only) */
	public boolean due() {
		return enabled && !mode.event() && state == State.SCHEDULED && next >= 0;
	}

	/** @return whether it waits for events now */
	public boolean listening() {
		return enabled && mode.event() && state == State.SCHEDULED && trigger.isPresent();
	}

	/** @return a copy with a new enabled flag */
	public Automation withEnabled(boolean value) {
		return new Automation(id, owner, ownerName, target, channel, mode, interval, pulse, value, state, next, runs, lastRun, last, trigger, action,
				delay, condition, andCondition);
	}

	/** @return a copy with this action delay */
	public Automation withDelay(long value) {
		return new Automation(id, owner, ownerName, target, channel, mode, interval, pulse, enabled, state, next, runs, lastRun, last, trigger, action,
				value, condition, andCondition);
	}

	/** @return a copy with a delayed action's result (runs and last run, the trigger's, unchanged) */
	Automation withResult(String result, State newState) {
		return new Automation(id, owner, ownerName, target, channel, mode, interval, pulse, enabled, newState, next, runs, lastRun, result, trigger,
				action, delay, condition, andCondition);
	}

	/** @return a copy after a run at {@code now} with this result and next time and state */
	Automation ran(long now, String result, State newState, long newNext) {
		return new Automation(id, owner, ownerName, target, channel, mode, interval, pulse, enabled, newState, newNext, runs + 1, now, result, trigger,
				action, delay, condition, andCondition);
	}

	/** @return a copy with a new next time */
	Automation withNext(long value) {
		return new Automation(id, owner, ownerName, target, channel, mode, interval, pulse, enabled, state, value, runs, lastRun, last, trigger, action,
				delay, condition, andCondition);
	}
}
