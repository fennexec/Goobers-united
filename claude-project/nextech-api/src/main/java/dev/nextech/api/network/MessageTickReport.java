package dev.nextech.api.network;

import java.util.List;
import java.util.Objects;

/**
 * What one network tick did with messages.
 *
 * @param tick          the engine tick count after this tick
 * @param outcomes      the final result of every message finished this tick, in order
 * @param queued        messages still waiting
 * @param faults        third-party exceptions caught since the last report, at most {@link NetworkLimits#MAX_FAULTS_PER_REPORT}
 * @param faultsDropped further faults that were counted but not listed
 */
public record MessageTickReport(long tick, List<DeliveryOutcome> outcomes, int queued, List<MessageFault> faults, long faultsDropped) {

	/**
	 * Copies the lists.
	 *
	 * @throws NullPointerException if a list is null
	 */
	public MessageTickReport {
		outcomes = List.copyOf(Objects.requireNonNull(outcomes, "outcomes"));
		faults = List.copyOf(Objects.requireNonNull(faults, "faults"));
	}
}
