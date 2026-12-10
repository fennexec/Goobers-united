package dev.nextech.core.network.cable;

import dev.nextech.api.network.InterfaceRef;

import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Finds the ports a cell edit may affect (docs/NETWORK_SYSTEM.md §17.9 E). A probe only queues
 * ports; it never decides anything: each queued port is then traced on its own. It looks at the
 * device hosts next to the edited position and walks at most two directions along the cable
 * (the edited cell has at most two links when clean).
 *
 * <p>Worst case: 6 × 2 (neighbouring hosts and their faces) + 2 × (256 × 2 + 2) = 1,040 units,
 * under {@link CableLimits#PROBE_CAP}.
 *
 * @param ports          the ports found, sorted
 * @param blockingChunks chunks (packed keys) where a walk stopped at an unknown position: the probe
 *                       is repeated when they become accessible
 */
public record CableProbe(Set<InterfaceRef> ports, Set<Long> blockingChunks) {
	/** Copies the sets. */
	public CableProbe {
		ports = Set.copyOf(ports);
		blockingChunks = Set.copyOf(blockingChunks);
	}

	/**
	 * Probes around an edited position.
	 *
	 * @param view   the view
	 * @param origin the edited position
	 * @param faces  the faces to walk (the cell's mask before or after the edit; at most the two lowest are walked)
	 * @return what was found
	 */
	public static CableProbe run(CableView view, CablePos origin, int faces) {
		Objects.requireNonNull(origin, "origin");
		Set<InterfaceRef> ports = new TreeSet<>();
		Set<Long> blocking = new TreeSet<>();
		for (CableFace face : CableFace.all()) {
			HostRead host = view.host(origin.offset(face));
			if (host.kind() == HostRead.Kind.BOUND) {
				int iface = view.port(host.device(), face.opposite());
				if (iface >= 0) {
					ports.add(new InterfaceRef(host.device(), iface));
				}
			} else if (host.kind() == HostRead.Kind.UNKNOWN) {
				blocking.add(origin.offset(face).chunkKey());
			}
		}
		int remaining = faces & CableCell.ALL;
		for (int walks = 0; walks < 2 && remaining != 0; walks++) {
			CableFace face = CableFace.lowest(remaining);
			remaining &= ~face.bit();
			walk(view, origin, face, ports, blocking);
		}
		return new CableProbe(ports, blocking);
	}

	private static void walk(CableView view, CablePos origin, CableFace first, Set<InterfaceRef> ports, Set<Long> blocking) {
		CablePos cur = origin.offset(first);
		CableFace in = first.opposite();
		int mask = view.cell(cur);
		if (mask == CableWorld.UNKNOWN) {
			blocking.add(cur.chunkKey());
			return;
		}
		if (mask < 0) {
			return; // a host next to the origin was handled above
		}
		for (int cells = 1; cells <= CableLimits.MAX_RUN; cells++) {
			HostRead here = view.host(cur);
			if (here.kind() == HostRead.Kind.UNKNOWN) {
				blocking.add(cur.chunkKey());
				return;
			}
			if (here.isHost()) {
				return;
			}
			int onward = mask & ~in.bit();
			if (onward == 0 || CableCell.links(onward) > 1) {
				return; // an end, or malformed: the traces from the ports report it
			}
			CableFace out = CableFace.lowest(onward);
			CablePos next = cur.offset(out);
			int nextMask = view.cell(next);
			if (nextMask == CableWorld.UNKNOWN) {
				blocking.add(next.chunkKey());
				return;
			}
			if (nextMask >= 0) {
				if (!CableCell.has(nextMask, out.opposite())) {
					return;
				}
				cur = next;
				mask = nextMask;
				in = out.opposite();
				continue;
			}
			HostRead there = view.host(next);
			if (there.kind() == HostRead.Kind.BOUND) {
				int iface = view.port(there.device(), out.opposite());
				if (iface >= 0) {
					ports.add(new InterfaceRef(there.device(), iface));
				}
			} else if (there.kind() == HostRead.Kind.UNKNOWN) {
				blocking.add(next.chunkKey());
			}
			return;
		}
	}
}
