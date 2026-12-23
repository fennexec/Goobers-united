package dev.nextech.core.storage;

import java.util.Objects;
import java.util.UUID;

/**
 * A record of one file transfer, kept by the laptop that sent it (outgoing) or stored it
 * (incoming). The transfer id is made by the sending laptop's server; together with the other
 * laptop's device id (from the network, never from the message) it identifies the transfer.
 *
 * @param id        transfer id
 * @param outgoing  whether this laptop sends it
 * @param peer      the other laptop's device id: the destination (outgoing) or the authenticated sender (incoming)
 * @param peerName  the other laptop's name when the transfer started (display only)
 * @param file      the source file (outgoing) or the stored file (incoming)
 * @param revision  the source file's revision that is being sent (outgoing; a changed file is not resent)
 * @param name      the file's name at the destination
 * @param format    the file's format
 * @param size      its size, bytes
 * @param state     its state
 * @param reason    why it failed or waits (or how it was cancelled), "" otherwise
 * @param attempts  how many times it was sent in the current try (outgoing)
 * @param created   game time it started, or was retried after a failure (or was received)
 * @param finished  game time it completed, failed or was cancelled; 0 while sending or waiting
 */
public record Transfer(UUID id, boolean outgoing, UUID peer, String peerName, UUID file, long revision, String name, FileFormat format, int size,
		TransferState state, String reason, int attempts, long created, long finished) {
	/** Longest reason kept. */
	public static final int MAX_REASON = 96;
	/** Longest peer name kept. */
	public static final int MAX_PEER_NAME = 24;

	public Transfer {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(peer, "peer");
		Objects.requireNonNull(file, "file");
		Objects.requireNonNull(format, "format");
		Objects.requireNonNull(state, "state");
		peerName = cut(peerName, MAX_PEER_NAME);
		reason = cut(reason, MAX_REASON);
		if (StoredFile.nameProblem(name).isPresent() || size < 0 || size > StoredFile.MAX_BYTES || attempts < 0) {
			throw new IllegalArgumentException("bad transfer record");
		}
		if (!outgoing && state != TransferState.COMPLETED) {
			throw new IllegalArgumentException("an incoming transfer is only recorded once its file is stored");
		}
	}

	private static String cut(String s, int max) {
		String t = s == null ? "" : StoredFile.normalise(s).replace('\n', ' ');
		return t.length() > max ? t.substring(0, max) : t;
	}

	/**
	 * This transfer in another state.
	 *
	 * @throws IllegalStateException if the transition is not allowed (see {@link TransferState#canBecome})
	 */
	Transfer to(TransferState next, String why, long time) {
		if (!state.canBecome(next)) {
			throw new IllegalStateException("transfer " + state + " cannot become " + next);
		}
		boolean open = next == TransferState.SENDING || next == TransferState.QUEUED;
		return new Transfer(id, outgoing, peer, peerName, file, revision, name, format, size, next, next == TransferState.SENDING
				|| next == TransferState.COMPLETED ? "" : why, next == TransferState.SENDING ? 0 : attempts,
				state == TransferState.FAILED && open ? time : created, open ? 0 : time);
	}

	Transfer sentOnce() {
		return new Transfer(id, outgoing, peer, peerName, file, revision, name, format, size, state, reason, attempts + 1, created, finished);
	}
}
