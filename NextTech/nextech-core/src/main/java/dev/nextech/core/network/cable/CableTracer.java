package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.core.network.cable.CableObservation.Connected;
import dev.nextech.core.network.cable.CableObservation.Empty;
import dev.nextech.core.network.cable.CableObservation.Invalid;
import dev.nextech.core.network.cable.CableObservation.InvalidReason;
import dev.nextech.core.network.cable.CableObservation.Unknown;
import dev.nextech.core.network.cable.CableObservation.UnknownReason;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Traces one wired port along its cable (docs/NETWORK_SYSTEM.md §17.9, C3/D2). A trace reads at
 * most {@link CableLimits#MAX_RUN} cells and runs to completion in one call on the server thread,
 * so the world cannot change under it.
 *
 * <p>Precedence: an INVALID result needs a monotone proof (a fact about known positions only, true
 * however the unknown ones turn out); any unknown observation met before such a proof makes the
 * result UNKNOWN; CONNECTED needs every position on the path and both end checks known; EMPTY needs
 * every face of the port known with no cable pointing at it.
 *
 * <p>Worst case: 1 + 6 + 6 (start) + 256 × 2 (cells) + 2 (terminal host and face) + 2 + 5 + 5
 * (far end) = 539 units; the reconciler's two link reads make 541. {@link CableLimits#TRACE_CAP}
 * guards it.
 */
public final class CableTracer {
	private final CableView view;
	private final MeteredLinks links;

	/**
	 * Creates a tracer.
	 *
	 * @param view  the world view
	 * @param links the engine reads
	 */
	public CableTracer(CableView view, MeteredLinks links) {
		this.view = Objects.requireNonNull(view, "view");
		this.links = Objects.requireNonNull(links, "links");
	}

	/**
	 * Traces a port. The caller brackets it with {@link WorkMeter#beginOperation()}.
	 *
	 * @param port the device's wired interface
	 * @return the observation
	 */
	public CableObservation trace(InterfaceRef port) {
		DeviceId device = port.device();
		int iface = port.index();
		CablePos home = view.hostOf(device);
		if (home == null) {
			return new Unknown(UnknownReason.HOST_NOT_LIVE, null);
		}
		int[] map = new int[6];
		boolean mappingUnknown = false;
		boolean anyFace = false;
		for (CableFace face : CableFace.all()) {
			map[face.ordinal()] = view.port(device, face);
			if (map[face.ordinal()] == CableWorld.UNKNOWN) {
				mappingUnknown = true;
			} else if (map[face.ordinal()] == iface) {
				anyFace = true;
			}
		}
		if (!anyFace && !mappingUnknown) {
			return new Unknown(UnknownReason.NOT_A_PORT, home);
		}
		CablePos candidate = null;
		CableFace candidateFace = null;
		int candidateMask = 0;
		int candidates = 0;
		CablePos unknownAt = null;
		for (CableFace face : CableFace.all()) {
			if (map[face.ordinal()] != iface) {
				continue;
			}
			CablePos next = home.offset(face);
			int mask = view.cell(next);
			if (mask == CableWorld.UNKNOWN) {
				unknownAt = next;
			} else if (mask >= 0 && CableCell.has(mask, face.opposite())) {
				candidates++;
				if (candidate == null) {
					candidate = next;
					candidateFace = face;
					candidateMask = mask;
				}
			}
		}
		if (candidates >= 2) {
			return new Invalid(InvalidReason.TWO_CABLES, home);
		}
		if (mappingUnknown) {
			return new Unknown(UnknownReason.MAPPING_PENDING, home);
		}
		if (unknownAt != null) {
			return new Unknown(UnknownReason.POSITION, unknownAt);
		}
		if (candidates == 0) {
			return new Empty();
		}
		return walk(device, candidate, candidateMask, candidateFace.opposite());
	}

	private CableObservation walk(DeviceId device, CablePos start, int startMask, CableFace startBack) {
		CablePos cur = start;
		int mask = startMask;
		CableFace back = startBack;
		int length = 1;
		Set<Long> visited = new HashSet<>();
		visited.add(cur.key());
		while (true) {
			if (view.meter().operationUnits() > CableLimits.TRACE_CAP) {
				return new Unknown(UnknownReason.INCOMPLETE, cur);
			}
			HostRead here = view.host(cur);
			if (here.kind() == HostRead.Kind.UNKNOWN) {
				return new Unknown(UnknownReason.POSITION, cur);
			}
			if (here.isHost()) {
				return new Invalid(InvalidReason.OBSTRUCTED, cur);
			}
			if (CableCell.links(mask) > 2) {
				return new Invalid(InvalidReason.OVERLINKED, cur);
			}
			int onward = mask & ~back.bit();
			if (onward == 0) {
				return new Invalid(InvalidReason.DEAD_END, cur);
			}
			CableFace out = CableFace.lowest(onward);
			CablePos next = cur.offset(out);
			int nextMask = view.cell(next);
			if (nextMask == CableWorld.UNKNOWN) {
				return new Unknown(UnknownReason.POSITION, next);
			}
			if (nextMask >= 0) {
				if (!CableCell.has(nextMask, out.opposite())) {
					return new Invalid(InvalidReason.ONE_SIDED, cur);
				}
				if (length + 1 > CableLimits.MAX_RUN) {
					return new Invalid(InvalidReason.TOO_LONG, next);
				}
				if (!visited.add(next.key())) {
					return new Invalid(InvalidReason.LOOP, next);
				}
				length++;
				cur = next;
				mask = nextMask;
				back = out.opposite();
				continue;
			}
			return end(device, cur, out, next, length);
		}
	}

	/** The run's last cell {@code last} points through {@code out} at {@code next}, which has no cell. */
	private CableObservation end(DeviceId device, CablePos last, CableFace out, CablePos next, int length) {
		HostRead there = view.host(next);
		switch (there.kind()) {
			case NONE:
				return new Invalid(InvalidReason.DANGLING, last);
			case UNBOUND:
				return new Unknown(UnknownReason.HOST_PENDING, next);
			case UNKNOWN:
				return new Unknown(UnknownReason.POSITION, next);
			case BOUND:
				break;
		}
		DeviceId far = there.device();
		CableFace arrival = out.opposite();
		int farIface = view.port(far, arrival);
		if (farIface == CableWorld.UNKNOWN) {
			return new Unknown(UnknownReason.MAPPING_PENDING, next);
		}
		if (farIface == CableWorld.NO_PORT) {
			return new Invalid(InvalidReason.NO_PORT, next);
		}
		if (far.equals(device)) {
			return new Invalid(InvalidReason.SAME_DEVICE, next);
		}
		if (!links.registered(far)) {
			return new Unknown(UnknownReason.DEVICE_PENDING, next);
		}
		InterfaceRef farRef = new InterfaceRef(far, farIface);
		if (!links.isWired(farRef)) {
			return new Invalid(InvalidReason.NO_PORT, next);
		}
		CablePos unknownAt = null;
		boolean mappingUnknown = false;
		for (CableFace face : CableFace.all()) {
			if (face == arrival) {
				continue;
			}
			int mapped = view.port(far, face);
			if (mapped == CableWorld.UNKNOWN) {
				mappingUnknown = true;
				continue;
			}
			if (mapped != farIface) {
				continue;
			}
			CablePos other = next.offset(face);
			int mask = view.cell(other);
			if (mask == CableWorld.UNKNOWN) {
				unknownAt = other;
			} else if (mask >= 0 && CableCell.has(mask, face.opposite())) {
				return new Invalid(InvalidReason.TWO_CABLES_FAR, other);
			}
		}
		if (mappingUnknown) {
			return new Unknown(UnknownReason.MAPPING_PENDING, next);
		}
		if (unknownAt != null) {
			return new Unknown(UnknownReason.POSITION, unknownAt);
		}
		return new Connected(farRef, length);
	}
}
