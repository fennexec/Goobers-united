package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * A validation walk for placement and deliberate link edits (docs/NETWORK_SYSTEM.md §17.9,
 * supplement point 1 and correction 3). It starts at a candidate end, which has at most one effective
 * link other than toward the origin, and follows the single onward link, recording every cell.
 *
 * <p>It ends with {@link Kind#OPEN} (a cell whose only set bit is the link it was reached by),
 * {@link Kind#PORT} (a bound device whose face maps to a wired interface that has no other cable)
 * or {@link Kind#ABORT} ("not proven": an unknown position, a pending host, an obstructed or
 * over-linked cell, a known inconsistent bit, a revisit, the cap, or a cell of a forbidden set).
 * Because every visited cell has at most two links and the start has at most one, a walk that ends
 * OPEN or PORT has visited every cell of its component.
 *
 * @param kind   how it ended
 * @param cells  the packed keys of the cells visited
 * @param device the end device, for {@link Kind#PORT}
 * @param iface  the end interface, for {@link Kind#PORT}
 * @param abort  why it aborted, for {@link Kind#ABORT}
 * @param at     where it ended or aborted
 */
public record CableWalk(Kind kind, Set<Long> cells, DeviceId device, int iface, AbortReason abort, CablePos at) {
	/** How a walk ended. */
	public enum Kind {
		/** A proper open end. */
		OPEN,
		/** A free device port. */
		PORT,
		/** Not proven. */
		ABORT
	}

	/** Why a walk did not prove anything. */
	public enum AbortReason {
		/** An unknown position. */
		UNKNOWN,
		/** A device host stands on a cell. */
		OBSTRUCTED,
		/** A cell has too many links. */
		OVERLINKED,
		/** A bit points at a known cell that does not point back. */
		ONE_SIDED,
		/** A bit points at a known position with neither a cell nor a host. */
		DANGLING,
		/** A bit points at a device face that is no wired port. */
		NO_PORT,
		/** The end interface already has another cable. */
		PORT_TAKEN,
		/** The walk revisited a cell. */
		LOOP,
		/** Longer than allowed. */
		TOO_LONG,
		/** The walk reached a cell of the other candidate's component. */
		SHARED_CELL
	}

	/** Rejects nulls. */
	public CableWalk {
		Objects.requireNonNull(kind, "kind");
		Objects.requireNonNull(cells, "cells");
	}

	/** @return whether the walk proved a proper end */
	public boolean proven() {
		return kind != Kind.ABORT;
	}

	/**
	 * Walks from a cell.
	 *
	 * @param view      the view
	 * @param start     the candidate cell
	 * @param startMask its mask (already read)
	 * @param back      the face of {@code start} that points at the origin
	 * @param cap       the most cells the walk may visit
	 * @param forbidden cells that must not be visited, or {@code null}
	 * @return the walk
	 */
	public static CableWalk fromCell(CableView view, CablePos start, int startMask, CableFace back, int cap,
			Set<Long> forbidden) {
		Set<Long> cells = new HashSet<>();
		CablePos cur = start;
		int mask = startMask;
		CableFace in = back;
		while (true) {
			if (forbidden != null && forbidden.contains(cur.key())) {
				return abort(cells, AbortReason.SHARED_CELL, cur);
			}
			if (!cells.add(cur.key())) {
				return abort(cells, AbortReason.LOOP, cur);
			}
			if (cells.size() > cap) {
				return abort(cells, AbortReason.TOO_LONG, cur);
			}
			HostRead here = view.host(cur);
			if (here.kind() == HostRead.Kind.UNKNOWN) {
				return abort(cells, AbortReason.UNKNOWN, cur);
			}
			if (here.isHost()) {
				return abort(cells, AbortReason.OBSTRUCTED, cur);
			}
			int onward = mask & ~in.bit();
			if (CableCell.links(mask) > 2 || CableCell.links(onward) > 1) {
				return abort(cells, AbortReason.OVERLINKED, cur);
			}
			if (onward == 0) {
				return new CableWalk(Kind.OPEN, cells, null, -1, null, cur);
			}
			CableFace out = CableFace.lowest(onward);
			CablePos next = cur.offset(out);
			int nextMask = view.cell(next);
			if (nextMask == CableWorld.UNKNOWN) {
				return abort(cells, AbortReason.UNKNOWN, next);
			}
			if (nextMask >= 0) {
				if (!CableCell.has(nextMask, out.opposite())) {
					return abort(cells, AbortReason.ONE_SIDED, cur);
				}
				cur = next;
				mask = nextMask;
				in = out.opposite();
				continue;
			}
			HostRead there = view.host(next);
			if (there.kind() == HostRead.Kind.NONE) {
				return abort(cells, AbortReason.DANGLING, cur);
			}
			if (there.kind() != HostRead.Kind.BOUND) {
				return abort(cells, AbortReason.UNKNOWN, next);
			}
			int iface = view.port(there.device(), out.opposite());
			if (iface == CableWorld.UNKNOWN) {
				return abort(cells, AbortReason.UNKNOWN, next);
			}
			if (iface == CableWorld.NO_PORT) {
				return abort(cells, AbortReason.NO_PORT, next);
			}
			AbortReason taken = freePort(view, there.device(), iface, next, out.opposite());
			if (taken != null) {
				return abort(cells, taken, next);
			}
			return new CableWalk(Kind.PORT, cells, there.device(), iface, null, next);
		}
	}

	/**
	 * A device port candidate: a walk of length 0 that ends at its own port.
	 *
	 * @param device the device
	 * @param iface  the interface
	 * @param host   the host position
	 * @return the walk
	 */
	public static CableWalk ofPort(DeviceId device, int iface, CablePos host) {
		return new CableWalk(Kind.PORT, Set.of(), device, iface, null, host);
	}

	/**
	 * Checks that no face of {@code device} mapped to {@code iface}, other than {@code except}, has
	 * a known cable, and that all of them are known (10 units at most: 5 M and 5 R).
	 *
	 * @param view   the view
	 * @param device the device
	 * @param iface  the interface
	 * @param host   the host position
	 * @param except the face already accounted for, or {@code null}
	 * @return {@code null} if free, otherwise why not
	 */
	static AbortReason freePort(CableView view, DeviceId device, int iface, CablePos host, CableFace except) {
		boolean unknown = false;
		for (CableFace face : CableFace.all()) {
			if (face == except) {
				continue;
			}
			int mapped = view.port(device, face);
			if (mapped == CableWorld.UNKNOWN) {
				unknown = true;
				continue;
			}
			if (mapped != iface) {
				continue;
			}
			int mask = view.cell(host.offset(face));
			if (mask == CableWorld.UNKNOWN) {
				unknown = true;
			} else if (mask >= 0 && CableCell.has(mask, face.opposite())) {
				return AbortReason.PORT_TAKEN;
			}
		}
		return unknown ? AbortReason.UNKNOWN : null;
	}

	private static CableWalk abort(Set<Long> cells, AbortReason reason, CablePos at) {
		return new CableWalk(Kind.ABORT, cells, null, -1, reason, at);
	}
}
