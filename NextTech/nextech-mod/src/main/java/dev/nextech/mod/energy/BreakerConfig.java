package dev.nextech.mod.energy;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.mod.config.NexTechConfig;

/**
 * A circuit breaker's protection settings, chosen by its owner (Devices app). Stored inside its
 * {@link BreakerState}; a breaker without one uses {@link #serverDefault()}, so breakers placed before
 * this existed keep the server's behaviour.
 *
 * @param threshold FE/t at or above which a sustained load trips it ({@link #MIN_THRESHOLD} up; above
 *                  the breaker's capacity it acts at the capacity, see {@link #effectiveThreshold})
 * @param autoReset whether an overload trip resets by itself after {@code delay}
 * @param delay     ticks from an overload trip (or a deferred attempt) to the next automatic attempt
 * @param retries   automatic attempts in one episode before the breaker locks out until reset by hand
 */
public record BreakerConfig(long threshold, boolean autoReset, int delay, int retries) {
	/** Lowest threshold, FE/t. */
	public static final long MIN_THRESHOLD = 16;
	/** Highest threshold that may be stored, FE/t (the config's own bound); the capacity applies at run time. */
	public static final long MAX_THRESHOLD = 1_000_000_000L;
	/** Shortest automatic reset delay, ticks (one second). */
	public static final int MIN_DELAY = 20;
	/** Longest automatic reset delay, ticks (one hour). */
	public static final int MAX_DELAY = 72_000;
	/** Delay used when the server config gives none, ticks (ten seconds). */
	public static final int DEFAULT_DELAY = 200;
	/** Fewest automatic attempts. */
	public static final int MIN_RETRIES = 1;
	/** Most automatic attempts. */
	public static final int MAX_RETRIES = 10;
	/** Automatic attempts by default. */
	public static final int DEFAULT_RETRIES = 3;

	/** Codec, with the bounds (an entry outside them does not decode; the breaker then uses the server default). */
	public static final Codec<BreakerConfig> CODEC = RecordCodecBuilder.<BreakerConfig>create(i -> i.group(
			Codec.LONG.fieldOf("threshold").forGetter(BreakerConfig::threshold),
			Codec.BOOL.fieldOf("auto_reset").forGetter(BreakerConfig::autoReset),
			Codec.INT.fieldOf("delay").forGetter(BreakerConfig::delay),
			Codec.INT.fieldOf("retries").forGetter(BreakerConfig::retries)
	).apply(i, BreakerConfig::new)).validate(c -> c.problem() == null ? DataResult.success(c) : DataResult.error(c::problem));

	/** @return what is out of bounds, or null */
	public String problem() {
		if (threshold < MIN_THRESHOLD || threshold > MAX_THRESHOLD) {
			return "threshold out of range: " + threshold;
		}
		if (delay < MIN_DELAY || delay > MAX_DELAY) {
			return "reset delay out of range: " + delay;
		}
		if (retries < MIN_RETRIES || retries > MAX_RETRIES) {
			return "retry limit out of range: " + retries;
		}
		return null;
	}

	/**
	 * The settings of a breaker nobody configured: the server's threshold, and automatic reset only if
	 * the server's {@code energy.breakerAutoResetTicks} is set (its delay), as before per-breaker settings.
	 *
	 * @return the defaults
	 */
	public static BreakerConfig serverDefault() {
		int auto = NexTechConfig.get(NexTechConfig.BREAKER_AUTO_RESET_TICKS);
		long threshold = Math.max(MIN_THRESHOLD, NexTechConfig.get(NexTechConfig.BREAKER_TRIP_THRESHOLD));
		return new BreakerConfig(threshold, auto > 0, auto > 0 ? Math.clamp(auto, MIN_DELAY, MAX_DELAY) : DEFAULT_DELAY, DEFAULT_RETRIES);
	}

	/**
	 * The threshold that applies: never above the breaker's capacity (which no load can exceed), so a
	 * breaker is never left without protection.
	 *
	 * @return FE/t
	 */
	public long effectiveThreshold() {
		return Math.min(threshold, NexTechConfig.get(NexTechConfig.BREAKER_CAPACITY));
	}

	/** @return a copy with this threshold */
	public BreakerConfig withThreshold(long value) {
		return new BreakerConfig(value, autoReset, delay, retries);
	}

	/** @return a copy with this reset policy */
	public BreakerConfig withAutoReset(boolean value) {
		return new BreakerConfig(threshold, value, delay, retries);
	}

	/** @return a copy with this delay and retry limit */
	public BreakerConfig withTiming(int newDelay, int newRetries) {
		return new BreakerConfig(threshold, autoReset, newDelay, newRetries);
	}
}
