package dev.nextech.mod.automation;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.mod.content.energy.EnergyDeviceTypes;
import net.minecraft.core.UUIDUtil;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.OptionalLong;

/**
 * An automation's optional condition: a state that must hold when its action is about to run
 * (immediately, or when a delay ends). Read only: evaluating it changes nothing and emits nothing.
 *
 * @param kind      what is checked
 * @param source    the device checked (a power switch, battery, presence sensor, circuit breaker or
 *                  generator); empty for the time of day, which needs none
 * @param threshold battery and fuel kinds: percent, 1 to 100; otherwise 0
 */
public record Condition(Kind kind, Optional<DeviceId> source, int threshold) {
	/** Ticks in a Minecraft day. */
	public static final long DAY_LENGTH = 24_000;
	/** Time of day (ticks into the day) at which day ends and night begins: sunset. Day is 0 to 11,999. */
	public static final long NIGHT_STARTS = 12_000;

	/** What a condition checks. */
	public enum Kind {
		/** The power switch is open. */
		SWITCH_OPEN,
		/** The power switch is closed. */
		SWITCH_CLOSED,
		/** The battery's charge is at least {@code threshold} percent of its capacity. */
		BATTERY_AT_LEAST,
		/** The battery's charge is below {@code threshold} percent of its capacity. */
		BATTERY_BELOW,
		/** The presence sensor sees someone. */
		PRESENCE_SOMEONE,
		/** The presence sensor sees nobody. */
		PRESENCE_NOBODY,
		/** The circuit breaker is tripped. */
		BREAKER_TRIPPED,
		/** The circuit breaker is closed (not tripped). */
		BREAKER_CLOSED,
		/** The generator's stored fuel is at least {@code threshold} percent of its fuel store. */
		FUEL_AT_LEAST,
		/** The generator's stored fuel is below {@code threshold} percent of its fuel store. */
		FUEL_BELOW,
		/** It is day where the automation's target is ({@link #isDay}). */
		DAY,
		/** It is night where the automation's target is. */
		NIGHT;

		/** @return whether it takes a percentage (battery charge, generator fuel) */
		public boolean percent() {
			return this == BATTERY_AT_LEAST || this == BATTERY_BELOW || this == FUEL_AT_LEAST || this == FUEL_BELOW;
		}

		/** @return whether it is a battery condition */
		public boolean battery() {
			return this == BATTERY_AT_LEAST || this == BATTERY_BELOW;
		}

		/** @return whether it reads a device (all but the time of day) */
		public boolean needsSource() {
			return this != DAY && this != NIGHT;
		}

		/** @return the editor's group: SWITCH, BATTERY, PRESENCE, BREAKER, GENERATOR or TIME */
		public String family() {
			return switch (this) {
				case SWITCH_OPEN, SWITCH_CLOSED -> "SWITCH";
				case BATTERY_AT_LEAST, BATTERY_BELOW -> "BATTERY";
				case PRESENCE_SOMEONE, PRESENCE_NOBODY -> "PRESENCE";
				case BREAKER_TRIPPED, BREAKER_CLOSED -> "BREAKER";
				case FUEL_AT_LEAST, FUEL_BELOW -> "GENERATOR";
				case DAY, NIGHT -> "TIME";
			};
		}

		/** @return the device type its source must be, or null for the time of day */
		public @Nullable NamespacedId sourceType() {
			return switch (this) {
				case SWITCH_OPEN, SWITCH_CLOSED -> EnergyDeviceTypes.POWER_SWITCH.id();
				case BATTERY_AT_LEAST, BATTERY_BELOW -> EnergyDeviceTypes.BATTERY.id();
				case PRESENCE_SOMEONE, PRESENCE_NOBODY -> EnergyDeviceTypes.PRESENCE_SENSOR.id();
				case BREAKER_TRIPPED, BREAKER_CLOSED -> EnergyDeviceTypes.CIRCUIT_BREAKER.id();
				case FUEL_AT_LEAST, FUEL_BELOW -> EnergyDeviceTypes.GENERATOR.id();
				case DAY, NIGHT -> null;
			};
		}
	}

	/**
	 * Codec, validated: an unknown kind, a bad threshold, or a source where none belongs (or none where
	 * one is needed) does not decode, so the automation is quarantined.
	 */
	public static final Codec<Condition> CODEC = RecordCodecBuilder.<Condition>create(i -> i.group(
			Automation.Action.named(Kind.class).fieldOf("kind").forGetter(Condition::kind),
			UUIDUtil.STRING_CODEC.xmap(DeviceId::new, DeviceId::uuid).optionalFieldOf("source").forGetter(Condition::source),
			Codec.INT.optionalFieldOf("threshold", 0).forGetter(Condition::threshold)
	).apply(i, Condition::new)).validate(c -> c.problem() == null ? DataResult.success(c) : DataResult.error(c::problem));

	/** Requires a kind and a source holder. */
	public Condition {
		java.util.Objects.requireNonNull(kind, "kind");
		java.util.Objects.requireNonNull(source, "source");
	}

	/**
	 * A condition on a device.
	 *
	 * @param kind      what is checked
	 * @param source    the device
	 * @param threshold percent for battery and fuel kinds, else 0
	 */
	public Condition(Kind kind, DeviceId source, int threshold) {
		this(kind, Optional.of(source), threshold);
	}

	/**
	 * A time-of-day condition (no device).
	 *
	 * @param day day, or night
	 * @return the condition
	 */
	public static Condition time(boolean day) {
		return new Condition(day ? Kind.DAY : Kind.NIGHT, Optional.empty(), 0);
	}

	/** @return what is wrong, or null */
	public String problem() {
		if (kind.percent() ? threshold < 1 || threshold > 100 : threshold != 0) {
			return "condition threshold out of range: " + threshold;
		}
		if (kind.needsSource() != source.isPresent()) {
			return kind.needsSource() ? "a condition without its device" : "a time condition with a device";
		}
		return null;
	}

	/**
	 * Whether an amount meets a percentage condition (exact: amount/capacity against percent/100).
	 *
	 * @param amount   stored charge or fuel
	 * @param capacity the store (above 0)
	 * @return whether it holds
	 */
	public boolean percentHolds(long amount, long capacity) {
		boolean atLeast = amount * 100 >= (long) threshold * capacity;
		return kind == Kind.BATTERY_AT_LEAST || kind == Kind.FUEL_AT_LEAST ? atLeast : !atLeast;
	}

	/**
	 * Whether a battery's charge meets a battery condition.
	 *
	 * @param stored   FE
	 * @param capacity FE (above 0)
	 * @return whether it holds
	 */
	public boolean batteryHolds(long stored, long capacity) {
		return percentHolds(stored, capacity);
	}

	/**
	 * Whether it is day in a level: its time of day (the dimension's fixed time if it has one, as in the
	 * Nether and the End; otherwise the level's day time) modulo {@link #DAY_LENGTH} is below
	 * {@link #NIGHT_STARTS}. Day is 0 to 11,999 (sunrise to sunset), night 12,000 to 23,999.
	 *
	 * @param fixedTime the dimension's fixed time, if any
	 * @param dayTime   the level's day time
	 * @return whether it is day
	 */
	public static boolean isDay(OptionalLong fixedTime, long dayTime) {
		long t = Math.floorMod(fixedTime.orElse(dayTime), DAY_LENGTH);
		return t < NIGHT_STARTS;
	}
}
