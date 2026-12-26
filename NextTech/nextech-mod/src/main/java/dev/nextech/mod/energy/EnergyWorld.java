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
import dev.nextech.core.network.cable.CableCell;
import dev.nextech.core.network.cable.CableFace;
import dev.nextech.core.network.cable.CableLayer;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.core.energy.BreakerEvent;
import dev.nextech.core.energy.ConnectResult;
import dev.nextech.core.energy.DeviceEndpoints;
import dev.nextech.core.energy.EnergyGrid;
import dev.nextech.core.energy.EnergyTickReport;
import dev.nextech.core.energy.BreakerSettings;
import dev.nextech.core.energy.NetworkReport;
import dev.nextech.core.energy.NodeKind;
import dev.nextech.core.energy.NodeStatus;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.core.energy.StorageBank;
import dev.nextech.core.energy.StorageBankFamily;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.cable.CableTypes;
import dev.nextech.mod.content.energy.CableBlock;
import dev.nextech.mod.content.energy.CableBlockEntity;
import dev.nextech.mod.content.energy.CableTier;
import dev.nextech.mod.content.energy.GeneratorBlock;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.SolarPanelBlockEntity;
import dev.nextech.mod.content.energy.GeneratorGroup;
import dev.nextech.mod.content.energy.GeneratorPart;
import dev.nextech.mod.content.energy.RedstoneControl;
import dev.nextech.mod.network.NetworkWorld;
import dev.nextech.mod.config.NexTechConfig;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.state.DeviceStateSpec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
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
 *   <li>A hidden energy cable cell (docs/POWER_SYSTEM.md §13.9) is a CONNECTOR node without a device.
 *       It accepts only the faces of its link mask.</li>
 *   <li>Two nodes are connected when their blocks are face-adjacent in the same dimension and both
 *       accept that face ({@link EnergyNodeHost#energyFace}). Adjacency is looked up only in this
 *       class's own position index of <b>loaded, active</b> nodes, so the world is never read to
 *       find neighbours and no chunk is ever loaded.</li>
 *   <li>At most one node exists per device id and per block position: a device placed where a cable
 *       cell lies takes its place (and its connections).</li>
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
	/** Hosts that are asked for their block state only now and then: those that are due. */
	private final Set<Node> mirrorsDue = new LinkedHashSet<>();
	/** The node whose block state is being asked for. */
	@Nullable
	private Node mirrored;
	/** Solar panels by the tick of the second in which they look at the sky, and those that have not looked yet. */
	private final List<Set<Node>> suns = java.util.stream.IntStream.range(0, SolarPanelBlockEntity.INTERVAL).<Set<Node>>mapToObj(i -> new LinkedHashSet<>()).toList();
	private final Set<Node> newSuns = new LinkedHashSet<>();
	private final Set<Node> breakers = new LinkedHashSet<>();
	private final Set<Node> switches = new LinkedHashSet<>();
	private final Set<DeviceId> dirty = new HashSet<>();
	private final Map<DeviceId, CachedStorage> storages = new HashMap<>();
	private final Set<DeviceId> warnedRelay = new HashSet<>();
	/** Battery cells (any key), for the per-tick ownership check. */
	private final Set<Node> batteries = new LinkedHashSet<>();
	/** Derived groups (docs/BATTERY_BANKS.md §2, §5, §7). */
	private final BatteryBanks banks = new BatteryBanks();
	/** Grid nodes of banks, by grid node id. */
	private final Map<Long, BankNode> banksByGrid = new HashMap<>();
	/** Grid nodes of banks, by bank serial. */
	private final Map<Integer, BankNode> banksBySerial = new HashMap<>();
	/** Member visits allowed per tick for group walks (§7.3). */
	private int bankWorkBudget = BatteryBanks.WORK_BUDGET;
	private int lastBankVisits;
	private int maxBankVisits;
	private long bankWalkTicks;
	/** References to each grid edge: one per face link between two distinct grid nodes (§7.1 contact map). */
	private final Map<Edge, Integer> edgeRefs = new HashMap<>();
	private final BatteryBanks.Cells cells = new BatteryBanks.Cells() {
		@Override
		public BatteryBanks.Key key(DeviceId id) {
			Node n = byId.get(id);
			return n == null ? null : n.groupKey;
		}

		@Override
		public Collection<DeviceId> neighbours(DeviceId id) {
			Node n = byId.get(id);
			return n == null ? List.of() : batteryNeighbours(n);
		}
	};

	/** A grid edge, lower node id first. */
	private record Edge(long a, long b) {
		static Edge of(long x, long y) {
			return x < y ? new Edge(x, y) : new Edge(y, x);
		}
	}

	/** A bank's grid node and its {@link StorageBank}. */
	private record BankNode(BatteryBanks.Bank bank, long gridId, StorageBank storage, List<Node> members) {
	}

	/** A twin or quad generator's grid node, its cells and what they had in common when it was made. */
	private record GeneratorNode(GeneratorGroup group, long gridId, List<Node> members, Direction facing, BatteryBanks.Key owner) {
	}

	/** Loaded generators, for the per-tick check of the bigger ones. */
	private final Set<Node> generators = new LinkedHashSet<>();
	/** Twin and quad generators, by grid node id. */
	private final Map<Long, GeneratorNode> generatorsByGrid = new HashMap<>();
	/** Generators that may become part of a bigger one: just placed, or left over when one was taken apart. */
	private final Set<DeviceId> buildable = new java.util.TreeSet<>();

	/** Cable blocks of older worlds turned into hidden cells per tick (§13.9); the rest work as blocks until then. */
	private static final int CONVERSIONS_PER_TICK = 256;
	/** Nodes of hidden cable cells, by chunk. */
	private final Map<ChunkRef, Map<NodePos, Node>> wires = new HashMap<>();
	private int wireCount;
	private final Set<NodePos> dirtyWires = new LinkedHashSet<>();
	private final Set<ChunkRef> dirtyWireChunks = new LinkedHashSet<>();
	/** Devices registered since the last TOPOLOGY phase: they join the cables beside them. */
	private final Set<DeviceId> placed = new HashSet<>();
	private final Set<DeviceId> oldCables = new LinkedHashSet<>();
	private final Set<ChunkRef> warnedConversion = new HashSet<>();
	private long convertedCables;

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

	/** A chunk in a dimension. */
	private record ChunkRef(ResourceKey<Level> dimension, long pos) {
		static ChunkRef of(NodePos p) {
			return new ChunkRef(p.dimension(), ChunkPos.asLong(BlockPos.getX(p.pos()) >> 4, BlockPos.getZ(p.pos()) >> 4));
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
		/** Where the device was when its storage was created (for the removal-without-drop log), or null. */
		final dev.nextech.api.device.DeviceLocation location;

		CachedStorage(DeviceStateSpec<EnergyStorageState> spec, SimpleEnergyStorage storage, EnergyStorageState saved,
					  dev.nextech.api.device.DeviceLocation location) {
			this.spec = spec;
			this.storage = storage;
			this.saved = saved;
			this.location = location;
		}
	}

	/** One grid node: a loaded, active device host, or a hidden cable cell. Read-only outside this class. */
	public static final class Node {
		private final DeviceId id;
		private final ServerLevel level;
		private final BlockPos pos;
		private final NodePos key;
		@Nullable
		private final DeviceHostBlockEntity host;
		/** A hidden cable cell's tier, {@code null} for devices, and the faces it links through. */
		@Nullable
		private final CableLayer wire;
		private int mask;
		/** The grid node: its own, or its bank's while it is a bank member (§2). */
		private long gridId;
		/** Its grid node, once it was looked for; of another id after it changed. */
		@Nullable
		private EnergyGrid.Handle handle;
		private final NodeKind kind;
		/** A battery cell's grouping key; {@code null} for other devices and for cells that may not group. */
		@Nullable
		private BatteryBanks.Key groupKey;
		/** Whether this node is a battery cell (whatever its key). */
		private boolean battery;
		/** Faces joined to a member of the same bank, one bit per {@link Direction} ordinal (display only). */
		private int joined;
		/** The cell's layer in its bank (0 at the bottom) and the bank's layers (display only). */
		private int row;
		private int height = 1;
		@Nullable
		private final EnergyConnector connector;
		@Nullable
		private final DeviceEndpoints endpoints;
		private final Node[] links = new Node[DIRECTIONS.length];
		/** SWITCH: the closed state last applied to the grid (a change of it is a switch transition). */
		private boolean closed;

		private Node(DeviceId id, ServerLevel level, BlockPos pos, NodePos key, DeviceHostBlockEntity host, long gridId, Plan plan) {
			this.id = id;
			this.level = level;
			this.pos = pos.immutable();
			this.key = key;
			this.host = host;
			this.wire = null;
			this.gridId = gridId;
			this.kind = plan.kind();
			this.connector = plan.connector();
			this.endpoints = plan.endpoints();
		}

		private Node(ServerLevel level, NodePos key, CableLayer wire, EnergyConnector connector, long gridId) {
			// a name-based id: it names the cell in reports and is never a device's (those are random)
			this.id = new DeviceId(java.util.UUID.nameUUIDFromBytes((key.dimension().location() + " " + key.pos() + " " + wire)
					.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
			this.level = level;
			this.pos = BlockPos.of(key.pos());
			this.key = key;
			this.host = null;
			this.wire = wire;
			this.gridId = gridId;
			this.kind = NodeKind.CONNECTOR;
			this.connector = connector;
			this.endpoints = null;
		}

		/** @return whether this is a hidden cable cell (it has no device and no host) */
		public boolean hiddenCable() {
			return wire != null;
		}

		/**
		 * Whether the node could connect through a face.
		 *
		 * @param face the face
		 * @return {@code true} for devices; for a hidden cable cell, whether it links that way
		 */
		public boolean reaches(Direction face) {
			return wire == null || CableCell.has(mask, CableFace.of(face.ordinal()));
		}

		/** @return the device id (for a hidden cable cell, an id that no device has) */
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

		/** @return the live host, or {@code null} for a hidden cable cell */
		@Nullable
		public DeviceHostBlockEntity host() {
			return host;
		}

		/** @return the node id inside the {@link EnergyGrid}: the bank's while this cell is a bank member */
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
	 * A device was registered for the first time (placed): it joins the hidden cables beside it in the
	 * next TOPOLOGY phase. Loading a device again never adds a connection.
	 *
	 * @param id the device
	 */
	public void devicePlaced(DeviceId id) {
		placed.add(id);
	}

	/**
	 * A hidden energy cable cell was laid, changed or removed.
	 *
	 * @param level the level
	 * @param pos   its position
	 */
	public void cableChanged(ServerLevel level, BlockPos pos) {
		dirtyWires.add(new NodePos(level.dimension(), pos.asLong()));
	}

	/**
	 * A chunk with cable data became accessible, or a chunk left the loaded world: its hidden cables
	 * join or leave the grid in the next TOPOLOGY phase.
	 *
	 * @param level the level
	 * @param chunk the chunk
	 */
	public void cablesLoaded(ServerLevel level, ChunkPos chunk) {
		dirtyWireChunks.add(new ChunkRef(level.dimension(), chunk.toLong()));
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
		storages.put(id, new CachedStorage(spec, storage, EnergyStorageState.of(storage), devices.find(id).map(DeviceInfo::location).orElse(null)));
		return storage;
	}

	/**
	 * Takes a storage device's energy and mode into a charged-battery claim (docs/BATTERY_BANKS.md §3.3):
	 * reads the live storage (it may outlive the device's record by a tick: vanilla removes the block
	 * before it rolls the drops) or else the stored state, and empties it; the device's stored state is
	 * set empty too while its record exists. Nothing is taken from an empty cell in normal mode.
	 *
	 * @param id   the device
	 * @param spec its storage state spec
	 * @return what was taken, or empty if there was nothing to take
	 */
	public Optional<EnergyStorageState> takeForClaim(DeviceId id, DeviceStateSpec<EnergyStorageState> spec) {
		Optional<EnergyStorageState> state = peekForClaim(id, spec);
		if (state.isEmpty()) {
			return state;
		}
		CachedStorage cached = storages.get(id);
		if (cached != null) {
			cached.storage.restore(0, 0);
			cached.storage.setMode(dev.nextech.core.energy.StorageMode.BOTH);
			cached.saved = EnergyStorageState.EMPTY;
		}
		if (devices.find(id).isPresent()) {
			devices.states().put(id, spec, EnergyStorageState.EMPTY);
		}
		return state;
	}

	/**
	 * What {@link #takeForClaim} would take, without changing anything (a drop rolled before the block
	 * is removed, or a loot preview that removes nothing).
	 *
	 * @param id   the device
	 * @param spec its storage state spec
	 * @return the charge and mode, or empty if there is nothing to take
	 */
	public Optional<EnergyStorageState> peekForClaim(DeviceId id, DeviceStateSpec<EnergyStorageState> spec) {
		CachedStorage cached = storages.get(id);
		boolean recorded = devices.find(id).isPresent();
		EnergyStorageState state;
		if (cached != null) {
			state = EnergyStorageState.of(cached.storage);
		} else if (recorded) {
			state = devices.states().get(id, spec);
		} else {
			return Optional.empty();
		}
		if (state.stored() == 0 && state.remainder() == 0 && state.mode() == dev.nextech.core.energy.StorageMode.BOTH) {
			return Optional.empty();
		}
		return Optional.of(state);
	}

	/** The outcome of redeeming a claim at a bind. */
	public enum Redemption {
		/** The claim's energy and mode are now the device's. */
		REDEEMED,
		/** Already redeemed by this device (a rebind): nothing changed. */
		ALREADY_THIS,
		/** Redeemed by another device before: the cell stays empty. */
		ALREADY_OTHER,
		/** No such claim: the cell stays empty. */
		UNKNOWN
	}

	/**
	 * Redeems a charged-battery claim into a newly bound device (docs/BATTERY_BANKS.md §3.3), in one
	 * change of F: the device's state becomes the claim's values (clamped to the capacity, excess
	 * logged) and the claim a REDEEMED tombstone. Idempotent for the same device.
	 *
	 * @param id       the device
	 * @param claimId  the claim its host holds
	 * @param location where it is
	 * @param spec     its storage state spec
	 * @return the outcome
	 */
	public Redemption redeemClaim(DeviceId id, java.util.UUID claimId, dev.nextech.api.device.DeviceLocation location,
								  DeviceStateSpec<EnergyStorageState> spec) {
		dev.nextech.mod.device.state.BatteryClaims claims = devices.states().claims();
		Optional<dev.nextech.mod.device.state.BatteryClaims.Claim> found = claims.get(claimId);
		if (found.isEmpty()) {
			return Redemption.UNKNOWN;
		}
		dev.nextech.mod.device.state.BatteryClaims.Claim claim = found.get();
		if (claim.state() == dev.nextech.mod.device.state.BatteryClaims.State.REDEEMED) {
			return id.equals(claim.redeemedBy()) ? Redemption.ALREADY_THIS : Redemption.ALREADY_OTHER;
		}
		EnergyStorageState state = new EnergyStorageState(claim.stored(), claim.remainder(), claim.mode());
		CachedStorage cached = storages.get(id);
		if (cached != null) {
			state.applyTo(cached.storage, "Battery " + id + " (claim " + claimId + ")"); // clamps and logs any excess
			state = EnergyStorageState.of(cached.storage);
			cached.saved = state;
		}
		devices.states().put(id, spec, state);
		claims.redeem(claimId, id, location, server.overworld().getGameTime());
		return Redemption.REDEEMED;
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
		putBreakerState(node, breakerState(node).trippedByHand(gameTime()));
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
		putBreakerState(node, breakerState(node).resetByHand()); // a hand ends any automatic episode or lockout
		NexTechLog.ENERGY.info("Breaker {} at {} reset", id, node.pos.toShortString());
		dirty.add(id);
		return ActionResult.DONE;
	}

	// ------------------------------------------------------------------ TOPOLOGY phase

	/** TOPOLOGY phase: applies all pending world changes to the grid. */
	public void tickTopology() {
		long start = System.nanoTime();
		// 1. Solar panels look at the sky. (Hosts removed in any way, also without a notification, marked
		//    themselves: DeviceHostBlockEntity#setRemoved.)
		tickSuns();
		// 2. Switch states changed by any means (player, command, /setblock, structure): the host owns
		//    the state, so compare it with the grid. Only switch nodes are visited.
		for (Node s : switches) {
			if (!dirty.contains(s.id) && ((EnergySwitchHost) s.host).switchClosed() != grid.status(s.gridId).map(NodeStatus::active).orElse(false)) {
				dirty.add(s.id);
			}
		}
		// 3. Due automatic reset attempts (loaded breakers only; deterministic: game time). The load the
		//    breaker would carry is estimated first: still an overload, the attempt is deferred and counted.
		if (!breakers.isEmpty()) {
			long now = gameTime();
			for (Node b : List.copyOf(breakers)) {
				BreakerState state = breakerState(b);
				if (!state.attemptDue(now)) {
					continue;
				}
				long estimate = estimateBreakerLoad(b);
				long threshold = state.settings().effectiveThreshold();
				if (estimate >= threshold) {
					BreakerState next = state.deferred(now);
					putBreakerState(b, next); // still tripped: no transition
					NexTechLog.ENERGY.info("Breaker {} at {}: automatic reset deferred, about {} FE/t >= {} FE/t would cross it ({})", b.id,
							b.pos.toShortString(), estimate, threshold, next.lockedOut() ? "locked out after " + next.attempts() + " attempts"
									: "attempt " + next.attempts() + " of " + next.settings().retries());
				} else {
					putBreakerState(b, state.resetAutomatically(now));
					NexTechLog.ENERGY.info("Breaker {} at {} reset automatically (attempt {}, about {} FE/t)", b.id, b.pos.toShortString(),
							state.attempts() + 1, estimate);
					dirty.add(b.id);
				}
			}
		}
		// 4. Hidden cables: blocks of older worlds become cells, then changed chunks and cells.
		convertOldCables();
		refreshWires();
		// 5. Dirty devices, in id order (deterministic node ids).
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
					if (devices.find(id).isEmpty() && cached.storage.stored() > 0
							&& cached.spec.deviceType().equals(dev.nextech.mod.content.energy.EnergyDeviceTypes.BATTERY.id())) {
						// removed and its charge never taken into a claim: no drop (creative break, /setblock, explosion)
						NexTechLog.ENERGY.warn("Battery {} at {} removed without a drop: {} FE lost", id,
								cached.location == null ? "?" : cached.location, cached.storage.stored());
					}
					flush(id, cached);
					storages.remove(id);
				}
			}
		}
		for (DeviceId id : placed) {
			if (byId.get(id) instanceof Node n && generators.contains(n)) {
				buildable.add(id);
			}
		}
		placed.clear();
		updateGenerators();
		// 6. Battery groups: ownership changes since the last tick, then pending walks (§7.3).
		updateBanks();
		topologyTimer.record(System.nanoTime() - start);
	}

	private Optional<DeviceHostBlockEntity> liveEnergyHost(DeviceId id) {
		return devices.liveHost(id).filter(h -> !devices.isHeld(id) && !h.isRemoved() && h.getLevel() instanceof ServerLevel);
	}

	private void refresh(DeviceId id) {
		Node node = byId.get(id);
		DeviceHostBlockEntity host = liveEnergyHost(id).orElse(null);
		Plan plan = host == null ? null : plan(id, host);
		if (node != null && (plan == null || !matches(node, host, plan))) {
			remove(node);
			node = null;
		}
		boolean fresh = false;
		if (plan != null && node == null) {
			node = add(id, host, plan);
			fresh = node != null;
		}
		if (node != null) {
			if (node.kind == NodeKind.SWITCH) {
				// a transition only for a node that already had a state: loading or rebuilding a node is none
				boolean now = ((EnergySwitchHost) node.host).switchClosed();
				boolean changed = !fresh && node.closed != now;
				node.closed = now;
				if (changed) {
					Node n = node;
					dev.nextech.mod.automation.Automations.get().ifPresent(a -> a.switchChanged(n.id, now));
				}
			}
			applyState(node);
			if (placed.contains(id) && !(node.host instanceof CableBlockEntity)) {
				joinCables(node);
			}
			updateLinks(node);
		}
	}

	// ------------------------------------------------------------------ hidden cables (§13.9)

	@Nullable
	private static CableService cables(ServerLevel level) {
		return NexTechRuntime.network().flatMap(NetworkWorld::cables).map(c -> c.service(level)).orElse(null);
	}

	private static CablePos cablePos(NodePos p) {
		return new CablePos(BlockPos.getX(p.pos()), BlockPos.getY(p.pos()), BlockPos.getZ(p.pos()));
	}

	/**
	 * Whether an energy device at a position takes a cable on a face (also one not in the grid yet).
	 * Never loads a chunk.
	 *
	 * @param level the level
	 * @param pos   the position
	 * @param face  the device's face
	 * @return whether a cable there connects
	 */
	public boolean takesCable(ServerLevel level, BlockPos pos, Direction face) {
		Node node = byPos.get(new NodePos(level.dimension(), pos.asLong()));
		if (node != null) {
			return node.wire == null && face(node, face);
		}
		net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
		if (chunk == null || !(chunk.getBlockEntity(pos) instanceof DeviceHostBlockEntity host) || host.isRemoved()) {
			return false;
		}
		return host.deviceId().filter(id -> liveEnergyHost(id).orElse(null) == host && plan(id, host) != null).isPresent()
				&& (!(host instanceof EnergyNodeHost h) || h.energyFace(face));
	}

	/** Links the hidden cables beside a newly placed device to it. */
	private void joinCables(Node node) {
		CableService service = cables(node.level);
		if (service == null) {
			return;
		}
		dev.nextech.mod.cable.EnergyCablePlan plan = service.energyPlan();
		List<NodePos> beside = new ArrayList<>();
		for (Direction d : DIRECTIONS) {
			Node wire = byPos.get(node.key.relative(d));
			if (wire != null && wire.wire != null && !wire.reaches(d.getOpposite()) && face(node, d)) {
				plan.link(cablePos(wire.key), CableFace.of(d.getOpposite().ordinal()));
				beside.add(wire.key);
			}
		}
		if (!beside.isEmpty()) {
			String failure = plan.commit();
			if (failure != null) {
				NexTechLog.ENERGY.warn("Cables beside the new device {} at {} were not linked: {}", node.id, node.pos.toShortString(), failure);
			}
			beside.forEach(this::refreshWire);
		}
	}

	private void refreshWires() {
		if (!dirtyWireChunks.isEmpty()) {
			for (ChunkRef ref : List.copyOf(dirtyWireChunks)) {
				ServerLevel level = server.getLevel(ref.dimension());
				Map<NodePos, Node> known = wires.get(ref);
				if (known != null) {
					dirtyWires.addAll(known.keySet());
				}
				ChunkPos chunk = new ChunkPos(ref.pos());
				if (level != null && level.getChunkSource().getChunkNow(chunk.x, chunk.z) != null) {
					CableService service = cables(level);
					if (service != null) {
						service.energyCells(chunk.x, chunk.z).forEach(p -> cableChanged(level, p));
					}
				}
			}
			dirtyWireChunks.clear();
		}
		if (!dirtyWires.isEmpty()) {
			List<NodePos> positions = List.copyOf(dirtyWires);
			dirtyWires.clear();
			positions.forEach(this::refreshWire);
		}
	}

	/** Makes the grid agree with the stored cell at a position. */
	private void refreshWire(NodePos key) {
		ServerLevel level = server.getLevel(key.dimension());
		CableService service = level == null ? null : cables(level);
		CableService.EnergyCell cell = service == null ? null : service.energyCell(cablePos(key));
		Node node = byPos.get(key);
		if (node != null && node.wire == null && node.host.isRemoved()) {
			remove(node); // its block is gone, e.g. an old cable block that just became this cell
			node = null;
		}
		if (node != null && node.wire == null) {
			if (cell != null) {
				absorb(node);
			}
			return;
		}
		EnergyConnector connector = cell == null ? null : CableTypes.connector(cell.layer());
		if (connector == null) {
			cell = null; // a cable whose mod is not installed: it stays stored and is no part of the grid
		}
		if (node != null && (cell == null || cell.layer() != node.wire)) {
			remove(node);
			node = null;
		}
		if (cell == null) {
			return;
		}
		if (node == null) {
			node = new Node(level, key, cell.layer(), connector, grid.addConnector(connector));
			byPos.put(key, node);
			byGridId.put(node.gridId, node);
			wires.computeIfAbsent(ChunkRef.of(key), k -> new java.util.LinkedHashMap<>()).put(key, node);
			wireCount++;
			topologyChanges++;
		}
		node.mask = cell.mask();
		updateLinks(node);
	}

	/** A device stands where a cable cell lies: the cell is taken out and dropped; the cables that led to it now lead to the device. */
	private void absorb(Node node) {
		CableService service = cables(node.level);
		if (service == null || node.host instanceof CableBlockEntity) {
			return; // an old cable block that could not become a cell keeps working as it is
		}
		CableService.EnergyCell cell = service.energyCell(cablePos(node.key));
		if (cell == null) {
			return;
		}
		dev.nextech.mod.cable.EnergyCablePlan plan = service.energyPlan();
		plan.take(cablePos(node.key));
		net.minecraft.world.item.Item item = CableTypes.item(cell.layer());
		if (plan.commit() == null && item != null) {
			Block.popResource(node.level, node.pos, new net.minecraft.world.item.ItemStack(item));
		}
	}

	/**
	 * Cable blocks (worlds from before hidden energy cables, {@code /setblock}, structures) become hidden
	 * cells: the block goes, the cell keeps its tier and every connection it had. Works from loaded chunks
	 * only; a connection into an unloaded one is kept from the block's own state. A block that cannot be
	 * converted (cable data damaged, index not writable, chunk full) stays and works as before.
	 */
	private void convertOldCables() {
		for (DeviceId id : dirty) {
			if (liveEnergyHost(id).filter(CableBlockEntity.class::isInstance).isPresent()) {
				oldCables.add(id);
			}
		}
		if (oldCables.isEmpty()) {
			return;
		}
		Map<ChunkRef, List<CableBlockEntity>> batch = new java.util.LinkedHashMap<>();
		java.util.Iterator<DeviceId> it = oldCables.iterator();
		for (int n = 0; n < CONVERSIONS_PER_TICK && it.hasNext(); ) {
			DeviceId id = it.next();
			it.remove();
			if (liveEnergyHost(id).orElse(null) instanceof CableBlockEntity cable) {
				batch.computeIfAbsent(ChunkRef.of(new NodePos(cable.getLevel().dimension(), cable.getBlockPos().asLong())), k -> new ArrayList<>()).add(cable);
				n++;
			}
		}
		batch.forEach((ref, blocks) -> {
			ServerLevel level = (ServerLevel) blocks.getFirst().getLevel();
			CableService service = cables(level);
			if (service == null) {
				return;
			}
			dev.nextech.mod.cable.EnergyCablePlan plan = service.energyPlan();
			for (CableBlockEntity cable : blocks) {
				BlockPos p = cable.getBlockPos();
				CablePos at = new CablePos(p.getX(), p.getY(), p.getZ());
				CableService.EnergyCell there = plan.at(at); // a block set where a cell already lies replaces it
				plan.join(at, cable.tier() == CableTier.REINFORCED ? CableLayer.ENERGY_REINFORCED : CableLayer.ENERGY_COPPER,
						CableBlock.sides(cable.getBlockState()) | (there == null ? 0 : there.mask()));
			}
			String failure = plan.commit();
			if (failure != null) {
				if (warnedConversion.add(ref)) {
					NexTechLog.ENERGY.warn("{} cable blocks in chunk {} of {} stay blocks: {}", blocks.size(), new ChunkPos(ref.pos()),
							ref.dimension().location(), failure);
				}
				return;
			}
			for (CableBlockEntity cable : blocks) {
				// no neighbour updates: they could load an unloaded chunk next door, and nothing depends on them
				level.setBlock(cable.getBlockPos(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),
						Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
			}
			convertedCables += blocks.size();
			NexTechLog.ENERGY.debug("{} cable blocks in chunk {} of {} became hidden cables", blocks.size(), new ChunkPos(ref.pos()),
					ref.dimension().location());
		});
	}

	/** @return cable blocks turned into hidden cables since the server started */
	public long convertedCables() {
		return convertedCables;
	}

	/** @return hidden cable cells in the grid */
	public int hiddenCableCount() {
		return wireCount;
	}

	// ------------------------------------------------------------------ nodes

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
		if (stale != null && stale.wire != null) {
			remove(stale); // the device takes the cell's place
		} else if (stale != null) {
			NexTechLog.ENERGY.warn("Replacing stale energy node of {} at {} with device {}", stale.id, pos.toShortString(), id);
			remove(stale);
		}
		long gridId;
		try {
			gridId = switch (plan.kind()) {
				case CONNECTOR -> grid.addConnector(plan.connector());
				case SWITCH -> grid.addSwitch(plan.connector(), ((EnergySwitchHost) host).switchClosed());
				case BREAKER -> grid.addBreaker(plan.connector(), breakerSettings(id, (EnergyBreakerHost) host));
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
		absorb(node);
		if (host instanceof EnergyMirrorHost mirror) {
			(mirror.mirrorsEveryTick() ? mirrors : mirrorsDue).add(node);
		}
		if (host instanceof SolarPanelBlockEntity) {
			suns.get(sunPhase(node)).add(node);
			newSuns.add(node);
		}
		if (node.kind == NodeKind.BREAKER) {
			breakers.add(node);
		}
		if (node.kind == NodeKind.SWITCH) {
			switches.add(node);
		}
		if (host instanceof dev.nextech.mod.content.energy.BatteryBlockEntity && node.kind == NodeKind.DEVICE) {
			node.battery = true;
			node.groupKey = groupKey(node);
			batteries.add(node);
			cellChanged(node);
		}
		if (host instanceof GeneratorBlockEntity && node.kind == NodeKind.DEVICE) {
			generators.add(node);
		}
		topologyChanges++;
		return node;
	}

	private void remove(Node node) {
		if (generators.remove(node)) {
			GeneratorNode g = generatorsByGrid.get(node.gridId);
			if (g != null) {
				separate(g, false); // unloaded or broken: updateGenerators() finds out which
			}
			buildable.remove(node.id);
		}
		if (node.battery) {
			node.groupKey = null; // leaving: never walked into a group again
			cellChanged(node); // its bank (and neighbouring banks) dissolve now: this node owns its grid node again
			batteries.remove(node);
		}
		unlinkAll(node);
		grid.removeNode(node.gridId);
		byId.remove(node.id, node);
		byPos.remove(node.key, node);
		byGridId.remove(node.gridId, node);
		if (node.wire != null) {
			wires.computeIfPresent(ChunkRef.of(node.key), (k, m) -> m.remove(node.key, node) && m.isEmpty() ? null : m);
			wireCount--;
		}
		mirrors.remove(node);
		mirrorsDue.remove(node);
		if (node.host instanceof SolarPanelBlockEntity) {
			suns.get(sunPhase(node)).remove(node);
			newSuns.remove(node);
		}
		breakers.remove(node);
		switches.remove(node);
		topologyChanges++;
	}

	/** Panels side by side do not look in the same tick. */
	private static int sunPhase(Node node) {
		return Math.floorMod(node.pos.asLong(), SolarPanelBlockEntity.INTERVAL);
	}

	private void tickSuns() {
		newSuns.removeIf(this::lookAtSky);
		for (Node n : suns.get(Math.floorMod(-gameTime(), SolarPanelBlockEntity.INTERVAL))) {
			lookAtSky(n);
		}
	}

	/** Like a block entity's tick only where blocks are ticked. */
	private boolean lookAtSky(Node n) {
		if (n.host.isRemoved() || !n.level.shouldTickBlocksAt(ChunkPos.asLong(n.pos))) {
			return false;
		}
		SolarPanelBlockEntity panel = (SolarPanelBlockEntity) n.host;
		panel.look(n.level);
		if (!panel.shown()) {
			mirrorsDue.add(n);
		}
		return true;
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
			Node neighbour = byPos.get(node.key.relative(d));
			// faces between members of one bank are internal: no link, no edge (§7.1)
			boolean want = neighbour != null && neighbour.gridId != node.gridId && face(node, d) && face(neighbour, d.getOpposite());
			Node current = node.links[i];
			if (current != null && (current != neighbour || !want)) {
				unlink(node, d);
			}
			if (want && node.links[i] == null && acquireEdge(node.gridId, neighbour.gridId)) {
				node.links[i] = neighbour;
				neighbour.links[d.getOpposite().ordinal()] = node;
				topologyChanges++;
			}
		}
	}

	/**
	 * One more face link between two grid nodes. The grid edge exists while at least one face link
	 * does, so a bank touching a neighbour on several faces has exactly one edge to it (§7.2).
	 */
	private boolean acquireEdge(long a, long b) {
		Edge e = Edge.of(a, b);
		int refs = edgeRefs.getOrDefault(e, 0);
		if (refs == 0) {
			ConnectResult result = grid.connect(a, b);
			if (result != ConnectResult.CONNECTED && result != ConnectResult.ALREADY_CONNECTED) {
				return false;
			}
		}
		edgeRefs.put(e, refs + 1);
		return true;
	}

	private void releaseEdge(long a, long b) {
		Edge e = Edge.of(a, b);
		int refs = edgeRefs.getOrDefault(e, 0) - 1;
		if (refs <= 0) {
			edgeRefs.remove(e);
			grid.disconnect(a, b);
		} else {
			edgeRefs.put(e, refs);
		}
	}

	private void unlink(Node node, Direction d) {
		Node current = node.links[d.ordinal()];
		releaseEdge(node.gridId, current.gridId);
		current.links[d.getOpposite().ordinal()] = null;
		node.links[d.ordinal()] = null;
		topologyChanges++;
	}

	private void unlinkAll(Node node) {
		for (Direction d : DIRECTIONS) {
			if (node.links[d.ordinal()] != null) {
				unlink(node, d);
			}
		}
	}

	// ------------------------------------------------------------------ battery banks (§2, §5, §7)

	/** The grid nodes of some devices become one: their own nodes go, and their outside links lead to the new one. */
	private long join(List<Node> members, DeviceEndpoints endpoints) {
		for (Node m : members) {
			unlinkAll(m);
			grid.removeNode(m.gridId);
			byGridId.remove(m.gridId, m);
		}
		long gridId = grid.addDevice(endpoints);
		for (Node m : members) {
			m.gridId = gridId;
		}
		for (Node m : members) {
			updateLinks(m);
		}
		topologyChanges++;
		return gridId;
	}

	/** The reverse of {@link #join}: every member that is still there has a node of its own again. */
	private void split(List<Node> members, long gridId) {
		for (Node m : members) {
			unlinkAll(m);
		}
		grid.removeNode(gridId);
		for (Node m : members) {
			if (byId.get(m.id) == m) {
				m.gridId = grid.addDevice(m.endpoints);
				byGridId.put(m.gridId, m);
			}
		}
		for (Node m : members) {
			if (byId.get(m.id) == m) {
				updateLinks(m);
			}
		}
		topologyChanges++;
	}

	// ------------------------------------------------------------------ twin and quad generators (§14.2)

	/** Who may share a generator: the owner, or nobody; {@code null} if that is not known. */
	@Nullable
	private BatteryBanks.Key ownerKey(Node node) {
		return devices.registry().get(node.id).map(r -> switch (r.ownership()) {
			case KNOWN_OWNER -> new BatteryBanks.Key(r.ownerId());
			case KNOWN_UNOWNED -> BatteryBanks.Key.UNOWNED;
			case OWNERSHIP_UNKNOWN -> null;
		}).orElse(null);
	}

	private static GeneratorPart part(Node node) {
		return node.host.getBlockState().getValue(GeneratorPart.PROPERTY);
	}

	private static Direction facing(Node node) {
		return node.host.getBlockState().getValue(GeneratorBlock.FACING);
	}

	/** The loaded generator at a position in a node's level, or {@code null}. */
	@Nullable
	private Node generatorAt(Node near, BlockPos pos) {
		Node n = byPos.get(new NodePos(near.key.dimension(), pos.asLong()));
		return n != null && generators.contains(n) ? n : null;
	}

	/**
	 * Twin and quad generators. What is built is in the block states ({@link GeneratorPart}); this makes the
	 * grid agree with it, takes apart what is no longer whole, and builds a new one where a generator was
	 * just placed. Generators that already stood side by side in an older world are left alone.
	 */
	private void updateGenerators() {
		for (GeneratorNode g : List.copyOf(generatorsByGrid.values())) {
			List<GeneratorPart> parts = part(g.members().getFirst()).whole();
			boolean whole = parts.size() == g.members().size();
			for (int i = 0; whole && i < parts.size(); i++) {
				Node m = g.members().get(i);
				whole = part(m) == parts.get(i) && facing(m) == g.facing() && g.owner().equals(ownerKey(m));
			}
			if (!whole) { // a block was turned or changed by a command, or its owner changed
				separate(g, true);
			}
		}
		for (Node n : List.copyOf(generators)) {
			if (part(n) != GeneratorPart.SINGLE && !generatorsByGrid.containsKey(n.gridId)) {
				restore(n);
			}
		}
		if (!buildable.isEmpty()) {
			List<DeviceId> ids = List.copyOf(buildable);
			buildable.clear();
			for (DeviceId id : ids) {
				build(byId.get(id));
			}
		}
	}

	/** A cell of a bigger generator without its group: joins it if all of it is here, waits for what is not loaded, or becomes single. */
	private void restore(Node node) {
		GeneratorPart part = part(node);
		Direction facing = facing(node);
		BatteryBanks.Key owner = ownerKey(node);
		List<Node> cells = new ArrayList<>();
		boolean missing = false;
		List<BlockPos> positions = part.positions(node.pos, facing);
		for (int i = 0; i < positions.size(); i++) {
			BlockPos p = positions.get(i);
			net.minecraft.world.level.chunk.LevelChunk chunk = node.level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4);
			if (chunk == null) {
				missing = true;
				continue;
			}
			BlockState there = chunk.getBlockState(p);
			if (!(there.getBlock() instanceof GeneratorBlock) || there.getValue(GeneratorPart.PROPERTY) != part.whole().get(i)
					|| there.getValue(GeneratorBlock.FACING) != facing) {
				single(node);
				return;
			}
			Node n = generatorAt(node, p);
			if (n == null) {
				missing = true; // not bound yet
			} else if (owner == null || !owner.equals(ownerKey(n))) {
				single(node);
				return;
			} else {
				cells.add(n);
			}
		}
		if (!missing) {
			combine(cells, false);
		}
	}

	private void single(Node node) {
		setPart(node, GeneratorPart.SINGLE);
		((GeneratorBlockEntity) node.host).setGroup(null, true);
		buildable.add(node.id);
	}

	private static void setPart(Node node, GeneratorPart part) {
		show(node, node.host.getBlockState().setValue(GeneratorPart.PROPERTY, part));
	}

	private static void show(Node node, BlockState state) {
		if (state != node.host.getBlockState()) {
			node.level.setBlock(node.pos, state, besideUnloadedChunk(node) ? Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE : Block.UPDATE_CLIENTS);
		}
	}

	/** Builds the biggest generator this one can be part of: a quad of single and whole twin ones, or else a twin of two single ones. */
	private void build(@Nullable Node node) {
		if (node == null || ownerKey(node) == null) {
			return;
		}
		for (List<GeneratorPart> shape : List.of(GeneratorPart.QUAD, GeneratorPart.TWIN)) {
			if (part(node).size() >= shape.size()) {
				return;
			}
			for (GeneratorPart as : shape) {
				List<Node> cells = new ArrayList<>();
				for (BlockPos p : as.positions(node.pos, facing(node))) {
					Node n = generatorAt(node, p);
					if (n != null && facing(n) == facing(node) && ownerKey(node).equals(ownerKey(n))) {
						cells.add(n);
					}
				}
				if (cells.size() == shape.size() && cells.stream().allMatch(c -> fits(c, cells))) {
					cells.stream().map(c -> generatorsByGrid.get(c.gridId)).filter(java.util.Objects::nonNull).distinct().toList()
							.forEach(g -> separate(g, false));
					for (int i = 0; i < shape.size(); i++) {
						setPart(cells.get(i), shape.get(i));
					}
					combine(cells, true);
					return;
				}
			}
		}
	}

	/** Whether a cell is single, or in a smaller generator that lies wholly in the new one. */
	private boolean fits(Node cell, List<Node> cells) {
		if (part(cell) == GeneratorPart.SINGLE) {
			return true;
		}
		GeneratorNode g = generatorsByGrid.get(cell.gridId);
		return g != null && g.members().size() < cells.size() && cells.containsAll(g.members());
	}

	private void combine(List<Node> cells, boolean built) {
		Node lead = cells.stream().min(java.util.Comparator.<Node>comparingLong(n -> devices.find(n.id).map(DeviceInfo::createdAt).orElse(Long.MAX_VALUE))
				.thenComparing(Node::id)).orElseThrow();
		GeneratorBlockEntity leading = (GeneratorBlockEntity) lead.host;
		GeneratorGroup group = new GeneratorGroup(cells.stream().map(n -> (GeneratorBlockEntity) n.host).toList(), leading, lead.id);
		long gridId = join(cells, new DeviceEndpoints(group, null, null));
		generatorsByGrid.put(gridId, new GeneratorNode(group, gridId, List.copyOf(cells), facing(lead), ownerKey(lead)));
		group.cells().forEach(c -> c.setGroup(group, built));
		if (built) {
			// one generator, one redstone setting: the lead's
			RedstoneControl mode = lead.host.getBlockState().getValue(RedstoneControl.PROPERTY);
			for (Node c : cells) {
				show(c, c.host.getBlockState().setValue(RedstoneControl.PROPERTY, mode));
			}
			if (mode != RedstoneControl.IGNORE) {
				leading.setEnabled(mode.wants(leading.powered()));
			}
		}
	}

	/**
	 * The cells have a grid node each again.
	 *
	 * @param apart whether they are single generators now; otherwise their block states still say what they
	 *              belong to, and {@link #restore} or {@link #combine} takes it from there
	 */
	private void separate(GeneratorNode g, boolean apart) {
		generatorsByGrid.remove(g.gridId());
		split(g.members(), g.gridId());
		for (Node m : g.members()) {
			((GeneratorBlockEntity) m.host).setGroup(null, false);
			if (apart) {
				single(m);
			}
		}
	}

	/** The grouping key of a battery cell from its registry record's ownership provenance (§8.2). */
	@Nullable
	private BatteryBanks.Key groupKey(Node node) {
		if (!(node.endpoints != null && node.endpoints.storage() instanceof SimpleEnergyStorage s) || !s.lossless()
				|| s.capacity() > StorageBankFamily.BATTERY.maxCellCapacity() || s.maxCharge() > StorageBankFamily.BATTERY.cellRate()
				|| s.maxDischarge() > StorageBankFamily.BATTERY.cellRate()) {
			return null;
		}
		return ownerKey(node); // unknown: never groups, not even with another unknown cell
	}

	/** The loaded battery cells on a cell's faces (any key), from this class's own index: no world access. */
	private List<DeviceId> batteryNeighbours(Node node) {
		List<DeviceId> out = new ArrayList<>(6);
		for (Direction d : DIRECTIONS) {
			Node n = byPos.get(node.key.relative(d));
			if (n != null && n.battery) {
				out.add(n.id);
			}
		}
		return out;
	}

	/** A cell was added, removed or changed its key: it leaves its bank now if it must; the rest waits for a walk (§7.3). */
	private void cellChanged(Node node) {
		apply(banks.changed(node.id, node.groupKey, batteryNeighbours(node)));
	}

	private void apply(BatteryBanks.Changes changes) {
		changes.dissolved().forEach(this::dissolve);
		for (BatteryBanks.Bank b : changes.created()) {
			if (banks.bankOf(b.members().first()) == b) {
				form(b);
			}
		}
	}

	private void updateBanks() {
		for (Node n : List.copyOf(batteries)) {
			BatteryBanks.Key key = groupKey(n);
			if (!java.util.Objects.equals(key, n.groupKey)) {
				n.groupKey = key; // ownership changed (operator resolution, conflict, read-back)
				cellChanged(n);
			}
		}
		if (banks.pendingCount() == 0) {
			return;
		}
		BatteryBanks.Changes changes = banks.update(cells, bankWorkBudget);
		apply(changes);
		lastBankVisits = changes.visits();
		maxBankVisits = Math.max(maxBankVisits, changes.visits());
		bankWalkTicks++;
	}

	/** A bank's members become single batteries again: the bank node and its {@link StorageBank} are gone. */
	private void dissolve(BatteryBanks.Bank bank) {
		BankNode b = banksBySerial.remove(bank.serial());
		if (b == null) {
			return; // never formed in the grid
		}
		for (Node m : b.members()) {
			unlinkAll(m);
		}
		grid.removeNode(b.gridId()); // the StorageBank goes with it: no stale reference can transfer energy
		banksByGrid.remove(b.gridId());
		for (Node m : b.members()) {
			if (byId.get(m.id) != m) {
				continue; // being removed: remove() takes it from here
			}
			m.joined = 0;
			m.row = 0;
			m.height = 1;
			m.gridId = grid.addDevice(m.endpoints);
			byGridId.put(m.gridId, m);
		}
		for (Node m : b.members()) {
			if (byId.get(m.id) == m) {
				updateLinks(m);
			}
		}
		topologyChanges++;
	}

	/** The members' own nodes are replaced by one bank node over a {@link StorageBank} of their storages. */
	private void form(BatteryBanks.Bank bank) {
		List<Node> members = new ArrayList<>();
		List<StorageBank.Member> storages = new ArrayList<>();
		for (DeviceId id : bank.members()) {
			Node m = byId.get(id);
			members.add(m);
			storages.add(new StorageBank.Member(id, (SimpleEnergyStorage) m.endpoints.storage()));
		}
		StorageBank storage;
		try {
			storage = new StorageBank(StorageBankFamily.BATTERY, storages);
		} catch (IllegalArgumentException e) {
			NexTechLog.ENERGY.error("Battery bank of {} cannot form ({}); its cells work singly", bank.members().first(), e.getMessage());
			return;
		}
		for (Node m : members) {
			unlinkAll(m);
			grid.removeNode(m.gridId);
			byGridId.remove(m.gridId, m);
		}
		long gridId = grid.addDevice(new DeviceEndpoints(null, null, storage));
		BankNode b = new BankNode(bank, gridId, storage, List.copyOf(members));
		banksBySerial.put(bank.serial(), b);
		banksByGrid.put(gridId, b);
		for (Node m : members) {
			m.gridId = gridId;
		}
		int bottom = members.stream().mapToInt(m -> m.pos.getY()).min().orElseThrow();
		int top = members.stream().mapToInt(m -> m.pos.getY()).max().orElseThrow();
		for (Node m : members) {
			updateLinks(m);
			m.row = m.pos.getY() - bottom;
			m.height = top - bottom + 1;
			m.joined = 0;
			for (Direction d : DIRECTIONS) {
				Node n = byPos.get(m.key.relative(d));
				if (n != null && n.gridId == gridId) {
					m.joined |= 1 << d.ordinal();
				}
			}
		}
		topologyChanges++;
	}

	private static boolean face(Node node, Direction d) {
		if (node.wire != null) {
			return node.reaches(d);
		}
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
			if (state.stored() > 0) {
				devices.states().claims().forgetReclaim(id); // charged again: it holds energy of its own
			}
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
				putBreakerState(node, breakerState(node).trippedByOverload(gameTime(), event.load()));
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
		displayTotals.clear();
		mirrors.forEach(this::mirror);
		if (!mirrorsDue.isEmpty()) {
			List<Node> due = List.copyOf(mirrorsDue);
			mirrorsDue.clear();
			due.forEach(this::mirror);
		}
		mirrored = null;
		displayTotals.clear();
		observeBatteries();
		syncTimer.record(System.nanoTime() - start);
	}

	/**
	 * Asks a host that does not mirror every tick for its block state in the next SYNC phase.
	 *
	 * @param id the device
	 */
	public void mirrorSoon(DeviceId id) {
		if (byId.get(id) instanceof Node n && n.host instanceof EnergyMirrorHost) {
			mirrorsDue.add(n);
		}
	}

	private void mirror(Node n) {
		if (n.host.isRemoved()) {
			return;
		}
		if (n.handle == null || n.handle.id() != n.gridId) {
			n.handle = grid.handle(n.gridId);
		}
		NodeStatus status = n.handle == null ? null : n.handle.status();
		if (status == null) {
			n.handle = null;
			return;
		}
		mirrored = n;
		BlockState current = n.host.getBlockState();
		BlockState wanted;
		try {
			wanted = ((EnergyMirrorHost) n.host).mirror(current, status, this);
		} catch (RuntimeException e) {
			NexTechLog.ENERGY.error("Block-state mirror of {} failed", n.id, e);
			return;
		}
		if (wanted != current && n.level.getChunkSource().getChunkNow(n.pos.getX() >> 4, n.pos.getZ() >> 4) != null
				&& n.level.getBlockState(n.pos) == current) {
			// setBlock asks the six neighbours for shape updates (observers rely on it), which would load an
			// unloaded chunk next door: at such a border the display changes without them
			n.level.setBlock(n.pos, wanted, besideUnloadedChunk(n) ? Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE : Block.UPDATE_CLIENTS);
		}
	}

	private static boolean besideUnloadedChunk(Node n) {
		for (Direction d : Direction.Plane.HORIZONTAL) {
			BlockPos p = n.pos.relative(d);
			if (n.level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4) == null) {
				return true;
			}
		}
		return false;
	}

	/** Bank totals of the running SYNC phase, by grid node: summed once per bank, not once per member. */
	private final Map<Long, long[]> displayTotals = new HashMap<>();

	/**
	 * What a battery cell shows (docs/BATTERY_BANKS.md §5.2): its bank's totals (the loaded members' for a
	 * PARTIAL bank), or its own values for a single, OVERSIZED or ownership-unknown cell.
	 *
	 * @param stored   FE
	 * @param capacity FE
	 * @param row      the cell's layer in its bank, 0 at the bottom
	 * @param height   the bank's layers (1 for a cell working singly)
	 * @param joined   faces joined to a member of the same bank, one bit per {@link Direction} ordinal
	 * @param fault    whether the cell is in an OVERSIZED group
	 */
	public record BatteryDisplay(long stored, long capacity, int row, int height, int joined, boolean fault) {
	}

	/**
	 * What a battery cell shows in this SYNC phase; for {@link EnergyMirrorHost#mirror} only (totals are
	 * shared by the phase). Never walks a group or loads a chunk.
	 *
	 * @param id a battery cell
	 * @return its display, or empty if it is not in the grid
	 */
	public Optional<BatteryDisplay> batteryDisplay(DeviceId id) {
		Node n = mirrored != null && mirrored.id.equals(id) ? mirrored : byId.get(id);
		if (n == null || !n.battery) {
			return Optional.empty();
		}
		long[] t = displayTotals.computeIfAbsent(n.gridId, g -> shownCharge(n));
		return Optional.of(new BatteryDisplay(t[0], t[1], n.row, n.height, n.joined, banks.oversized(id)));
	}

	/**
	 * The charge a battery cell shows now, always freshly summed (a comparator asks at any time in a tick).
	 *
	 * @param id a battery cell
	 * @return stored FE and capacity FE, of its bank if it is in one; or empty if it is not in the grid
	 */
	public Optional<long[]> shownCharge(DeviceId id) {
		return Optional.ofNullable(byId.get(id)).filter(n -> n.battery).map(this::shownCharge);
	}

	private long[] shownCharge(Node n) {
		BankNode bank = banksByGrid.get(n.gridId);
		EnergyStorage s = bank != null ? bank.storage() : n.endpoints.storage();
		return new long[] {s.stored(), s.capacity()};
	}

	/**
	 * What a battery-threshold automation on a cell reads (docs/BATTERY_BANKS.md §5.2, §9): the bank's totals
	 * for a member of a COMPLETE bank, the cell's own values for a single, OVERSIZED or ownership-unknown cell.
	 * {@code group} names what the values describe; when it changes (merge, split, status change) the reading
	 * is not comparable with the last one.
	 *
	 * @param stored   FE
	 * @param capacity FE
	 * @param cells    how many cells the values cover
	 * @param group    what the values describe (an opaque, session-local token; never stored)
	 */
	public record BatteryReading(long stored, long capacity, int cells, String group) {
	}

	/**
	 * The reading of a cell now. Empty for a member of a PARTIAL bank (its totals would describe only the
	 * loaded cells, §5.2: observations are suspended and conditions unavailable) and for a cell not in the grid.
	 * Never loads a chunk.
	 *
	 * @param id a battery cell
	 * @return its reading
	 */
	public Optional<BatteryReading> batteryReading(DeviceId id) {
		return batteryReading(id, new HashMap<>());
	}

	private Optional<BatteryReading> batteryReading(DeviceId id, Map<Integer, BatteryReading> totals) {
		Node n = byId.get(id);
		if (n == null || !n.battery || n.endpoints == null || n.endpoints.storage() == null) {
			return Optional.empty();
		}
		EnergyStorage own = n.endpoints.storage();
		if (n.groupKey == null) {
			return Optional.of(new BatteryReading(own.stored(), own.capacity(), 1, "unknown"));
		}
		BatteryBanks.Bank b = banks.bankOf(id);
		BankNode node = b == null ? null : banksBySerial.get(b.serial());
		if (node != null) {
			BatteryReading r = totals.get(b.serial());
			if (r == null) {
				// once per bank per tick, however many members are watched
				r = partial(b) ? new BatteryReading(-1, -1, b.members().size(), "partial")
						: new BatteryReading(node.storage().stored(), node.storage().capacity(), b.members().size(), "bank " + b.serial());
				totals.put(b.serial(), r);
			}
			return r.capacity() < 0 ? Optional.empty() : Optional.of(r);
		}
		boolean oversized = BatteryBanks.walk(id, n.groupKey, cells, BatteryBanks.MAX_CELLS + 1).size() > BatteryBanks.MAX_CELLS;
		return Optional.of(new BatteryReading(own.stored(), own.capacity(), 1, oversized ? "oversized" : "cell"));
	}

	/** SYNC: battery-threshold automations see each watched cell's reading; bank totals once per bank (§9). */
	private void observeBatteries() {
		Optional<dev.nextech.mod.automation.Automations> automations = dev.nextech.mod.automation.Automations.get();
		if (automations.isEmpty() || batteries.isEmpty()) {
			return;
		}
		Map<Integer, BatteryReading> totals = new HashMap<>();
		for (Node n : batteries) {
			if (n.host.isRemoved() || !automations.get().watches(n.id)) {
				continue;
			}
			batteryReading(n.id, totals).ifPresent(r -> automations.get().batteryObserved(n.id, r.stored(), r.capacity(), r.group()));
		}
	}

	/**
	 * The cells a bank-wide action on a member would change, or why it does not apply.
	 *
	 * @param members the members (empty when refused)
	 * @param refusal null, or "bank partly unloaded", "battery group too large", "battery ownership unknown",
	 *                "bank membership is being updated", "target not in the grid"
	 */
	public record BankTarget(List<DeviceId> members, @Nullable String refusal) {
	}

	/**
	 * Resolves a bank-wide action's target now (docs/BATTERY_BANKS.md §9): the member's current bank if it is
	 * COMPLETE (a lone cell is a bank of one); never a stored membership. Never loads a chunk.
	 *
	 * @param id a member cell
	 * @return the members or the refusal
	 */
	public BankTarget bankForAction(DeviceId id) {
		Node n = byId.get(id);
		if (n == null || !n.battery) {
			return new BankTarget(List.of(), "target not in the grid");
		}
		return switch (groupStatus(id)) {
			// a split check still to come: two pieces may share the bank for now, so a bank-wide change waits
			case COMPLETE -> banks.bankOf(id).members().stream().anyMatch(banks::pending)
					? new BankTarget(List.of(), "bank membership is being updated") : new BankTarget(List.copyOf(banks.bankOf(id).members()), null);
			case SINGLE -> new BankTarget(List.of(id), null);
			case PARTIAL -> new BankTarget(List.of(), "bank partly unloaded");
			case OVERSIZED -> new BankTarget(List.of(), "battery group too large");
			case OWNERSHIP_UNKNOWN -> new BankTarget(List.of(), "battery ownership unknown");
			case PENDING -> new BankTarget(List.of(), "bank membership is being updated");
			case NOT_A_BATTERY -> new BankTarget(List.of(), "target not in the grid");
		};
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

	/**
	 * The trip settings a breaker gets in the grid: its host's (trip time, automatic trip) with the
	 * threshold of its own settings, never above its capacity.
	 */
	private BreakerSettings breakerSettings(DeviceId id, EnergyBreakerHost host) {
		BreakerSettings base = host.breakerSettings();
		long threshold = devices.states().get(id, host.breakerStateSpec()).settings().effectiveThreshold();
		return new BreakerSettings(threshold, base.tripTicks(), base.autoTrip());
	}

	/**
	 * Returns the trip settings a breaker node has in the grid.
	 *
	 * @param node a breaker node
	 * @return its settings
	 */
	public BreakerSettings breakerSettings(Node node) {
		return breakerSettings(node.id, (EnergyBreakerHost) node.host);
	}

	/**
	 * Sets a loaded breaker's protection settings (Devices app; the caller checked permission and bounds).
	 * Stored at once with its trip state; the grid takes the threshold now; a pending automatic reset is
	 * re-planned for the new policy. No trip or reset happens here.
	 *
	 * @param id     the breaker device
	 * @param config the settings ({@link BreakerConfig#problem()} must be null)
	 * @return DONE, UNCHANGED (the same settings) or NOT_A_BREAKER (not a loaded breaker in the grid)
	 */
	public ActionResult configureBreaker(DeviceId id, BreakerConfig config) {
		if (config.problem() != null) {
			throw new IllegalArgumentException(config.problem());
		}
		Node node = byId.get(id);
		if (node == null || node.kind != NodeKind.BREAKER) {
			return ActionResult.NOT_A_BREAKER;
		}
		BreakerState state = breakerState(node);
		if (state.config().equals(Optional.of(config))) {
			return ActionResult.UNCHANGED;
		}
		putBreakerState(node, state.withConfig(config, gameTime()));
		grid.setBreakerSettings(node.gridId, breakerSettings(node));
		NexTechLog.ENERGY.info("Breaker {} at {} configured: {}", id, node.pos.toShortString(), config);
		return ActionResult.DONE;
	}

	/**
	 * The load an open breaker would carry if it closed now, from last tick's reports of the networks on
	 * its sides: for each pair of sides, the generation one side offered but did not use against the
	 * other side's unmet consumer requests plus the room its storages have left; the largest. Energy a
	 * battery could give is not counted (an underestimate there only means the breaker closes and, if
	 * the overload is real, trips again, which counts as an attempt).
	 *
	 * @param node a breaker node
	 * @return FE/t, 0 if it bridges nothing
	 */
	public long estimateBreakerLoad(Node node) {
		List<Integer> sides = dev.nextech.mod.content.energy.EnergyDiagnostics.sides(this, node).stream().filter(n -> n >= 0).toList();
		if (sides.size() < 2) {
			return 0;
		}
		long[] spare = new long[sides.size()];
		long[] unmet = new long[sides.size()];
		for (int i = 0; i < sides.size(); i++) {
			int network = sides.get(i);
			Optional<NetworkReport> report = networkReport(network);
			if (report.isEmpty()) {
				continue;
			}
			long room = 0;
			for (Node member : members(network)) {
				if (member.host == null) {
					continue; // a hidden cable
				}
				Optional<EnergyStorage> storage = member.host.capabilities().get(NexTechCapabilities.ENERGY_STORAGE);
				if (storage.isPresent() && storage.get().enabled()) {
					room += Math.max(0, storage.get().chargeLimit());
				}
			}
			spare[i] = Math.max(0, report.get().offered() - report.get().produced());
			unmet[i] = Math.max(0, report.get().requested() - report.get().consumed()) + Math.max(0, room - report.get().storageIn());
		}
		long best = 0;
		for (int i = 0; i < sides.size(); i++) {
			for (int j = 0; j < sides.size(); j++) {
				if (i != j) {
					best = Math.max(best, Math.min(spare[i], unmet[j]));
				}
			}
		}
		return best;
	}

	private void putBreakerState(Node node, BreakerState state) {
		boolean was = breakerState(node).tripped();
		devices.states().put(node.id, ((EnergyBreakerHost) node.host).breakerStateSpec(), state);
		// every trip and reset (overload, by hand, command, automatic reset) passes here: an actual transition
		if (was != state.tripped()) {
			dev.nextech.mod.automation.Automations.get().ifPresent(a -> a.breakerChanged(node.id, state.tripped()));
		}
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
		for (Node n : byPos.values()) {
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

	/** How a battery cell works with its neighbours (docs/BATTERY_BANKS.md §5). */
	public enum GroupStatus {
		/** Not a loaded battery cell in the grid. */
		NOT_A_BATTERY,
		/** Ownership unknown: never groups; works as a single battery (§8.2). */
		OWNERSHIP_UNKNOWN,
		/** A group of one: a single battery. */
		SINGLE,
		/** Waiting for its group walk: works as a single battery meanwhile. */
		PENDING,
		/** In a bank whose membership is fully known. */
		COMPLETE,
		/** In a bank next to an unloaded or not yet bound position: works over its loaded cells. */
		PARTIAL,
		/** In a group of more than 64 loaded cells: every cell works as a single battery. */
		OVERSIZED
	}

	/**
	 * A bank as it is now. Derived and momentary: nothing here is an identity (§2.3).
	 *
	 * @param members  the loaded member cells, ordered by device id
	 * @param status   {@link GroupStatus#COMPLETE} or {@link GroupStatus#PARTIAL}
	 * @param stored   FE in the members
	 * @param capacity FE capacity of the members
	 * @param gridId   the bank's grid node
	 * @param storageOperations charge and discharge calls the grid made on this bank's {@link StorageBank}
	 */
	public record BankView(List<DeviceId> members, GroupStatus status, long stored, long capacity, long gridId, long storageOperations) {
	}

	/**
	 * Returns how a battery cell works with its neighbours. Never loads a chunk.
	 *
	 * @param id a device
	 * @return its status
	 */
	public GroupStatus groupStatus(DeviceId id) {
		Node n = byId.get(id);
		if (n == null || !n.battery) {
			return GroupStatus.NOT_A_BATTERY;
		}
		if (n.groupKey == null) {
			return GroupStatus.OWNERSHIP_UNKNOWN;
		}
		BatteryBanks.Bank b = banks.bankOf(id);
		if (b != null) {
			return partial(b) ? GroupStatus.PARTIAL : GroupStatus.COMPLETE;
		}
		if (banks.pending(id) || dirty.contains(id)) {
			return GroupStatus.PENDING;
		}
		return BatteryBanks.walk(id, n.groupKey, cells, BatteryBanks.MAX_CELLS + 1).size() > BatteryBanks.MAX_CELLS
				? GroupStatus.OVERSIZED : GroupStatus.SINGLE;
	}

	/**
	 * Returns the bank of a cell.
	 *
	 * @param id a device
	 * @return its bank, or empty if it works as a single battery
	 */
	public Optional<BankView> bank(DeviceId id) {
		BatteryBanks.Bank b = banks.bankOf(id);
		BankNode node = b == null ? null : banksBySerial.get(b.serial());
		if (node == null) {
			return Optional.empty();
		}
		BankView known = readBanks == null ? null : readBanks.get(b.serial());
		if (known == null) {
			known = new BankView(List.copyOf(b.members()), partial(b) ? GroupStatus.PARTIAL : GroupStatus.COMPLETE,
					node.storage().stored(), node.storage().capacity(), node.gridId(), node.storage().operations());
			if (readBanks != null) {
				readBanks.put(b.serial(), known);
			}
		}
		return Optional.of(known);
	}

	/**
	 * The nodes that share a cell's bank or bigger generator, the cell included (walks that must see it as one device).
	 *
	 * @param node a node
	 * @return the bank's or generator's nodes, or just the node
	 */
	public List<Node> sameBank(Node node) {
		BankNode b = banksByGrid.get(node.gridId);
		GeneratorNode g = generatorsByGrid.get(node.gridId);
		return b != null ? b.members() : g != null ? g.members() : List.of(node);
	}

	/**
	 * Whether a storage of this device is held in memory. While it is, the stored state is not authoritative
	 * and will be overwritten by it (a device that just stopped being live, until the next TOPOLOGY phase).
	 *
	 * @param id the device
	 * @return whether its stored state must not be changed now
	 */
	public boolean holdsStorage(DeviceId id) {
		return storages.containsKey(id);
	}

	/** @return the number of banks in the grid */
	public int bankCount() {
		return banksByGrid.size();
	}

	/** @return the number of battery cells waiting for a group walk */
	public int pendingBankWalks() {
		return banks.pendingCount();
	}

	/**
	 * Group-walk work (tests and diagnostics).
	 *
	 * @param budget       member visits allowed per tick
	 * @param lastVisits   visits spent in the last TOPOLOGY phase that walked
	 * @param maxVisits    most visits spent in one TOPOLOGY phase since the start (or the last reset)
	 * @param walkingTicks TOPOLOGY phases that walked since the start
	 */
	public record BankWork(int budget, int lastVisits, int maxVisits, long walkingTicks) {
	}

	/** @return group-walk work so far */
	public BankWork bankWork() {
		return new BankWork(bankWorkBudget, lastBankVisits, maxBankVisits, bankWalkTicks);
	}

	/**
	 * Sets the member visits allowed per tick for group walks and resets the work counters (tests;
	 * the default is {@value BatteryBanks#WORK_BUDGET}). A walk that crosses the budget still
	 * finishes, so one tick may spend up to 65 visits more.
	 *
	 * @param budget visits per tick, at least 1
	 */
	public void setBankWorkBudget(int budget) {
		bankWorkBudget = Math.max(1, budget);
		maxBankVisits = 0;
		lastBankVisits = 0;
		bankWalkTicks = 0;
	}

	/**
	 * PARTIAL (§5.1): a member face looks at a position in an unloaded chunk, or at a loaded battery
	 * block that has no node yet (not bound and ACTIVE). Uses {@code isLoaded} and this class's index
	 * only: never loads a chunk.
	 */
	/** What was found out about banks while a {@link #reading} goes on; {@code null} otherwise. */
	@Nullable
	private Map<Integer, BankView> readBanks;

	/**
	 * Runs something that only reads and asks about many batteries, such as a laptop app's view. Every battery of a bank asks for the
	 * whole bank, which is walked once here and not once for each.
	 *
	 * @param <T>  what it gives
	 * @param view must not change anything in the world
	 * @return its result
	 */
	public <T> T reading(java.util.function.Supplier<T> view) {
		if (readBanks != null) {
			return view.get();
		}
		readBanks = new HashMap<>();
		try {
			return view.get();
		} finally {
			readBanks = null;
		}
	}

	private boolean partial(BatteryBanks.Bank bank) {
		if (readBanks != null && readBanks.get(bank.serial()) instanceof BankView known) {
			return known.status() == GroupStatus.PARTIAL;
		}
		return partialNow(bank);
	}

	private boolean partialNow(BatteryBanks.Bank bank) {
		for (DeviceId id : bank.members()) {
			Node m = byId.get(id);
			if (m == null) {
				return true;
			}
			for (Direction d : DIRECTIONS) {
				BlockPos p = m.pos.relative(d);
				Node there = byPos.get(m.key.relative(d));
				if (there != null && there.wire == null) {
					continue; // a known node: a member, another key, an unknown cell, or another device
				}
				net.minecraft.world.level.chunk.LevelChunk chunk = m.level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4);
				if (chunk == null) {
					return true; // unloaded: membership cannot be established without loading
				}
				if (chunk.getBlockState(p).getBlock() instanceof dev.nextech.mod.content.energy.BatteryBlock) {
					return true; // a battery not yet bound and ACTIVE
				}
			}
		}
		return false;
	}

	/**
	 * Player placement check (§5.3): would a new cell of this owner at this position make a group of
	 * more than 64 known loaded cells, or join an OVERSIZED group? Counts only face-adjacent loaded,
	 * bound cells of the same key and their groups; never loads a chunk.
	 *
	 * @param level the level
	 * @param pos   the new cell's position
	 * @param owner the placing player
	 * @return {@code true} if the placement must be refused
	 */
	public boolean bankLimitReached(ServerLevel level, BlockPos pos, java.util.UUID owner) {
		BatteryBanks.Key key = new BatteryBanks.Key(owner);
		NodePos at = new NodePos(level.dimension(), pos.asLong());
		Set<DeviceId> counted = new HashSet<>();
		int total = 1;
		for (Direction d : DIRECTIONS) {
			Node n = byPos.get(at.relative(d));
			if (n == null || !key.equals(n.groupKey) || counted.contains(n.id)) {
				continue;
			}
			BatteryBanks.Bank b = banks.bankOf(n.id);
			java.util.Collection<DeviceId> group = b != null ? b.members()
					: BatteryBanks.walk(n.id, key, cells, BatteryBanks.MAX_CELLS + 1);
			if (group.size() > BatteryBanks.MAX_CELLS) {
				return true; // an OVERSIZED group
			}
			counted.addAll(group);
			total += group.size();
			if (total > BatteryBanks.MAX_CELLS) {
				return true;
			}
		}
		return false;
	}

	/** @return all nodes (unordered, unmodifiable) */
	public Collection<Node> nodes() {
		return Collections.unmodifiableCollection(byPos.values());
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

	/** @return number of devices and cable cells waiting for the next TOPOLOGY phase */
	public int pendingCount() {
		return dirty.size() + dirtyWires.size() + dirtyWireChunks.size() + oldCables.size();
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
		int members = 0;
		for (BankNode b : banksByGrid.values()) {
			members += b.members().size();
		}
		for (GeneratorNode g : generatorsByGrid.values()) {
			members += g.members().size();
			for (Node m : g.members()) {
				if (byId.get(m.id) != m || m.gridId != g.gridId() || ((GeneratorBlockEntity) m.host).group() != g.group()) {
					problems.add(m.id + ": stale cell of a bigger generator");
				}
			}
		}
		int cells = wires.values().stream().mapToInt(Map::size).sum();
		if (byId.size() + cells != byPos.size() || cells != wireCount || byPos.size() != byGridId.size() + members
				|| byGridId.size() + banksByGrid.size() + generatorsByGrid.size() != grid.nodeCount()) {
			problems.add("index sizes differ: ids " + byId.size() + ", hidden cables " + cells + " (counted " + wireCount + "), positions " + byPos.size() + ", grid ids " + byGridId.size()
					+ ", bank members " + members + ", banks " + banksByGrid.size() + ", grid nodes " + grid.nodeCount());
		}
		problems.addAll(verifyBanks());
		for (Node n : byPos.values()) {
			if (pending(n)) {
				continue;
			}
			boolean grouped = banksByGrid.containsKey(n.gridId) || generatorsByGrid.containsKey(n.gridId);
			if (byPos.get(n.key) != n || (grouped ? !sameBank(n).contains(n) : byGridId.get(n.gridId) != n)) {
				problems.add(n.id + ": index mismatch");
			}
			if (grid.status(n.gridId).isEmpty()) {
				problems.add(n.id + ": missing from the grid");
			}
			if (n.wire != null) {
				CableService service = cables(n.level);
				CableService.EnergyCell cell = service == null ? null : service.energyCell(cablePos(n.key));
				if (cell == null || cell.layer() != n.wire || cell.mask() != n.mask) {
					problems.add("hidden cable at " + n.pos.toShortString() + " differs from the stored cell " + cell);
				}
			} else if (n.host.isRemoved() || liveEnergyHost(n.id).orElse(null) != n.host) {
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
				if (link == null && neighbour != null && neighbour.gridId != n.gridId && !pending(neighbour) && face(n, d)
						&& face(neighbour, d.getOpposite()) && compatible(n, neighbour)) {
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
		for (ChunkRef ref : wires.keySet()) {
			ServerLevel level = server.getLevel(ref.dimension());
			CableService service = level == null ? null : cables(level);
			ChunkPos chunk = new ChunkPos(ref.pos());
			if (service == null || dirtyWireChunks.contains(ref) || level.getChunkSource().getChunkNow(chunk.x, chunk.z) == null) {
				continue;
			}
			service.energyCells(chunk.x, chunk.z).forEach(p -> {
				NodePos key = new NodePos(level.dimension(), p.asLong());
				if (!byPos.containsKey(key) && !dirtyWires.contains(key)) {
					problems.add("stored cable at " + p.toShortString() + " is not in the grid");
				}
			});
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

	private boolean pending(Node n) {
		return dirty.contains(n.id) || dirtyWires.contains(n.key) || dirtyWireChunks.contains(ChunkRef.of(n.key));
	}

	/** §7.3 checks: edge references, bank membership, one key per group, no missed or oversized bank. */
	private List<String> verifyBanks() {
		List<String> problems = new ArrayList<>();
		Map<Edge, Integer> counted = new HashMap<>();
		for (Node n : byPos.values()) {
			for (Direction d : DIRECTIONS) {
				Node link = n.links[d.ordinal()];
				if (link != null && d.getAxisDirection() == Direction.AxisDirection.POSITIVE) {
					if (link.gridId == n.gridId) {
						problems.add(n.id + ": link inside its own bank " + d.getSerializedName());
					}
					counted.merge(Edge.of(n.gridId, link.gridId), 1, Integer::sum);
				}
			}
		}
		if (!counted.equals(edgeRefs)) {
			problems.add("grid edge references differ from the face links: " + edgeRefs.size() + " edges held, " + counted.size() + " linked");
		}
		for (BankNode b : banksByGrid.values()) {
			if (banksBySerial.get(b.bank().serial()) != b) {
				problems.add("bank of " + b.bank().members().first() + ": index mismatch");
			}
			for (Node m : b.members()) {
				if (byId.get(m.id) != m || m.gridId != b.gridId() || banks.bankOf(m.id) != b.bank()) {
					problems.add(m.id + ": stale bank member");
				}
				if (m.groupKey == null || !m.groupKey.equals(b.bank().key())) {
					problems.add(m.id + ": bank member with key " + m.groupKey + ", bank key " + b.bank().key());
				}
			}
		}
		for (BatteryBanks.Bank b : banks.banks()) {
			if (banksBySerial.get(b.serial()) == null) {
				problems.add("bank of " + b.members().first() + " has no grid node");
			}
		}
		problems.addAll(banks.verify(cells));
		for (Node n : batteries) {
			if (n.groupKey == null || banks.bankOf(n.id) != null || banks.pending(n.id) || dirty.contains(n.id)) {
				continue;
			}
			int size = BatteryBanks.walk(n.id, n.groupKey, cells, BatteryBanks.MAX_CELLS + 1).size();
			if (size >= 2 && size <= BatteryBanks.MAX_CELLS) {
				problems.add(n.id + ": works singly although its group of " + size + " cells is a bank");
			}
			if (banks.oversized(n.id) != size > BatteryBanks.MAX_CELLS) {
				problems.add(n.id + ": oversized mark " + banks.oversized(n.id) + ", group of " + size + " cells (or more)");
			}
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
