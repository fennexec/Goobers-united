package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;
import dev.nextech.core.network.cable.CableEdit.Change;
import dev.nextech.core.network.cable.CableEdit.Note;
import dev.nextech.core.network.cable.CableEdit.Refusal;
import dev.nextech.core.network.cable.CableEdit.Rule;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Plans cable placement and deliberate link edits (docs/NETWORK_SYSTEM.md §17.9, C2, supplement
 * point 1, correction 3). Planning only reads the world; a link is planned only when walks have
 * proven that the result has no branch, no cycle, no loop back to one device, no run over
 * {@link CableLimits#MAX_RUN} cells and no interface with two cables. Unknown neighbours are never
 * linked. Malformed existing topology is never repaired here; removing links always is allowed.
 *
 * <p>Worst case of {@link #place}: 2 (the position) + 6 × 3 (neighbours) + 2 walks of at most
 * 255 × 2 + 13 units, under {@link CableLimits#PLACEMENT_CAP}.
 */
public final class CableEditor {
	private final CableView view;

	/**
	 * Creates an editor.
	 *
	 * @param view the world view
	 */
	public CableEditor(CableView view) {
		this.view = Objects.requireNonNull(view, "view");
	}

	/** A neighbour that could be linked to a new cell. */
	private record Candidate(CableFace face, CablePos pos, int mask, DeviceId device, int iface) {
		boolean isPort() {
			return device != null;
		}
	}

	/**
	 * Plans placing a new cell.
	 *
	 * @param pos        the position
	 * @param lastPlaced the player's previously placed cell, preferred when choosing, or {@code null}
	 * @return the edit
	 */
	public CableEdit place(CablePos pos, CablePos lastPlaced) {
		int here = view.cell(pos);
		if (here == CableWorld.UNKNOWN) {
			return CableEdit.refused(Refusal.UNKNOWN_POSITION);
		}
		if (here >= 0) {
			return CableEdit.refused(Refusal.OCCUPIED);
		}
		HostRead host = view.host(pos);
		if (host.kind() == HostRead.Kind.UNKNOWN) {
			return CableEdit.refused(Refusal.UNKNOWN_POSITION);
		}
		if (host.isHost()) {
			return CableEdit.refused(Refusal.DEVICE_HOST);
		}
		List<Candidate> candidates = new ArrayList<>();
		for (CableFace face : CableFace.all()) {
			CablePos next = pos.offset(face);
			int mask = view.cell(next);
			if (mask == CableWorld.UNKNOWN) {
				continue; // never linked: the link needs both bits and p will not set this one
			}
			if (mask >= 0) {
				int others = mask & ~face.opposite().bit();
				if (CableCell.links(mask) <= 2 && CableCell.links(others) <= 1) {
					candidates.add(new Candidate(face, next, mask, null, -1));
				}
				continue;
			}
			HostRead there = view.host(next);
			if (there.kind() != HostRead.Kind.BOUND) {
				continue;
			}
			int iface = view.port(there.device(), face.opposite());
			if (iface >= 0) {
				candidates.add(new Candidate(face, next, -1, there.device(), iface));
			}
		}
		Candidate preferred = null;
		for (Candidate candidate : candidates) {
			if (!candidate.isPort() && candidate.pos().equals(lastPlaced)) {
				preferred = candidate;
			}
		}
		if (preferred != null) {
			candidates.remove(preferred);
			candidates.add(0, preferred);
		}
		List<Note> notes = new ArrayList<>();
		List<Candidate> linked = new ArrayList<>();
		if (candidates.size() >= 3) {
			notes.add(new Note(null, Rule.TOO_MANY_CANDIDATES, null));
			if (preferred != null && single(preferred, notes)) {
				linked.add(preferred);
			}
		} else if (candidates.size() == 1) {
			if (single(candidates.get(0), notes)) {
				linked.add(candidates.get(0));
			}
		} else if (candidates.size() == 2) {
			linked.addAll(join(candidates.get(0), candidates.get(1), notes));
		}
		int mask = 0;
		List<Change> changes = new ArrayList<>();
		List<Change> neighbours = new ArrayList<>();
		for (CableFace face : CableFace.all()) {
			for (Candidate candidate : linked) {
				if (candidate.face() != face) {
					continue;
				}
				mask |= face.bit();
				if (!candidate.isPort()) {
					int updated = candidate.mask() | face.opposite().bit();
					if (updated != candidate.mask()) {
						neighbours.add(new Change(candidate.pos(), updated));
					}
				}
			}
		}
		changes.add(new Change(pos, mask));
		changes.addAll(neighbours);
		return new CableEdit(null, changes, notes);
	}

	/** Proves one candidate on its own: its run plus the new cell stays within the limit. */
	private boolean single(Candidate candidate, List<Note> notes) {
		CableWalk walk = prove(candidate, CableLimits.MAX_RUN - 1, null);
		if (!walk.proven()) {
			notes.add(new Note(walk.abort(), Rule.WALK_NOT_PROVEN, walk.at()));
		}
		return walk.proven();
	}

	/** Proves that two candidates are in different components and may both be linked. */
	private List<Candidate> join(Candidate a, Candidate b, List<Note> notes) {
		CableWalk walkA = prove(a, CableLimits.MAX_RUN - 1, null);
		if (!walkA.proven()) {
			notes.add(new Note(walkA.abort(), Rule.WALK_NOT_PROVEN, walkA.at()));
			return single(b, notes) ? List.of(b) : List.of();
		}
		CableWalk walkB = prove(b, CableLimits.MAX_RUN - 1 - walkA.cells().size(), walkA.cells());
		if (!walkB.proven()) {
			Rule rule = walkB.abort() == CableWalk.AbortReason.TOO_LONG ? Rule.TOO_LONG : Rule.WALK_NOT_PROVEN;
			notes.add(new Note(walkB.abort(), rule, walkB.at()));
			return List.of(a);
		}
		if (walkA.kind() == CableWalk.Kind.PORT && walkB.kind() == CableWalk.Kind.PORT
				&& walkA.device().equals(walkB.device())) {
			notes.add(new Note(null, Rule.SAME_DEVICE, walkB.at()));
			return List.of(a);
		}
		return List.of(a, b);
	}

	private CableWalk prove(Candidate candidate, int cap, Set<Long> forbidden) {
		if (candidate.isPort()) {
			CableWalk.AbortReason taken = CableWalk.freePort(view, candidate.device(), candidate.iface(), candidate.pos(),
					candidate.face().opposite());
			return taken == null
					? CableWalk.ofPort(candidate.device(), candidate.iface(), candidate.pos())
					: new CableWalk(CableWalk.Kind.ABORT, Set.of(), null, -1, taken, candidate.pos());
		}
		return CableWalk.fromCell(view, candidate.pos(), candidate.mask(), candidate.face().opposite(), cap, forbidden);
	}

	/**
	 * Plans laying a whole run of new cells between two ends, linked only along the run (cells and ports
	 * it passes are not touched). Each end is an existing cell with a free side, a device port, or
	 * nothing (the run ends open there).
	 *
	 * @param run  the new cells in order, each next to the one before
	 * @param from the existing cell or device before the first new cell, or {@code null}
	 * @param to   the existing cell or device after the last new cell, or {@code null}
	 * @return the edit
	 */
	public CableEdit route(List<CablePos> run, CablePos from, CablePos to) {
		if (run.isEmpty()) {
			throw new IllegalArgumentException("an empty run");
		}
		for (CablePos pos : run) {
			int here = view.cell(pos);
			HostRead host = view.host(pos);
			if (here == CableWorld.UNKNOWN || host.kind() == HostRead.Kind.UNKNOWN) {
				return CableEdit.refused(Refusal.UNKNOWN_POSITION);
			}
			if (here >= 0) {
				return CableEdit.refused(Refusal.OCCUPIED);
			}
			if (host.isHost()) {
				return CableEdit.refused(Refusal.DEVICE_HOST);
			}
		}
		if (run.size() > CableLimits.MAX_RUN) {
			return CableEdit.refused(Refusal.NOT_PROVEN, new Note(null, Rule.TOO_LONG, null));
		}
		CableWalk before = null;
		List<Change> changes = new ArrayList<>();
		for (int end = 0; end < 2; end++) {
			CablePos other = end == 0 ? from : to;
			if (other == null) {
				continue;
			}
			CableFace face = CableFace.between(end == 0 ? run.get(0) : run.get(run.size() - 1), other);
			int mask = view.cell(other);
			Candidate candidate;
			if (mask >= 0) {
				if (CableCell.links(mask & ~face.opposite().bit()) > 1) {
					return CableEdit.refused(Refusal.TOO_MANY_LINKS);
				}
				candidate = new Candidate(face, other, mask, null, -1);
			} else {
				HostRead there = view.host(other);
				int iface = there.kind() == HostRead.Kind.BOUND ? view.port(there.device(), face.opposite()) : CableWorld.NO_PORT;
				if (iface < 0) {
					return CableEdit.refused(Refusal.NO_PORT);
				}
				candidate = new Candidate(face, other, -1, there.device(), iface);
			}
			CableWalk walk = prove(candidate, CableLimits.MAX_RUN - run.size() - (before == null ? 0 : before.cells().size()),
					before == null ? null : before.cells());
			if (!walk.proven()) {
				return CableEdit.refused(Refusal.NOT_PROVEN, new Note(walk.abort(), walk.abort() == CableWalk.AbortReason.TOO_LONG
						? Rule.TOO_LONG : Rule.WALK_NOT_PROVEN, walk.at()));
			}
			if (before != null && before.kind() == CableWalk.Kind.PORT && walk.kind() == CableWalk.Kind.PORT
					&& before.device().equals(walk.device())) {
				return CableEdit.refused(Refusal.NOT_PROVEN, new Note(null, Rule.SAME_DEVICE, walk.at()));
			}
			if (mask >= 0) {
				changes.add(new Change(other, mask | face.opposite().bit()));
			}
			before = walk;
		}
		for (int i = 0; i < run.size(); i++) {
			CablePos previous = i == 0 ? from : run.get(i - 1);
			CablePos next = i == run.size() - 1 ? to : run.get(i + 1);
			int mask = (previous == null ? 0 : CableFace.between(run.get(i), previous).bit())
					| (next == null ? 0 : CableFace.between(run.get(i), next).bit());
			changes.add(new Change(run.get(i), mask));
		}
		return new CableEdit(null, changes, List.of());
	}

	/**
	 * Plans a deliberate link from a cell through one face, to a neighbouring cell or device port.
	 *
	 * @param pos  the cell
	 * @param face the face
	 * @return the edit
	 */
	public CableEdit addLink(CablePos pos, CableFace face) {
		int mask = view.cell(pos);
		if (mask == CableWorld.UNKNOWN) {
			return CableEdit.refused(Refusal.UNKNOWN_POSITION);
		}
		if (mask < 0) {
			return CableEdit.refused(Refusal.NO_CELL);
		}
		HostRead host = view.host(pos);
		if (host.kind() == HostRead.Kind.UNKNOWN) {
			return CableEdit.refused(Refusal.UNKNOWN_POSITION);
		}
		if (host.isHost()) {
			return CableEdit.refused(Refusal.DEVICE_HOST);
		}
		CablePos next = pos.offset(face);
		int nextMask = view.cell(next);
		if (nextMask == CableWorld.UNKNOWN) {
			return CableEdit.refused(Refusal.UNKNOWN_POSITION);
		}
		int updated = mask | face.bit();
		if (nextMask >= 0) {
			if (CableCell.has(mask, face) && CableCell.has(nextMask, face.opposite())) {
				return CableEdit.refused(Refusal.ALREADY_LINKED);
			}
			int nextUpdated = nextMask | face.opposite().bit();
			if (CableCell.links(updated) > 2 || CableCell.links(nextUpdated) > 2) {
				return CableEdit.refused(Refusal.TOO_MANY_LINKS);
			}
			CableWalk mine = CableWalk.fromCell(view, pos, mask, face, CableLimits.MAX_RUN - 1, null);
			if (!mine.proven()) {
				return CableEdit.refused(Refusal.NOT_PROVEN, new Note(mine.abort(), Rule.WALK_NOT_PROVEN, mine.at()));
			}
			CableWalk theirs = CableWalk.fromCell(view, next, nextMask, face.opposite(),
					CableLimits.MAX_RUN - mine.cells().size(), mine.cells());
			if (!theirs.proven()) {
				Rule rule = theirs.abort() == CableWalk.AbortReason.TOO_LONG ? Rule.TOO_LONG : Rule.WALK_NOT_PROVEN;
				return CableEdit.refused(Refusal.NOT_PROVEN, new Note(theirs.abort(), rule, theirs.at()));
			}
			if (mine.kind() == CableWalk.Kind.PORT && theirs.kind() == CableWalk.Kind.PORT
					&& mine.device().equals(theirs.device())) {
				return CableEdit.refused(Refusal.NOT_PROVEN, new Note(null, Rule.SAME_DEVICE, theirs.at()));
			}
			List<Change> changes = new ArrayList<>();
			if (updated != mask) {
				changes.add(new Change(pos, updated));
			}
			if (nextUpdated != nextMask) {
				changes.add(new Change(next, nextUpdated));
			}
			return new CableEdit(null, changes, List.of());
		}
		HostRead there = view.host(next);
		if (there.kind() == HostRead.Kind.NONE) {
			return CableEdit.refused(Refusal.NO_PORT);
		}
		if (there.kind() != HostRead.Kind.BOUND) {
			return CableEdit.refused(Refusal.UNKNOWN_POSITION);
		}
		int iface = view.port(there.device(), face.opposite());
		if (iface == CableWorld.UNKNOWN) {
			return CableEdit.refused(Refusal.UNKNOWN_POSITION);
		}
		if (iface == CableWorld.NO_PORT) {
			return CableEdit.refused(Refusal.NO_PORT);
		}
		if (CableCell.has(mask, face)) {
			return CableEdit.refused(Refusal.ALREADY_LINKED);
		}
		if (CableCell.links(updated) > 2) {
			return CableEdit.refused(Refusal.TOO_MANY_LINKS);
		}
		CableWalk.AbortReason taken = CableWalk.freePort(view, there.device(), iface, next, face.opposite());
		if (taken != null) {
			return CableEdit.refused(Refusal.NOT_PROVEN, new Note(taken, Rule.WALK_NOT_PROVEN, next));
		}
		CableWalk mine = CableWalk.fromCell(view, pos, mask, face, CableLimits.MAX_RUN, null);
		if (!mine.proven()) {
			return CableEdit.refused(Refusal.NOT_PROVEN, new Note(mine.abort(), Rule.WALK_NOT_PROVEN, mine.at()));
		}
		if (mine.kind() == CableWalk.Kind.PORT && mine.device().equals(there.device())) {
			return CableEdit.refused(Refusal.NOT_PROVEN, new Note(null, Rule.SAME_DEVICE, mine.at()));
		}
		return new CableEdit(null, List.of(new Change(pos, updated)), List.of());
	}

	/**
	 * Plans removing the link through one face of a cell; always allowed when the cell is known.
	 * The neighbour's bit is cleared too when it is known; a bit left in an unloaded neighbour is
	 * harmless (links need both bits).
	 *
	 * @param pos  the cell
	 * @param face the face
	 * @return the edit
	 */
	public CableEdit removeLink(CablePos pos, CableFace face) {
		int mask = view.cell(pos);
		if (mask == CableWorld.UNKNOWN) {
			return CableEdit.refused(Refusal.UNKNOWN_POSITION);
		}
		if (mask < 0) {
			return CableEdit.refused(Refusal.NO_CELL);
		}
		List<Change> changes = new ArrayList<>();
		if (CableCell.has(mask, face)) {
			changes.add(new Change(pos, mask & ~face.bit()));
		}
		CablePos next = pos.offset(face);
		int nextMask = view.cell(next);
		if (nextMask >= 0 && CableCell.has(nextMask, face.opposite())) {
			changes.add(new Change(next, nextMask & ~face.opposite().bit()));
		}
		return new CableEdit(null, changes, List.of());
	}

	/**
	 * Plans removing a cell and the known neighbours' bits toward it.
	 *
	 * @param pos the cell
	 * @return the edit
	 */
	public CableEdit removeCell(CablePos pos) {
		int mask = view.cell(pos);
		if (mask == CableWorld.UNKNOWN) {
			return CableEdit.refused(Refusal.UNKNOWN_POSITION);
		}
		if (mask < 0) {
			return CableEdit.refused(Refusal.NO_CELL);
		}
		List<Change> changes = new ArrayList<>();
		changes.add(new Change(pos, Change.REMOVE));
		for (CableFace face : CableFace.all()) {
			CablePos next = pos.offset(face);
			int nextMask = view.cell(next);
			if (nextMask >= 0 && CableCell.has(nextMask, face.opposite())) {
				changes.add(new Change(next, nextMask & ~face.opposite().bit()));
			}
		}
		return new CableEdit(null, changes, List.of());
	}
}
