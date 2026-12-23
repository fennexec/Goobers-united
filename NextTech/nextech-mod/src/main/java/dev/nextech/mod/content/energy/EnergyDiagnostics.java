package dev.nextech.mod.content.energy;

import dev.nextech.core.energy.NodeKind;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.energy.EnergyWorld.Node;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * How a node is connected, read from the energy world's own topology: the per-face links between
 * loaded nodes and the network ids the grid assigned (an open switch or a tripped breaker is in no
 * network). Nothing is stored, nothing is loaded, and no simulation state changes: it is a bounded
 * breadth-first walk over the links, done only when someone asks.
 *
 * <p>The walk first covers the start's own side: it does not cross an open switch or a tripped
 * breaker, and it does not go on through devices (they do not conduct). That side is exactly the
 * start's grid network. Then it continues across those interruptions, to find a power source that
 * one of them cuts off. A link never leads into an unloaded chunk (such nodes are not in the grid),
 * so where a conductor's face points into one, the walk notes an edge: beyond it, nothing is known.
 */
public final class EnergyDiagnostics {
	/** Most nodes one walk visits. */
	public static final int MAX_NODES = 4096;

	private EnergyDiagnostics() {
	}

	/**
	 * What one walk found.
	 *
	 * @param start         the node walked from
	 * @param network       its grid network, -1 if it is an open switch or tripped breaker
	 * @param links         how many faces of the start are connected
	 * @param members       the nodes of its side (its network), in walk order, the start first
	 * @param cables        conductors (cables) on its side
	 * @param supply        the nearest power source on its side, if any
	 * @param supplyPath    the nodes from the start to that source, both included
	 * @param interruptions open switches and tripped breakers bordering its side, nearest first
	 * @param beyond        the nearest power source on the far side of an interruption, if its side has none
	 * @param cutBy         the interruption on the way to {@code beyond}
	 * @param edge          a position (in an unloaded chunk) where its side's cables continue, if any
	 * @param truncated     the walk stopped at {@link #MAX_NODES}: counts are lower bounds
	 */
	public record Trace(Node start, int network, int links, List<Node> members, int cables, Optional<Node> supply, List<Node> supplyPath,
			List<Node> interruptions, Optional<Node> beyond, Optional<Node> cutBy, Optional<BlockPos> edge, boolean truncated) {
		/** @return whether a power source is connected to the start's side */
		public boolean supplied() {
			return supply.isPresent();
		}

		/** @return the cables between the start and its supply */
		public int cablesToSupply() {
			return (int) supplyPath.stream().filter(n -> n.kind() == NodeKind.CONNECTOR).count();
		}

		/** @return whether its side holds any device besides the start (a cable run with no device is isolated) */
		public boolean hasDevices() {
			return members.stream().anyMatch(n -> n != start && n.kind() == NodeKind.DEVICE);
		}
	}

	/**
	 * Whether a node is a power source: a generator, a solar panel or a battery (whatever it can
	 * give now; the grid's reports say what it gave).
	 *
	 * @param node the node
	 * @return whether it is one
	 */
	public static boolean isSource(Node node) {
		return node.kind() == NodeKind.DEVICE && (node.host() instanceof GeneratorBlockEntity || node.host() instanceof SolarPanelBlockEntity
				|| node.host() instanceof BatteryBlockEntity);
	}

	/**
	 * Whether a switch is open or a breaker tripped: it carries nothing and is in no network.
	 *
	 * @param world the energy world
	 * @param node  the node
	 * @return whether it interrupts
	 */
	public static boolean interrupts(EnergyWorld world, Node node) {
		return (node.kind() == NodeKind.SWITCH || node.kind() == NodeKind.BREAKER) && world.networkOf(node) < 0;
	}

	/**
	 * Walks from a node.
	 *
	 * @param world the energy world
	 * @param start the node
	 * @return what was found
	 */
	public static Trace trace(EnergyWorld world, Node start) {
		Map<Node, Node> parent = new HashMap<>();
		ArrayDeque<Node> queue = new ArrayDeque<>();
		List<Node> members = new ArrayList<>();
		List<Node> interruptions = new ArrayList<>();
		parent.put(start, start);
		queue.add(start);
		Node supply = null;
		int cables = 0;
		int links = 0;
		BlockPos edge = null;
		boolean truncated = false;
		boolean startInterrupts = interrupts(world, start);
		// a battery bank is one device in the grid: its cells are walked together (docs/BATTERY_BANKS.md §7)
		List<Node> starts = world.sameBank(start);
		for (Node s : starts) {
			for (Direction d : Direction.values()) {
				if (s.link(d).isPresent()) {
					links++;
				}
			}
		}
		// phase 1: the start's own side
		while (!queue.isEmpty()) {
			Node n = queue.poll();
			members.add(n);
			if (n.kind() == NodeKind.CONNECTOR) {
				cables++;
			}
			if (supply == null && isSource(n)) {
				supply = n;
			}
			for (Node cell : world.sameBank(n)) {
				if (parent.putIfAbsent(cell, n) == null) {
					queue.add(cell);
				}
			}
			boolean ofStart = n == start || starts.size() > 1 && n.gridId() == start.gridId();
			boolean expand = ofStart || n.kind().conducts() && !interrupts(world, n);
			if (!expand) {
				continue;
			}
			for (Direction d : Direction.values()) {
				Optional<Node> next = n.link(d);
				if (next.isEmpty()) {
					if (edge == null && (n.kind().conducts() || ofStart) && unknown(n, d)) {
						edge = n.pos().relative(d).immutable();
					}
					continue;
				}
				Node m = next.get();
				if (parent.containsKey(m)) {
					continue;
				}
				if (parent.size() >= MAX_NODES) {
					truncated = true;
					break;
				}
				parent.put(m, n);
				if (interrupts(world, m) && !startInterrupts) {
					interruptions.add(m); // the border: crossed in phase 2 only
				} else {
					queue.add(m);
				}
			}
		}
		List<Node> supplyPath = supply == null ? List.of() : path(parent, start, supply);
		// phase 2: across the interruptions, for a source they cut off (only when the side has none)
		Node beyond = null;
		Node cutBy = null;
		if (supply == null && !interruptions.isEmpty()) {
			ArrayDeque<Node> far = new ArrayDeque<>(interruptions);
			while (!far.isEmpty() && beyond == null) {
				Node n = far.poll();
				if (isSource(n)) {
					beyond = n;
					break;
				}
				if (!n.kind().conducts()) {
					continue;
				}
				for (Direction d : Direction.values()) {
					Optional<Node> next = n.link(d);
					if (next.isEmpty() || parent.containsKey(next.get())) {
						continue;
					}
					if (parent.size() >= MAX_NODES) {
						truncated = true;
						break;
					}
					parent.put(next.get(), n);
					far.add(next.get());
				}
			}
			if (beyond != null) {
				for (Node n : path(parent, start, beyond)) {
					if (interrupts(world, n)) {
						cutBy = n;
						break;
					}
				}
			}
		}
		return new Trace(start, world.networkOf(start), links, List.copyOf(members), cables, Optional.ofNullable(supply), supplyPath,
				List.copyOf(interruptions), Optional.ofNullable(beyond), Optional.ofNullable(cutBy), Optional.ofNullable(edge), truncated);
	}

	/**
	 * Whether what lies past a face is unknown: an unloaded chunk, or a device there whose chunk is
	 * dormant for the registry (it is in no grid while so). Never loads anything.
	 */
	private static boolean unknown(Node n, Direction d) {
		if (!n.reaches(d)) {
			return false; // a hidden cable that does not lead that way
		}
		BlockPos p = n.pos().relative(d);
		if (!n.level().isLoaded(p)) {
			return true;
		}
		return dev.nextech.mod.NexTechRuntime.devices().flatMap(m -> m.findAt(dev.nextech.mod.platform.Ids.location(n.level().dimension(), p)))
				.map(i -> i.status() == dev.nextech.api.device.DeviceStatus.DORMANT).orElse(false);
	}

	private static List<Node> path(Map<Node, Node> parent, Node start, Node end) {
		ArrayList<Node> out = new ArrayList<>();
		for (Node n = end; ; n = parent.get(n)) {
			out.add(n);
			if (n == start || out.size() > MAX_NODES) {
				break;
			}
		}
		java.util.Collections.reverse(out);
		return out;
	}

	/**
	 * The networks on each side of an open switch or tripped breaker (its linked neighbours'
	 * networks), without repeats.
	 *
	 * @param world the energy world
	 * @param node  the switch or breaker
	 * @return the network ids (-1 for a neighbour that is itself an interruption)
	 */
	public static List<Integer> sides(EnergyWorld world, Node node) {
		List<Integer> out = new ArrayList<>();
		for (Direction d : Direction.values()) {
			node.link(d).map(world::networkOf).filter(id -> !out.contains(id)).ifPresent(out::add);
		}
		return out;
	}
}
