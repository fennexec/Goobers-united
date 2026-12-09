package dev.nextech.core.energy;

/**
 * Protection settings of a {@link NodeKind#BREAKER}.
 *
 * <p>The breaker's connector capacity is a hard transfer limit. In addition, when
 * {@code autoTrip} is set and the energy through the breaker is at least {@code tripThreshold}
 * for {@code tripTicks} consecutive ticks, the breaker trips. From the next tick on it carries
 * nothing until {@link EnergyGrid#resetBreaker(long)} is called.
 *
 * @param tripThreshold load in FE/t that counts as overload, {@code > 0}
 * @param tripTicks     consecutive overloaded ticks before tripping, {@code >= 1}
 * @param autoTrip      whether the breaker trips by itself (otherwise it only limits and can be tripped by hand)
 */
public record BreakerSettings(long tripThreshold, int tripTicks, boolean autoTrip) {
	/**
	 * Validates the settings.
	 *
	 * @throws IllegalArgumentException if a value is out of range
	 */
	public BreakerSettings {
		if (tripThreshold <= 0) {
			throw new IllegalArgumentException("tripThreshold must be > 0");
		}
		if (tripTicks < 1) {
			throw new IllegalArgumentException("tripTicks must be >= 1");
		}
	}
}
