package dev.nextech.core.energy;

import java.util.Arrays;

/**
 * Directed flow network with Dinic's max-flow algorithm, stored in flat arrays.
 *
 * <p>Built once per topology change and reused every tick: {@link #resetToBase()} restores the
 * capacities, then the allocator raises source and sink arc capacities step by step and calls
 * {@link #augment()}, which adds as much flow as the current capacities allow. Arc order is
 * construction order, so results are deterministic. The search is iterative (no recursion), so
 * long cable runs cannot overflow the stack.
 */
final class FlowNetwork {
	/** Capacity used for "unlimited". Twice this still fits in a long. */
	static final long INF = Long.MAX_VALUE / 4;

	private int vertexCount;
	private int arcCount;
	private int[] head = new int[16];
	private int[] next = new int[32];
	private int[] to = new int[32];
	private long[] cap = new long[32];
	private long[] base = new long[32];
	private int[] level;
	private int[] queue;
	private int[] iter;
	private int[] stackV;
	private int[] stackArc;
	private int source;
	private int sink;
	/** Deterministic work counter (arc visits), used for the per-tick work budget. */
	long work;

	int addVertex() {
		if (vertexCount == head.length) {
			head = Arrays.copyOf(head, head.length * 2);
		}
		head[vertexCount] = -1;
		return vertexCount++;
	}

	void setTerminals(int source, int sink) {
		this.source = source;
		this.sink = sink;
	}

	/** Adds an arc and its zero-capacity reverse; returns the forward arc index (reverse = index ^ 1). */
	int addArc(int from, int toVertex, long capacity) {
		if (arcCount + 2 > to.length) {
			int n = to.length * 2;
			next = Arrays.copyOf(next, n);
			to = Arrays.copyOf(to, n);
			cap = Arrays.copyOf(cap, n);
			base = Arrays.copyOf(base, n);
		}
		int a = arcCount;
		to[a] = toVertex;
		base[a] = capacity;
		next[a] = head[from];
		head[from] = a;
		to[a + 1] = from;
		base[a + 1] = 0;
		next[a + 1] = head[toVertex];
		head[toVertex] = a + 1;
		arcCount += 2;
		return a;
	}

	/** Must be called after the last {@link #addVertex()}; sizes the work arrays. */
	void seal() {
		level = new int[vertexCount];
		queue = new int[vertexCount];
		iter = new int[vertexCount];
		stackV = new int[vertexCount + 1];
		stackArc = new int[vertexCount + 1];
		// Reverse the adjacency lists so arcs are visited in insertion order.
		for (int v = 0; v < vertexCount; v++) {
			int prev = -1;
			int a = head[v];
			while (a != -1) {
				int n = next[a];
				next[a] = prev;
				prev = a;
				a = n;
			}
			head[v] = prev;
		}
		resetToBase();
	}

	private long[] saved = new long[0];

	/** Remembers all residual capacities (one level deep). */
	void saveState() {
		if (saved.length < arcCount) {
			saved = new long[arcCount];
		}
		System.arraycopy(cap, 0, saved, 0, arcCount);
	}

	/** Restores the capacities remembered by {@link #saveState()}. */
	void restoreState() {
		System.arraycopy(saved, 0, cap, 0, arcCount);
	}

	void resetToBase() {
		System.arraycopy(base, 0, cap, 0, arcCount);
	}

	/** As {@link #resetToBase()}, but every limit is a quarter lower: a flow found now leaves room for later changes. */
	void resetWithRoom() {
		for (int a = 0; a < arcCount; a++) {
			cap[a] = base[a] >= INF ? base[a] : base[a] - (base[a] + 3) / 4;
		}
	}

	int vertexCount() {
		return vertexCount;
	}

	int arcCount() {
		return arcCount;
	}

	/** Flow currently on a forward arc whose reverse has base capacity 0. */
	long flow(int arc) {
		return cap[arc ^ 1];
	}

	/** Sets the total capacity of a forward arc; must not be below its current flow. */
	void setTotalCapacity(int arc, long total) {
		long f = cap[arc ^ 1];
		if (total < f) {
			throw new IllegalStateException("capacity " + total + " below flow " + f);
		}
		cap[arc] = total - f;
	}

	// ---------------------------------------------------------------- push-relabel

	private long[] excess;
	private int[] height;
	private int[] current;
	private int[] fifo;
	private boolean[] queued;
	private boolean usePushRelabel = true;

	/** Selects the algorithm (tests compare both). */
	void usePushRelabel(boolean enabled) {
		this.usePushRelabel = enabled;
	}

	/**
	 * Adds flow until the flow is maximum for the current capacities; returns the flow added.
	 * Starts from the current (valid) flow, so it can be called repeatedly as capacities grow.
	 */
	long augment() {
		return usePushRelabel ? pushRelabel() : dinic();
	}

	private long sinkInflow() {
		long f = 0;
		for (int a = head[sink]; a != -1; a = next[a]) {
			f += cap[a]; // arcs leaving the sink are reverse arcs; their residual is the flow in
		}
		return f;
	}

	/**
	 * FIFO push-relabel with periodic global relabelling, starting from the current valid flow.
	 *
	 * <p>The algorithm runs from whichever terminal has the smaller residual capacity: normally it
	 * saturates the source arcs and pushes excess towards the sink, but when the sinks can absorb
	 * less than the sources offer it runs on the reversed residual graph (saturating sink arcs and
	 * pushing deficits back towards the source). Either way, excess that cannot reach the other
	 * terminal returns home (heights above {@code V}), and the result is a valid maximum flow. The
	 * orientation only changes which of several equally maximal flows is found. Deterministic: fixed
	 * arc order, FIFO queue.
	 */
	private long pushRelabel() {
		int n = vertexCount;
		if (excess == null || excess.length < n) {
			excess = new long[n];
			height = new int[n];
			current = new int[n];
			fifo = new int[n];
			queued = new boolean[n];
		}
		long before = sinkInflow();
		long fromSource = 0;
		for (int a = head[source]; a != -1; a = next[a]) {
			if ((a & 1) == 0) {
				fromSource += cap[a];
			}
		}
		long intoSink = 0;
		for (int a = head[sink]; a != -1; a = next[a]) {
			intoSink += cap[a ^ 1];
		}
		if (fromSource == 0 || intoSink == 0) {
			return 0;
		}
		flip = intoSink < fromSource ? 1 : 0;
		root = flip == 0 ? source : sink;
		target = flip == 0 ? sink : source;
		qHead = 0;
		qSize = 0;
		globalRelabel();
		saturateRoot();
		int relabels = 0;
		while (qSize > 0) {
			int u = fifo[qHead];
			qHead = (qHead + 1) % n;
			qSize--;
			queued[u] = false;
			while (excess[u] > 0) {
				int a = current[u];
				work++;
				if (a == -1) {
					int min = Integer.MAX_VALUE;
					for (int b = head[u]; b != -1; b = next[b]) {
						work++;
						if (cap[b ^ flip] > 0) {
							min = Math.min(min, height[to[b]]);
						}
					}
					height[u] = min == Integer.MAX_VALUE ? 2 * n : min + 1;
					current[u] = head[u];
					if (++relabels >= n) {
						relabels = 0;
						globalRelabel();
						saturateRoot();
					}
					continue;
				}
				int v = to[a];
				int w = a ^ flip;
				if (cap[w] > 0 && height[u] == height[v] + 1) {
					long d = Math.min(excess[u], cap[w]);
					cap[w] -= d;
					cap[w ^ 1] += d;
					excess[u] -= d;
					excess[v] += d;
					if (v != root && v != target && !queued[v]) {
						enqueue(v);
					}
				} else {
					current[u] = next[a];
				}
			}
		}
		excess[source] = 0;
		excess[sink] = 0;
		return sinkInflow() - before;
	}

	/** 0 = normal orientation, 1 = reversed (arc {@code a} is read as {@code a ^ 1}). */
	private int flip;
	private int root;
	private int target;
	private int qHead;
	private int qSize;

	private void enqueue(int v) {
		queued[v] = true;
		fifo[(qHead + qSize++) % vertexCount] = v;
	}

	/**
	 * Pushes all residual capacity of the root's terminal arcs into the network, for arcs whose head
	 * can reach the target (height below V). Pushing into a vertex that cannot reach the target would
	 * only make the excess flow straight back. Called again after every global relabel, because
	 * returned excess re-opens terminal arcs, and an open arc into a vertex that has become able to
	 * reach the target would break the labelling invariant {@code h(root) <= h(v) + 1}.
	 */
	private void saturateRoot() {
		for (int a = head[root]; a != -1; a = next[a]) {
			int w = a ^ flip;
			long r = cap[w];
			int v = to[a];
			if (r > 0 && (a & 1) == flip && height[v] < vertexCount) {
				cap[w] = 0;
				cap[w ^ 1] += r;
				excess[v] += r;
				if (!queued[v] && v != target) {
					enqueue(v);
				}
			}
		}
	}

	/** Exact heights: distance to the target in the residual graph, else V + distance to the root. */
	private void globalRelabel() {
		int n = vertexCount;
		int unreached = 2 * n;
		Arrays.fill(height, 0, n, unreached);
		for (int pass = 0; pass < 2; pass++) {
			int start = pass == 0 ? target : root;
			height[start] = pass == 0 ? 0 : n;
			int qh = 0;
			int qt = 0;
			queue[qt++] = start;
			while (qh < qt) {
				int v = queue[qh++];
				for (int a = head[v]; a != -1; a = next[a]) {
					work++;
					int u = to[a];
					if (height[u] == unreached && cap[(a ^ 1) ^ flip] > 0 && u != root && u != target) {
						height[u] = height[v] + 1;
						queue[qt++] = u;
					}
				}
			}
		}
		System.arraycopy(head, 0, current, 0, n);
	}

	private long[] snapshot = new long[0];

	/** Remembers all residual capacities in a second slot, independent of {@link #saveState()}. */
	void snapshot() {
		if (snapshot.length < arcCount) {
			snapshot = new long[arcCount];
		}
		System.arraycopy(cap, 0, snapshot, 0, arcCount);
	}

	/** Restores the capacities remembered by {@link #snapshot()}. */
	void restoreSnapshot() {
		System.arraycopy(snapshot, 0, cap, 0, arcCount);
	}

	/** For tests: describes an augmenting path left in the residual graph, or {@code null} if the flow is maximum. */
	String residualPathForDebug() {
		int[] par = new int[vertexCount];
		Arrays.fill(par, -1);
		par[source] = -2;
		java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<>();
		q.add(source);
		while (!q.isEmpty()) {
			int v = q.poll();
			for (int a = head[v]; a != -1; a = next[a]) {
				if (cap[a] > 0 && par[to[a]] == -1) {
					par[to[a]] = v;
					q.add(to[a]);
				}
			}
		}
		if (par[sink] == -1) {
			return null;
		}
		StringBuilder sb = new StringBuilder();
		for (int v = sink; v != source; v = par[v]) {
			sb.insert(0, " -> " + v);
		}
		return "S" + sb;
	}

	// ---------------------------------------------------------------- Dinic

	private long dinic() {
		long total = 0;
		while (bfs()) {
			System.arraycopy(head, 0, iter, 0, vertexCount);
			long f;
			while ((f = pushPath()) > 0) {
				total += f;
			}
		}
		return total;
	}

	private boolean bfs() {
		Arrays.fill(level, 0, vertexCount, -1);
		int qh = 0;
		int qt = 0;
		queue[qt++] = source;
		level[source] = 0;
		while (qh < qt) {
			int v = queue[qh++];
			for (int a = head[v]; a != -1; a = next[a]) {
				work++;
				int w = to[a];
				if (cap[a] > 0 && level[w] < 0) {
					level[w] = level[v] + 1;
					if (w == sink) {
						return true;
					}
					queue[qt++] = w;
				}
			}
		}
		return false;
	}

	/** Finds one path in the level graph, pushes its bottleneck, returns it (0 if none). */
	private long pushPath() {
		int depth = 0;
		stackV[0] = source;
		while (true) {
			int v = stackV[depth];
			if (v == sink) {
				long b = INF;
				for (int i = 0; i < depth; i++) {
					b = Math.min(b, cap[stackArc[i]]);
				}
				for (int i = 0; i < depth; i++) {
					int a = stackArc[i];
					cap[a] -= b;
					cap[a ^ 1] += b;
				}
				return b;
			}
			boolean advanced = false;
			for (; iter[v] != -1; iter[v] = next[iter[v]]) {
				work++;
				int a = iter[v];
				int w = to[a];
				if (cap[a] > 0 && level[w] == level[v] + 1) {
					stackArc[depth] = a;
					stackV[++depth] = w;
					advanced = true;
					break;
				}
			}
			if (!advanced) {
				if (depth == 0) {
					return 0;
				}
				level[v] = -1;
				depth--;
				int pv = stackV[depth];
				iter[pv] = next[iter[pv]];
			}
		}
	}
}
