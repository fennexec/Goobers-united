package dev.nextech.core.energy;

import dev.nextech.api.energy.EnergyConnector;
import dev.nextech.api.energy.EnergyConsumer;
import dev.nextech.api.energy.EnergyProducer;
import dev.nextech.api.energy.EnergyStorage;
import dev.nextech.api.energy.EnergyUnits;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Graph-based FE energy engine. Pure Java, single-threaded, deterministic.
 *
 * <p><b>Topology.</b> Nodes (connectors, switches, breakers, devices) are joined by connections.
 * Topology calls take effect immediately in the graph. Network membership is maintained
 * incrementally: joining two networks relabels the smaller one, and anything that can split a
 * network (removing a node or connection, opening a switch, a breaker tripping) only marks that
 * network for a split check. Split checks and recompilation run at the start of the next
 * {@link #tick()}, once per affected network, never for the whole grid.
 *
 * <p><b>Tick.</b> See docs/POWER_SYSTEM.md §6 for the exact sequence. In short:
 * <ol>
 *   <li>Run pending split checks and recompile changed networks.</li>
 *   <li>For each network in id order: read and validate offers, requests and storage limits.</li>
 *   <li>Allocate (priority tiers; producers before storage; storage charges from leftover production).</li>
 *   <li>Apply results: producer, consumer and storage callbacks; transfer losses.</li>
 *   <li>Check the energy balance; update breakers; publish the report.</li>
 * </ol>
 *
 * <p>Not thread-safe. Call everything from one thread (the server thread in the mod).
 */
public final class EnergyGrid {
	/**
	 * Engine settings.
	 *
	 * @param proportionalRounds proportional re-sharing steps before the final max-flow step when
	 *                           transfer limits bind ({@code >= 1})
	 * @param maxPartialPasses   re-solves spent revoking all-or-nothing consumers one at a time
	 *                           before revoking all remaining ones together
	 * @param forceRouted        always use the step-by-step max-flow router, skipping both the shared pool
	 *                           and the routability check (testing and benchmarking only)
	 * @param disableReuse       never reuse the previous routed result (testing and benchmarking only)
	 * @param workBudget         deterministic work limit (max-flow arc visits) for one constrained network
	 *                           in one tick; beyond it the network uses degraded mode for that tick
	 */
	public record Settings(int proportionalRounds, int maxPartialPasses, boolean forceRouted, boolean disableReuse,
						   long workBudget) {
		/** Defaults used by NexTech. */
		public static final Settings DEFAULT = new Settings(2, 16, false, false, DEFAULT_WORK_BUDGET);

		/**
		 * Settings with the default work budget.
		 *
		 * @param proportionalRounds see the record component
		 * @param maxPartialPasses   see the record component
		 * @param forceRouted        see the record component
		 * @param disableReuse       see the record component
		 */
		public Settings(int proportionalRounds, int maxPartialPasses, boolean forceRouted, boolean disableReuse) {
			this(proportionalRounds, maxPartialPasses, forceRouted, disableReuse, DEFAULT_WORK_BUDGET);
		}

		/**
		 * Validates the settings.
		 *
		 * @throws IllegalArgumentException if a value is out of range
		 */
		public Settings {
			if (proportionalRounds < 1 || maxPartialPasses < 0 || workBudget < 0) {
				throw new IllegalArgumentException("invalid energy settings");
			}
		}
	}

	/** Default {@link Settings#workBudget()} (see docs/POWER_SYSTEM.md for the measured cost). */
	public static final long DEFAULT_WORK_BUDGET = 1_000_000;

	/** Largest number of nodes in one grid (keeps every sum of rates inside a long). */
	public static final int MAX_NODES = 1 << 22;

	private final Settings settings;
	private final Map<Long, GridNode> nodes = new HashMap<>();
	private final TreeMap<Integer, GridNetwork> networks = new TreeMap<>();
	private final List<BreakerEvent> pendingEvents = new ArrayList<>();
	private long nextNodeId = 1;
	private int nextNetworkId = 1;
	/** From this many nodes on, networks are solved on several threads; below, waking them would cost more than it saves. */
	int parallelFrom = 4000;
	private long tick;
	private int visitStamp;

	/** Creates a grid with {@link Settings#DEFAULT}. */
	public EnergyGrid() {
		this(Settings.DEFAULT);
	}

	/**
	 * Creates a grid.
	 *
	 * @param settings engine settings
	 */
	public EnergyGrid(Settings settings) {
		this.settings = Objects.requireNonNull(settings, "settings");
	}

	// ------------------------------------------------------------------ topology

	/**
	 * Adds a connector (cable, distribution block).
	 *
	 * @param connector its properties; read now and again on {@link #refresh(long)}
	 * @return the node id
	 */
	public long addConnector(EnergyConnector connector) {
		return add(new GridNode(nextNodeId, NodeKind.CONNECTOR, Objects.requireNonNull(connector, "connector"), null, null));
	}

	/**
	 * Adds a switch. An open switch carries nothing and splits the network around it.
	 *
	 * @param connector its transfer properties
	 * @param closed    initial state
	 * @return the node id
	 */
	public long addSwitch(EnergyConnector connector, boolean closed) {
		GridNode node = new GridNode(nextNodeId, NodeKind.SWITCH, Objects.requireNonNull(connector, "connector"), null, null);
		node.closed = closed;
		return add(node);
	}

	/**
	 * Adds a circuit breaker.
	 *
	 * @param connector its transfer properties; the capacity is a hard limit
	 * @param settings  trip settings
	 * @return the node id
	 */
	public long addBreaker(EnergyConnector connector, BreakerSettings settings) {
		return add(new GridNode(nextNodeId, NodeKind.BREAKER, Objects.requireNonNull(connector, "connector"),
				Objects.requireNonNull(settings, "settings"), null));
	}

	/**
	 * Adds a device.
	 *
	 * @param endpoints its energy roles
	 * @return the node id
	 */
	public long addDevice(DeviceEndpoints endpoints) {
		return add(new GridNode(nextNodeId, NodeKind.DEVICE, null, null, Objects.requireNonNull(endpoints, "endpoints")));
	}

	private long add(GridNode node) {
		if (nodes.size() >= MAX_NODES) {
			throw new IllegalStateException("energy grid is full (" + MAX_NODES + " nodes)");
		}
		node.readConnector();
		nextNodeId++;
		nodes.put(node.id, node);
		if (node.active()) {
			activate(node);
		}
		return node.id;
	}

	/**
	 * Removes a node and all its connections.
	 *
	 * @param id the node
	 * @return {@code false} if the node did not exist
	 */
	public boolean removeNode(long id) {
		GridNode node = nodes.remove(id);
		if (node == null) {
			return false;
		}
		node.gone = true;
		for (GridLink l : List.copyOf(node.links)) {
			l.other(node).links.remove(l);
		}
		node.links.clear();
		if (node.network != null) {
			deactivate(node);
		}
		return true;
	}

	/**
	 * Connects two nodes without a connection-specific limit.
	 *
	 * @param a first node
	 * @param b second node
	 * @return the outcome
	 */
	public ConnectResult connect(long a, long b) {
		return connect(a, b, EnergyUnits.UNLIMITED);
	}

	/**
	 * Connects two nodes. Two connectors connect only if both agree
	 * ({@link EnergyConnector#canConnect}); devices connect to anything.
	 *
	 * @param a        first node
	 * @param b        second node
	 * @param capacity limit for this connection alone in FE/t (for example one output of a
	 *                 distribution panel), or {@link EnergyUnits#UNLIMITED}
	 * @return the outcome
	 */
	public ConnectResult connect(long a, long b, long capacity) {
		if (capacity <= 0) {
			throw new IllegalArgumentException("connection capacity must be > 0");
		}
		GridNode na = nodes.get(a);
		GridNode nb = nodes.get(b);
		if (na == null || nb == null) {
			return ConnectResult.UNKNOWN_NODE;
		}
		if (na == nb) {
			return ConnectResult.SELF;
		}
		if (na.linkTo(nb) != null) {
			return ConnectResult.ALREADY_CONNECTED;
		}
		if (na.connector != null && nb.connector != null
				&& !(na.connector.canConnect(nb.connector) && nb.connector.canConnect(na.connector))) {
			return ConnectResult.INCOMPATIBLE;
		}
		GridLink link = new GridLink(na, nb, capacity > EnergyUnits.MAX_RATE ? FlowNetwork.INF : capacity);
		na.links.add(link);
		nb.links.add(link);
		if (link.active()) {
			merge(na.network, nb.network);
		}
		return ConnectResult.CONNECTED;
	}

	/**
	 * Removes the connection between two nodes.
	 *
	 * @param a first node
	 * @param b second node
	 * @return {@code false} if there was no connection
	 */
	public boolean disconnect(long a, long b) {
		GridLink link = link(a, b);
		if (link == null) {
			return false;
		}
		boolean wasActive = link.active();
		link.a.links.remove(link);
		link.b.links.remove(link);
		if (wasActive) {
			markSplit(link.a.network);
		}
		return true;
	}

	/**
	 * Enables or disables a connection without removing it.
	 *
	 * @param a       first node
	 * @param b       second node
	 * @param enabled new state
	 * @return {@code false} if there is no such connection
	 */
	public boolean setConnectionEnabled(long a, long b, boolean enabled) {
		GridLink link = link(a, b);
		if (link == null) {
			return false;
		}
		if (link.enabled == enabled) {
			return true;
		}
		boolean wasActive = link.active();
		link.enabled = enabled;
		if (link.active()) {
			merge(link.a.network, link.b.network);
		} else if (wasActive) {
			markSplit(link.a.network);
		}
		return true;
	}

	/**
	 * Opens or closes a switch.
	 *
	 * @param id     the switch
	 * @param closed new state
	 * @return {@code false} if the node is not a switch
	 */
	public boolean setSwitch(long id, boolean closed) {
		GridNode node = nodes.get(id);
		if (node == null || node.kind != NodeKind.SWITCH) {
			return false;
		}
		if (node.closed != closed) {
			node.closed = closed;
			if (closed) {
				activate(node);
			} else {
				deactivate(node);
			}
		}
		return true;
	}

	/**
	 * Trips a breaker by hand. It carries nothing until reset.
	 *
	 * @param id the breaker
	 * @return {@code false} if the node is not a breaker
	 */
	public boolean tripBreaker(long id) {
		GridNode node = nodes.get(id);
		if (node == null || node.kind != NodeKind.BREAKER) {
			return false;
		}
		if (!node.tripped) {
			trip(node);
			pendingEvents.add(new BreakerEvent(id, BreakerEvent.Kind.TRIPPED_MANUALLY, 0));
		}
		return true;
	}

	/**
	 * Replaces a breaker's trip settings (its threshold changed). The overload count starts again,
	 * and its network is recompiled, because the threshold is one of the limits the fast path uses.
	 *
	 * @param id       the breaker
	 * @param settings the new settings
	 * @return {@code false} if the node is not a breaker
	 */
	public boolean setBreakerSettings(long id, BreakerSettings settings) {
		Objects.requireNonNull(settings, "settings");
		GridNode node = nodes.get(id);
		if (node == null || node.kind != NodeKind.BREAKER) {
			return false;
		}
		if (!settings.equals(node.breaker)) {
			node.breaker = settings;
			node.overloadTicks = 0;
			if (node.network != null) {
				node.network.recompile = true;
			}
		}
		return true;
	}

	/**
	 * Resets (closes) a tripped breaker.
	 *
	 * @param id the breaker
	 * @return {@code false} if the node is not a breaker
	 */
	public boolean resetBreaker(long id) {
		GridNode node = nodes.get(id);
		if (node == null || node.kind != NodeKind.BREAKER) {
			return false;
		}
		if (node.tripped) {
			node.tripped = false;
			node.overloadTicks = 0;
			activate(node);
			pendingEvents.add(new BreakerEvent(id, BreakerEvent.Kind.RESET, 0));
		}
		return true;
	}

	/**
	 * Re-reads a connector's capacity and loss after they changed (for example a cable upgrade).
	 *
	 * @param id the node
	 * @return {@code false} if the node does not exist
	 */
	public boolean refresh(long id) {
		GridNode node = nodes.get(id);
		if (node == null) {
			return false;
		}
		node.readConnector();
		if (node.network != null) {
			node.network.recompile = true;
		}
		return true;
	}

	private void trip(GridNode node) {
		node.tripped = true;
		node.overloadTicks = 0;
		deactivate(node);
	}

	private GridLink link(long a, long b) {
		GridNode na = nodes.get(a);
		GridNode nb = nodes.get(b);
		return na == null || nb == null ? null : na.linkTo(nb);
	}

	private void activate(GridNode node) {
		GridNetwork net = newNetwork();
		net.nodes.add(node);
		node.network = net;
		for (GridLink l : node.links) {
			if (l.active()) {
				merge(node.network, l.other(node).network);
			}
		}
	}

	private void deactivate(GridNode node) {
		GridNetwork net = node.network;
		node.network = null;
		markSplit(net);
	}

	private void markSplit(GridNetwork net) {
		if (net != null) {
			net.splitCheck = true;
			net.recompile = true;
		}
	}

	private GridNetwork newNetwork() {
		GridNetwork net = new GridNetwork(nextNetworkId++);
		networks.put(net.id, net);
		return net;
	}

	/** Joins two networks by relabelling the smaller one. */
	private void merge(GridNetwork x, GridNetwork y) {
		if (x == y) {
			x.recompile = true;
			return;
		}
		GridNetwork big = x.nodes.size() >= y.nodes.size() ? x : y;
		GridNetwork small = big == x ? y : x;
		for (GridNode n : small.nodes) {
			if (n.network == small) {
				n.network = big;
				big.nodes.add(n);
			}
		}
		big.splitCheck |= small.splitCheck;
		big.recompile = true;
		networks.remove(small.id);
	}

	/** Splits a marked network into its connected parts; the first part keeps the id. */
	private void splitCheck(GridNetwork net) {
		List<GridNode> members = new ArrayList<>(net.nodes.size());
		for (GridNode n : net.nodes) {
			if (n.network == net) {
				members.add(n);
			}
		}
		members.sort((a, b) -> Long.compare(a.id, b.id));
		int stamp = ++visitStamp;
		boolean first = true;
		ArrayList<GridNode> stack = new ArrayList<>();
		for (GridNode start : members) {
			if (start.visit == stamp) {
				continue;
			}
			GridNetwork target = first ? net : newNetwork();
			ArrayList<GridNode> part = new ArrayList<>();
			start.visit = stamp;
			stack.add(start);
			while (!stack.isEmpty()) {
				GridNode cur = stack.remove(stack.size() - 1);
				cur.network = target;
				part.add(cur);
				for (GridLink l : cur.links) {
					GridNode o = l.other(cur);
					if (l.active() && o.visit != stamp) {
						o.visit = stamp;
						stack.add(o);
					}
				}
			}
			target.nodes = part;
			target.recompile = true;
			target.splitCheck = false;
			first = false;
		}
		if (first) {
			networks.remove(net.id); // no members left
		}
	}

	// ------------------------------------------------------------------ simulation

	/**
	 * Runs one tick of the energy simulation.
	 *
	 * @return the tick report
	 */
	public EnergyTickReport tick() {
		tick++;
		List<EnergyFault> faults = new ArrayList<>();
		List<BreakerEvent> events = new ArrayList<>(pendingEvents);
		pendingEvents.clear();
		List<NetworkReport> reports = new ArrayList<>();

		// 1. Topology: split checks, then recompilation of changed networks only.
		for (GridNetwork net : List.copyOf(networks.values())) {
			if (net.splitCheck) {
				splitCheck(net);
			}
		}
		int rebuilt = 0;
		for (GridNetwork net : networks.values()) {
			if (net.recompile || net.compiled == null) {
				net.nodes.sort((a, b) -> Long.compare(a.id, b.id));
				net.compiled = new CompiledNetwork(net.nodes);
				net.solver = new NetworkSolver(net.compiled, settings);
				net.recompile = false;
				rebuilt++;
			}
		}
		// 2-5. Each network independently, in id order: all are read, then solved, then the results are applied.
		List<GridNetwork> busy = new ArrayList<>();
		int size = 0;
		for (GridNetwork net : networks.values()) {
			CompiledNetwork cn = net.compiled;
			if (cn.producers.length == 0 && cn.consumers.length == 0 && cn.storages.length == 0) {
				for (int b = 0; b < cn.breakers.length; b++) {
					cn.breakers[b].overloadTicks = 0;
					cn.breakers[b].lastLoad = 0;
				}
				continue;
			}
			read(net, faults);
			busy.add(net);
			size += cn.nodes.length;
		}
		if (busy.size() > 1 && size >= parallelFrom) {
			// a solver only sees the numbers of its own network, so several can work at once; the results are the same
			busy.parallelStream().forEach(net -> net.solver.solve());
		} else {
			busy.forEach(net -> net.solver.solve());
		}
		for (GridNetwork net : busy) {
			reports.add(apply(net, faults, events));
		}
		return new EnergyTickReport(tick, reports, faults, events, rebuilt);
	}

	/** Asks a network's devices what they offer and want. */
	private void read(GridNetwork net, List<EnergyFault> faults) {
		CompiledNetwork cn = net.compiled;
		NetworkSolver s = net.solver;
		int p = cn.producers.length;
		int c = cn.consumers.length;
		int k = cn.storages.length;
		long offered = 0;
		long requested = 0;
		long[] request = s.request;

		// 2. Read and validate inputs.
		for (int j = 0; j < p; j++) {
			GridNode node = cn.producers[j];
			s.srcMax[j] = readProducer(node, node.endpoints.producer(), faults);
			offered += s.srcMax[j];
		}
		for (int j = 0; j < c; j++) {
			GridNode node = cn.consumers[j];
			EnergyConsumer consumer = node.endpoints.consumer();
			request[j] = readConsumer(node, consumer, faults);
			requested += request[j];
			s.snkMax[j] = EnergyMath.grossFor(request[j], cn.consumerLoss[j]);
			try {
				s.priority[j] = consumer.priority();
				s.partial[j] = consumer.acceptsPartial();
			} catch (RuntimeException e) {
				faults.add(new EnergyFault(node.id, EnergyFault.Kind.EXCEPTION, 0, 0));
				s.priority[j] = 0;
				s.partial[j] = true;
			}
		}
		for (int j = 0; j < k; j++) {
			GridNode node = cn.storages[j];
			EnergyStorage storage = node.endpoints.storage();
			long charge = 0;
			long discharge = 0;
			try {
				if (storage.enabled()) {
					charge = validate(node.id, storage.chargeLimit(), EnergyUnits.MAX_RATE, faults);
					discharge = validate(node.id, storage.dischargeLimit(), EnergyUnits.MAX_RATE, faults);
				}
			} catch (RuntimeException e) {
				faults.add(new EnergyFault(node.id, EnergyFault.Kind.EXCEPTION, 0, 0));
				charge = 0;
				discharge = 0;
			}
			s.srcMax[p + j] = discharge;
			s.snkMax[c + j] = EnergyMath.grossFor(charge, cn.storageLoss[j]);
		}

		s.offered = offered;
		s.requested = requested;
	}

	/** Gives a solved network's devices their results, and checks them. */
	private NetworkReport apply(GridNetwork net, List<EnergyFault> faults, List<BreakerEvent> events) {
		CompiledNetwork cn = net.compiled;
		NetworkSolver s = net.solver;
		int p = cn.producers.length;
		int c = cn.consumers.length;
		int k = cn.storages.length;
		long[] request = s.request;
		// 4. Apply results.
		long produced = 0;
		long consumed = 0;
		long storageIn = 0;
		long storageOut = 0;
		long losses = 0;
		for (int j = 0; j < p; j++) {
			GridNode node = cn.producers[j];
			long accepted = s.srcFlow[j];
			produced += accepted;
			node.lastProduced = accepted;
			try {
				node.endpoints.producer().onProduced(accepted);
			} catch (RuntimeException e) {
				faults.add(new EnergyFault(node.id, EnergyFault.Kind.EXCEPTION, 0, 0));
			}
		}
		for (int j = 0; j < c; j++) {
			GridNode node = cn.consumers[j];
			long gross = s.snkFlow[j];
			long received = Math.min(request[j], EnergyMath.afterLoss(gross, cn.consumerLoss[j]));
			consumed += received;
			losses += gross - received;
			node.lastReceived = received;
			node.lastRequested = request[j];
			try {
				node.endpoints.consumer().onReceived(received, request[j]);
			} catch (RuntimeException e) {
				faults.add(new EnergyFault(node.id, EnergyFault.Kind.EXCEPTION, 0, 0));
			}
		}
		for (int j = 0; j < k; j++) {
			GridNode node = cn.storages[j];
			long out = s.srcFlow[p + j];
			long gross = s.snkFlow[c + j];
			long in = EnergyMath.afterLoss(gross, cn.storageLoss[j]);
			losses += gross - in;
			long netExchange = in - out; // the storage cannot both charge and discharge; apply the net
			node.lastStorageNet = netExchange;
			try {
				if (netExchange > 0) {
					node.endpoints.storage().charge(netExchange);
				} else if (netExchange < 0) {
					node.endpoints.storage().discharge(-netExchange);
				}
			} catch (RuntimeException e) {
				faults.add(new EnergyFault(node.id, EnergyFault.Kind.EXCEPTION, 0, 0));
			}
			if (netExchange > 0) {
				storageIn += netExchange;
			} else {
				storageOut -= netExchange;
			}
		}
		NetworkReport report = new NetworkReport(net.id, cn.nodes.length, s.routed, s.constrained, s.degraded, s.reused, s.offered, produced,
				s.requested, consumed, storageIn, storageOut, losses);
		// 5. Audit, then breakers.
		if (!report.balanced()) {
			throw new IllegalStateException("energy balance violated: " + report);
		}
		for (int b = 0; b < cn.breakers.length; b++) {
			GridNode breaker = cn.breakers[b];
			long load = s.breakerLoad[b];
			breaker.lastLoad = load;
			if (breaker.breaker.autoTrip() && load >= breaker.breaker.tripThreshold()) {
				if (++breaker.overloadTicks >= breaker.breaker.tripTicks()) {
					trip(breaker);
					events.add(new BreakerEvent(breaker.id, BreakerEvent.Kind.TRIPPED, load));
				}
			} else {
				breaker.overloadTicks = 0;
			}
		}
		return report;
	}

	private long readProducer(GridNode node, EnergyProducer producer, List<EnergyFault> faults) {
		try {
			if (!producer.enabled()) {
				return 0;
			}
			long max = validate(node.id, producer.maxProduction(), EnergyUnits.MAX_RATE, faults);
			return validateAgainst(node.id, producer.offer(), max, faults);
		} catch (RuntimeException e) {
			faults.add(new EnergyFault(node.id, EnergyFault.Kind.EXCEPTION, 0, 0));
			return 0;
		}
	}

	private long readConsumer(GridNode node, EnergyConsumer consumer, List<EnergyFault> faults) {
		try {
			if (!consumer.enabled()) {
				return 0;
			}
			long max = validate(node.id, consumer.maxConsumption(), EnergyUnits.MAX_RATE, faults);
			return validateAgainst(node.id, consumer.request(), max, faults);
		} catch (RuntimeException e) {
			faults.add(new EnergyFault(node.id, EnergyFault.Kind.EXCEPTION, 0, 0));
			return 0;
		}
	}

	private static long validate(long nodeId, long value, long engineLimit, List<EnergyFault> faults) {
		if (value < 0) {
			faults.add(new EnergyFault(nodeId, EnergyFault.Kind.NEGATIVE, value, 0));
			return 0;
		}
		if (value > engineLimit) {
			faults.add(new EnergyFault(nodeId, EnergyFault.Kind.ABOVE_ENGINE_LIMIT, value, engineLimit));
			return engineLimit;
		}
		return value;
	}

	private static long validateAgainst(long nodeId, long value, long max, List<EnergyFault> faults) {
		if (value < 0) {
			faults.add(new EnergyFault(nodeId, EnergyFault.Kind.NEGATIVE, value, 0));
			return 0;
		}
		if (value > max) {
			faults.add(new EnergyFault(nodeId, EnergyFault.Kind.ABOVE_MAXIMUM, value, max));
			return max;
		}
		return value;
	}

	// ------------------------------------------------------------------ queries

	/**
	 * Last-tick status of a node.
	 *
	 * @param id the node
	 * @return the status, or empty if the node does not exist
	 */
	public Optional<NodeStatus> status(long id) {
		GridNode n = nodes.get(id);
		return n == null ? Optional.empty() : Optional.of(status(n));
	}

	private static NodeStatus status(GridNode n) {
		return new NodeStatus(n.id, n.kind, n.active(), n.network == null ? -1 : n.network.id,
				n.lastProduced, n.lastReceived, n.lastRequested, n.lastStorageNet,
				n.kind == NodeKind.BREAKER ? n.lastLoad : -1);
	}

	/** A node to look at every tick without searching for it. */
	public static final class Handle {
		private final GridNode node;

		private Handle(GridNode node) {
			this.node = node;
		}

		/** @return the node's id */
		public long id() {
			return node.id;
		}

		/** @return its last-tick view, or {@code null} once it has left the grid */
		public NodeStatus status() {
			return node.gone ? null : EnergyGrid.status(node);
		}
	}

	/**
	 * A handle to a node, for reading its status often.
	 *
	 * @param id the node
	 * @return the handle, or {@code null} if there is no such node
	 */
	public Handle handle(long id) {
		GridNode n = nodes.get(id);
		return n == null ? null : new Handle(n);
	}

	/**
	 * Network id of a node, as of the last tick's topology processing or later merges.
	 *
	 * @param id the node
	 * @return the network id, or {@code -1} if the node is inactive or unknown
	 */
	public int networkOf(long id) {
		GridNode n = nodes.get(id);
		return n == null || n.network == null ? -1 : n.network.id;
	}

	/**
	 * Number of networks, including those with pending split checks.
	 *
	 * @return the count
	 */
	public int networkCount() {
		return networks.size();
	}

	/**
	 * Number of nodes.
	 *
	 * @return the count
	 */
	public int nodeCount() {
		return nodes.size();
	}

	/**
	 * Ticks run so far.
	 *
	 * @return the tick counter
	 */
	public long ticks() {
		return tick;
	}
}
