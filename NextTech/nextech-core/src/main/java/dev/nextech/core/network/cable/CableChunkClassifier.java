package dev.nextech.core.network.cable;

import java.util.Objects;

/**
 * Decides whether a chunk's cable data may be used (docs/NETWORK_SYSTEM.md §17.9 F1 and the log
 * completeness correction). The mod's world view asks it for every chunk it reads; nothing here
 * loads anything.
 *
 * <p>The rule that matters most: a chunk without an attachment is known to hold no cable only if
 * the log's records are trusted and do not list it. A listed chunk without an attachment is
 * MISSING (its data was dropped); with untrusted records every chunk without an attachment is
 * unknown. An attachment that depends on the log must carry the log's id and a {@code logSeq} whose
 * acknowledged record names exactly this chunk; otherwise the log and the world disagree, the chunk
 * is unknown and the log is degraded.
 */
public final class CableChunkClassifier {
	private CableChunkClassifier() {
	}

	/** How a chunk may be used. */
	public enum Status {
		/** Known, with the data (possibly some damaged positions). */
		KNOWN,
		/** Known to hold no cable. */
		KNOWN_EMPTY,
		/** Not usable. */
		UNKNOWN
	}

	/** Why a chunk is unknown. */
	public enum Reason {
		/** Not loaded (or not accessible). */
		NOT_LOADED,
		/** Chunk-level damage in the attachment. */
		DAMAGED,
		/** The log lists the chunk but it has no attachment. */
		MISSING,
		/** No attachment, and the log's records cannot be trusted. */
		LOG_UNTRUSTED,
		/** The attachment's log id or record does not match the log. */
		LOG_MISMATCH
	}

	/**
	 * A classification.
	 *
	 * @param status     the status
	 * @param reason     why it is unknown, or {@code null}
	 * @param data       the data, for {@link Status#KNOWN}
	 * @param degradeLog whether the log must be degraded (the world shows the log is incomplete)
	 */
	public record Result(Status status, Reason reason, CableChunkData data, boolean degradeLog) {
		static Result known(CableChunkData data) {
			return new Result(Status.KNOWN, null, data, false);
		}

		static Result unknown(Reason reason) {
			return new Result(Status.UNKNOWN, reason, null, false);
		}
	}

	private static final Result EMPTY = new Result(Status.KNOWN_EMPTY, null, null, false);

	/**
	 * Classifies a chunk.
	 *
	 * @param loaded whether the chunk is loaded and accessible
	 * @param data   its attachment, or {@code null}
	 * @param chunkX chunk x
	 * @param chunkZ chunk z
	 * @param log    the dimension's log
	 * @return the classification
	 */
	public static Result classify(boolean loaded, CableChunkData data, int chunkX, int chunkZ, CableLogView log) {
		Objects.requireNonNull(log, "log");
		if (!loaded) {
			return Result.unknown(Reason.NOT_LOADED);
		}
		if (data == null) {
			if (!log.recordsTrusted()) {
				return Result.unknown(Reason.LOG_UNTRUSTED);
			}
			return log.contains(chunkX, chunkZ) ? Result.unknown(Reason.MISSING) : EMPTY;
		}
		if (data.chunkDamaged()) {
			return Result.unknown(Reason.DAMAGED);
		}
		if (!data.dependsOnLog() || !log.recordsTrusted()) {
			return Result.known(data); // its own evidence; an untrusted log cannot check it
		}
		boolean matches = data.logId().equals(log.logId()) && data.logSeq() >= 0 && data.logSeq() < log.anchoredCount()
				&& log.chunkAt(data.logSeq()) == CablePos.chunkKey(chunkX, chunkZ);
		if (!matches) {
			return new Result(Status.UNKNOWN, Reason.LOG_MISMATCH, null, true);
		}
		return Result.known(data);
	}
}
