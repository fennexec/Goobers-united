package dev.nextech.core.network.cable;

import java.util.UUID;

/**
 * What the server thread may ask of a dimension's cable chunk log. Thread-safe implementations:
 * the log is written on its own IO thread.
 */
public interface CableLogView {
	/** Log states (docs/NETWORK_SYSTEM.md §17.9 F). */
	enum State {
		/** Consistent; cells and links may be added. */
		READY,
		/** Freshly created; waiting for its id to be durably recorded in the network file. */
		AWAITING_ID,
		/** A write failed at runtime: no additions; the records read so far stay valid for detection. */
		FAILED,
		/** Found inconsistent or ambiguous: no additions, and the records are not trusted for detection. */
		DEGRADED,
		/** Not opened (or closed). */
		UNAVAILABLE
	}

	/** @return the state */
	State state();

	/** @return whether cells may be added and links created */
	default boolean additionsAllowed() {
		return state() == State.READY;
	}

	/**
	 * @return whether the records are a complete list of the chunks that may hold cable data, so that
	 *         a chunk without an attachment and without a record is known to hold none
	 */
	default boolean recordsTrusted() {
		State s = state();
		return s == State.READY || s == State.AWAITING_ID || s == State.FAILED;
	}

	/** @return the log id, or {@code null} if none is known */
	UUID logId();

	/** @return the number of acknowledged (anchored) records */
	long anchoredCount();

	/**
	 * Returns the chunk of an acknowledged record.
	 *
	 * @param seq the record index
	 * @return the packed chunk key, or {@link Long#MIN_VALUE} if {@code seq} is not acknowledged
	 */
	long chunkAt(long seq);

	/**
	 * Tells whether a chunk has an acknowledged record.
	 *
	 * @param chunkX chunk x
	 * @param chunkZ chunk z
	 * @return whether it is listed
	 */
	boolean contains(int chunkX, int chunkZ);
}
