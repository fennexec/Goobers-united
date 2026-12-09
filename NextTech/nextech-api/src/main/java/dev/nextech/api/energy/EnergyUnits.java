package dev.nextech.api.energy;

/**
 * Units and hard limits of the NexTech energy system.
 *
 * <p>NexTech counts energy in <b>FE</b> (the unit commonly called "Forge Energy" or "RF" in the
 * modding community), stored as {@code long}. Rates are <b>FE/t</b>: FE per game tick. The energy
 * engine runs exactly once per server tick, so a rate of {@code R} FE/t moves exactly {@code R} FE
 * in one engine step. Twenty steps of 5 FE/t move 100 FE. There are no fractional ticks and no
 * wall-clock time: if the server lags, each tick still moves one tick's worth of energy.
 *
 * <p>FE here is NexTech's internal accounting unit. Converting to or from another mod's energy
 * system is the job of an optional {@link EnergyTransferService}, never of the engine itself.
 * NexTech does not simulate voltage, current, resistance, waveforms or heat.
 */
public final class EnergyUnits {
	/**
	 * Largest rate (FE/t) any single producer, consumer, storage or connector may report.
	 * Larger values are clamped to this and reported as a fault. 2<sup>40</sup> FE/t is
	 * about 1.1 trillion FE/t, so ordinary values never hit it, and sums over millions of endpoints
	 * still fit in a {@code long}.
	 */
	public static final long MAX_RATE = 1L << 40;

	/** Largest amount of energy (FE) a single storage may hold. */
	public static final long MAX_ENERGY = 1L << 60;

	/** Parts per million, the fixed-point base for efficiencies and transfer losses. */
	public static final int PPM = 1_000_000;

	/** Capacity value meaning "no limit" for connectors and connections. */
	public static final long UNLIMITED = Long.MAX_VALUE;

	private EnergyUnits() {
	}
}
