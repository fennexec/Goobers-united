package dev.nextech.core.messaging;

import java.util.Objects;
import java.util.UUID;

/**
 * One recipient's copy of an outgoing group message (M9.4): its own state and reason, following
 * the same transitions as a direct message ({@link MessageStatus#canBecome}). A receipt from that
 * recipient changes only this.
 *
 * @param recipient the recipient's device
 * @param status    an outgoing state
 * @param reason    why it waits, failed or expired, else ""
 */
public record Delivery(UUID recipient, MessageStatus status, String reason) {
	public Delivery {
		Objects.requireNonNull(recipient, "recipient");
		Objects.requireNonNull(status, "status");
		if (!status.outgoing()) {
			throw new IllegalArgumentException("a delivery's state is an outgoing one: " + status);
		}
		reason = ChatMessage.cut(reason, ChatMessage.MAX_REASON);
	}

	/**
	 * @param next   the next state (must be allowed)
	 * @param reason its reason
	 * @return the delivery in that state
	 * @throws IllegalStateException if the change is not allowed
	 */
	public Delivery to(MessageStatus next, String reason) {
		if (!status.canBecome(next)) {
			throw new IllegalStateException("a delivery cannot go from " + status + " to " + next);
		}
		boolean keepsReason = next == MessageStatus.FAILED || next == MessageStatus.QUEUED || next == MessageStatus.EXPIRED;
		return new Delivery(recipient, next, keepsReason ? reason : "");
	}
}
