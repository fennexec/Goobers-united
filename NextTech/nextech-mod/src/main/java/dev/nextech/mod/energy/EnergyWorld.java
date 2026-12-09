package dev.nextech.mod.energy;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.energy.EnergyConnector;
import dev.nextech.api.energy.EnergyConsumer;
import dev.nextech.api.energy.EnergyProducer;
import dev.nextech.api.energy.EnergyStorage;
import dev.nextech.core.energy.BreakerEvent;
import dev.nextech.core.energy.ConnectResult;
import dev.nextech.core.energy.DeviceEndpoints;
import dev.nextech.core.energy.EnergyGrid;
import dev.nextech.core.energy.EnergyTickReport;
import dev.nextech.core.energy.NetworkReport;
import dev.nextech.core.energy.NodeKind;
import dev.nextech.core.energy.NodeStatus;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.config.NexTechConfig;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.state.DeviceStateSpec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Connects the pure-Java {@link EnergyGrid} (M2) to the running Minecraft server. Exactly one
 * instance exists per server, created together with the {@link DeviceManager}, and it owns the
 * server's only {@code EnergyGrid}. All simulation is server-side; clients only see block-state
 * mirrors ({@link EnergyMirrorHost}) and inspection snapshots.
 *
 * <h2>World-to-graph mapping (docs/POWER_SYSTEM.md §13)</h2>
 * <ul>
 *   <li>An ACTIVE device whose live host exposes {@code nextech:energy_connector} becomes a
 *       CONNECTOR node, or a SWITCH / BREAKER node if the host implements
 *       {@link EnergySwitchHost} / {@link EnergyBreakerHost}.</li>
 *   <li>An ACTIVE device exposing a producer, consumer and/or storage becomes one DEVICE node with
 *       those roles. A host exposing both a connector and endpoints is treated as a device
 *       (devices never relay energy) and a warning is logged.</li>
 *   <li>Two nodes are connected when their blocks are face-adjacent in the same dimension and both
 *       accept that face ({@link EnergyNodeHost#energyFace}). Adjacency is looked up only in this
 *       class's own position index of <b>loaded, active</b> nodes, so the world is never read to
 *       find neighbours and no chunk is ever loaded.</li>
 *   <li>At most one node exists per device id and per block position.</li>
 * </ul>
 *
 * <h2>Tick ordering (all inside {@code END_SERVER_TICK}, see ARCHITECTURE.md §11)</h2>
 * <ol>
 *   <li>LIFECYCLE ({@link DeviceManager#tick()}): hosts are bound or unbound; every change of a
 *       live host is reported to {@link #markDirty} through the device manager's live listener.
 *       Block removal, chunk unload and block-state changes during the vanilla tick also only mark
 *       devices dirty.</li>
 *   <li>TOPOLOGY ({@link #tickTopology()}): stale hosts are detected, switch states are compared
 *       with their hosts, due automatic breaker resets are applied, dirty devices are added, replaced or removed and their six connections
 *       re-checked, switch and breaker states are applied, and storages of devices that are no
 *       longer live are written back and evicted.</li>
 *   <li>POWER ({@link #tickPower()}): {@link EnergyGrid#tick()} (it runs split checks and recompiles
 *       changed networks first), then automatic breaker trips are persisted.</li>
 *   <li>SYNC ({@link #tickSync()}): block-state mirrors are updated for clients.</li>
 * </ol>
 * The grid's topology therefore changes only in the TOPOLOGY phase, and every POWER phase sees
 * the topology of the world at the end of the same tick.
 *
 * <h2>Persistence ownership</h2>
 * <ul>
 *   <li>Topology is never saved; it is rebuilt from loaded hosts.</li>
 *   <li>Storage charge: while a storage device is live, its {@link SimpleEnergyStorage} in this
 *       class's cache is authoritative. It is written to the device state store (keyed by device
 *       UUID) in {@code BEFORE_SAVE} and when the device stops being live (then evicted). While the
 *       device is not live, the store is authoritative.</li>
 *   <li>Breaker trip state: always the device state store (read and written directly).</li>
 *   <li>Switch state: the switch host (NexTech's switch: its block state).</li>
 * </ul>
 *
 * <p>Not thread-safe. Server thread only.
 */
public final class EnergyWorld {
	private static final Direction[] DIRECTIONS = Direction.values();
	private static final int TIMER_WINDOW = 200;

	private final MinecraftServer server;
	private final DeviceManager devices;
	private final EnergyGrid grid;

	private final Map<DeviceId, Node> byId = new HashMap<>();
	private final Map<NodePos, Node> byPos = new HashMap<>();
	private final Map<Long, Node> byGridId = new HashMap<>();
	private final Set<Node> mirrors = new LinkedHashSet<>();
	private final Set<Node> breakers = new LinkedHashSet<>();
	private final Set<Node> switches = new LinkedHashSet<>();
	private final Set<DeviceId> dirty = new HashSet<>();
	private final Map<DeviceId, CachedStorage> storages = new HashMap<>();
	private final Set<DeviceId> warnedRelay = new HashSet<>();

	private EnergyTickReport lastReport = new EnergyTickReport(0, List.of(), List.of(), List.of(), 0);
	private final Map<Integer, NetworkReport> lastNetworks = new HashMap<>();
	private final TickTimer topologyTimer = new TickTimer(TIMER_WINDOW);
	private final TickTimer powerTimer = new TickTimer(TIMER_WINDOW);
	private final TickTimer syncTimer = new TickTimer(TIMER_WINDOW);
	private long faultCount;
	private long lastFaultLog = Long.MIN_VALUE;
	private long automaticTrips;
	private long topologyChanges;

	/** A block position in a dimension. */
	private record NodePos(ResourceKey<Level> dimension, long pos) {
		NodePos relative(Direction d) {
			return new NodePos(dimension, BlockPos.offset(pos, d));
		}
	}

	/** What a host should be in the grid. */
	private record Plan(NodeKind kind, @Nullable EnergyConnector connector, @Nullable DeviceEndpoints endpoints) {
	}

	/** A storage owned by this class while its device is live. */
	private static final class CachedStorage {
		final DeviceStateSpec<EnergyStorageState> spec;
		final SimpleEnergyStorage storage;
		EnergyStorageState saved;

		CachedStorage(DeviceStateSpec<EnergyStorageState> spec, SimpleEnergyStorage storage, EnergyStorageState saved) {
			this.spec = spec;
			this.storage = storage;
			this.saved = saved;
		}
	}

	/** One grid node backed by a loaded, active device host. Read-only outside this class. */
	public static final class Node {
		private final DeviceId id;
		private final ServerLevel level;
		private final BlockPos pos;
		private final NodePos key;
		private final DeviceHostBlockEntity host;
		private final long gridId;
		private final NodeKind kind;
		@Nullable
		private final EnergyConnector connector;
		@Nullable
		private final DeviceEndpoints endpoints;
		private final Node[] links = new Node[DIRECTIONS.length];

		private Node(DeviceId id, ServerLevel level, BlockPos pos, NodePos key, DeviceHostBlockEntity host, long gridId, Plan plan) {
			this.id = id;
			this.level = level;
			this.pos = pos.immutable();
			this.key = key;
			this.host = host;
			this.gridId = gridId;
			this.kind = plan.kind();
			this.connector = plan.connector();
			this.endpoints = plan.endpoints();
		}

		/** @return the device id */
		public DeviceId id() {
			return id;
		}

		/** @return the level of the host */
		public ServerLevel level() {
			return level;
		}

		/** @return the block position */
		public BlockPos pos() {
			return pos;
		}

		/** @return the live host */
		public DeviceHostBlockEntity host() {
			return host;
		}

		/** @return the node id inside the {@link EnergyGrid} */
		public long gridId() {
			return gridId;
		}

		/** @return the node kind */
		public NodeKind kind() {
			return kind;
		}

		/** @return the connector (connectors, switches, breakers), or empty for devices */
		public Optional<EnergyConnector> connector() {
			return Optional.ofNullable(connector);
		}

		/** @return the endpoints (devices), or empty for connectors */
		public Optional<DeviceEndpoints> endpoints() {
			return Optional.ofNullable(endpoints);
		}

		/**
		 * Returns the neighbour connected through a face.
		 *
		 * @param face the face
		 * @return the neighbour node, or empty if that face has no connection
		 */
		public Optional<Node> link(Direction face) {
			return Optional.ofNullable(links[face.ordinal()]);
		}
	}

	/** Outcome of a breaker action. */
	public enum ActionResult {
		/** Applied; the grid follows in the next TOPOLOGY phase. */
		DONE,
		/** The breaker was already in the requested state. */
		UNCHANGED,
		/** There is no loaded, active breaker node for that device. */
		NOT_A_BREAKER
	}

	/**
	 * Creates the energy world.
	 *
	 * @param server  the server
	 * @param devices the device manager of the same server
	 */
	public EnergyWorld(MinecraftServer server, DeviceManager devices) {
		this(server, devices, new EnergyGrid());
	}

	EnergyWorld(MinecraftServer server, DeviceManager devices, EnergyGrid grid) {
		this.server = server;
		this.devices = devices;
		this.grid = grid;
		devices.addLiveListener(this::markDirty);
	}

	// ------------------------------------------------------------------ inputs

	/**
	 * Schedules a device for re-evaluation in the next TOPOLOGY phase: it may join, leave or be
	 * rebuilt in the grid, its six connections are re-checked, and its switch or breaker state is
	 * re-applied. Safe to call from any server-thread callback; it only records the id.
	 *
	 * @param id the device
	 */
	public void markDirty(DeviceId id) {
		dirty.add(id);
	}

	/**
	 * Returns the persistent storage of a storage device, creating it on first use from the device
	 * state store. Hosts call this while building their capabilities. The same object is returned
	 * for as long as the device stays live, so rebinding never duplicates or resets its energy.
	 *
	 * @param id      the device
	 * @param spec    the storage state spec of the device type
	 * @param factory creates an empty storage with the type's capacity and rates
	 * @return the storage
	 */
	public SimpleEnergyStorage storage(DeviceId id, DeviceStateSpec<EnergyStorageState> spec, Supplier<SimpleEnergyStorage> factory) {
		CachedStorage cached = storages.get(id);
		if (cached != null && cached.spec.deviceType().equals(spec.deviceType())) {
			return cached.storage;
		}
		if (cached != null) {
			NexTechLog.ENERGY.warn("Storage of {} was cached as {} but is now requested as {}; reloading it", id,
					cached.spec.deviceType(), spec.deviceType());
			flush(id, cached);
		}
		SimpleEnergyStorage storage = factory.get();
		EnergyStorageState state = devices.states().get(id, spec);
		state.applyTo(storage, "Storage " + id);
		storages.put(id, new CachedStorage(spec, storage, EnergyStorageState.of(storage)));
		return storage;
	}

	/**
	 * Trips a breaker by hand (player or command). The trip is persisted at once and the grid
	 * follows in the next TOPOLOGY phase, so it takes effect before this tick's POWER phase when
	 * called during the vanilla tick.
	 *
	 * @param id the breaker device
	 * @return the outcome
	 */
	public ActionResult tripBreaker(DeviceId id) {
		Node node = byId.get(id);
		if (node == null || node.kind != NodeKind.BREAKER) {
			return ActionResult.NOT_A_BREAKER;
		}
		if (breakerState(node).tripped()) {
			return ActionResult.UNCHANGED;
		}
		putBreakerState(node, BreakerState.manual(gameTime()));
		NexTechLog.ENERGY.info("Breaker {} at {} tripped manually", id, node.pos.toShortString());
		dirty.add(id);
		return ActionResult.DONE;
	}

	/**
	 * Resets (closes) a tripped breaker (player or command). Persisted at once, applied in the next
	 * TOPOLOGY phase.
	 *
	 * @param id the breaker device
	 * @return the outcome
	 */
	public ActionResult resetBreaker(DeviceId id) {
		Node node = byId.get(id);
		if (node == null || node.kind != NodeKind.BREAKER) {
			return ActionResult.NOT_A_BREAKER;
		}
		if (!breakerState(node).tripped()) {
			return ActionResult.UNCHANGED;
		}
		putBreakerState(node, BreakerState.CLOSED);
		NexTechLog.ENERGY.info("Breaker {} at {} reset", id, node.pos.toShortString());
		dirty.add(id);
		return ActionResult.DONE;
	}

	// ------------------------------------------------------------------ TOPOLOGY phase

	/** TOPOLOGY phase: applies all pending world changes to the grid. */
	public void tickTopology() {
		long start = System.nanoTime();
		// 1. Hosts removed without any notification (block replaced with flag 256, chunk dropped
		//    without an unload event): a removed block entity is flagged by vanilla at once.
		for (Node n : byId.values()) {
			if (n.host.isRemoved()) {
				dirty.add(n.id);
			}
		}
		// 2. Switch states changed by any means (player, command, /setblock, structure): the host owns
		//    the state, so compare it with the grid. Only switch nodes are visited.
		for (Node s : switches) {
			if (!dirty.contains(s.id) && ((EnergySwitchHost) s.host).switchClosed() != grid.status(s.gridId).map(NodeStatus::active).orElse(false)) {
				dirty.add(s.id);
			}
		}
		// 3. Due automatic resets (deterministic: game time since the trip).
		int autoReset = NexTechConfig.get(NexTechConfig.BREAKER_AUTO_RESET_TICKS);
		if (autoReset > 0 && !breakers.isEmpty()) {
			long now = gameTime();
			for (Node b : breakers) {
				BreakerState state = breakerState(b);
				if (state.autoResetDue(now, autoReset)) {
					putBreakerState(b, BreakerState.CLOSED);
					NexTechLog.ENERGY.info("Breaker {} at {} reset automatically after {} ticks", b.id, b.pos.toShortString(), now - state.trippedAt());
					dirty.add(b.id);
				}
			}
		}
		// 4. Dirty devices, in id order (deterministic node ids).
		if (!dirty.isEmpty()) {
			List<DeviceId> ids = new ArrayList<>(dirty);
			dirty.clear();
			Collections.sort(ids);
			for (DeviceId id : ids) {
				refresh(id);
			}
			for (DeviceId id : ids) {
				CachedStorage cached = storages.get(id);
				if (cached != null && liveEnergyHost(id).isEmpty()) {
					flush(id, cached);
					storages.remove(id);
				}
			}
		}
		topologyTimer.record(System.nanoTime() - start);
	}

	private Optional<DeviceHostBlockEntity> liveEnergyHost(DeviceId id) {
		return devices.liveHost(id).filter(h -> !h.isRemoved() && h.getLevel() instanceof ServerLevel);
	}

	private void refresh(DeviceId id) {
		Node node = byId.get(id);
		DeviceHostBlockEntity host = liveEnergyHost(id).orElse(null);
		Plan plan = host == null ? null : plan(id, host);
		if (node != null && (plan == null || !matches(node, host, plan))) {
			remove(node);
			node = null;
		}
		if (plan != null && node == null) {
			node = add(id, host, plan);
		}
		if (node != null) {
			applyState(node);
			updateLinks(node);
		}
	}

	private Plan plan(DeviceId id, DeviceHostBlockEntity host) {
		CapabilityContainer caps = host.capabilities();
		EnergyConnector connector = caps.get(NexTechCapabilities.ENERGY_CONNECTOR).orElse(null);
		EnergyProducer producer = caps.get(NexTechCapabilities.ENERGY_PRODUCER).orElse(null);
		EnergyConsumer consumer = caps.get(NexTechCapabilities.ENERGY_CONSUMER).orElse(null);
		EnergyStorage storage = caps.get(NexTechCapabilities.ENERGY_STORAGE).orElse(null);
		boolean endpoint = producer != null || consumer != null || storage != null;
		if (endpoint) {
			if (connector != null && warnedRelay.add(id)) {
				NexTechLog.ENERGY.warn("Device {} ({}) exposes a connector and energy endpoints; it joins as a device and does not relay energy",
						id, host.deviceType().id());
			}
			return new Plan(NodeKind.DEVICE, null, new DeviceEndpoints(producer, consumer, storage));
		}
		if (connector == null) {
			return null;
		}
		NodeKind kind = host instanceof EnergyBreakerHost ? NodeKind.BREAKER
				: host instanceof EnergySwitchHost ? NodeKind.SWITCH : NodeKind.CONNECTOR;
		return new Plan(kind, connector, null);
	}

	private static boolean matches(Node node, DeviceHostBlockEntity host, Plan plan) {
		if (node.host != host || node.kind != plan.kind() || node.connector != plan.connector()) {
			return false;
		}
		if (node.endpoints == null || plan.endpoints() == null) {
			return node.endpoints == plan.endpoints();
		}
		return node.endpoints.producer() == plan.endpoints().producer()
				&& node.endpoints.consumer() == plan.endpoints().consumer()
				&& node.endpoints.storage() == plan.endpoints().storage();
	}

	@Nullable
	private Node add(DeviceId id, DeviceHostBlockEntity host, Plan plan) {
		ServerLevel level = (ServerLevel) host.getLevel();
		BlockPos pos = host.getBlockPos();
		NodePos key = new NodePos(level.dimension(), pos.asLong());
		Node stale = byPos.get(key);
		if (stale != null) {
			NexTechLog.ENERGY.warn("Replacing stale energy node of {} at {} with device {}", stale.id, pos.toShortString(), id);
			remove(stale);
		}
		long gridId;
		try {
			gridId = switch (plan.kind()) {
				case CONNECTOR -> grid.addConnector(plan.connector());
				case SWITCH -> grid.addSwitch(plan.connector(), ((EnergySwitchHost) host).switchClosed());
				case BREAKER -> grid.addBreaker(plan.connector(), ((EnergyBreakerHost) host).breakerSettings());
				case DEVICE -> grid.addDevice(plan.endpoints());
			};
		} catch (RuntimeException e) {
			NexTechLog.ENERGY.error("Device {} ({}) at {} cannot join the energy grid: {}", id, host.deviceType().id(), pos.toShortString(),
					e.toString());
			return null;
		}
		Node node = new Node(id, level, pos, key, host, gridId, plan);
		byId.put(id, node);
		byPos.put(key, node);
		byGridId.put(gridId, node);
		if (host instanceof EnergyMirrorHost) {
			mirrors.add(node);
		}
		if (node.kind == NodeKind.BREAKER) {
			breakers.add(node);
		}
		if (node.kind == NodeKind.SWITCH) {
			switches.add(node);
		}
		topologyChanges++;
		return node;
	}

	private void remove(Node node) {
		grid.removeNode(node.gridId);
		for (Direction d : DIRECTIONS) {
			Node other = node.links[d.ordinal()];
			if (other != null) {
				other.links[d.getOpposite().ordinal()] = null;
				node.links[d.ordinal()] = null;
			}
		}
		byId.remove(node.id, node);
		byPos.remove(node.key, node);
		byGridId.remove(node.gridId, node);
		mirrors.remove(node);
		breakers.remove(node);
		switches.remove(node);
		topologyChanges++;
	}

	private void applyState(Node node) {
		if (node.kind == NodeKind.SWITCH) {
			grid.setSwitch(node.gridId, ((EnergySwitchHost) node.host).switchClosed());
		} else if (node.kind == NodeKind.BREAKER) {
			boolean tripped = breakerState(node).tripped();
			boolean open = !grid.status(node.gridId).map(NodeStatus::active).orElse(true);
			if (tripped && !open) {
				grid.tripBreaker(node.gridId);
			} else if (!tripped && open) {
				grid.resetBreaker(node.gridId);
			}
		}
	}

	private void updateLinks(Node node) {
		for (Direction d : DIRECTIONS) {
			int i = d.ordinal();
			int o = d.getOpposite().ordinal();
			Node neighbour = byPos.get(node.key.relative(d));
			boolean want = neighbour != null && face(node, d) && face(neighbour, d.getOpposite());
			Node current = node.links[i];
			if (current != null && (current != neighbour || !want)) {
				grid.disconnect(node.gridId, current.gridId);
				current.links[o] = null;
				node.links[i] = null;
				topologyChanges++;
			}
			if (want && node.links[i] == null) {
				ConnectResult result = grid.connect(node.gridId, neighbour.gridId);
				if (result == ConnectResult.CONNECTED || result == ConnectResult.ALREADY_CONNECTED) {
					node.links[i] = neighbour;
					neighbour.links[o] = node;
					topologyChanges++;
				}
			}
		}
	}

	private static boolean face(Node node, Direction d) {
		if (!(node.host instanceof EnergyNodeHost h)) {
			return true;
		}
		try {
			return h.energyFace(d);
		} catch (RuntimeException e) {
			NexTechLog.ENERGY.error("Energy face query of {} failed; treating face {} as closed", node.id, d, e);
			return false;
		}
	}

	private void flush(DeviceId id, CachedStorage cached) {
		Optional<DeviceInfo> record = devices.find(id);
		if (record.isEmpty()) {
			return; // removed: its state was deleted with it and must not be written back
		}
		EnergyStorageState state = EnergyStorageState.of(cached.storage);
		if (!state.equals(cached.saved)) {
			devices.states().put(id, cached.spec, state);
			cached.saved = state;
		}
	}

	/**
	 * Writes every cached storage back to the device state store. Called from
	 * {@code ServerLifecycleEvents.BEFORE_SAVE}, before vanilla writes the saved data.
	 */
	public void flushAll() {
		List<DeviceId> gone = new ArrayList<>();
		for (Map.Entry<DeviceId, CachedStorage> e : storages.entrySet()) {
			if (devices.find(e.getKey()).isEmpty()) {
				gone.add(e.getKey());
			} else {
				flush(e.getKey(), e.getValue());
			}
		}
		gone.forEach(storages::remove);
	}

	// ------------------------------------------------------------------ POWER phase

	/** POWER phase: runs one engine tick and persists automatic breaker trips. */
	public void tickPower() {
		long start = System.nanoTime();
		try {
			EnergyTickReport report = grid.tick();
			lastReport = report;
			lastNetworks.clear();
			for (NetworkReport n : report.networks()) {
				lastNetworks.put(n.networkId(), n);
			}
			for (BreakerEvent event : report.breakers()) {
				// Manual trips and resets were requested through this class and are already persisted.
				if (event.kind() != BreakerEvent.Kind.TRIPPED) {
					continue;
				}
				Node node = byGridId.get(event.nodeId());
				if (node == null) {
					continue;
				}
				automaticTrips++;
				putBreakerState(node, BreakerState.overload(gameTime(), event.load()));
				NexTechLog.ENERGY.info("Breaker {} at {} tripped: load {} FE/t >= {} FE/t for {} ticks", node.id, node.pos.toShortString(),
						event.load(), ((EnergyBreakerHost) node.host).breakerSettings().tripThreshold(),
						((EnergyBreakerHost) node.host).breakerSettings().tripTicks());
			}
			if (!report.faults().isEmpty()) {
				faultCount += report.faults().size();
				long now = gameTime();
				if (now - lastFaultLog >= 1200) {
					lastFaultLog = now;
					NexTechLog.ENERGY.warn("Energy endpoints reported {} invalid value(s) this tick (first: {}); further reports suppressed for 60 s",
							report.faults().size(), report.faults().getFirst());
				}
			}
		} finally {
			powerTimer.record(System.nanoTime() - start);
		}
	}

	// ------------------------------------------------------------------ SYNC phase

	/** SYNC phase: writes block-state mirrors that changed (vanilla sends them to clients). */
	public void tickSync() {
		long start = System.nanoTime();
		for (Node n : mirrors) {
			if (n.host.isRemoved()) {
				continue;
			}
			Optional<NodeStatus> status = grid.status(n.gridId);
			if (status.isEmpty()) {
				continue;
			}
			BlockState current = n.host.getBlockState();
			BlockState wanted;
			try {
				wanted = ((EnergyMirrorHost) n.host).mirror(current, status.get(), this);
			} catch (RuntimeException e) {
				NexTechLog.ENERGY.error("Block-state mirror of {} failed", n.id, e);
				continue;
			}
			if (wanted != current && n.level.getChunkSource().getChunkNow(n.pos.getX() >> 4, n.pos.getZ() >> 4) != null
					&& n.level.getBlockState(n.pos) == current) {
				n.level.setBlock(n.pos, wanted, Block.UPDATE_CLIENTS);
			}
		}
		syncTimer.record(System.nanoTime() - start);
	}

	// ------------------------------------------------------------------ breaker state

	/**
	 * Returns the persisted trip state of a breaker node.
	 *
	 * @param node a breaker node
	 * @return its state
	 */
	public BreakerState breakerState(Node node) {
		return devices.states().get(node.id, ((EnergyBreakerHost) node.host).breakerStateSpec());
	}

	/**
	 * Returns the persisted trip state of a breaker device, whether or not it is loaded.
	 *
	 * @param id   the device
	 * @param spec the breaker state spec of its type
	 * @return the state
	 */
	public BreakerState breakerState(DeviceId id, DeviceStateSpec<BreakerState> spec) {
		return devices.states().get(id, spec);
	}

	private void putBreakerState(Node node, BreakerState state) {
		devices.states().put(node.id, ((EnergyBreakerHost) node.host).breakerStateSpec(), state);
	}

	private long gameTime() {
		return server.overworld().getGameTime();
	}

	// ------------------------------------------------------------------ queries (commands, tests)

	/**
	 * Returns the node at a block, if a loaded, active energy device is there.
	 *
	 * @param level the level
	 * @param pos   the position
	 * @return the node
	 */
	public Optional<Node> nodeAt(ServerLevel level, BlockPos pos) {
		return Optional.ofNullable(byPos.get(new NodePos(level.dimension(), pos.asLong())));
	}

	/**
	 * Returns the node of a device.
	 *
	 * @param id the device
	 * @return the node, or empty if the device is not in the grid
	 */
	public Optional<Node> node(DeviceId id) {
		return Optional.ofNullable(byId.get(id));
	}

	/**
	 * Returns the last-tick status of a node.
	 *
	 * @param node the node
	 * @return the status
	 */
	public NodeStatus status(Node node) {
		return grid.status(node.gridId).orElseThrow(() -> new IllegalStateException("grid lost node " + node.gridId));
	}

	/**
	 * Returns the balance of a network in the last tick.
	 *
	 * @param networkId the network
	 * @return the report, or empty if the network had no endpoints or did not exist in the last tick
	 */
	public Optional<NetworkReport> networkReport(int networkId) {
		return Optional.ofNullable(lastNetworks.get(networkId));
	}

	/**
	 * Returns the members of a network (debug use; walks all nodes).
	 *
	 * @param networkId the network
	 * @return its nodes, ordered by grid node id
	 */
	public List<Node> members(int networkId) {
		List<Node> result = new ArrayList<>();
		for (Node n : byId.values()) {
			if (grid.networkOf(n.gridId) == networkId) {
				result.add(n);
			}
		}
		result.sort((a, b) -> Long.compare(a.gridId, b.gridId));
		return result;
	}

	/**
	 * Returns the network id of a node.
	 *
	 * @param node the node
	 * @return the network id, or {@code -1} for an open switch or tripped breaker
	 */
	public int networkOf(Node node) {
		return grid.networkOf(node.gridId);
	}

	/** @return all nodes (unordered, unmodifiable) */
	public Collection<Node> nodes() {
		return Collections.unmodifiableCollection(byId.values());
	}

	/** @return the last tick report */
	public EnergyTickReport lastReport() {
		return lastReport;
	}

	/** @return number of nodes in the grid */
	public int nodeCount() {
		return grid.nodeCount();
	}

	/** @return number of networks (including those awaiting a split check) */
	public int networkCount() {
		return grid.networkCount();
	}

	/** @return number of devices waiting for the next TOPOLOGY phase */
	public int pendingCount() {
		return dirty.size();
	}

	/** @return number of storages held in memory */
	public int cachedStorageCount() {
		return storages.size();
	}

	/** @return endpoint faults reported since the server started */
	public long faultCount() {
		return faultCount;
	}

	/** @return automatic breaker trips since the server started */
	public long automaticTrips() {
		return automaticTrips;
	}

	/** @return node and connection changes since the server started */
	public long topologyChanges() {
		return topologyChanges;
	}

	/** @return TOPOLOGY phase timing */
	public TickTimer topologyTimer() {
		return topologyTimer;
	}

	/** @return POWER phase timing */
	public TickTimer powerTimer() {
		return powerTimer;
	}

	/** @return SYNC phase timing */
	public TickTimer syncTimer() {
		return syncTimer;
	}

	/**
	 * Checks the integration invariants without changing anything. Devices still waiting for the
	 * next TOPOLOGY phase are skipped. Used by {@code /nextech energy verify} and the tests.
	 *
	 * @return the problems found, empty if everything is consistent
	 */
	public List<String> verify() {
		List<String> problems = new ArrayList<>();
		if (byId.size() != byPos.size() || byId.size() != byGridId.size() || byId.size() != grid.nodeCount()) {
			problems.add("index sizes differ: ids " + byId.size() + ", positions " + byPos.size() + ", grid ids " + byGridId.size()
					+ ", grid nodes " + grid.nodeCount());
		}
		for (Node n : byId.values()) {
			if (dirty.contains(n.id)) {
				continue;
			}
			if (byPos.get(n.key) != n || byGridId.get(n.gridId) != n) {
				problems.add(n.id + ": index mismatch");
			}
			if (grid.status(n.gridId).isEmpty()) {
				problems.add(n.id + ": missing from the grid");
			}
			if (n.host.isRemoved() || liveEnergyHost(n.id).orElse(null) != n.host) {
				problems.add(n.id + ": host is not the live host of an ACTIVE device");
			}
			if (n.level.getChunkSource().getChunkNow(n.pos.getX() >> 4, n.pos.getZ() >> 4) == null) {
				problems.add(n.id + ": node in an unloaded chunk at " + n.pos.toShortString());
			}
			for (Direction d : DIRECTIONS) {
				Node link = n.links[d.ordinal()];
				Node neighbour = byPos.get(n.key.relative(d));
				if (link != null && (link != neighbour || link.links[d.getOpposite().ordinal()] != n)) {
					problems.add(n.id + ": stale or one-sided link " + d.getSerializedName());
				}
				if (link == null && neighbour != null && !dirty.contains(neighbour.id) && face(n, d) && face(neighbour, d.getOpposite())
						&& compatible(n, neighbour)) {
					problems.add(n.id + ": missing link " + d.getSerializedName() + " to " + neighbour.id);
				}
			}
			if (n.endpoints != null && n.endpoints.storage() instanceof SimpleEnergyStorage s) {
				CachedStorage cached = storages.get(n.id);
				if (cached == null || cached.storage != s) {
					problems.add(n.id + ": storage is not the cached storage of its device");
				}
			}
		}
		for (DeviceId id : storages.keySet()) {
			if (!dirty.contains(id) && liveEnergyHost(id).isEmpty()) {
				problems.add(id + ": storage cached for a device that is not live");
			}
		}
		for (DeviceInfo info : devices.all()) {
			if (info.status() != DeviceStatus.ACTIVE || dirty.contains(info.id()) || byId.containsKey(info.id())) {
				continue;
			}
			liveEnergyHost(info.id()).filter(h -> plan(info.id(), h) != null)
					.ifPresent(h -> problems.add(info.id() + ": live energy host has no node"));
		}
		return problems;
	}

	private static boolean compatible(Node a, Node b) {
		return a.connector == null || b.connector == null
				|| (a.connector.canConnect(b.connector) && b.connector.canConnect(a.connector));
	}

	/**
	 * Counts loaded, ACTIVE devices that should be in the grid (tests and verification).
	 *
	 * @return the number of live energy hosts
	 */
	public int liveEnergyHostCount() {
		int count = 0;
		for (DeviceInfo info : devices.all()) {
			if (info.status() == DeviceStatus.ACTIVE && liveEnergyHost(info.id()).filter(h -> plan(info.id(), h) != null).isPresent()) {
				count++;
			}
		}
		return count;
	}

	/** Rolling timing of one phase, in nanoseconds. */
	public static final class TickTimer {
		private final long[] samples;
		private int next;
		private int size;
		private long max;
		private long last;

		TickTimer(int window) {
			this.samples = new long[window];
		}

		void record(long nanos) {
			samples[next] = nanos;
			next = (next + 1) % samples.length;
			size = Math.min(size + 1, samples.length);
			max = Math.max(max, nanos);
			last = nanos;
		}

		/** @return mean over the window, µs */
		public double meanMicros() {
			if (size == 0) {
				return 0;
			}
			long sum = 0;
			for (int i = 0; i < size; i++) {
				sum += samples[i];
			}
			return sum / 1000.0 / size;
		}

		/** @return maximum over the window, µs */
		public double windowMaxMicros() {
			long m = 0;
			for (int i = 0; i < size; i++) {
				m = Math.max(m, samples[i]);
			}
			return m / 1000.0;
		}

		/** @return maximum since the server started, µs */
		public double maxMicros() {
			return max / 1000.0;
		}

		/** @return the last sample, µs */
		public double lastMicros() {
			return last / 1000.0;
		}
	}
}
