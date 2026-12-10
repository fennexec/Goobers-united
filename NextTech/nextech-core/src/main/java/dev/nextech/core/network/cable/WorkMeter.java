package dev.nextech.core.network.cable;

/**
 * Counts cable work units (docs/NETWORK_SYSTEM.md §17.9): R (a position read), E (a host lookup),
 * M (a face-table lookup) and G (an engine read). Engine mutations are counted separately by the
 * reconciler. Not thread-safe: one meter per server thread.
 */
public final class WorkMeter {
	/** The unit kinds. */
	public enum Unit {
		/** Position read. */
		R,
		/** Host lookup. */
		E,
		/** Face-table lookup. */
		M,
		/** Engine read. */
		G
	}

	private final long[] totals = new long[Unit.values().length];
	private long total;
	private int opUnits;
	private int maxOpUnits;

	/**
	 * Charges one unit.
	 *
	 * @param unit the kind
	 */
	public void charge(Unit unit) {
		totals[unit.ordinal()]++;
		total++;
		opUnits++;
	}

	/** Starts counting a new operation (trace, probe, placement or device expansion). */
	public void beginOperation() {
		opUnits = 0;
	}

	/**
	 * Ends the current operation.
	 *
	 * @return the units it used
	 */
	public int endOperation() {
		int used = opUnits;
		maxOpUnits = Math.max(maxOpUnits, used);
		opUnits = 0;
		return used;
	}

	/** @return units used by the current operation so far */
	public int operationUnits() {
		return opUnits;
	}

	/** @return the largest operation seen */
	public int maxOperationUnits() {
		return maxOpUnits;
	}

	/** @return all units ever charged */
	public long total() {
		return total;
	}

	/**
	 * Returns the units of one kind ever charged.
	 *
	 * @param unit the kind
	 * @return the count
	 */
	public long total(Unit unit) {
		return totals[unit.ordinal()];
	}
}
