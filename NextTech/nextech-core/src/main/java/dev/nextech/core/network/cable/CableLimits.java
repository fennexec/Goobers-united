package dev.nextech.core.network.cable;

/**
 * Fixed limits of the cable system (docs/NETWORK_SYSTEM.md §17.9). The per-tick numbers are
 * provisional until the M5.3 benchmark has validated them (TESTING.md §7.6).
 */
public final class CableLimits {
	/** Longest cable run, in cells (M5-Q14). */
	public static final int MAX_RUN = 256;
	/** Hard cap of one trace, in work units; a trace that reaches it reports UNKNOWN (never by construction). */
	public static final int TRACE_CAP = 560;
	/** Hard cap of one probe (finding the ports a cell edit affects), in work units. */
	public static final int PROBE_CAP = 1060;
	/** Hard cap of one placement or deliberate link edit, in work units. */
	public static final int PLACEMENT_CAP = 1084;
	/** Cost of expanding one device into its cable ports: its host plus six face lookups. */
	public static final int DEVICE_EXPANSION_COST = 7;

	/** Default trace budget per tick ({@code network.cableTraceBudgetPerTick}). */
	public static final int DEFAULT_BUDGET = 4096;
	/** Smallest trace budget: the largest atomic operation (a probe) always fits. */
	public static final int MIN_BUDGET = 1100;
	/** Largest trace budget. */
	public static final int MAX_BUDGET = 32768;
	/** Default cap of M4 connect/disconnect calls per tick. */
	public static final int DEFAULT_MUTATIONS = 32;
	/** A replacement needs this many mutations (two disconnects and a connect). */
	public static final int REPLACEMENT_MUTATIONS = 3;
	/** Consecutive failed replacements of one port before it waits for a new trigger. */
	public static final int MAX_FAILURES = 3;

	private CableLimits() {
	}

	/**
	 * Clamps a configured trace budget into range.
	 *
	 * @param budget the configured value
	 * @return the budget to use
	 */
	public static int clampBudget(int budget) {
		return Math.max(MIN_BUDGET, Math.min(MAX_BUDGET, budget));
	}
}
