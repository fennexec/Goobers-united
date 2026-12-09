package dev.nextech.core.energy;

/**
 * Energy balance of one network for one tick. All values in FE (moved this tick).
 *
 * <p>The balance {@code produced + storageOut == consumed + storageIn + losses} always holds
 * exactly. The engine checks it every tick.
 *
 * @param networkId    network id (stable until the network merges or splits)
 * @param nodes        nodes in the network
 * @param routed       {@code true} if transfer limits could bind and the max-flow router ran,
 *                     {@code false} if the shared-pool fast path was used
 * @param constrained  {@code true} if a limit actually bound, so the step-by-step router decided the result
 * @param degraded     {@code true} if that router exceeded the work budget and degraded mode decided the
 *                     result (limits and conservation still hold; priorities are approximate)
 * @param reused       {@code true} if inputs were identical to the previous tick and the routed result was reused
 * @param offered      total producer offers
 * @param produced     energy taken from producers
 * @param requested    total consumer requests
 * @param consumed     energy delivered to consumers
 * @param storageIn    net energy into storages (network side)
 * @param storageOut   net energy out of storages (network side)
 * @param losses       transfer losses
 */
public record NetworkReport(int networkId, int nodes, boolean routed, boolean constrained, boolean degraded, boolean reused,
							long offered, long produced, long requested, long consumed,
							long storageIn, long storageOut, long losses) {
	/**
	 * Requested energy that was not delivered.
	 *
	 * @return unmet demand in FE
	 */
	public long unmet() {
		return requested - consumed;
	}

	/**
	 * Whether the balance holds exactly.
	 *
	 * @return {@code true} if no energy was created or destroyed outside losses
	 */
	public boolean balanced() {
		return produced + storageOut == consumed + storageIn + losses;
	}
}
