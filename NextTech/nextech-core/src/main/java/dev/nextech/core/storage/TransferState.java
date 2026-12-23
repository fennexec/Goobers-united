package dev.nextech.core.storage;

import java.util.EnumSet;
import java.util.Set;

/**
 * A file transfer's state (M10). A file goes as one network message, so there is no progress
 * between "sent" and "confirmed": {@link #SENDING} covers both.
 */
public enum TransferState {
	/** Sent (or about to be), waiting for the destination's confirmation. */
	SENDING,
	/** The destination confirmed it stored the file (outgoing), or the file was stored here (incoming). */
	COMPLETED,
	/** Not completed, with a reason; an outgoing one may be retried. */
	FAILED,
	/** Cancelled here: it never becomes completed afterwards. */
	CANCELLED,
	/** Outgoing, not sent now: it goes when the destination can be reached, or fails at its deadline. */
	QUEUED;

	/**
	 * Whether this state may become {@code next}: {@code SENDING → COMPLETED | FAILED | CANCELLED | QUEUED};
	 * {@code QUEUED → SENDING | COMPLETED | FAILED | CANCELLED}; {@code FAILED → SENDING | QUEUED} (retry) {@code | COMPLETED} (a late, valid confirmation: the file is
	 * stored there); {@code COMPLETED} and {@code CANCELLED} are final.
	 *
	 * @param next the next state
	 * @return whether allowed
	 */
	public boolean canBecome(TransferState next) {
		Set<TransferState> allowed = switch (this) {
			case SENDING -> EnumSet.of(COMPLETED, FAILED, CANCELLED, QUEUED);
			case QUEUED -> EnumSet.of(SENDING, COMPLETED, FAILED, CANCELLED);
			case FAILED -> EnumSet.of(SENDING, COMPLETED, QUEUED);
			case COMPLETED, CANCELLED -> EnumSet.noneOf(TransferState.class);
		};
		return allowed.contains(next);
	}

	/** @return whether nothing can happen to it any more */
	public boolean finished() {
		return this == COMPLETED || this == CANCELLED;
	}
}
