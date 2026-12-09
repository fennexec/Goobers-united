package dev.nextech.core.energy;

/**
 * An endpoint reported an invalid value. The engine corrected it (see {@code used}) and carried on.
 *
 * @param nodeId   the device node
 * @param kind     what was wrong
 * @param reported the value the endpoint reported ({@code 0} for {@link Kind#EXCEPTION})
 * @param used     the value the engine used instead
 */
public record EnergyFault(long nodeId, Kind kind, long reported, long used) {
	/** Fault kinds. */
	public enum Kind {
		/** A negative offer, request, limit or maximum; treated as 0. */
		NEGATIVE,
		/** An offer or request above the endpoint's own maximum; clamped to it. */
		ABOVE_MAXIMUM,
		/** A value above {@link dev.nextech.api.energy.EnergyUnits#MAX_RATE}; clamped to it. */
		ABOVE_ENGINE_LIMIT,
		/** The endpoint threw an exception; treated as 0 for this tick. */
		EXCEPTION
	}
}
