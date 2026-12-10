package dev.nextech.core.network.cable;

import java.util.List;
import java.util.Objects;

/**
 * The result of planning a placement or deliberate link edit: either a refusal, or the cell masks
 * to write. Nothing is written by planning; the mod commits the changes (after the cable chunk log
 * has acknowledged a chunk's first cell) and then queues a probe.
 *
 * @param refusal why the edit was refused, or {@code null} if it may be committed
 * @param changes the cells to write, in order
 * @param notes   why fewer links were made than were possible (shown to the player), possibly empty
 */
public record CableEdit(Refusal refusal, List<Change> changes, List<Note> notes) {
	/** Copies the lists. */
	public CableEdit {
		changes = List.copyOf(changes);
		notes = List.copyOf(notes);
		if (refusal != null && !changes.isEmpty()) {
			throw new IllegalArgumentException("a refused edit changes nothing");
		}
	}

	/**
	 * A refused edit.
	 *
	 * @param refusal why
	 * @return the edit
	 */
	public static CableEdit refused(Refusal refusal) {
		return new CableEdit(Objects.requireNonNull(refusal, "refusal"), List.of(), List.of());
	}

	/**
	 * A refused edit with the reason a walk gave.
	 *
	 * @param refusal why
	 * @param note    the walk's note
	 * @return the edit
	 */
	public static CableEdit refused(Refusal refusal, Note note) {
		return new CableEdit(Objects.requireNonNull(refusal, "refusal"), List.of(), List.of(note));
	}

	/** @return whether the edit may be committed */
	public boolean accepted() {
		return refusal == null;
	}

	/**
	 * One cell to write.
	 *
	 * @param pos  the position
	 * @param mask the new mask, or {@link #REMOVE} to remove the cell
	 */
	public record Change(CablePos pos, int mask) {
		/** {@link #mask} value that removes the cell. */
		public static final int REMOVE = -1;

		/** Rejects nulls and bad masks. */
		public Change {
			Objects.requireNonNull(pos, "pos");
			if (mask != REMOVE && !CableCell.isMask(mask)) {
				throw new IllegalArgumentException("bad mask " + mask);
			}
		}
	}

	/** Why an edit was refused. */
	public enum Refusal {
		/** The position is not observable (unloaded, damaged, missing). */
		UNKNOWN_POSITION,
		/** There is already a cell here. */
		OCCUPIED,
		/** There is no cell here. */
		NO_CELL,
		/** A device host stands here. */
		DEVICE_HOST,
		/** The link already exists. */
		ALREADY_LINKED,
		/** The new link could not be proven valid (see the note). */
		NOT_PROVEN,
		/** The cell would get more than two links. */
		TOO_MANY_LINKS,
		/** The target is no wired port. */
		NO_PORT
	}

	/**
	 * Why a candidate was not linked.
	 *
	 * @param reason the walk's reason, or {@code null} for a selection rule
	 * @param rule   the selection rule that applied
	 * @param at     where, or {@code null}
	 */
	public record Note(CableWalk.AbortReason reason, Rule rule, CablePos at) {
		/** Rejects a null rule. */
		public Note {
			Objects.requireNonNull(rule, "rule");
		}
	}

	/** Selection and join rules that can leave a candidate unlinked. */
	public enum Rule {
		/** A candidate's walk did not prove its run. */
		WALK_NOT_PROVEN,
		/** Both candidates reach the same device. */
		SAME_DEVICE,
		/** The joined run would exceed {@link CableLimits#MAX_RUN}. */
		TOO_LONG,
		/** Three or more candidates: only the last placed cell is linked. */
		TOO_MANY_CANDIDATES
	}
}
