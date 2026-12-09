package dev.nextech.core.energy;

import java.util.List;

/**
 * Results of one {@link EnergyGrid#tick()}.
 *
 * @param tick         tick counter of the grid (starts at 1)
 * @param networks     per-network balances, in network-id order (networks without endpoints are omitted)
 * @param faults       invalid values reported by endpoints and how they were corrected
 * @param breakers     breaker state changes
 * @param rebuilt      networks whose topology was recompiled this tick
 */
public record EnergyTickReport(long tick, List<NetworkReport> networks, List<EnergyFault> faults,
							   List<BreakerEvent> breakers, int rebuilt) {
	/**
	 * Copies the lists.
	 */
	public EnergyTickReport {
		networks = List.copyOf(networks);
		faults = List.copyOf(faults);
		breakers = List.copyOf(breakers);
	}

	/**
	 * Sum of a field over all networks.
	 *
	 * @param field the field
	 * @return the total
	 */
	public long total(java.util.function.ToLongFunction<NetworkReport> field) {
		long t = 0;
		for (NetworkReport n : networks) {
			t += field.applyAsLong(n);
		}
		return t;
	}
}
