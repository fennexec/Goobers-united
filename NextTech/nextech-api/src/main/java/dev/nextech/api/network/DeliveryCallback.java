package dev.nextech.api.network;

/** Receives the one final result of an accepted message, during the network phase. */
@FunctionalInterface
public interface DeliveryCallback {
	/**
	 * Called once per accepted message, after its handler (if any) has run.
	 *
	 * @param messageId the id from the {@link SendReceipt}
	 * @param result    the final result
	 */
	void completed(long messageId, DeliveryResult result);
}
