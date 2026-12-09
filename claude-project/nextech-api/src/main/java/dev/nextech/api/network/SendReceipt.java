package dev.nextech.api.network;

import java.util.Objects;

/**
 * The answer to a send request.
 *
 * @param messageId the id of the queued message (1 or more), or 0 if it was refused
 * @param result    the result
 */
public record SendReceipt(long messageId, SendResult result) {

	/**
	 * Validates the receipt.
	 *
	 * @throws NullPointerException     if the result is null
	 * @throws IllegalArgumentException if the id does not match the result
	 */
	public SendReceipt {
		Objects.requireNonNull(result, "result");
		if (result.accepted() ? messageId < 1 : messageId != 0) {
			throw new IllegalArgumentException("An accepted message has an id of 1 or more, a refused one 0: " + messageId);
		}
	}

	/**
	 * Returns a refusal.
	 *
	 * @param result any result except {@code ACCEPTED}
	 * @return the receipt
	 */
	public static SendReceipt refused(SendResult result) {
		return new SendReceipt(0, result);
	}

	/**
	 * Returns whether the message was queued.
	 *
	 * @return {@code true} if accepted
	 */
	public boolean accepted() {
		return result.accepted();
	}
}
