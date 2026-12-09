package dev.nextech.core.energy;

/**
 * A breaker changed state during a tick.
 *
 * @param nodeId the breaker node
 * @param kind   what happened
 * @param load   the load in FE/t that caused an automatic trip, {@code 0} otherwise
 */
public record BreakerEvent(long nodeId, Kind kind, long load) {
	/** Event kinds. */
	public enum Kind {
		/** Tripped automatically after sustained overload. Effective from the next tick. */
		TRIPPED,
		/** Tripped by {@link EnergyGrid#tripBreaker(long)}. */
		TRIPPED_MANUALLY,
		/** Reset by {@link EnergyGrid#resetBreaker(long)}. */
		RESET
	}
}
