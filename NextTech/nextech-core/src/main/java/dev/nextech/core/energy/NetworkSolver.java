package dev.nextech.core.energy;

import java.util.Arrays;

/**
 * Per-network allocator: turns validated offers and requests into exact per-endpoint amounts.
 *
 * <p>The policy (docs/POWER_SYSTEM.md §5) is applied through a {@link Transport}. The shared pool
 * transport is used when no transfer limit can bind, and the max-flow router otherwise. Both see
 * the same sequence of capacity changes, so when no limit binds they give identical results.
 *
 * <p>Index spaces: sources {@code [0, P)} are producers, {@code [P, P+K)} storage discharge.
 * Sinks {@code [0, C)} are consumers, {@code [C, C+K)} storage charge.
 */
final class NetworkSolver {
	private final CompiledNetwork net;
	private final EnergyGrid.Settings settings;
	private final int p;
	private final int c;
	private final int k;

	/** Validated maximum per source/sink this tick (gross, network side). */
	final long[] srcMax;
	final long[] snkMax;
	final int[] priority;
	final boolean[] partial;
	final boolean[] excluded;
	/** Validated net consumer requests (before loss), kept for reporting. */
	final long[] request;
	/** What all producers offer and all consumers want this tick, for the report. */
	long offered;
	long requested;

	/** Results of the last solve. */
	final long[] srcFlow;
	final long[] snkFlow;
	final long[] breakerLoad;
	boolean routed;
	boolean reused;
	/** True if the limits bound and the step-by-step router had to run. */
	boolean constrained;
	/** True if the step-by-step router exceeded the work budget and degraded mode decided the result. */
	boolean degraded;

	private final long[] order;
	private final int[] tierBuf;
	private final int[] setBuf;
	private final long[] shareBuf;
	private final int[] prodSet;
	private final int[] storSrcSet;
	private final int[] storSnkSet;
	private long[] lastSignature;
	private long[] signature;

	private final PoolTransport pool;
	private final RoutedTransport router;
	private Transport t;

	NetworkSolver(CompiledNetwork net, EnergyGrid.Settings settings) {
		this.net = net;
		this.settings = settings;
		p = net.producers.length;
		c = net.consumers.length;
		k = net.storages.length;
		srcMax = new long[p + k];
		snkMax = new long[c + k];
		priority = new int[c];
		partial = new boolean[c];
		excluded = new boolean[c];
		request = new long[c];
		srcFlow = new long[p + k];
		snkFlow = new long[c + k];
		breakerLoad = new long[net.breakers.length];
		order = new long[c];
		tierBuf = new int[c];
		setBuf = new int[Math.max(c, k) + p + k];
		shareBuf = new long[Math.max(p + k, c + k)];
		prodSet = new int[p];
		storSrcSet = new int[k];
		storSnkSet = new int[k];
		signature = new long[p + 2 * k + 3 * c];
		pool = new PoolTransport(p + k, c + k);
		router = new RoutedTransport();
	}

	/** Allocates using {@link #srcMax}, {@link #snkMax}, {@link #priority} and {@link #partial}. */
	void solve() {
		long total = 0;
		long sinks = 0;
		for (long v : srcMax) {
			total += v;
		}
		for (long v : snkMax) {
			sinks += v;
		}
		long upperBound = Math.min(total, sinks);
		routed = settings.forceRouted() || !net.poolable || upperBound >= net.minLimit;
		reused = false;
		if (!routed || settings.disableReuse()) {
			lastSignature = null; // results below overwrite the cached routed result
		} else if (sameInputsAsLastTick()) {
			reused = true;
			return;
		}
		constrained = false;
		degraded = false;
		treeFits = false;
		besideKnown = false;
		budgetEnd = Long.MAX_VALUE;
		prepareOrderAndSets();
		if (!routed) {
			t = pool;
			allocate();
		} else if (settings.forceRouted()) {
			constrained = true;
			t = router;
			budgetEnd = Long.MAX_VALUE;
			allocate();
		} else {
			t = pool;
			allocate(); // the unlimited-policy result
			if (treeRoutes()) {
				treeFits = true; // fits on a spanning tree: valid flow, no max-flow needed
			} else if (fitsBesideKnownFlow() || poolResultFitsWithRoom() || poolResultIsRoutable()) {
				t = pool; // the unlimited-policy result fits within every limit
			} else if (degradedTicksLeft > 0) {
				degradedTicksLeft--;
				constrained = true;
				degraded = true;
				t = router;
				degradedSolve(true);
			} else {
				constrained = true;
				t = router;
				net.flow.snapshot();
				budgetEnd = net.flow.work + settings.workBudget();
				try {
					allocate();
				} catch (BudgetExceeded e) {
					degraded = true;
					degradedTicksLeft = DEGRADED_HOLD_TICKS;
					net.flow.restoreSnapshot();
					degradedSolve(true);
				}
			}
		}
		finish();
	}

	/** After exceeding the budget, a network stays in degraded mode this many ticks (or until its topology changes). */
	static final int DEGRADED_HOLD_TICKS = 20;
	private int degradedTicksLeft;
	private boolean treeFits;
	private long[] subtree;
	private long[] throughput;

	/**
	 * Routes the pool result over the compiled spanning tree. On a tree the flow on every edge is
	 * fixed by the endpoint amounts (the net supply of the subtree below it), so checking every edge
	 * and node limit takes O(n). If all fit, the result is a valid flow that uses no loop edges.
	 */
	private boolean treeRoutes() {
		int[] order = net.treeOrder;
		if (order == null) {
			return false;
		}
		int n = net.nodes.length;
		if (subtree == null) {
			subtree = new long[n];
			throughput = new long[n];
		}
		Arrays.fill(subtree, 0);
		Arrays.fill(throughput, 0);
		for (int j = 0; j < p; j++) {
			subtree[net.producerNode[j]] += pool.srcFlow(j);
		}
		for (int j = 0; j < c; j++) {
			subtree[net.consumerNode[j]] -= pool.snkFlow(j);
		}
		for (int j = 0; j < k; j++) {
			subtree[net.storageNode[j]] += pool.srcFlow(p + j) - pool.snkFlow(c + j);
		}
		for (int o = order.length - 1; o > 0; o--) {
			int u = order[o];
			int parent = net.treeParent[u];
			long f = subtree[u]; // > 0: flows from u up to its parent
			if (Math.abs(f) > net.treeEdgeCap[u]) {
				return false;
			}
			subtree[parent] += f;
			if (f > 0) {
				throughput[parent] += f;
			} else {
				throughput[u] -= f;
			}
		}
		for (int i = 0; i < n; i++) {
			if (throughput[i] > net.nodeCap[i]) {
				return false;
			}
		}
		return true;
	}

	/** Thrown (without a stack trace) when a constrained solve exceeds the work budget. */
	private static final class BudgetExceeded extends RuntimeException {
		private static final long serialVersionUID = 1L;
		static final BudgetExceeded INSTANCE = new BudgetExceeded();

		private BudgetExceeded() {
			super("energy work budget exceeded", null, false, false);
		}
	}

	private long budgetEnd = Long.MAX_VALUE;

	private void checkBudget() {
		if (t == router && net.flow.work > budgetEnd) {
			throw BudgetExceeded.INSTANCE;
		}
	}

	/**
	 * Degraded mode: route the largest part of the unlimited-policy allocation (computed by
	 * {@link #poolResultIsRoutable()}, still held in {@link #pool}) that fits the limits. Every endpoint
	 * receives at most its unlimited share. All-or-nothing consumers that would get a partial amount
	 * are excluded one at a time, as in the normal policy.
	 */
	private void degradedSolve(boolean firstPassAlreadyRouted) {
		Arrays.fill(excluded, false);
		int passes = 0;
		while (true) {
			if (!firstPassAlreadyRouted || passes > 0) {
				router.reset();
				for (int j = 0; j < p + k; j++) {
					router.setSrcCap(j, pool.srcFlow(j));
				}
				for (int j = 0; j < c + k; j++) {
					router.setSnkCap(j, j < c && excluded[j] ? 0 : pool.snkFlow(j));
				}
				router.augment();
			}
			passes++;
			boolean bulk = passes > settings.maxPartialPasses();
			int victim = -1;
			for (int o = c - 1; o >= 0; o--) {
				int idx = (int) (order[o] & 0x3FFFFF);
				long f = router.snkFlow(idx);
				if (!partial[idx] && !excluded[idx] && f > 0 && f < pool.snkFlow(idx)) {
					victim = idx;
					if (!bulk) {
						break;
					}
					excluded[idx] = true;
				}
			}
			if (victim < 0) {
				return;
			}
			excluded[victim] = true;
		}
	}

	/**
	 * Computes the policy result as if no limit existed, then checks with one max-flow whether that
	 * exact result can be routed. This is the common case for limited networks that are not overloaded.
	 */
	private boolean poolResultIsRoutable() {
		known = false; // the router starts anew
		router.reset();
		return routePoolResult();
	}

	private boolean routePoolResult() {
		long total = 0;
		for (int j = 0; j < p + k; j++) {
			long f = pool.srcFlow(j);
			router.setSrcCap(j, f);
			total += f;
		}
		for (int j = 0; j < c + k; j++) {
			router.setSnkCap(j, pool.snkFlow(j));
		}
		return router.augment() == total;
	}

	/** Ticks to do without {@link #poolResultFitsWithRoom()} after it failed: the network is close to its limits. */
	private static final int ROOM_PAUSE = 20;
	private int roomPause;
	/** Whether the router holds a flow with room, and for which amounts. */
	private boolean known;
	private long[] knownSrc;
	private long[] knownSnk;
	/** The last result was {@link #fitsBesideKnownFlow()}. */
	private boolean besideKnown;

	/**
	 * Whether the pool result fits because an earlier flow, which left room everywhere, does and the difference between the two
	 * can go along the spanning tree within that room. One pass over the nodes; while machines start and stop, this holds for
	 * many ticks between two max-flows. Adding a flow and a difference never needs more of a limit than both one after the
	 * other, so a yes is certain; after a no a new max-flow decides. How the energy gets there matters to nobody but breakers:
	 * if one would be overloaded this way, it is a no as well, so a breaker trips only by a max-flow of the present amounts.
	 */
	private boolean fitsBesideKnownFlow() {
		if (!known) {
			return false;
		}
		Arrays.fill(subtree, 0);
		Arrays.fill(throughput, 0);
		for (int j = 0; j < p; j++) {
			subtree[net.producerNode[j]] += pool.srcFlow(j) - knownSrc[j];
		}
		for (int j = 0; j < c; j++) {
			subtree[net.consumerNode[j]] -= pool.snkFlow(j) - knownSnk[j];
		}
		for (int j = 0; j < k; j++) {
			subtree[net.storageNode[j]] += pool.srcFlow(p + j) - knownSrc[p + j] - pool.snkFlow(c + j) + knownSnk[c + j];
		}
		int[] order = net.treeOrder;
		for (int o = order.length - 1; o > 0; o--) {
			int u = order[o];
			long f = subtree[u];
			if (f == 0) {
				continue;
			}
			int parent = net.treeParent[u];
			if (Math.abs(f) + net.flow.flow(f > 0 ? net.treeUpArc[u] : net.treeDownArc[u]) > net.treeEdgeCap[u]) {
				return false;
			}
			subtree[parent] += f;
			if (f > 0) {
				throughput[parent] += f;
			} else {
				throughput[u] -= f;
			}
		}
		for (int i = 0; i < throughput.length; i++) {
			if (throughput[i] > 0 && net.nodeArc[i] >= 0 && throughput[i] + net.flow.flow(net.nodeArc[i]) > net.nodeCap[i]) {
				return false;
			}
		}
		besideKnown = true;
		for (int b = 0; b < net.breakers.length; b++) {
			besideKnown &= besideLoad(b) <= net.breakers[b].breaker.tripThreshold();
		}
		return besideKnown;
	}

	/** What goes through a breaker when the difference is added to the known flow: both ways of an edge cancel out. */
	private long besideLoad(int b) {
		int at = net.breakerNode[b];
		long out = 0;
		for (int e : net.breakerEdges[b]) {
			long sum = net.flow.flow(net.edgeArc[e]) - net.flow.flow(net.edgeArc[e] + 2);
			int child = net.edgeChild[e];
			if (child >= 0) {
				sum += net.edgeFrom[e] == child ? subtree[child] : -subtree[child];
			}
			out += Math.max(0, net.edgeFrom[e] == at ? sum : -sum);
		}
		return out;
	}

	/** Looks for a flow for the pool result that leaves a quarter of every limit free, for {@link #fitsBesideKnownFlow()}. */
	private boolean poolResultFitsWithRoom() {
		known = false;
		if (settings.disableReuse() || net.treeOrder == null || roomPause > 0) {
			roomPause = Math.max(0, roomPause - 1);
			return false;
		}
		net.flow.resetWithRoom();
		boolean fits = routePoolResult();
		for (int b = 0; fits && b < net.breakers.length; b++) {
			fits = net.flow.flow(net.breakerArc[b]) <= net.breakers[b].breaker.tripThreshold();
		}
		if (!fits) {
			roomPause = ROOM_PAUSE;
			return false;
		}
		if (knownSrc == null) {
			knownSrc = new long[p + k];
			knownSnk = new long[c + k];
		}
		for (int j = 0; j < p + k; j++) {
			knownSrc[j] = pool.srcFlow(j);
		}
		for (int j = 0; j < c + k; j++) {
			knownSnk[j] = pool.snkFlow(j);
		}
		known = true;
		return true;
	}

	private int np;
	private int nss;
	private int nsk;

	private void prepareOrderAndSets() {

		for (int i = 0; i < c; i++) {
			order[i] = ((long) Integer.MAX_VALUE - priority[i]) << 22 | i;
		}
		Arrays.sort(order);
		np = 0;
		for (int j = 0; j < p; j++) {
			if (srcMax[j] > 0) {
				prodSet[np++] = j;
			}
		}
		nss = 0;
		nsk = 0;
		for (int j = 0; j < k; j++) {
			if (srcMax[p + j] > 0) {
				storSrcSet[nss++] = p + j;
			}
			if (snkMax[c + j] > 0) {
				storSnkSet[nsk++] = c + j;
			}
		}
	}

	/** Runs the allocation policy on the current transport {@link #t}. */
	private void allocate() {
		Arrays.fill(excluded, false);
		int passes = 0;
		while (true) {
			t.reset();
			int i = 0;
			while (i < c) {
				int tierPriority = priority[(int) (order[i] & 0x3FFFFF)];
				int nt = 0;
				while (i < c && priority[(int) (order[i] & 0x3FFFFF)] == tierPriority) {
					int idx = (int) (order[i] & 0x3FFFFF);
					if (!excluded[idx] && snkMax[idx] > 0) {
						tierBuf[nt++] = idx;
					}
					i++;
				}
				if (nt == 0) {
					continue;
				}
				// Producers first, then storage, for the same tier.
				round(prodSet, np, tierBuf, nt);
				round(storSrcSet, nss, tierBuf, nt);
			}
			// Storage charges only from what producers have left, never from other storage.
			round(prodSet, np, storSnkSet, nsk);

			// All-or-nothing consumers that got a partial amount: revoke one (lowest priority,
			// highest index) and solve again; after maxPartialPasses revoke all at once.
			passes++;
			boolean bulk = passes > settings.maxPartialPasses();
			int victim = -1;
			for (int o = c - 1; o >= 0; o--) {
				int idx = (int) (order[o] & 0x3FFFFF);
				long f = t.snkFlow(idx);
				if (!partial[idx] && !excluded[idx] && f > 0 && f < snkMax[idx]) {
					victim = idx;
					if (!bulk) {
						break;
					}
					excluded[idx] = true;
				}
			}
			if (victim < 0) {
				break;
			}
			excluded[victim] = true;
		}
	}

	private void finish() {
		Transport from = t;
		for (int j = 0; j < p + k; j++) {
			srcFlow[j] = from.srcFlow(j);
		}
		for (int j = 0; j < c + k; j++) {
			snkFlow[j] = from.snkFlow(j);
		}
		for (int b = 0; b < breakerLoad.length; b++) {
			breakerLoad[b] = !routed ? -1 : treeFits ? throughput[net.breakerNode[b]]
					: besideKnown ? besideLoad(b) : net.flow.flow(net.breakerArc[b]);
		}
		long in = 0;
		long out = 0;
		for (long v : srcFlow) {
			in += v;
		}
		for (long v : snkFlow) {
			out += v;
		}
		if (in != out) {
			throw new IllegalStateException("flow not conserved in network: sources " + in + " != sinks " + out);
		}
	}

	private boolean sameInputsAsLastTick() {
		int s = 0;
		for (long v : srcMax) {
			signature[s++] = v;
		}
		for (long v : snkMax) {
			signature[s++] = v;
		}
		for (int i = 0; i < c; i++) {
			signature[s++] = priority[i];
			signature[s++] = partial[i] ? 1 : 0;
		}
		boolean same = lastSignature != null && Arrays.equals(signature, 0, s, lastSignature, 0, s);
		if (!same) {
			if (lastSignature == null) {
				lastSignature = new long[signature.length];
			}
			System.arraycopy(signature, 0, lastSignature, 0, s);
		}
		return same;
	}

	/**
	 * One allocation step between a set of sources and a set of sinks.
	 *
	 * <p>First the step's achievable total {@code M} is measured: in the shared pool it is
	 * {@code min(supply left, demand left)}; with the router it is a trial max-flow with every member
	 * fully open, after which the flow state is restored. Then {@code M} is shared in proportion to
	 * what each source can still give and each sink still needs. If transfer limits keep some members
	 * from their share, the undelivered rest is re-shared among all members for up to
	 * {@code proportionalRounds} rounds, and a final unrestricted max-flow step delivers whatever is
	 * still missing, so the step total is always exactly {@code M}.
	 */
	private void round(int[] src, int ns, int[] snk, int nk) {
		if (ns == 0 || nk == 0) {
			return;
		}
		long remS = 0;
		long remT = 0;
		for (int a = 0; a < ns; a++) {
			remS += srcMax[src[a]] - t.srcFlow(src[a]);
		}
		for (int a = 0; a < nk; a++) {
			remT += snkMax[snk[a]] - t.snkFlow(snk[a]);
		}
		long target = Math.min(remS, remT);
		if (target == 0) {
			return;
		}
		if (t == router) {
			net.flow.saveState();
			openAll(src, ns, snk, nk);
			target = t.augment();
			net.flow.restoreState();
			checkBudget();
			if (target == 0) {
				close(src, ns, snk, nk);
				return;
			}
		}
		long delivered = 0;
		int rounds = t == router ? settings.proportionalRounds() : 1;
		for (int r = 0; r < rounds && delivered < target; r++) {
			delivered += applyShares(target - delivered, src, ns, snk, nk);
			checkBudget();
		}
		if (delivered < target) {
			openAll(src, ns, snk, nk);
			delivered += t.augment();
		}
		if (delivered != target) {
			throw new IllegalStateException("allocation step moved " + delivered + " of " + target);
		}
		close(src, ns, snk, nk);
	}

	/** Raises every member's capacity by its proportional share of {@code amount}; returns the energy moved. */
	private long applyShares(long amount, int[] src, int ns, int[] snk, int nk) {
		share(amount, src, ns, true);
		for (int a = 0; a < ns; a++) {
			t.setSrcCap(src[a], t.srcFlow(src[a]) + shareBuf[a]);
		}
		share(amount, snk, nk, false);
		for (int a = 0; a < nk; a++) {
			t.setSnkCap(snk[a], t.snkFlow(snk[a]) + shareBuf[a]);
		}
		return t.augment();
	}

	/** Freezes every member at its current flow so later steps cannot change it. */
	private void close(int[] src, int ns, int[] snk, int nk) {
		for (int a = 0; a < ns; a++) {
			t.setSrcCap(src[a], t.srcFlow(src[a]));
		}
		for (int a = 0; a < nk; a++) {
			t.setSnkCap(snk[a], t.snkFlow(snk[a]));
		}
	}

	private void openAll(int[] src, int ns, int[] snk, int nk) {
		for (int a = 0; a < ns; a++) {
			t.setSrcCap(src[a], srcMax[src[a]]);
		}
		for (int a = 0; a < nk; a++) {
			t.setSnkCap(snk[a], snkMax[snk[a]]);
		}
	}

	/**
	 * Splits {@code amount} over the members in proportion to their remaining room:
	 * {@code floor(amount * room / totalRoom)} each, and the few FE left by rounding go one each
	 * to the members earliest in node-id order that still have room. Result in {@link #shareBuf}.
	 */
	private void share(long amount, int[] set, int n, boolean sources) {
		long total = 0;
		for (int a = 0; a < n; a++) {
			total += room(set[a], sources);
		}
		if (amount >= total) {
			for (int a = 0; a < n; a++) {
				shareBuf[a] = room(set[a], sources);
			}
			return;
		}
		long given = 0;
		for (int a = 0; a < n; a++) {
			long s = EnergyMath.mulDivFloor(amount, room(set[a], sources), total);
			shareBuf[a] = s;
			given += s;
		}
		long left = amount - given;
		for (int a = 0; a < n && left > 0; a++) {
			if (shareBuf[a] < room(set[a], sources)) {
				shareBuf[a]++;
				left--;
			}
		}
	}

	private long room(int idx, boolean source) {
		return source ? srcMax[idx] - t.srcFlow(idx) : snkMax[idx] - t.snkFlow(idx);
	}

	/** How energy physically moves between sources and sinks. */
	private interface Transport {
		void reset();

		long srcFlow(int s);

		long snkFlow(int k);

		void setSrcCap(int s, long total);

		void setSnkCap(int k, long total);

		/** Moves as much as current capacities allow; returns the amount moved. */
		long augment();
	}

	/**
	 * Shared pool: valid when every supply reaches every demand and no limit can bind. Moving
	 * energy is just matching remaining capacities, in index order.
	 */
	private static final class PoolTransport implements Transport {
		private final long[] srcCap;
		private final long[] srcFlw;
		private final long[] snkCap;
		private final long[] snkFlw;

		PoolTransport(int sources, int sinks) {
			srcCap = new long[sources];
			srcFlw = new long[sources];
			snkCap = new long[sinks];
			snkFlw = new long[sinks];
		}

		@Override
		public void reset() {
			Arrays.fill(srcCap, 0);
			Arrays.fill(srcFlw, 0);
			Arrays.fill(snkCap, 0);
			Arrays.fill(snkFlw, 0);
		}

		@Override
		public long srcFlow(int s) {
			return srcFlw[s];
		}

		@Override
		public long snkFlow(int k) {
			return snkFlw[k];
		}

		@Override
		public void setSrcCap(int s, long total) {
			srcCap[s] = total;
		}

		@Override
		public void setSnkCap(int k, long total) {
			snkCap[k] = total;
		}

		@Override
		public long augment() {
			long moved = 0;
			int s = 0;
			for (int k = 0; k < snkCap.length; k++) {
				long need = snkCap[k] - snkFlw[k];
				while (need > 0) {
					while (s < srcCap.length && srcCap[s] - srcFlw[s] == 0) {
						s++;
					}
					if (s == srcCap.length) {
						return moved;
					}
					long x = Math.min(need, srcCap[s] - srcFlw[s]);
					srcFlw[s] += x;
					snkFlw[k] += x;
					need -= x;
					moved += x;
				}
			}
			return moved;
		}
	}

	/** Max-flow router over the compiled flow network. */
	private final class RoutedTransport implements Transport {
		@Override
		public void reset() {
			net.flow.resetToBase();
		}

		private int srcArc(int s) {
			return s < p ? net.producerArc[s] : net.storageSourceArc[s - p];
		}

		private int snkArc(int i) {
			return i < c ? net.consumerArc[i] : net.storageSinkArc[i - c];
		}

		@Override
		public long srcFlow(int s) {
			return net.flow.flow(srcArc(s));
		}

		@Override
		public long snkFlow(int i) {
			return net.flow.flow(snkArc(i));
		}

		@Override
		public void setSrcCap(int s, long total) {
			net.flow.setTotalCapacity(srcArc(s), total);
		}

		@Override
		public void setSnkCap(int i, long total) {
			net.flow.setTotalCapacity(snkArc(i), total);
		}

		@Override
		public long augment() {
			return net.flow.augment();
		}
	}
}
