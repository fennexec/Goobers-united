package dev.nextech.api.energy;

/**
 * Something that buffers energy: a battery, capacitor bank and so on.
 *
 * <p>The storage owns its rules (rates, efficiency, input/output restrictions). It tells the
 * engine, in network-side FE, how much it can take or give this tick, and the engine never asks
 * for more. Every amount in this interface is <b>network-side</b> energy, meaning energy as it
 * crosses the connection. Conversion losses inside the storage are the storage's own business
 * (see the core class {@code SimpleEnergyStorage} for the reference implementation).
 *
 * <p>Per tick the engine calls either {@link #charge(long)} or {@link #discharge(long)} at most
 * once, never both, with the storage's net exchange.
 */
public interface EnergyStorage {
	/**
	 * Energy currently stored, for display and statistics.
	 *
	 * @return stored FE, {@code >= 0}
	 */
	long stored();

	/**
	 * Maximum energy the storage can hold.
	 *
	 * @return capacity in FE, {@code >= 0}
	 */
	long capacity();

	/**
	 * Most network-side energy this storage can accept this tick. Includes the charge rate,
	 * the remaining room, the efficiency and any input restriction (return 0 to forbid input).
	 *
	 * @return FE/t, {@code >= 0}
	 */
	long chargeLimit();

	/**
	 * Most network-side energy this storage can deliver this tick. Includes the discharge rate,
	 * the stored energy, the efficiency and any output restriction (return 0 to forbid output).
	 *
	 * @return FE/t, {@code >= 0}
	 */
	long dischargeLimit();

	/**
	 * Accepts network-side energy. Never called with more than {@link #chargeLimit()}
	 * returned in the same tick.
	 *
	 * @param amount FE, {@code > 0}
	 */
	void charge(long amount);

	/**
	 * Delivers network-side energy. Never called with more than {@link #dischargeLimit()}
	 * returned in the same tick.
	 *
	 * @param amount FE, {@code > 0}
	 */
	void discharge(long amount);

	/**
	 * Whether the storage takes part in the network this tick.
	 *
	 * @return {@code true} if enabled
	 */
	default boolean enabled() {
		return true;
	}
}
