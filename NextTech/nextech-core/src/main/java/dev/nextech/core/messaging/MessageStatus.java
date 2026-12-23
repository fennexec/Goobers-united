package dev.nextech.core.messaging;

/**
 * A message's state.
 *
 * <p>Outgoing:
 * <ul>
 * <li>{@link #SENDING}: an attempt is under way; then {@link #DELIVERED}, {@link #QUEUED} (a
 * temporary failure: unreachable, no receipt yet), {@link #FAILED} (permanent) or {@link #EXPIRED};</li>
 * <li>{@link #QUEUED}: waiting until the other laptop is reachable; then {@code SENDING} (an
 * automatic attempt), {@code FAILED} (the laptop no longer exists), {@code EXPIRED} (its deadline
 * passed) or {@code DELIVERED} (a late receipt);</li>
 * <li>{@link #FAILED}: given up; a manual retry makes it {@code SENDING} or {@code QUEUED}; a late
 * receipt makes it {@code DELIVERED};</li>
 * <li>{@link #EXPIRED}: not delivered in time, never retried; a late receipt makes it {@code DELIVERED};</li>
 * <li>{@link #DELIVERED}: the receiving laptop stored it and said so. Final.</li>
 * </ul>
 * A receipt from the intended laptop always wins: it proves the message was stored there.
 *
 * <p>Incoming: {@link #UNREAD} then {@link #READ}, on this laptop only (no read receipt goes back to
 * the sender, so a sent message is never shown read). Every other change is refused.
 *
 * <p>The order of the constants is part of the screen payload (ordinals): new ones go at the end.
 */
public enum MessageStatus {
	SENDING(true), DELIVERED(true), FAILED(true), UNREAD(false), READ(false), QUEUED(true), EXPIRED(true);

	private final boolean outgoing;

	MessageStatus(boolean outgoing) {
		this.outgoing = outgoing;
	}

	/** @return whether this is an outgoing message's state */
	public boolean outgoing() {
		return outgoing;
	}

	/** @return whether a message in this state still waits to be delivered (it is in the outgoing queue) */
	public boolean pending() {
		return this == SENDING || this == QUEUED;
	}

	/**
	 * @param next a state
	 * @return whether a message may go from this state to it
	 */
	public boolean canBecome(MessageStatus next) {
		return switch (this) {
			case SENDING -> next == DELIVERED || next == QUEUED || next == FAILED || next == EXPIRED;
			case QUEUED -> next == SENDING || next == FAILED || next == EXPIRED || next == DELIVERED;
			case FAILED -> next == SENDING || next == QUEUED || next == DELIVERED;
			case EXPIRED -> next == DELIVERED;
			case UNREAD -> next == READ;
			case DELIVERED, READ -> false;
		};
	}
}
