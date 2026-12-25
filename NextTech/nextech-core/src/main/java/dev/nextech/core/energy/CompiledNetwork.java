package dev.nextech.core.energy;

import dev.nextech.api.energy.EnergyUnits;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

/**
 * Immutable solver view of one network, built when its topology changes.
 *
 * <p>Compilation does three things:
 * <ol>
 *   <li><b>Series compression.</b> A connector with exactly two active links and no special role
 *       carries the same energy as its neighbours, so runs of such connectors collapse into one
 *       edge whose capacity is the smallest capacity along the run.</li>
 *   <li><b>Flow graph.</b> A junction connector with a finite capacity becomes two vertices joined
 *       by an arc of that capacity (node throughput limit). A device becomes an output vertex fed by
 *       the source and an input vertex draining to the sink, with no arc between them, so energy can
 *       never pass through a device.</li>
 *   <li><b>Static facts</b> used every tick: endpoint arrays in node-id order, the smallest finite
 *       limit in the network, whether the shared-pool fast path is valid, and per-endpoint transfer
 *       loss (cheapest route from the nearest supply).</li>
 * </ol>
 */
final class CompiledNetwork {
	final GridNode[] nodes;
	final FlowNetwork flow = new FlowNetwork();

	final GridNode[] producers;
	final int[] producerArc;
	final GridNode[] consumers;
	final int[] consumerArc;
	final int[] consumerLoss;
	final GridNode[] storages;
	final int[] storageSourceArc;
	final int[] storageSinkArc;
	final int[] storageLoss;
	final GridNode[] breakers;
	final int[] breakerArc;

	/**
	 * Spanning tree over the compressed graph, for the O(n) routability check. Conductors form the
	 * tree; every device hangs off it as a leaf (it never relays). {@code null} when the network is
	 * not a single conductor group with devices attached (then the check is skipped).
	 */
	final int[] treeOrder;
	final int[] treeParent;
	final long[] treeEdgeCap;
	/** Throughput limit of each node as a tree vertex (FlowNetwork.INF if none). */
	final long[] nodeCap;
	/** Per tree node the arc towards its parent and the one from it; -1 for the root. */
	final int[] treeUpArc;
	final int[] treeDownArc;
	/** Per node the arc its throughput limit is on, -1 if it has none. */
	final int[] nodeArc;
	/** Per compressed edge: its first arc, the node that one leaves, and the tree node whose parent edge it is (-1: none). */
	final int[] edgeArc;
	final int[] edgeFrom;
	final int[] edgeChild;
	/** Per breaker the edges at it. */
	final int[][] breakerEdges;
	final int[] producerNode;
	final int[] consumerNode;
	final int[] storageNode;
	final int[] breakerNode;

	/** Smallest finite capacity or breaker threshold; FlowNetwork.INF if none. */
	final long minLimit;
	/** True if every supply can reach every demand through conductors (shared pool is exact). */
	final boolean poolable;
	final boolean anyLoss;

	CompiledNetwork(List<GridNode> sortedNodes) {
		int n = sortedNodes.size();
		nodes = sortedNodes.toArray(new GridNode[0]);
		for (int i = 0; i < n; i++) {
			nodes[i].index = i;
		}
		boolean[] interior = new boolean[n];
		int[] vin = new int[n];
		int[] vout = new int[n];
		int[] throughArc = new int[n];
		int source = flow.addVertex();
		int sink = flow.addVertex();
		flow.setTerminals(source, sink);

		long limit = FlowNetwork.INF;
		List<GridNode> prod = new ArrayList<>();
		List<GridNode> cons = new ArrayList<>();
		List<GridNode> stor = new ArrayList<>();
		List<GridNode> brk = new ArrayList<>();
		List<Integer> brkArc = new ArrayList<>();
		boolean loss = false;

		for (int i = 0; i < n; i++) {
			GridNode node = nodes[i];
			if (node.kind == NodeKind.CONNECTOR || node.kind == NodeKind.SWITCH) {
				interior[i] = activeDegree(node) == 2;
			}
			if (node.kind.conducts() && node.lossPpm > 0) {
				loss = true;
			}
		}
		for (int i = 0; i < n; i++) {
			GridNode node = nodes[i];
			if (interior[i]) {
				continue;
			}
			if (!node.kind.conducts()) {
				vin[i] = flow.addVertex();
				vout[i] = flow.addVertex();
			} else if (node.capacity < FlowNetwork.INF || node.kind == NodeKind.BREAKER) {
				vin[i] = flow.addVertex();
				vout[i] = flow.addVertex();
				int arc = flow.addArc(vin[i], vout[i], node.capacity);
				throughArc[i] = arc;
				limit = Math.min(limit, node.capacity);
				if (node.kind == NodeKind.BREAKER) {
					brk.add(node);
					brkArc.add(arc);
					limit = Math.min(limit, node.breaker.tripThreshold());
				}
			} else {
				vin[i] = vout[i] = flow.addVertex();
			}
		}
		// Compressed edges: walk from every non-interior node through interior runs.
		List<long[]> unitEdges = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			GridNode u = nodes[i];
			if (interior[i]) {
				continue;
			}
			for (GridLink first : u.links) {
				if (!first.active()) {
					continue;
				}
				long c = first.capacity;
				GridNode prev = u;
				GridNode cur = first.other(u);
				while (interior[cur.index]) {
					c = Math.min(c, cur.capacity);
					GridLink nextLink = otherActiveLink(cur, prev);
					c = Math.min(c, nextLink.capacity);
					prev = cur;
					cur = nextLink.other(cur);
				}
				if (cur == u || u.id > cur.id) {
					continue; // loop back to itself, or found again from the other end
				}
				if (c < FlowNetwork.INF) {
					limit = Math.min(limit, c);
				}
				int there = flow.addArc(vout[i], vin[cur.index], c);
				flow.addArc(vout[cur.index], vin[i], c); // the way back is always the arc after it: there + 2
				unitEdges.add(new long[] {i, cur.index, c, there});
			}
		}
		// Endpoints, in node-id order.
		for (GridNode node : nodes) {
			if (node.endpoints == null) {
				continue;
			}
			if (node.endpoints.producer() != null) {
				prod.add(node);
			}
			if (node.endpoints.consumer() != null) {
				cons.add(node);
			}
			if (node.endpoints.storage() != null) {
				stor.add(node);
			}
		}
		producers = prod.toArray(new GridNode[0]);
		consumers = cons.toArray(new GridNode[0]);
		storages = stor.toArray(new GridNode[0]);
		producerArc = new int[producers.length];
		consumerArc = new int[consumers.length];
		storageSourceArc = new int[storages.length];
		storageSinkArc = new int[storages.length];
		for (int j = 0; j < producers.length; j++) {
			producerArc[j] = flow.addArc(source, vout[producers[j].index], 0);
		}
		for (int j = 0; j < consumers.length; j++) {
			consumerArc[j] = flow.addArc(vin[consumers[j].index], sink, 0);
		}
		for (int j = 0; j < storages.length; j++) {
			storageSourceArc[j] = flow.addArc(source, vout[storages[j].index], 0);
			storageSinkArc[j] = flow.addArc(vin[storages[j].index], sink, 0);
		}
		breakers = brk.toArray(new GridNode[0]);
		breakerArc = brkArc.stream().mapToInt(Integer::intValue).toArray();
		flow.seal();

		minLimit = limit;
		poolable = computePoolable();
		producerNode = indices(producers);
		consumerNode = indices(consumers);
		storageNode = indices(storages);
		breakerNode = indices(breakers);
		nodeCap = new long[n];
		for (int i = 0; i < n; i++) {
			nodeCap[i] = nodes[i].kind.conducts() && !interior[i] ? nodes[i].capacity : FlowNetwork.INF;
		}
		int[][] tree = poolable ? buildTree(interior, unitEdges) : null;
		treeOrder = tree == null ? null : tree[0];
		treeParent = tree == null ? null : tree[1];
		treeEdgeCap = tree == null ? null : capsOf(tree[2], unitEdges);
		treeUpArc = tree == null ? null : treeArcs(tree[2], unitEdges, true);
		treeDownArc = tree == null ? null : treeArcs(tree[2], unitEdges, false);
		nodeArc = new int[n];
		for (int i = 0; i < n; i++) {
			nodeArc[i] = vin[i] != vout[i] && nodes[i].kind.conducts() && !interior[i] ? throughArc[i] : -1;
		}
		breakerEdges = new int[breakers.length][];
		for (int b = 0; b < breakers.length; b++) {
			int at = breakers[b].index;
			breakerEdges[b] = java.util.stream.IntStream.range(0, unitEdges.size())
					.filter(e -> unitEdges.get(e)[0] == at || unitEdges.get(e)[1] == at).toArray();
		}
		edgeArc = unitEdges.stream().mapToInt(e -> (int) e[3]).toArray();
		edgeFrom = unitEdges.stream().mapToInt(e -> (int) e[0]).toArray();
		edgeChild = new int[unitEdges.size()];
		java.util.Arrays.fill(edgeChild, -1);
		for (int i = 0; tree != null && i < n; i++) {
			if (tree[2][i] >= 0) {
				edgeChild[tree[2][i]] = i;
			}
		}
		anyLoss = loss;
		consumerLoss = new int[consumers.length];
		storageLoss = new int[storages.length];
		if (loss) {
			int[] fromAnySupply = routeLoss(true);
			int[] fromProducers = routeLoss(false);
			for (int j = 0; j < consumers.length; j++) {
				consumerLoss[j] = fromAnySupply[consumers[j].index];
			}
			for (int j = 0; j < storages.length; j++) {
				storageLoss[j] = fromProducers[storages[j].index];
			}
		}
	}

	private static int[] indices(GridNode[] list) {
		int[] r = new int[list.length];
		for (int i = 0; i < list.length; i++) {
			r[i] = list[i].index;
		}
		return r;
	}

	/** Per node the arc of its parent edge that goes up, or the one that comes down. */
	private static int[] treeArcs(int[] parentEdge, List<long[]> edges, boolean up) {
		int[] arcs = new int[parentEdge.length];
		for (int i = 0; i < parentEdge.length; i++) {
			long[] e = parentEdge[i] < 0 ? null : edges.get(parentEdge[i]);
			arcs[i] = e == null ? -1 : (int) (e[0] == i == up ? e[3] : e[3] + 2);
		}
		return arcs;
	}

	private static long[] capsOf(int[] parentEdge, List<long[]> edges) {
		long[] caps = new long[parentEdge.length];
		for (int i = 0; i < parentEdge.length; i++) {
			caps[i] = parentEdge[i] < 0 ? FlowNetwork.INF : edges.get(parentEdge[i])[2];
		}
		return caps;
	}

	/**
	 * Breadth-first spanning tree over conductor units (non-interior conductors joined by compressed
	 * edges), rooted at the lowest node id; then every device is attached to the first conductor it
	 * touches. Returns {order, parent, parentEdge} or {@code null} if the shape does not allow it.
	 */
	private int[][] buildTree(boolean[] interior, List<long[]> edges) {
		int n = nodes.length;
		int m = edges.size();
		int[] eu = new int[m];
		int[] ew = new int[m];
		int[] start = new int[n + 1];
		for (int e = 0; e < m; e++) {
			eu[e] = (int) edges.get(e)[0];
			ew[e] = (int) edges.get(e)[1];
			start[eu[e] + 1]++;
			start[ew[e] + 1]++;
		}
		for (int i = 0; i < n; i++) {
			start[i + 1] += start[i];
		}
		int[] fill = java.util.Arrays.copyOf(start, n);
		int[] adjEdge = new int[2 * m];
		for (int e = 0; e < m; e++) {
			adjEdge[fill[eu[e]]++] = e;
			adjEdge[fill[ew[e]]++] = e;
		}
		int[] parent = new int[n];
		int[] parentEdge = new int[n];
		java.util.Arrays.fill(parent, -2);
		java.util.Arrays.fill(parentEdge, -1);
		int[] order = new int[n];
		int count = 0;
		int rootIndex = -1;
		for (int i = 0; i < n; i++) {
			if (nodes[i].kind.conducts() && !interior[i]) {
				rootIndex = i;
				break;
			}
		}
		if (rootIndex < 0) {
			return null;
		}
		parent[rootIndex] = -1;
		order[count++] = rootIndex;
		for (int h = 0; h < count; h++) {
			int v = order[h];
			for (int x = start[v]; x < start[v + 1]; x++) {
				int e = adjEdge[x];
				int w = eu[e] == v ? ew[e] : eu[e];
				if (parent[w] == -2 && nodes[w].kind.conducts()) {
					parent[w] = v;
					parentEdge[w] = e;
					order[count++] = w;
				}
			}
		}
		for (int i = 0; i < n; i++) {
			if (nodes[i].kind.conducts() || interior[i]) {
				continue;
			}
			for (int x = start[i]; x < start[i + 1]; x++) {
				int e = adjEdge[x];
				int w = eu[e] == i ? ew[e] : eu[e];
				if (nodes[w].kind.conducts() && parent[w] != -2) {
					parent[i] = w;
					parentEdge[i] = e;
					order[count++] = i;
					break;
				}
			}
			if (parent[i] == -2) {
				return null; // a device that touches no conductor of the tree
			}
		}
		int units = 0;
		for (int i = 0; i < n; i++) {
			if (!interior[i]) {
				units++;
			}
		}
		if (count != units) {
			return null;
		}
		return new int[][] {java.util.Arrays.copyOf(order, count), parent, parentEdge};
	}

	boolean hasWork() {
		return (producers.length > 0 || storages.length > 0) && (consumers.length > 0 || storages.length > 0);
	}

	private static int activeDegree(GridNode node) {
		int d = 0;
		for (GridLink l : node.links) {
			if (l.active()) {
				d++;
			}
		}
		return d;
	}

	private static GridLink otherActiveLink(GridNode node, GridNode cameFrom) {
		for (GridLink l : node.links) {
			if (l.active() && l.other(node) != cameFrom) {
				return l;
			}
		}
		throw new IllegalStateException("interior node without second link: " + node.id);
	}

	/**
	 * The shared pool is exact when all conductors form one connected group and every device
	 * touches it (no device-to-device links, through which energy could not continue), or when the
	 * network is just two devices touching each other.
	 */
	/**
	 * Every supply reaches every demand if all conductors hang together and every device touches one of them. Devices that touch
	 * each other as well only add ways. Without conductors, two devices side by side are the one case.
	 */
	private boolean computePoolable() {
		int conductorGroups = 0;
		int devices = 0;
		boolean allOnConductors = true;
		int stamp = System.identityHashCode(this) | 1;
		for (GridNode node : nodes) {
			node.visit = 0;
		}
		for (GridNode node : nodes) {
			if (!node.kind.conducts()) {
				devices++;
				boolean on = false;
				for (GridLink l : node.links) {
					on |= l.active() && l.other(node).kind.conducts();
				}
				allOnConductors &= on;
				continue;
			}
			if (node.visit == stamp) {
				continue;
			}
			conductorGroups++;
			ArrayList<GridNode> stack = new ArrayList<>();
			stack.add(node);
			node.visit = stamp;
			while (!stack.isEmpty()) {
				GridNode cur = stack.remove(stack.size() - 1);
				for (GridLink l : cur.links) {
					GridNode o = l.other(cur);
					if (l.active() && o.kind.conducts() && o.visit != stamp) {
						o.visit = stamp;
						stack.add(o);
					}
				}
			}
		}
		if (conductorGroups == 1) {
			return allOnConductors;
		}
		return conductorGroups == 0 && devices == 2;
	}

	/**
	 * Cheapest cumulative loss (ppm, additive, capped at 100 %) from the nearest supply device to
	 * every device, through conductors. Supplies are producers, plus storages if requested.
	 */
	private int[] routeLoss(boolean includeStorage) {
		int n = nodes.length;
		long[] dist = new long[n];
		int[] result = new int[n];
		java.util.Arrays.fill(dist, Long.MAX_VALUE);
		java.util.Arrays.fill(result, EnergyUnits.PPM);
		PriorityQueue<long[]> pq = new PriorityQueue<>((x, y) -> x[0] != y[0] ? Long.compare(x[0], y[0]) : Long.compare(x[1], y[1]));
		for (GridNode node : nodes) {
			DeviceEndpoints e = node.endpoints;
			if (e != null && (e.producer() != null || (includeStorage && e.storage() != null))) {
				dist[node.index] = 0;
				result[node.index] = 0;
				pq.add(new long[] {0, node.index});
			}
		}
		while (!pq.isEmpty()) {
			long[] top = pq.poll();
			int i = (int) top[1];
			if (top[0] > dist[i]) {
				continue;
			}
			GridNode cur = nodes[i];
			for (GridLink l : cur.links) {
				if (!l.active()) {
					continue;
				}
				GridNode o = l.other(cur);
				if (!o.kind.conducts()) {
					result[o.index] = (int) Math.min(result[o.index], Math.min(top[0], EnergyUnits.PPM));
					continue;
				}
				long nd = Math.min(EnergyUnits.PPM, top[0] + o.lossPpm);
				if (nd < dist[o.index]) {
					dist[o.index] = nd;
					pq.add(new long[] {nd, o.index});
				}
			}
		}
		return result;
	}
}
