package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.AddressMode;
import dev.nextech.api.network.AddressState;
import dev.nextech.api.network.InterfaceInfo;
import dev.nextech.api.network.InterfaceKind;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Ipv4Subnet;
import dev.nextech.api.network.LanGroupInfo;
import dev.nextech.api.network.LanGroupMode;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkInfo;
import dev.nextech.api.network.NetworkLimits;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.RouteHop;
import dev.nextech.api.network.SendReceipt;
import dev.nextech.api.network.SendResult;
import dev.nextech.api.network.AccessList;
import dev.nextech.api.network.AccessPolicy;
import dev.nextech.api.network.DeliveryCallback;
import dev.nextech.api.network.MessageHandler;
import dev.nextech.api.network.MessageLimits;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.MessageTickReport;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.RouteInfo;
import dev.nextech.api.network.RouteStatus;
import dev.nextech.api.network.WirelessCoverage;
import dev.nextech.api.network.WirelessNetworkConfig;
import dev.nextech.api.network.ConnectionState;
import dev.nextech.api.network.NetworkEvent;
import dev.nextech.api.event.EventBus;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The simulated device network: pure Java, single-threaded, deterministic, no Minecraft
 * (docs/NETWORK_SYSTEM.md).
 *
 * <p><b>Implemented: M4.1 identities and IPv4 addressing, M4.2 connections and network membership,
 * M4.3 routing between networks, M4.4 messages and access control, M4.5 persistence
 * ({@link #snapshot()}, {@link #restore(NetworkSnapshot)}) and events ({@link #publishEvents}).</b>
 * Devices are keyed by their permanent {@link DeviceId}; an address is only a value a device holds.
 *
 * <h2>Topology</h2>
 * Devices declare interfaces ({@link InterfaceSpec}). Wired interfaces are joined by cables
 * ({@link #connect}); wireless clients associate with access points ({@link #associate}). A link
 * is <em>active</em> when both interfaces are usable (device online and enabled, interface
 * enabled) and the link itself is enabled (cable) or valid (wireless network enabled, same key,
 * in range).
 *
 * <p>A <em>network</em> is a connected set of <em>nodes</em> joined by active links:
 * <ul>
 *   <li>an endpoint is one node and joins through one <em>active interface</em>, the lowest-index
 *       interface that is up, so it never joins two networks together;</li>
 *   <li>a bridge is one node and joins all its interfaces;</li>
 *   <li>each router LAN group is its own node, so different groups of one router are different
 *       networks. Nothing is forwarded between them (routing is M4.3).</li>
 * </ul>
 * A network is a set, so loops and parallel paths are harmless. Each change marks the nodes it
 * touches; before the operation returns, only the networks containing those nodes are rebuilt
 * (one search over them), never the whole world.
 *
 * <h2>Addresses</h2>
 * A network's <em>gateway</em> is its lowest router LAN group (by {@link LanGroupRef}) that has a
 * subnet. Whenever a network changes, its devices are re-checked in a fixed order:
 * <ol>
 *   <li>a device that already holds an address in the gateway's subnet keeps it;</li>
 *   <li>static devices, by assignment sequence: in a managed network the address must be a host of
 *       the gateway's subnet ({@link AddressState#INVALID} otherwise) and not held by another device
 *       ({@link AddressState#CONFLICT}); in an unmanaged network it must be unique among the
 *       network's static devices;</li>
 *   <li>automatic devices, by id: their remembered address if free, otherwise the lowest free one.
 *       Without a gateway they stay {@link AddressState#UNASSIGNED}.</li>
 * </ol>
 * An address held in a router subnet is a <em>reservation</em>: it is kept while the device is
 * offline, disabled or unplugged, and released only when the device gets an address in a different
 * managed network, changes mode, is unregistered, or an admin releases it.
 *
 * <h2>Routing</h2>
 * Forwarding is a separate graph on top of membership: its vertices are networks and usable
 * routers, and a router is linked to the network each of its LAN groups is in. LAN membership is
 * never merged. {@link #route} finds the route through the fewest routers by a breadth-first search
 * that visits routers in {@link DeviceId} order and a router's exit groups in group order; among
 * equally short routes this gives the lexicographically smallest sequence of (router, egress group).
 * Routes longer than {@link NetworkLimits#MAX_ROUTER_HOPS} routers are refused.
 *
 * <p>Connected components of the router graph are <em>routing domains</em>, maintained
 * incrementally: they are recomputed only around router groups whose grouping into networks changed,
 * or whose router became available or unavailable. A device joining or leaving a LAN never touches
 * them. Ends in different domains are unreachable without a search. Found routes are cached (bounded
 * LRU) under the domain's version, which changes whenever the domain is recomputed.
 *
 * <h2>Messages</h2>
 * {@link #send} checks a message at once and queues it; {@link #tick} (the network phase) delivers
 * queued messages in submission order, repeating every check, and gives each exactly one final
 * {@link dev.nextech.api.network.DeliveryResult}. Access lists on the destination and on each router
 * of the route, and global {@link AccessPolicy}s, can deny messages; any deny wins. The queue,
 * handlers and rules live in {@code MessageDispatcher}; routing is the one described above.
 *
 * <p>Every configuration request returns a {@link NetworkConfigResult}; a rejected request changes
 * nothing.
 */
public final class NetworkEngine {

	private static final Comparator<Node> NODE_ORDER = Comparator.<Node, DeviceId>comparing(n -> n.device.id)
			.thenComparingInt(n -> n.group == null ? -1 : n.group.ref.group());
	private static final Comparator<Network> NETWORK_ORDER = Comparator.comparing(n -> n.min, NODE_ORDER);

	/** A vertex of the topology: an endpoint or bridge device, or one router LAN group. */
	private static final class Node {
		final Device device;
		final Group group;
		Network network;
		/** Last rebuild that visited this node; {@code long} so the marks never wrap around (M4.6). */
		long epoch;
		boolean removed;

		Node(Device device, Group group) {
			this.device = device;
			this.group = group;
		}
	}

	private static final class Network {
		final List<Node> nodes = new ArrayList<>();
		/** The router LAN groups in this network, sorted by {@link LanGroupRef}. */
		final List<Group> routerGroups = new ArrayList<>();
		Node min;
		Group gateway;
		/** Route search scratch (M4.6): valid only while {@code searchMark} equals the current search. */
		long searchMark;
		Network searchPrevious;
		Device searchRouter;
		Group searchIngress;
		Group searchEgress;
		int searchRouters;
	}

	/** A connected component of the router graph; a new object (and version) whenever it is recomputed. */
	private static final class Domain {
		final long version;
		final List<Group> groups = new ArrayList<>();

		Domain(long version) {
			this.version = version;
		}
	}

	private record RouteKey(LanGroupRef source, LanGroupRef destination) {
	}

	private record CachedRoute(long version, RouteInfo route) {
	}

	private static final class Group {
		final LanGroupRef ref;
		final Device router;
		final Node node;
		final List<Iface> ifaces = new ArrayList<>();
		LanGroupMode mode = LanGroupMode.TRANSIT;
		Ipv4Subnet subnet;
		boolean automatic;
		AddressPool pool;
		/** Devices holding an address (or reservation) in this group's pool, the router excluded. */
		final TreeMap<DeviceId, Device> claimants = new TreeMap<>();
		Domain domain;
		/** Last domain rebuild that visited this group ({@code long}, never wraps). */
		long domainMark;

		Group(LanGroupRef ref, Device router) {
			this.ref = ref;
			this.router = router;
			this.node = new Node(router, this);
		}
	}

	private static final class Iface {
		final Device device;
		final InterfaceRef ref;
		final InterfaceKind kind;
		final int lanGroup;
		boolean enabled = true;
		/** WIRED: the cable. */
		Link wired;
		/** WIRELESS_CLIENT: the remembered association. */
		Link association;
		/** WIRELESS_AP: associations by client interface. */
		final TreeMap<InterfaceRef, Link> clients = new TreeMap<>();
		/** WIRELESS_AP: the hosted network. */
		WirelessNetworkConfig wireless;

		Iface(Device device, int index, InterfaceSpec spec) {
			this.device = device;
			this.ref = new InterfaceRef(device.id, index);
			this.kind = spec.kind();
			this.lanGroup = spec.lanGroup();
		}

		List<Link> links() {
			return switch (kind) {
				case WIRED -> wired == null ? List.of() : List.of(wired);
				case WIRELESS_CLIENT -> association == null ? List.of() : List.of(association);
				case WIRELESS_AP -> List.copyOf(clients.values());
			};
		}
	}

	/** A cable (two wired interfaces) or an association ({@code a} = client, {@code b} = access point). */
	private static final class Link {
		final Iface a;
		final Iface b;
		final boolean wireless;
		boolean enabled = true;
		/** Wireless: the key the client presented. */
		String key;
		/** Wireless: the last answer of the coverage callback. */
		boolean inRange;

		Link(Iface a, Iface b, boolean wireless) {
			this.a = a;
			this.b = b;
			this.wireless = wireless;
		}

		Iface other(Iface end) {
			return end == a ? b : a;
		}
	}

	private static final class Device {
		/** Route search scratch (M4.6): the search that last visited this router. */
		long searchMark;
		/** A router's groups in number order (same content as {@code groups}), iterated without allocation by the search. */
		Group[] groupOrder = new Group[0];
		final DeviceId id;
		/** Changed only by {@link NetworkEngine#commitReconfigure} (M5.1). */
		NetworkRole role;
		/** Replaced only by {@link NetworkEngine#commitReconfigure} (M5.1); matching interfaces keep their objects. */
		Iface[] ifaces;
		/** Event identity: a new object when a reconfiguration changes the role, so listeners see the old role end. */
		Object identity = new Object();
		/** Endpoint or bridge node; null for routers. */
		Node node;
		boolean online;
		boolean enabled = true;
		/** Router LAN groups by number; empty for other roles. */
		final TreeMap<Integer, Group> groups = new TreeMap<>();
		AddressMode mode = AddressMode.AUTOMATIC;
		Ipv4Address staticAddress;
		/** When the static address was configured; lower wins conflicts. */
		long sequence;
		/** The address held (or reserved) in a router pool, and that pool's group. */
		Ipv4Address held;
		Group heldGroup;
		/** The last automatic address, offered again first (sticky addresses). */
		Ipv4Address remembered;
		/** Reported state, address and gateway. */
		AddressState state = AddressState.UNASSIGNED;
		Ipv4Address address;
		Group gateway;

		Device(DeviceId id, NetworkRole role, List<InterfaceSpec> specs) {
			this.id = id;
			this.role = role;
			this.ifaces = new Iface[specs.size()];
			for (int i = 0; i < ifaces.length; i++) {
				ifaces[i] = new Iface(this, i, specs.get(i));
			}
		}

		List<Node> nodes() {
			if (node != null) {
				return List.of(node);
			}
			List<Node> nodes = new ArrayList<>();
			for (Group g : groups.values()) {
				nodes.add(g.node);
			}
			return nodes;
		}
	}

	private final int maxDevices;
	private final Map<DeviceId, Device> devices = new HashMap<>();
	private final SubnetAllocator<Group> subnets = new SubnetAllocator<>();
	private final TreeSet<Network> networks = new TreeSet<>(NETWORK_ORDER);
	private final List<Node> dirtyNodes = new ArrayList<>();
	private final TreeSet<Network> dirtyNetworks = new TreeSet<>(NETWORK_ORDER);
	private final List<Group> routingDirty = new ArrayList<>();
	private final LinkedHashMap<RouteKey, CachedRoute> routeCache;
	private final MessageDispatcher messages;
	private WirelessCoverage coverage;
	private long nextSequence = 1;
	private long nextDomainVersion = 1;
	private long epoch;
	private long domainEpoch;
	private long routeSearches;
	/** Moves the rebuild counters (tests only: crossing the old {@code int} range). */
	void setRebuildCountersForTest(long value) {
		epoch = value;
		domainEpoch = value;
	}

	/** Route searches so far, used as their visit mark ({@code long}, never wraps). */
	private long searchEpoch;
	/** Reused by {@link #search}; empty between searches. */
	private final ArrayDeque<Network> searchQueue = new ArrayDeque<>();

	/** Membership rebuilds so far (tests: a lifecycle batch costs one). */
	private long rebuilds;

	long rebuildCount() {
		return rebuilds;
	}

	/** Depth of {@link #batch} calls; settling waits while it is positive. */
	private int batchDepth;
	private long routeCacheHits;
	private final NetworkEventTracker events = new NetworkEventTracker();
	private final NetworkEventTracker.Probe probe = new EngineProbe();
	private boolean publishing;
	private long changes;

	/** Creates an empty engine with the default limits. */
	public NetworkEngine() {
		this(NetworkLimits.MAX_DEVICES);
	}

	/**
	 * Creates an empty engine with the default route cache size.
	 *
	 * @param maxDevices the largest number of registered devices, 1 to {@link NetworkLimits#MAX_DEVICES}
	 */
	public NetworkEngine(int maxDevices) {
		this(maxDevices, NetworkLimits.DEFAULT_ROUTE_CACHE_ENTRIES);
	}

	/**
	 * Creates an empty engine with the default message limits.
	 *
	 * @param maxDevices        the largest number of registered devices, 1 to {@link NetworkLimits#MAX_DEVICES}
	 * @param routeCacheEntries the largest number of cached routes, at least 1
	 */
	public NetworkEngine(int maxDevices, int routeCacheEntries) {
		this(maxDevices, routeCacheEntries, MessageLimits.DEFAULT);
	}

	/**
	 * Creates an empty engine.
	 *
	 * @param maxDevices        the largest number of registered devices, 1 to {@link NetworkLimits#MAX_DEVICES}
	 * @param routeCacheEntries the largest number of cached routes, at least 1
	 * @param messageLimits     the message limits
	 */
	public NetworkEngine(int maxDevices, int routeCacheEntries, MessageLimits messageLimits) {
		if (maxDevices < 1 || maxDevices > NetworkLimits.MAX_DEVICES) {
			throw new IllegalArgumentException("maxDevices out of range: " + maxDevices);
		}
		if (routeCacheEntries < 1) {
			throw new IllegalArgumentException("routeCacheEntries must be positive: " + routeCacheEntries);
		}
		this.maxDevices = maxDevices;
		this.messages = new MessageDispatcher(this, messageLimits);
		this.routeCache = new LinkedHashMap<>(16, 0.75f, true) {
			private static final long serialVersionUID = 1L;

			@Override
			protected boolean removeEldestEntry(Map.Entry<RouteKey, CachedRoute> eldest) {
				return size() > routeCacheEntries;
			}
		};
	}

	// ---------------------------------------------------------------- identity

	/**
	 * Registers a device with one wired interface (LAN group 0). See {@link #register(DeviceId, NetworkRole, List)}.
	 *
	 * @param id   the permanent device id
	 * @param role the role
	 * @return {@code OK}, {@code ALREADY_REGISTERED} or {@code LIMIT_REACHED}
	 */
	public NetworkConfigResult register(DeviceId id, NetworkRole role) {
		return register(id, role, List.of(InterfaceSpec.wired()));
	}

	/**
	 * Registers a network device, offline and enabled. A router gets one LAN group per group number
	 * its interfaces use, plus group 0. Group 0 is in {@link LanGroupMode#SUBNET} mode with the lowest
	 * free automatic subnet (none if every automatic subnet is taken); the others are
	 * {@link LanGroupMode#TRANSIT}.
	 *
	 * @param id         the permanent device id
	 * @param role       the role
	 * @param interfaces 1 to {@link NetworkLimits#MAX_INTERFACES} interfaces; only routers may use LAN groups other than 0
	 * @return {@code OK}, {@code ALREADY_REGISTERED}, {@code LIMIT_REACHED} or {@code INVALID_INTERFACES}
	 */
	public NetworkConfigResult register(DeviceId id, NetworkRole role, List<InterfaceSpec> interfaces) {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(role, "role");
		List<InterfaceSpec> specs = List.copyOf(interfaces);
		if (devices.containsKey(id)) {
			return NetworkConfigResult.ALREADY_REGISTERED;
		}
		if (specs.isEmpty() || specs.size() > NetworkLimits.MAX_INTERFACES
				|| (role != NetworkRole.ROUTER && specs.stream().anyMatch(s -> s.lanGroup() != 0))) {
			return NetworkConfigResult.INVALID_INTERFACES;
		}
		if (devices.size() >= maxDevices) {
			return NetworkConfigResult.LIMIT_REACHED;
		}
		Device device = new Device(id, role, specs);
		devices.put(id, device);
		events.device(id);
		if (role == NetworkRole.ROUTER) {
			Group first = group(device, 0);
			first.mode = LanGroupMode.SUBNET;
			for (Iface iface : device.ifaces) {
				group(device, iface.lanGroup).ifaces.add(iface);
			}
			Ipv4Subnet subnet = subnets.nextAutomatic(null, null);
			if (subnet != null) {
				addSubnet(first, subnet, true);
			}
		} else {
			device.node = new Node(device, null);
			dirtyNodes.add(device.node);
		}
		settle();
		return NetworkConfigResult.OK;
	}

	/**
	 * Removes a device and everything configured for it: its cables and associations, its address
	 * or reservation, and for a router its subnets (its automatic devices lose their addresses).
	 *
	 * @param id the device id
	 * @return {@code OK}, or {@code UNKNOWN_DEVICE} (nothing happens)
	 */
	public NetworkConfigResult unregister(DeviceId id) {
		Device device = devices.get(Objects.requireNonNull(id, "id"));
		if (device == null) {
			return NetworkConfigResult.UNKNOWN_DEVICE;
		}
		touchDevice(device);
		for (Iface iface : device.ifaces) {
			for (Link link : iface.links()) {
				removeLink(link);
			}
		}
		if (device.role == NetworkRole.ROUTER) {
			for (Group group : device.groups.values()) {
				dropSubnet(group);
				events.group(group.ref);
				events.routing(group.ref);
			}
		} else {
			releaseClaim(device);
		}
		events.device(id);
		for (Node node : device.nodes()) {
			node.removed = true;
		}
		devices.remove(id);
		messages.forget(id);
		settle();
		return NetworkConfigResult.OK;
	}

	/**
	 * Sets whether a device is currently available (M5: its host is loaded). Going offline keeps its
	 * configuration, links and reservation; coming back re-checks its wireless range.
	 *
	 * @param id     the device id
	 * @param online the new state
	 * @return {@code OK} or {@code UNKNOWN_DEVICE}
	 */
	public NetworkConfigResult setOnline(DeviceId id, boolean online) {
		Device device = devices.get(id);
		if (device == null) {
			return NetworkConfigResult.UNKNOWN_DEVICE;
		}
		if (device.online != online) {
			device.online = online;
			events.device(id);
			routingDirty.addAll(device.groups.values());
			if (online) {
				refreshRange(device);
			}
			touchDevice(device);
			settle();
		}
		return NetworkConfigResult.OK;
	}

	/**
	 * Enables or disables a device (configuration). A disabled device takes part in no network but
	 * keeps its configuration and reservation, like an offline one.
	 *
	 * @param id      the device id
	 * @param enabled the new state
	 * @return {@code OK} or {@code UNKNOWN_DEVICE}
	 */
	public NetworkConfigResult setEnabled(DeviceId id, boolean enabled) {
		Device device = devices.get(id);
		if (device == null) {
			return NetworkConfigResult.UNKNOWN_DEVICE;
		}
		if (device.enabled != enabled) {
			device.enabled = enabled;
			events.device(id);
			routingDirty.addAll(device.groups.values());
			touchDevice(device);
			settle();
		}
		return NetworkConfigResult.OK;
	}

	/**
	 * Whether a device is registered.
	 *
	 * @param id the device id
	 * @return {@code true} if registered
	 */
	public boolean isRegistered(DeviceId id) {
		return devices.containsKey(id);
	}

	/**
	 * Returns the number of registered devices.
	 *
	 * @return the count
	 */
	public int deviceCount() {
		return devices.size();
	}

	// ---------------------------------------------------------------- reconfiguration (M5.1, additive)

	/** Commit steps, as reported to the fault hook ({@link #setReconfigureFaultsForTest}). */
	static final int STEP_LINKS = 1;
	static final int STEP_HANDLERS = 2;
	static final int STEP_ROLE_STRUCTURE = 3;
	static final int STEP_INTERFACES = 4;
	static final int STEP_GROUPS = 5;
	/** After the engine changed, just before the caller's {@code onApplied} runs. */
	static final int STEP_APPLIED = 6;

	/**
	 * Called after <em>every</em> individual change a commit makes (each link, group, claim, subnet
	 * and interface list), with the step it belongs to; tests throw from it at every call in turn to
	 * check that a failure at any point is rolled back.
	 */
	interface ReconfigureFaults {
		void reached(int step);
	}

	private ReconfigureFaults reconfigureFaults = step -> {
	};

	/** Installs a fault hook (tests only). */
	void setReconfigureFaultsForTest(ReconfigureFaults faults) {
		reconfigureFaults = Objects.requireNonNull(faults, "faults");
	}

	/**
	 * Works out what changing a registered device's role or interfaces would do, without changing
	 * anything (docs/NETWORK_SYSTEM.md §17.3 S2, M5-Q5). Interface {@code i} of the new declaration
	 * keeps the stored interface {@code i} (its enabled flag, cable, wireless network and
	 * associations) when both have the same kind and LAN group. The device keeps its enabled flag and
	 * access rules. It keeps its address configuration unless the role changes to or from
	 * {@link NetworkRole#ROUTER}; a router keeps the LAN groups (mode and subnet) it still declares.
	 * Everything else that is not a default value is listed in {@link ReconfigurePlan#quarantine()}.
	 *
	 * @param id         the device
	 * @param role       the declared role
	 * @param interfaces the declared interfaces
	 * @return the plan
	 */
	public ReconfigurePlan planReconfigure(DeviceId id, NetworkRole role, List<InterfaceSpec> interfaces) {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(role, "role");
		List<InterfaceSpec> specs = List.copyOf(interfaces);
		Device device = devices.get(id);
		if (device == null) {
			return new ReconfigurePlan(this, ReconfigurePlan.Status.UNKNOWN_DEVICE, id, null, null, role, specs, List.of(), changes, null);
		}
		List<InterfaceSpec> current = specsOf(device);
		if (invalidInterfaces(role, specs)) {
			return new ReconfigurePlan(this, ReconfigurePlan.Status.INVALID_INTERFACES, id, device.role, current, role, specs, List.of(), changes, null);
		}
		if (role == device.role && specs.equals(current)) {
			return new ReconfigurePlan(this, ReconfigurePlan.Status.UNCHANGED, id, device.role, current, role, specs, List.of(), changes, null);
		}
		boolean[] kept = new boolean[specs.size()];
		for (int i = 0; i < kept.length; i++) {
			kept[i] = i < device.ifaces.length && device.ifaces[i].kind == specs.get(i).kind() && device.ifaces[i].lanGroup == specs.get(i).lanGroup();
		}
		boolean routerChange = (device.role == NetworkRole.ROUTER) != (role == NetworkRole.ROUTER);
		List<QuarantinedSetting> quarantine = new ArrayList<>();
		if (routerChange && device.role != NetworkRole.ROUTER) {
			QuarantinedSetting.Addressing addressing = new QuarantinedSetting.Addressing(device.mode, Optional.ofNullable(device.staticAddress),
					device.sequence, Optional.ofNullable(device.held), Optional.ofNullable(device.remembered));
			if (device.mode != AddressMode.AUTOMATIC || device.staticAddress != null || device.held != null || device.remembered != null) {
				quarantine.add(new QuarantinedSetting(id, QuarantinedSetting.Scope.ADDRESSING, -1, addressing));
			}
		}
		if (device.role == NetworkRole.ROUTER) {
			Set<Integer> keptGroups = routerChange ? Set.of() : groupsOf(specs);
			for (Group g : device.groups.values()) {
				int number = g.ref.group();
				LanGroupMode defaultMode = number == 0 ? LanGroupMode.SUBNET : LanGroupMode.TRANSIT;
				if (!keptGroups.contains(number) && (g.subnet != null || g.mode != defaultMode)) {
					quarantine.add(new QuarantinedSetting(id, QuarantinedSetting.Scope.LAN_GROUP, number,
							new NetworkSnapshot.GroupEntry(number, g.mode, Optional.ofNullable(g.subnet), g.automatic)));
				}
			}
		}
		List<Integer> dropped = new ArrayList<>();
		for (int i = 0; i < device.ifaces.length; i++) {
			if (i >= kept.length || !kept[i]) {
				dropped.add(i);
			}
		}
		for (int i : dropped) {
			Iface iface = device.ifaces[i];
			if (!iface.enabled || iface.wireless != null) {
				quarantine.add(new QuarantinedSetting(id, QuarantinedSetting.Scope.INTERFACE, i,
						new NetworkSnapshot.InterfaceEntry(iface.kind, iface.lanGroup, iface.enabled, Optional.ofNullable(iface.wireless))));
			}
		}
		for (int i : dropped) {
			Iface iface = device.ifaces[i];
			if (iface.wired != null) {
				InterfaceRef a = iface.ref;
				InterfaceRef b = iface.wired.other(iface).ref;
				quarantine.add(new QuarantinedSetting(id, QuarantinedSetting.Scope.WIRED, i,
						a.compareTo(b) < 0 ? new NetworkSnapshot.WiredEntry(a, b, iface.wired.enabled) : new NetworkSnapshot.WiredEntry(b, a, iface.wired.enabled)));
			}
		}
		for (int i : dropped) {
			Iface iface = device.ifaces[i];
			if (iface.association != null) {
				quarantine.add(new QuarantinedSetting(id, QuarantinedSetting.Scope.ASSOCIATION, i,
						new NetworkSnapshot.AssociationEntry(iface.ref, iface.association.b.ref, Optional.ofNullable(iface.association.key))));
			}
			for (Link link : iface.clients.values()) {
				quarantine.add(new QuarantinedSetting(id, QuarantinedSetting.Scope.ASSOCIATION, i,
						new NetworkSnapshot.AssociationEntry(link.a.ref, iface.ref, Optional.ofNullable(link.key))));
			}
		}
		return new ReconfigurePlan(this, ReconfigurePlan.Status.CHANGE, id, device.role, current, role, specs, quarantine, changes, kept);
	}

	/**
	 * Applies a plan from {@link #planReconfigure} atomically. The plan is checked again first: if
	 * the engine changed so that the plan would now do anything else, nothing happens
	 * ({@link ReconfigureResult.Status#STALE_PLAN}). Otherwise the device gets its new role and
	 * interfaces in place (same identity, same {@link DeviceId}), what the plan listed is removed,
	 * and the device's message handlers are removed (its owner installs them again). If any step
	 * fails, every change is undone before this returns ({@link ReconfigureResult.Status#FAILED}):
	 * configuration, derived state, handlers, the subnet allocator and {@link #changeCount()} are as
	 * before, and because events are only differences from what was last published, nothing of the
	 * attempt is ever reported.
	 *
	 * @param plan the plan
	 * @return the result
	 */
	public ReconfigureResult commitReconfigure(ReconfigurePlan plan) {
		return commitReconfigure(plan, () -> {
		});
	}

	/**
	 * {@link #commitReconfigure(ReconfigurePlan)}, running {@code onApplied} inside the same
	 * transaction: after every engine change is made and before anything is settled or can be
	 * published. If {@code onApplied} throws, the engine change is rolled back as for any other
	 * failure. M5.1 uses it to store the quarantined settings atomically with the change
	 * ({@code onApplied} must itself be all-or-nothing).
	 *
	 * <p>Any {@link Throwable} rolls the change back. A {@link RuntimeException} (or a checked
	 * exception) gives {@link ReconfigureResult.Status#FAILED}; an {@link Error} is rethrown after the
	 * rollback.
	 *
	 * @param plan      the plan
	 * @param onApplied run after the engine changed, inside the transaction
	 * @return the result
	 */
	public ReconfigureResult commitReconfigure(ReconfigurePlan plan, Runnable onApplied) {
		Objects.requireNonNull(plan, "plan");
		Objects.requireNonNull(onApplied, "onApplied");
		if (plan.status() != ReconfigurePlan.Status.CHANGE) {
			return ReconfigureResult.NOT_APPLICABLE;
		}
		if (plan.engine() != this) {
			return ReconfigureResult.STALE_PLAN;
		}
		ReconfigurePlan fresh = planReconfigure(plan.device(), plan.toRole(), plan.toInterfaces());
		if (fresh.status() != ReconfigurePlan.Status.CHANGE || fresh.fromRole() != plan.fromRole()
				|| !fresh.fromInterfaces().equals(plan.fromInterfaces()) || !fresh.quarantine().equals(plan.quarantine())) {
			return ReconfigureResult.STALE_PLAN;
		}
		Device device = devices.get(plan.device());
		long changesBefore = changes;
		ReconfigureUndo undo = new ReconfigureUndo(device);
		try {
			applyReconfigure(device, fresh, undo);
			reconfigureFaults.reached(STEP_APPLIED);
			onApplied.run();
		} catch (Throwable failure) {
			try {
				undo.rollback();
				settle();
			} catch (Throwable rollbackFailure) {
				rollbackFailure.addSuppressed(failure);
				throw rollbackFailure;
			}
			changes = changesBefore; // nothing changed: the world save must not see a change
			if (failure instanceof Error error) {
				throw error;
			}
			return ReconfigureResult.failed(failure.toString());
		}
		settle();
		return ReconfigureResult.APPLIED;
	}

	private void applyReconfigure(Device device, ReconfigurePlan plan, ReconfigureUndo undo) {
		NetworkRole newRole = plan.toRole();
		List<InterfaceSpec> specs = plan.toInterfaces();
		boolean routerChange = (device.role == NetworkRole.ROUTER) != (newRole == NetworkRole.ROUTER);
		Iface[] old = device.ifaces;
		boolean[] keepOld = new boolean[old.length];
		for (int i = 0; i < old.length; i++) {
			keepOld[i] = plan.kept(i);
		}
		touchDevice(device);
		events.device(device.id);

		for (int i = 0; i < old.length; i++) {
			if (!keepOld[i]) {
				for (Link link : old[i].links()) {
					undo.links.add(link);
					removeLink(link);
					reconfigureFaults.reached(STEP_LINKS);
				}
			}
		}
		reconfigureFaults.reached(STEP_LINKS);

		undo.handlers = messages.takeHandlers(device.id);
		undo.handlersTaken = true;
		reconfigureFaults.reached(STEP_HANDLERS);

		if (routerChange) {
			if (device.role == NetworkRole.ROUTER) {
				for (Group g : List.copyOf(device.groups.values())) {
					removeGroup(device, g, undo);
					reconfigureFaults.reached(STEP_ROLE_STRUCTURE);
				}
			} else {
				if (device.heldGroup != null) {
					undo.releasedGroup = device.heldGroup;
					undo.releasedAddress = device.held;
					releaseClaim(device);
					reconfigureFaults.reached(STEP_ROLE_STRUCTURE);
				}
				device.node.removed = true;
				device.node = null;
				reconfigureFaults.reached(STEP_ROLE_STRUCTURE);
			}
			device.mode = AddressMode.AUTOMATIC;
			device.staticAddress = null;
			device.sequence = 0;
			device.remembered = null;
			reconfigureFaults.reached(STEP_ROLE_STRUCTURE);
			report(device, AddressState.UNASSIGNED, null, null);
			device.identity = new Object(); // listeners see the old role end and the new one begin
		}
		reconfigureFaults.reached(STEP_ROLE_STRUCTURE);

		Iface[] fresh = new Iface[specs.size()];
		for (int i = 0; i < fresh.length; i++) {
			fresh[i] = plan.kept(i) ? old[i] : new Iface(device, i, specs.get(i));
		}
		device.ifaces = fresh;
		reconfigureFaults.reached(STEP_INTERFACES);
		device.role = newRole;
		reconfigureFaults.reached(STEP_INTERFACES);

		if (newRole == NetworkRole.ROUTER) {
			if (!routerChange) {
				for (int i = 0; i < old.length; i++) {
					if (!keepOld[i]) {
						Group g = device.groups.get(old[i].lanGroup);
						undo.saveIfaces(g);
						g.ifaces.remove(old[i]);
						reconfigureFaults.reached(STEP_GROUPS);
					}
				}
				Set<Integer> used = groupsOf(specs);
				for (Group g : List.copyOf(device.groups.values())) {
					if (!used.contains(g.ref.group())) {
						removeGroup(device, g, undo);
						reconfigureFaults.reached(STEP_GROUPS);
					}
				}
				for (int i = 0; i < fresh.length; i++) {
					if (!plan.kept(i)) {
						Group g = groupFor(device, fresh[i].lanGroup, undo);
						reconfigureFaults.reached(STEP_GROUPS);
						undo.saveIfaces(g);
						g.ifaces.add(fresh[i]);
						reconfigureFaults.reached(STEP_GROUPS);
					}
				}
			} else {
				Group first = groupFor(device, 0, undo);
				first.mode = LanGroupMode.SUBNET;
				reconfigureFaults.reached(STEP_GROUPS);
				for (Iface iface : fresh) {
					groupFor(device, iface.lanGroup, undo).ifaces.add(iface);
					reconfigureFaults.reached(STEP_GROUPS);
				}
				Ipv4Subnet subnet = subnets.nextAutomatic(null, null);
				reconfigureFaults.reached(STEP_GROUPS); // the allocator's cursor may have moved
				if (subnet != null) {
					addSubnet(first, subnet, true);
					undo.createdSubnet = subnet;
					reconfigureFaults.reached(STEP_GROUPS);
				}
			}
			routingDirty.addAll(device.groups.values());
		} else if (routerChange) {
			device.node = new Node(device, null);
			undo.createdNode = device.node;
		}
		reconfigureFaults.reached(STEP_GROUPS);
		touchDevice(device);
	}

	/** Removes one LAN group of a router, recording everything needed to put it back. */
	private void removeGroup(Device router, Group g, ReconfigureUndo undo) {
		undo.droppedGroups.add(new DroppedGroup(g, g.mode, g.subnet, g.pool, g.automatic, new TreeMap<>(g.claimants),
				g.claimants.values().stream().map(c -> new HeldAddress(c, c.held, c.heldGroup)).toList()));
		dropSubnet(g);
		g.node.removed = true;
		router.groups.remove(g.ref.group());
		router.groupOrder = router.groups.values().toArray(new Group[0]);
		events.group(g.ref);
		events.routing(g.ref);
	}

	private Group groupFor(Device router, int number, ReconfigureUndo undo) {
		Group existing = router.groups.get(number);
		if (existing != null) {
			return existing;
		}
		Group created = group(router, number);
		undo.createdGroups.add(created);
		return created;
	}

	private static Set<Integer> groupsOf(List<InterfaceSpec> specs) {
		Set<Integer> groups = new HashSet<>();
		groups.add(0);
		for (InterfaceSpec spec : specs) {
			groups.add(spec.lanGroup());
		}
		return groups;
	}

	private static List<InterfaceSpec> specsOf(Device device) {
		List<InterfaceSpec> specs = new ArrayList<>(device.ifaces.length);
		for (Iface iface : device.ifaces) {
			specs.add(new InterfaceSpec(iface.kind, iface.lanGroup));
		}
		return specs;
	}

	private static boolean invalidInterfaces(NetworkRole role, List<InterfaceSpec> specs) {
		return specs.isEmpty() || specs.size() > NetworkLimits.MAX_INTERFACES
				|| (role != NetworkRole.ROUTER && specs.stream().anyMatch(s -> s.lanGroup() != 0));
	}

	private record HeldAddress(Device device, Ipv4Address held, Group heldGroup) {
	}

	private record DroppedGroup(Group group, LanGroupMode mode, Ipv4Subnet subnet, AddressPool pool, boolean automatic,
			TreeMap<DeviceId, Device> claimants, List<HeldAddress> held) {
	}

	/** Everything a reconfiguration changed, so a failure can put it all back. */
	private final class ReconfigureUndo {
		final Device device;
		final NetworkRole role;
		final Iface[] ifaces;
		final Node node;
		final Object identity;
		final TreeMap<Integer, Group> groups;
		final Group[] groupOrder;
		final AddressMode mode;
		final Ipv4Address staticAddress;
		final long sequence;
		final Ipv4Address held;
		final Group heldGroup;
		final Ipv4Address remembered;
		final AddressState state;
		final Ipv4Address address;
		final Group gateway;
		final int subnetCursor;
		final List<Link> links = new ArrayList<>();
		final List<DroppedGroup> droppedGroups = new ArrayList<>();
		final List<Group> createdGroups = new ArrayList<>();
		final IdentityHashMap<Group, List<Iface>> savedIfaces = new IdentityHashMap<>();
		Map<NamespacedId, MessageHandler> handlers = Map.of();
		boolean handlersTaken;
		Group releasedGroup;
		Ipv4Address releasedAddress;
		Ipv4Subnet createdSubnet;
		Node createdNode;

		ReconfigureUndo(Device device) {
			this.device = device;
			this.role = device.role;
			this.ifaces = device.ifaces;
			this.node = device.node;
			this.identity = device.identity;
			this.groups = new TreeMap<>(device.groups);
			this.groupOrder = device.groupOrder;
			this.mode = device.mode;
			this.staticAddress = device.staticAddress;
			this.sequence = device.sequence;
			this.held = device.held;
			this.heldGroup = device.heldGroup;
			this.remembered = device.remembered;
			this.state = device.state;
			this.address = device.address;
			this.gateway = device.gateway;
			this.subnetCursor = subnets.cursor();
		}

		void saveIfaces(Group group) {
			savedIfaces.computeIfAbsent(group, g -> new ArrayList<>(g.ifaces));
		}

		/** Puts everything back, newest change first. */
		void rollback() {
			if (createdNode != null) {
				createdNode.removed = true;
			}
			if (createdSubnet != null) {
				subnets.remove(createdSubnet);
			}
			for (Group created : createdGroups.reversed()) {
				created.node.removed = true;
				device.groups.remove(created.ref.group());
			}
			for (Map.Entry<Group, List<Iface>> entry : savedIfaces.entrySet()) {
				entry.getKey().ifaces.clear();
				entry.getKey().ifaces.addAll(entry.getValue());
			}
			for (DroppedGroup dropped : droppedGroups.reversed()) {
				Group g = dropped.group();
				g.mode = dropped.mode();
				g.subnet = dropped.subnet();
				g.pool = dropped.pool();
				g.automatic = dropped.automatic();
				if (dropped.subnet() != null) {
					subnets.put(dropped.subnet(), g);
				}
				g.claimants.clear();
				g.claimants.putAll(dropped.claimants());
				for (HeldAddress h : dropped.held()) {
					h.device().held = h.held();
					h.device().heldGroup = h.heldGroup();
				}
				g.node.removed = false;
				dirtyNodes.add(g.node);
				events.group(g.ref);
			}
			device.groups.clear();
			device.groups.putAll(groups);
			device.groupOrder = groupOrder;
			device.ifaces = ifaces;
			device.role = role;
			device.identity = identity;
			device.node = node;
			if (node != null) {
				node.removed = false;
			}
			device.mode = mode;
			device.staticAddress = staticAddress;
			device.sequence = sequence;
			device.remembered = remembered;
			device.state = state;
			device.address = address;
			device.gateway = gateway;
			device.held = held;
			device.heldGroup = heldGroup;
			if (releasedGroup != null) {
				releasedGroup.pool.claim(releasedAddress, device.id);
				releasedGroup.claimants.put(device.id, device);
			}
			if (handlersTaken) {
				messages.restoreHandlers(device.id, handlers);
			}
			for (Link link : links.reversed()) {
				if (link.wireless) {
					link.a.association = link;
					link.b.clients.put(link.a.ref, link);
				} else {
					link.a.wired = link;
					link.b.wired = link;
				}
				touchLink(link);
			}
			touchDevice(device);
			if (device.role == NetworkRole.ROUTER) {
				routingDirty.addAll(device.groups.values());
			}
			events.device(device.id);
			subnets.cursor(subnetCursor); // last: removing and re-adding subnets above moves it too
		}
	}

	/**
	 * Removes every message handler of a device (M5.1: on every offline path, and whenever its host
	 * is bound again, so no handler keeps a reference to an old host). Its access rules and queued
	 * messages are untouched. Unknown devices are ignored.
	 *
	 * @param id the device
	 * @return the number of handlers removed
	 */
	public int unlistenAll(DeviceId id) {
		return messages.takeHandlers(Objects.requireNonNull(id, "id")).size();
	}

	/**
	 * Removes the message handlers of every device (M5.1: server stop, §17.3 S4).
	 *
	 * @return the number of handlers removed
	 */
	public int unlistenAllDevices() {
		int removed = 0;
		for (DeviceId id : devices.keySet()) {
			removed += messages.takeHandlers(id).size();
		}
		return removed;
	}

	/** The subnet allocator's search position (tests: a failed reconfiguration must restore it). */
	int subnetCursorForTest() {
		return subnets.cursor();
	}

	/**
	 * Returns how many message handlers a device has (diagnostics and tests).
	 *
	 * @param id the device
	 * @return the count, 0 for unknown devices
	 */
	public int handlerCount(DeviceId id) {
		return messages.handlerCount(Objects.requireNonNull(id, "id"));
	}

	// ---------------------------------------------------------------- interfaces and links

	/**
	 * Enables or disables one interface. A disabled interface keeps its cable or associations, but
	 * they carry nothing.
	 *
	 * @param ref     the interface
	 * @param enabled the new state
	 * @return {@code OK}, {@code UNKNOWN_DEVICE} or {@code UNKNOWN_INTERFACE}
	 */
	public NetworkConfigResult setInterfaceEnabled(InterfaceRef ref, boolean enabled) {
		NetworkConfigResult problem = checkIface(ref);
		if (problem != null) {
			return problem;
		}
		Iface iface = iface(ref);
		if (iface.enabled != enabled) {
			iface.enabled = enabled;
			touchDevice(iface.device);
			settle();
		}
		return NetworkConfigResult.OK;
	}

	/**
	 * Connects two wired interfaces of different devices with a cable. Devices may be offline: a
	 * cable is configuration and carries traffic once both ends are usable. Distance and dimension
	 * play no part.
	 *
	 * @param a one end
	 * @param b the other end
	 * @return {@code OK}, {@code UNKNOWN_DEVICE}, {@code UNKNOWN_INTERFACE}, {@code INCOMPATIBLE_INTERFACES},
	 *         {@code SAME_DEVICE} or {@code ALREADY_CONNECTED} (either end already has a cable)
	 */
	public NetworkConfigResult connect(InterfaceRef a, InterfaceRef b) {
		NetworkConfigResult problem = checkIface(a);
		if (problem == null) {
			problem = checkIface(b);
		}
		if (problem != null) {
			return problem;
		}
		Iface first = iface(a);
		Iface second = iface(b);
		if (first.kind != InterfaceKind.WIRED || second.kind != InterfaceKind.WIRED) {
			return NetworkConfigResult.INCOMPATIBLE_INTERFACES;
		}
		if (first.device == second.device) {
			return NetworkConfigResult.SAME_DEVICE;
		}
		if (first.wired != null || second.wired != null) {
			return NetworkConfigResult.ALREADY_CONNECTED;
		}
		Link link = new Link(first, second, false);
		first.wired = link;
		second.wired = link;
		touchLink(link);
		settle();
		return NetworkConfigResult.OK;
	}

	/**
	 * Removes the cable on a wired interface.
	 *
	 * @param ref either end
	 * @return {@code OK}, {@code UNKNOWN_DEVICE}, {@code UNKNOWN_INTERFACE} or {@code NOT_CONNECTED}
	 */
	public NetworkConfigResult disconnect(InterfaceRef ref) {
		NetworkConfigResult problem = checkIface(ref);
		if (problem != null) {
			return problem;
		}
		Link link = iface(ref).wired;
		if (link == null) {
			return NetworkConfigResult.NOT_CONNECTED;
		}
		removeLink(link);
		settle();
		return NetworkConfigResult.OK;
	}

	/**
	 * Enables or disables the cable on a wired interface without removing it.
	 *
	 * @param ref     either end
	 * @param enabled the new state
	 * @return {@code OK}, {@code UNKNOWN_DEVICE}, {@code UNKNOWN_INTERFACE} or {@code NOT_CONNECTED}
	 */
	public NetworkConfigResult setConnectionEnabled(InterfaceRef ref, boolean enabled) {
		NetworkConfigResult problem = checkIface(ref);
		if (problem != null) {
			return problem;
		}
		Link link = iface(ref).wired;
		if (link == null) {
			return NetworkConfigResult.NOT_CONNECTED;
		}
		if (link.enabled != enabled) {
			link.enabled = enabled;
			touchLink(link);
			settle();
		}
		return NetworkConfigResult.OK;
	}

	/**
	 * Sets the wireless network an access-point interface hosts. Changing the key leaves existing
	 * associations remembered but inactive until their clients associate again with the new key.
	 *
	 * @param ap     the access-point interface
	 * @param config the network
	 * @return {@code OK}, {@code UNKNOWN_DEVICE}, {@code UNKNOWN_INTERFACE} or {@code INCOMPATIBLE_INTERFACES}
	 */
	public NetworkConfigResult setWirelessNetwork(InterfaceRef ap, WirelessNetworkConfig config) {
		Objects.requireNonNull(config, "config");
		NetworkConfigResult problem = checkIface(ap);
		if (problem != null) {
			return problem;
		}
		Iface iface = iface(ap);
		if (iface.kind != InterfaceKind.WIRELESS_AP) {
			return NetworkConfigResult.INCOMPATIBLE_INTERFACES;
		}
		iface.wireless = config;
		touchDevice(iface.device);
		settle();
		return NetworkConfigResult.OK;
	}

	/**
	 * Removes the wireless network of an access-point interface and forgets all its associations.
	 *
	 * @param ap the access-point interface
	 * @return {@code OK}, {@code UNKNOWN_DEVICE}, {@code UNKNOWN_INTERFACE} or {@code INCOMPATIBLE_INTERFACES}
	 */
	public NetworkConfigResult clearWirelessNetwork(InterfaceRef ap) {
		NetworkConfigResult problem = checkIface(ap);
		if (problem != null) {
			return problem;
		}
		Iface iface = iface(ap);
		if (iface.kind != InterfaceKind.WIRELESS_AP) {
			return NetworkConfigResult.INCOMPATIBLE_INTERFACES;
		}
		for (Link link : iface.links()) {
			removeLink(link);
		}
		iface.wireless = null;
		touchDevice(iface.device);
		settle();
		return NetworkConfigResult.OK;
	}

	/**
	 * Associates a wireless client with an access point. The association is remembered and becomes
	 * active whenever both devices are usable, the network is enabled, the key still matches and the
	 * client is in range. A client already associated elsewhere moves to the new access point.
	 *
	 * @param client the client interface
	 * @param ap     the access-point interface
	 * @param key    the key, or {@code null} for an open network
	 * @return {@code OK}, {@code UNKNOWN_DEVICE}, {@code UNKNOWN_INTERFACE}, {@code INCOMPATIBLE_INTERFACES},
	 *         {@code SAME_DEVICE}, {@code NO_WIRELESS_NETWORK}, {@code WRONG_KEY}, {@code OUT_OF_RANGE} or
	 *         {@code ACCESS_POINT_FULL}
	 */
	public NetworkConfigResult associate(InterfaceRef client, InterfaceRef ap, String key) {
		NetworkConfigResult problem = checkIface(client);
		if (problem == null) {
			problem = checkIface(ap);
		}
		if (problem != null) {
			return problem;
		}
		Iface c = iface(client);
		Iface a = iface(ap);
		if (c.kind != InterfaceKind.WIRELESS_CLIENT || a.kind != InterfaceKind.WIRELESS_AP) {
			return NetworkConfigResult.INCOMPATIBLE_INTERFACES;
		}
		if (c.device == a.device) {
			return NetworkConfigResult.SAME_DEVICE;
		}
		if (a.wireless == null || !a.wireless.enabled()) {
			return NetworkConfigResult.NO_WIRELESS_NETWORK;
		}
		if (!Objects.equals(a.wireless.key().orElse(null), key)) {
			return NetworkConfigResult.WRONG_KEY;
		}
		if (!inRange(c.device, a.device)) {
			return NetworkConfigResult.OUT_OF_RANGE;
		}
		if (c.association != null && c.association.b == a) {
			if (!Objects.equals(c.association.key, key) || !c.association.inRange) {
				c.association.key = key;
				c.association.inRange = true;
				touchLink(c.association);
				settle();
			}
			return NetworkConfigResult.OK;
		}
		if (a.clients.size() >= NetworkLimits.MAX_ACCESS_POINT_CLIENTS) {
			return NetworkConfigResult.ACCESS_POINT_FULL;
		}
		if (c.association != null) {
			removeLink(c.association);
		}
		Link link = new Link(c, a, true);
		link.key = key;
		link.inRange = true;
		c.association = link;
		a.clients.put(c.ref, link);
		touchLink(link);
		settle();
		return NetworkConfigResult.OK;
	}

	/**
	 * Forgets a wireless client's association.
	 *
	 * @param client the client interface
	 * @return {@code OK}, {@code UNKNOWN_DEVICE}, {@code UNKNOWN_INTERFACE} or {@code NOT_CONNECTED}
	 */
	public NetworkConfigResult disassociate(InterfaceRef client) {
		NetworkConfigResult problem = checkIface(client);
		if (problem != null) {
			return problem;
		}
		Link link = iface(client).association;
		if (link == null) {
			return NetworkConfigResult.NOT_CONNECTED;
		}
		removeLink(link);
		settle();
		return NetworkConfigResult.OK;
	}

	/**
	 * Sets the range callback (null: everything in range) and re-checks every association.
	 *
	 * @param coverage the callback, or {@code null}
	 */
	public void setWirelessCoverage(WirelessCoverage coverage) {
		this.coverage = coverage;
		List<DeviceId> ids = new ArrayList<>(devices.keySet());
		ids.sort(null);
		for (DeviceId id : ids) {
			refreshRange(devices.get(id));
		}
		settle();
	}

	/**
	 * Tells the engine that a device moved or changed range: its associations are re-checked with
	 * the coverage callback.
	 *
	 * @param id the device
	 * @return {@code OK} or {@code UNKNOWN_DEVICE}
	 */
	public NetworkConfigResult coverageChanged(DeviceId id) {
		Device device = devices.get(id);
		if (device == null) {
			return NetworkConfigResult.UNKNOWN_DEVICE;
		}
		refreshRange(device);
		settle();
		return NetworkConfigResult.OK;
	}

	// ---------------------------------------------------------------- endpoint and bridge addressing

	/**
	 * Releases an automatic-mode device's address or reservation and forgets its remembered address
	 * (the admin release of docs/NETWORK_SYSTEM.md §4.4). A device that is online in a managed network
	 * immediately gets the lowest free address again.
	 *
	 * @param id the device
	 * @return {@code OK}, {@code UNKNOWN_DEVICE}, {@code WRONG_ROLE} or {@code NOT_AUTOMATIC}
	 */
	public NetworkConfigResult releaseAddress(DeviceId id) {
		Device device = devices.get(id);
		if (device == null) {
			return NetworkConfigResult.UNKNOWN_DEVICE;
		}
		if (device.role == NetworkRole.ROUTER) {
			return NetworkConfigResult.WRONG_ROLE;
		}
		if (device.mode != AddressMode.AUTOMATIC) {
			return NetworkConfigResult.NOT_AUTOMATIC;
		}
		releaseClaim(device);
		device.remembered = null;
		markNetwork(device.node);
		settle();
		return NetworkConfigResult.OK;
	}

	/**
	 * Gives an endpoint or bridge a static address. It must be usable unicast. If the device is
	 * online in a managed network, it must also be a host of the gateway's subnet that no other device
	 * holds or reserves; in an unmanaged network no other static device of that network may use it.
	 * An offline device's address is checked against its network when it comes back. Any other
	 * address the device held is released (it may keep the one it already holds as its static one).
	 *
	 * @param id      the device
	 * @param address the static address
	 * @return {@code OK}, {@code UNKNOWN_DEVICE}, {@code WRONG_ROLE}, {@code INVALID_ADDRESS} or {@code ADDRESS_IN_USE}
	 */
	public NetworkConfigResult setStatic(DeviceId id, Ipv4Address address) {
		Objects.requireNonNull(address, "address");
		Device device = devices.get(id);
		if (device == null) {
			return NetworkConfigResult.UNKNOWN_DEVICE;
		}
		if (device.role == NetworkRole.ROUTER) {
			return NetworkConfigResult.WRONG_ROLE;
		}
		if (!address.isUsableUnicast()) {
			return NetworkConfigResult.INVALID_ADDRESS;
		}
		if (usable(device)) {
			Network network = device.node.network;
			Group gateway = network.gateway;
			if (gateway != null) {
				if (!gateway.subnet.isHostAddress(address)) {
					return NetworkConfigResult.INVALID_ADDRESS;
				}
				DeviceId holder = gateway.pool.holder(address);
				if (holder != null && !holder.equals(id)) {
					return NetworkConfigResult.ADDRESS_IN_USE;
				}
			} else {
				for (Node node : network.nodes) {
					Device other = node.device;
					if (other != device && node.group == null && other.mode == AddressMode.STATIC
							&& other.state == AddressState.ASSIGNED && address.equals(other.staticAddress)) {
						return NetworkConfigResult.ADDRESS_IN_USE;
					}
				}
			}
		}
		if (device.mode == AddressMode.STATIC && address.equals(device.staticAddress)) {
			return NetworkConfigResult.OK;
		}
		if (device.held != null && !device.held.equals(address)) {
			releaseClaim(device);
		}
		device.mode = AddressMode.STATIC;
		device.staticAddress = address;
		device.sequence = nextSequence++;
		markNetwork(device.node);
		settle();
		return NetworkConfigResult.OK;
	}

	/**
	 * Switches an endpoint or bridge to automatic mode, releasing its static address. In a managed
	 * network it gets an address at once.
	 *
	 * @param id the device
	 * @return {@code OK}, {@code UNKNOWN_DEVICE} or {@code WRONG_ROLE}
	 */
	public NetworkConfigResult setAutomatic(DeviceId id) {
		Device device = devices.get(id);
		if (device == null) {
			return NetworkConfigResult.UNKNOWN_DEVICE;
		}
		if (device.role == NetworkRole.ROUTER) {
			return NetworkConfigResult.WRONG_ROLE;
		}
		if (device.mode == AddressMode.AUTOMATIC) {
			return NetworkConfigResult.OK;
		}
		releaseClaim(device);
		device.mode = AddressMode.AUTOMATIC;
		device.staticAddress = null;
		markNetwork(device.node);
		settle();
		return NetworkConfigResult.OK;
	}

	// ---------------------------------------------------------------- router LAN groups

	/**
	 * Gives a router LAN group a static subnet, /16 to /30, overlapping no other router subnet in the
	 * world. The router's address is the subnet's first host. Every address and reservation in the
	 * group's old subnet is dropped, and the group's network is re-addressed.
	 *
	 * @param ref    the LAN group
	 * @param subnet the subnet
	 * @return {@code OK}, {@code UNKNOWN_DEVICE}, {@code WRONG_ROLE}, {@code INVALID_SUBNET} or {@code SUBNET_IN_USE}
	 */
	public NetworkConfigResult setLanGroupSubnet(LanGroupRef ref, Ipv4Subnet subnet) {
		Objects.requireNonNull(subnet, "subnet");
		Device router = devices.get(ref.router());
		if (router == null) {
			return NetworkConfigResult.UNKNOWN_DEVICE;
		}
		if (router.role != NetworkRole.ROUTER) {
			return NetworkConfigResult.WRONG_ROLE;
		}
		if (!isValidRouterSubnet(subnet)) {
			return NetworkConfigResult.INVALID_SUBNET;
		}
		Group existing = router.groups.get(ref.group());
		if (subnets.overlaps(subnet, existing)) {
			return NetworkConfigResult.SUBNET_IN_USE;
		}
		Group group = group(router, ref.group());
		if (subnet.equals(group.subnet)) {
			group.automatic = false;
		} else {
			dropSubnet(group);
			addSubnet(group, subnet, false);
		}
		settle();
		return NetworkConfigResult.OK;
	}

	/**
	 * Gives a router LAN group the lowest free automatic subnet (its current subnet counts as free).
	 * A group that already has an automatic subnet keeps it.
	 *
	 * @param ref the LAN group
	 * @return {@code OK}, {@code UNKNOWN_DEVICE}, {@code WRONG_ROLE} or {@code SUBNETS_EXHAUSTED}
	 */
	public NetworkConfigResult setLanGroupAutomatic(LanGroupRef ref) {
		Device router = devices.get(ref.router());
		if (router == null) {
			return NetworkConfigResult.UNKNOWN_DEVICE;
		}
		if (router.role != NetworkRole.ROUTER) {
			return NetworkConfigResult.WRONG_ROLE;
		}
		Group existing = router.groups.get(ref.group());
		if (existing != null && existing.automatic && existing.subnet != null) {
			return NetworkConfigResult.OK;
		}
		Ipv4Subnet subnet = existing == null ? subnets.nextAutomatic(null, null) : subnets.nextAutomatic(existing, existing.subnet);
		if (subnet == null) {
			return NetworkConfigResult.SUBNETS_EXHAUSTED;
		}
		Group group = group(router, ref.group());
		if (subnet.equals(group.subnet)) {
			group.automatic = true;
		} else {
			dropSubnet(group);
			addSubnet(group, subnet, true);
		}
		settle();
		return NetworkConfigResult.OK;
	}

	/**
	 * Makes a router LAN group a transit group: no subnet, no address, no address management.
	 *
	 * @param ref the LAN group
	 * @return {@code OK}, {@code UNKNOWN_DEVICE} or {@code WRONG_ROLE}
	 */
	public NetworkConfigResult setLanGroupTransit(LanGroupRef ref) {
		Device router = devices.get(ref.router());
		if (router == null) {
			return NetworkConfigResult.UNKNOWN_DEVICE;
		}
		if (router.role != NetworkRole.ROUTER) {
			return NetworkConfigResult.WRONG_ROLE;
		}
		Group group = group(router, ref.group());
		dropSubnet(group);
		group.mode = LanGroupMode.TRANSIT;
		events.group(group.ref);
		settle();
		return NetworkConfigResult.OK;
	}

	/**
	 * Whether a subnet may be a router subnet: prefix {@link NetworkLimits#MIN_ROUTER_PREFIX} to
	 * {@link NetworkLimits#MAX_ROUTER_PREFIX}, and not inside a reserved range.
	 *
	 * @param subnet the subnet
	 * @return {@code true} if allowed
	 */
	public static boolean isValidRouterSubnet(Ipv4Subnet subnet) {
		return subnet.prefixLength() >= NetworkLimits.MIN_ROUTER_PREFIX && subnet.prefixLength() <= NetworkLimits.MAX_ROUTER_PREFIX
				&& subnet.network().isUsableUnicast() && subnet.broadcast().isUsableUnicast();
	}

	// ---------------------------------------------------------------- queries

	/**
	 * Returns a read-only view of a device.
	 *
	 * @param id the device id
	 * @return the view, or empty if not registered
	 */
	public Optional<NetworkDeviceInfo> info(DeviceId id) {
		Device device = devices.get(id);
		if (device == null) {
			return Optional.empty();
		}
		List<LanGroupInfo> groups = new ArrayList<>();
		for (Group group : device.groups.values()) {
			groups.add(groupInfo(group));
		}
		List<InterfaceInfo> ifaces = new ArrayList<>();
		for (Iface iface : device.ifaces) {
			ifaces.add(ifaceInfo(iface));
		}
		return Optional.of(new NetworkDeviceInfo(device.id, device.role, device.online, device.enabled, device.mode,
				Optional.ofNullable(device.staticAddress), Optional.ofNullable(device.address), device.state,
				Optional.ofNullable(device.gateway).map(g -> g.ref), groups, ifaces));
	}

	/**
	 * Returns a read-only view of one interface.
	 *
	 * @param ref the interface
	 * @return the view, or empty if the device or interface does not exist
	 */
	public Optional<InterfaceInfo> interfaceInfo(InterfaceRef ref) {
		return checkIface(ref) == null ? Optional.of(ifaceInfo(iface(ref))) : Optional.empty();
	}

	/**
	 * Returns a read-only view of a router LAN group.
	 *
	 * @param ref the group
	 * @return the view, or empty if the router or group does not exist
	 */
	public Optional<LanGroupInfo> lanGroup(LanGroupRef ref) {
		Device router = devices.get(ref.router());
		Group group = router == null ? null : router.groups.get(ref.group());
		return group == null ? Optional.empty() : Optional.of(groupInfo(group));
	}

	/**
	 * Returns the network an endpoint or bridge is in.
	 *
	 * @param id the device
	 * @return the network, or empty if the device is unknown, a router (use {@link #networkOf(LanGroupRef)}),
	 *         offline or disabled
	 */
	public Optional<NetworkInfo> networkOf(DeviceId id) {
		Device device = devices.get(id);
		return device == null || device.node == null || !usable(device) ? Optional.empty() : Optional.of(networkInfo(device.node.network));
	}

	/**
	 * Returns the network a router LAN group is in.
	 *
	 * @param ref the group
	 * @return the network, or empty if the group does not exist or the router is offline or disabled
	 */
	public Optional<NetworkInfo> networkOf(LanGroupRef ref) {
		Device router = devices.get(ref.router());
		Group group = router == null ? null : router.groups.get(ref.group());
		return group == null || !usable(router) ? Optional.empty() : Optional.of(networkInfo(group.node.network));
	}

	/**
	 * Whether two endpoints or bridges are currently in the same network.
	 *
	 * @param a one device
	 * @param b another device
	 * @return {@code true} if both are usable and in the same network
	 */
	public boolean sameNetwork(DeviceId a, DeviceId b) {
		Device first = devices.get(a);
		Device second = devices.get(b);
		return first != null && second != null && first.node != null && second.node != null && usable(first) && usable(second)
				&& first.node.network == second.node.network;
	}

	/**
	 * Returns every network that contains at least one usable device, in a deterministic order.
	 * Diagnostics and tests: O(nodes).
	 *
	 * @return the networks
	 */
	public List<NetworkInfo> networks() {
		List<NetworkInfo> list = new ArrayList<>();
		for (Network network : networks) {
			if (network.nodes.stream().anyMatch(n -> usable(n.device))) {
				list.add(networkInfo(network));
			}
		}
		return list;
	}

	/**
	 * Finds who holds an address inside a router subnet: the router itself for its own address, or
	 * the device using or reserving it (online or offline). Addresses in unmanaged networks are not
	 * unique world-wide and give empty.
	 *
	 * @param address the address
	 * @return the holder's id
	 */
	public Optional<DeviceId> findByAddress(Ipv4Address address) {
		Group group = subnets.lookup(address);
		return group == null ? Optional.empty() : Optional.ofNullable(group.pool.holder(address));
	}

	/**
	 * Returns the router LAN group whose subnet contains an address.
	 *
	 * @param address the address
	 * @return the group, or empty if the address is in no router subnet
	 */
	public Optional<LanGroupRef> subnetOwner(Ipv4Address address) {
		Group group = subnets.lookup(address);
		return group == null ? Optional.empty() : Optional.of(group.ref);
	}

	/**
	 * Returns the number of router subnets in the world.
	 *
	 * @return the count
	 */
	public int subnetCount() {
		return subnets.size();
	}

	// ---------------------------------------------------------------- routing

	/**
	 * Finds the route from one endpoint or bridge to another. Both must be online and enabled. In
	 * the same network the result is {@link RouteStatus#DIRECT}; otherwise both networks must be
	 * managed (have an address-assigning router), and the route goes through the fewest routers
	 * (see the class comment for the tie-break). Routers are reached through their LAN-group
	 * addresses with {@link #route(DeviceId, Ipv4Address)}.
	 *
	 * @param source      the source device
	 * @param destination the destination device
	 * @return the route or the reason there is none
	 */
	public RouteInfo route(DeviceId source, DeviceId destination) {
		Device from = devices.get(source);
		if (from == null || from.node == null) {
			return RouteInfo.of(RouteStatus.SOURCE_NOT_FOUND);
		}
		if (!usable(from)) {
			return RouteInfo.of(RouteStatus.SOURCE_UNAVAILABLE);
		}
		Device to = devices.get(destination);
		if (to == null || to.node == null) {
			return RouteInfo.of(RouteStatus.DESTINATION_NOT_FOUND);
		}
		if (!usable(to)) {
			return RouteInfo.of(RouteStatus.DESTINATION_UNAVAILABLE);
		}
		return route(from.node.network, to.node.network, to.node.network.gateway);
	}

	/**
	 * Finds the route from an endpoint or bridge to the network that owns an address: the network of
	 * the router LAN group whose (world-unique) subnet contains it. Whether some device holds the
	 * address is not checked here.
	 *
	 * @param source      the source device
	 * @param destination the destination address
	 * @return the route or the reason there is none
	 */
	public RouteInfo route(DeviceId source, Ipv4Address destination) {
		Objects.requireNonNull(destination, "destination");
		Device from = devices.get(source);
		if (from == null || from.node == null) {
			return RouteInfo.of(RouteStatus.SOURCE_NOT_FOUND);
		}
		if (!usable(from)) {
			return RouteInfo.of(RouteStatus.SOURCE_UNAVAILABLE);
		}
		Group owner = subnets.lookup(destination);
		if (owner == null) {
			return RouteInfo.of(RouteStatus.DESTINATION_NOT_FOUND);
		}
		if (!usable(owner.router)) {
			return RouteInfo.of(RouteStatus.DESTINATION_UNAVAILABLE);
		}
		return route(from.node.network, owner.node.network, owner);
	}

	/** Number of route searches run (cache misses); diagnostics and tests. */
	long routeSearches() {
		return routeSearches;
	}

	/** Number of route queries answered from the cache; diagnostics and tests. */
	long routeCacheHits() {
		return routeCacheHits;
	}

	/** Number of entries in the route cache; diagnostics and tests. */
	int cachedRoutes() {
		return routeCache.size();
	}

	private RouteInfo route(Network source, Network target, Group targetGroup) {
		if (source == target) {
			return RouteInfo.of(RouteStatus.DIRECT);
		}
		Group sourceGroup = source.gateway;
		if (sourceGroup == null) {
			return RouteInfo.of(RouteStatus.SOURCE_UNMANAGED);
		}
		if (targetGroup == null) {
			return RouteInfo.of(RouteStatus.DESTINATION_UNMANAGED);
		}
		if (sourceGroup.domain != targetGroup.domain) {
			return RouteInfo.of(RouteStatus.NO_ROUTE);
		}
		RouteKey key = new RouteKey(sourceGroup.ref, targetGroup.ref);
		long version = sourceGroup.domain.version;
		CachedRoute cached = routeCache.get(key);
		if (cached != null && cached.version() == version) {
			routeCacheHits++;
			return cached.route();
		}
		RouteInfo route = search(source, target);
		routeCache.put(key, new CachedRoute(version, route));
		return route;
	}

	/**
	 * Breadth-first search over the router graph from one network to another. Networks are queued in
	 * discovery order; from a network, routers are tried in id order (entering through their lowest
	 * group there); from a router, networks in its group order. Each router and network is visited
	 * once, so the first discovery of the target is the fewest-router, lexicographically smallest route.
	 */
	private RouteInfo search(Network source, Network target) {
		routeSearches++;
		// Visit marks live on the objects (like rebuild's epochs), so a search allocates nothing but
		// its result: no per-search maps (M4.6 benchmark: a miss over 1 000 routers allocated ~150 KB).
		long mark = ++searchEpoch;
		ArrayDeque<Network> queue = searchQueue;
		queue.clear();
		source.searchMark = mark;
		source.searchPrevious = null;
		source.searchRouters = 0;
		queue.add(source);
		try {
			while (!queue.isEmpty()) {
				Network network = queue.poll();
				int routers = network.searchRouters + 1;
				List<Group> ingresses = network.routerGroups;
				for (int g = 0; g < ingresses.size(); g++) {
					Group ingress = ingresses.get(g);
					Device router = ingress.router;
					if (!usable(router) || router.searchMark == mark) {
						continue;
					}
					router.searchMark = mark;
					for (Group egress : router.groupOrder) {
						Network next = egress.node.network;
						if (next.searchMark == mark) {
							continue;
						}
						next.searchMark = mark;
						next.searchPrevious = network;
						next.searchRouter = router;
						next.searchIngress = ingress;
						next.searchEgress = egress;
						next.searchRouters = routers;
						if (next == target) {
							if (routers > NetworkLimits.MAX_ROUTER_HOPS) {
								return RouteInfo.of(RouteStatus.HOP_LIMIT_EXCEEDED);
							}
							RouteHop[] hops = new RouteHop[routers];
							for (Network at = next; at.searchPrevious != null; at = at.searchPrevious) {
								hops[at.searchRouters - 1] = new RouteHop(at.searchRouter.id, at.searchIngress.ref, at.searchEgress.ref);
							}
							return new RouteInfo(RouteStatus.ROUTED, List.of(hops));
						}
						queue.add(next);
					}
				}
			}
			return RouteInfo.of(RouteStatus.NO_ROUTE);
		} finally {
			queue.clear();
		}
	}

	// ---------------------------------------------------------------- messages (M4.4)

	/**
	 * Sends a message to a device (docs/NETWORK_SYSTEM.md §7.2). The checks run now, in the order of
	 * {@link SendResult}; an accepted message is delivered by a later {@link #tick}.
	 *
	 * @param source      the sending endpoint or bridge
	 * @param destination the receiving endpoint or bridge
	 * @param channel     the channel
	 * @param payload     the payload
	 * @return the receipt
	 */
	public SendReceipt send(DeviceId source, DeviceId destination, NamespacedId channel, MessagePayload payload) {
		return send(source, destination, channel, payload, null);
	}

	/**
	 * Sends a message to a device and asks for its final result.
	 *
	 * @param source      the sending endpoint or bridge
	 * @param destination the receiving endpoint or bridge
	 * @param channel     the channel
	 * @param payload     the payload
	 * @param callback    called once with the final result if the message is accepted; may be null
	 * @return the receipt
	 */
	public SendReceipt send(DeviceId source, DeviceId destination, NamespacedId channel, MessagePayload payload, DeliveryCallback callback) {
		Objects.requireNonNull(destination, "destination");
		return messages.send(source, destination, null, channel, payload, callback);
	}

	/**
	 * Sends a message to an address. The address must belong to a device now: a device in the
	 * sender's own network that uses it, or else the online device using it in the router subnet
	 * that contains it. A subnet existing is not enough. The message stays bound to that device: if
	 * it stops using the address before delivery, the result is
	 * {@link dev.nextech.api.network.DeliveryResult#ADDRESS_CHANGED}.
	 *
	 * @param source      the sending endpoint or bridge
	 * @param destination the address
	 * @param channel     the channel
	 * @param payload     the payload
	 * @return the receipt
	 */
	public SendReceipt send(DeviceId source, Ipv4Address destination, NamespacedId channel, MessagePayload payload) {
		return send(source, destination, channel, payload, null);
	}

	/**
	 * Sends a message to an address and asks for its final result.
	 *
	 * @param source      the sending endpoint or bridge
	 * @param destination the address
	 * @param channel     the channel
	 * @param payload     the payload
	 * @param callback    called once with the final result if the message is accepted; may be null
	 * @return the receipt
	 */
	public SendReceipt send(DeviceId source, Ipv4Address destination, NamespacedId channel, MessagePayload payload, DeliveryCallback callback) {
		Objects.requireNonNull(destination, "destination");
		return messages.send(source, null, destination, channel, payload, callback);
	}

	/**
	 * Runs the message part of the network phase: finishes up to
	 * {@link MessageLimits#deliveriesPerTick()} of the messages queued before this call, in order.
	 * Messages sent while it runs (replies) wait for a later tick.
	 *
	 * @return what happened
	 * @throws IllegalStateException if called from inside a handler, callback or policy
	 */
	public MessageTickReport tick() {
		return messages.tick();
	}

	/**
	 * Returns the number of ticks run.
	 *
	 * @return the tick count
	 */
	public long tickCount() {
		return messages.tickCount();
	}

	/**
	 * Returns the number of queued messages.
	 *
	 * @return the count
	 */
	public int queuedMessages() {
		return messages.queued();
	}

	/**
	 * Returns this engine's message limits.
	 *
	 * @return the limits
	 */
	public MessageLimits messageLimits() {
		return messages.limits();
	}

	/**
	 * Sets the handler for a device's messages on one channel. Handlers are not configuration: they
	 * are dropped when the device is unregistered.
	 *
	 * @param device  an endpoint or bridge
	 * @param channel the channel
	 * @param handler the handler
	 * @return {@code OK}, {@code UNKNOWN_DEVICE}, {@code WRONG_ROLE} (routers), {@code CHANNEL_IN_USE} or
	 *         {@code LIMIT_REACHED} ({@link NetworkLimits#MAX_HANDLERS_PER_DEVICE})
	 */
	public NetworkConfigResult listen(DeviceId device, NamespacedId channel, MessageHandler handler) {
		return messages.listen(device, channel, handler);
	}

	/**
	 * Removes a handler.
	 *
	 * @param device  the device
	 * @param channel the channel
	 * @return {@code OK}, {@code UNKNOWN_DEVICE} or {@code NOT_LISTENING}
	 */
	public NetworkConfigResult unlisten(DeviceId device, NamespacedId channel) {
		return messages.unlisten(device, channel);
	}

	/**
	 * Sets a device's access list: on an endpoint or bridge it decides who may message it, on a
	 * router what may cross it.
	 *
	 * @param device the device
	 * @param list   the rules; {@link AccessList#ALLOW_ALL} removes them
	 * @return {@code OK} or {@code UNKNOWN_DEVICE}
	 */
	public NetworkConfigResult setAccessList(DeviceId device, AccessList list) {
		NetworkConfigResult result = messages.setAccessList(device, list);
		if (result == NetworkConfigResult.OK) {
			changes++;
		}
		return result;
	}

	/**
	 * Returns a device's access list.
	 *
	 * @param device the device
	 * @return the list ({@link AccessList#ALLOW_ALL} if none was set), or empty for an unknown device
	 */
	public Optional<AccessList> accessList(DeviceId device) {
		return messages.accessList(device);
	}

	/**
	 * Adds a global access policy; policies run in id order after the device and router rules.
	 *
	 * @param id     the policy id
	 * @param policy the policy
	 * @return {@code OK}, {@code POLICY_IN_USE} or {@code LIMIT_REACHED} ({@link NetworkLimits#MAX_ACCESS_POLICIES})
	 */
	public NetworkConfigResult addAccessPolicy(NamespacedId id, AccessPolicy policy) {
		return messages.addPolicy(id, policy);
	}

	/**
	 * Removes a global access policy.
	 *
	 * @param id the policy id
	 * @return {@code OK} or {@code UNKNOWN_POLICY}
	 */
	public NetworkConfigResult removeAccessPolicy(NamespacedId id) {
		return messages.removePolicy(id);
	}

	/**
	 * A message's resolved ends and the routers between them, or why there are none.
	 *
	 * @param failure            null if the message may go
	 * @param destination        the receiving device
	 * @param sourceAddress      the sender's current address
	 * @param destinationAddress the receiver's current address
	 * @param routers            the routers on the route
	 */
	record MessagePath(SendResult failure, DeviceId destination, Ipv4Address sourceAddress, Ipv4Address destinationAddress,
			List<DeviceId> routers) {
		static MessagePath failed(SendResult failure) {
			return new MessagePath(failure, null, null, null, List.of());
		}
	}

	NetworkRole roleOf(DeviceId id) {
		Device device = devices.get(id);
		return device == null ? null : device.role;
	}

	/** The sender checks of §7.2, or null if the source may send. */
	SendResult checkSender(DeviceId source) {
		Device from = devices.get(source);
		if (from == null) {
			return SendResult.SOURCE_NOT_FOUND;
		}
		if (from.role == NetworkRole.ROUTER) {
			return SendResult.NOT_AN_ENDPOINT;
		}
		if (!usable(from)) {
			return SendResult.SOURCE_UNAVAILABLE;
		}
		return from.state == AddressState.ASSIGNED ? null : SendResult.SOURCE_NO_ADDRESS;
	}

	/**
	 * Checks both ends and the route of a message to a known device. With {@code address}, the
	 * device must still use that address. When not {@code sending} (at delivery), a device that is no
	 * longer an endpoint is reported as not found.
	 */
	MessagePath messagePath(DeviceId source, DeviceId destination, Ipv4Address address, boolean sending) {
		Device from = devices.get(source);
		if (from == null || from.role == NetworkRole.ROUTER) {
			return MessagePath.failed(from == null || !sending ? SendResult.SOURCE_NOT_FOUND : SendResult.NOT_AN_ENDPOINT);
		}
		if (!usable(from)) {
			return MessagePath.failed(SendResult.SOURCE_UNAVAILABLE);
		}
		if (from.state != AddressState.ASSIGNED) {
			return MessagePath.failed(SendResult.SOURCE_NO_ADDRESS);
		}
		Device to = devices.get(destination);
		if (to == null || to.role == NetworkRole.ROUTER) {
			return MessagePath.failed(to == null || !sending ? SendResult.DESTINATION_NOT_FOUND : SendResult.NOT_AN_ENDPOINT);
		}
		if (!usable(to)) {
			return MessagePath.failed(SendResult.DESTINATION_UNAVAILABLE);
		}
		if (address != null ? to.state != AddressState.ASSIGNED || !address.equals(to.address) : to.state != AddressState.ASSIGNED) {
			return MessagePath.failed(address != null ? SendResult.ADDRESS_NOT_ASSIGNED : SendResult.DESTINATION_NO_ADDRESS);
		}
		RouteInfo route = route(from.node.network, to.node.network, to.node.network.gateway);
		SendResult failure = switch (route.status()) {
			case DIRECT, ROUTED -> null;
			case SOURCE_UNMANAGED, DESTINATION_UNMANAGED -> SendResult.UNMANAGED_NETWORK;
			case NO_ROUTE -> SendResult.NO_ROUTE;
			case HOP_LIMIT_EXCEEDED -> SendResult.HOP_LIMIT_EXCEEDED;
			default -> throw new IllegalStateException("Unexpected route status " + route.status());
		};
		if (failure != null) {
			return MessagePath.failed(failure);
		}
		return new MessagePath(null, to.id, from.address, to.address, route.hops().stream().map(RouteHop::router).toList());
	}

	/**
	 * Resolves a destination address to the device using it (see {@link #send(DeviceId, Ipv4Address,
	 * NamespacedId, MessagePayload)}), then checks the path. The source has passed {@link #checkSender}.
	 */
	MessagePath resolveAndPath(DeviceId source, Ipv4Address address) {
		Objects.requireNonNull(address, "address");
		if (!address.isUsableUnicast()) {
			return MessagePath.failed(SendResult.INVALID_ADDRESS);
		}
		Network local = devices.get(source).node.network;
		if (local.gateway == null) {
			// Unmanaged network: addresses are only unique inside it, so look here first.
			for (Node node : local.nodes) {
				Device d = node.device;
				if (node.group == null && usable(d) && d.state == AddressState.ASSIGNED && address.equals(d.address)) {
					return messagePath(source, d.id, address, true);
				}
			}
		}
		Group owner = subnets.lookup(address);
		if (owner == null) {
			return MessagePath.failed(SendResult.ADDRESS_UNMANAGED);
		}
		if (!owner.subnet.isHostAddress(address)) {
			return MessagePath.failed(SendResult.INVALID_ADDRESS);
		}
		DeviceId holder = owner.pool.holder(address);
		if (holder == null) {
			return MessagePath.failed(SendResult.ADDRESS_NOT_ASSIGNED);
		}
		if (holder.equals(owner.router.id)) {
			return MessagePath.failed(SendResult.NOT_AN_ENDPOINT);
		}
		return messagePath(source, holder, address, true);
	}

	// ---------------------------------------------------------------- persistence (M4.5)

	/**
	 * Returns every registered device id, sorted.
	 *
	 * @return the ids
	 */
	/**
	 * Runs several availability changes ({@link #setOnline}, {@link #unregister},
	 * {@link #coverageChanged}) and settles membership, addresses and routing domains once at the
	 * end instead of after each call. Used by {@link NetworkLifecycle}: a chunk that loads many
	 * devices of one large network then costs one rebuild of that network, not one per device
	 * (M4.6). Queries made inside the batch may see unsettled membership; only the three calls
	 * above are meant to run in it. Batches may nest.
	 *
	 * @param work the changes
	 */
	void batch(Runnable work) {
		batchDepth++;
		try {
			work.run();
		} finally {
			batchDepth--;
			if (batchDepth == 0) {
				settle();
			}
		}
	}

	public List<DeviceId> deviceIds() {
		List<DeviceId> ids = new ArrayList<>(devices.keySet());
		ids.sort(null);
		return ids;
	}

	/**
	 * A counter that changes whenever configuration may have changed (it may also change when only
	 * runtime state did). The world save marks its data dirty when it differs from the last save.
	 *
	 * @return the counter
	 */
	public long changeCount() {
		return changes;
	}

	/**
	 * Returns the durable configuration (docs/NETWORK_SYSTEM.md §9.2), in a deterministic order.
	 * Restoring it into an empty engine rebuilds the same devices, interfaces, addresses and
	 * reservations, router subnets, cables, wireless networks, remembered associations and access
	 * rules. Online flags, queued messages, handlers, policies and caches are not part of it.
	 *
	 * @return the snapshot
	 */
	public NetworkSnapshot snapshot() {
		List<NetworkSnapshot.DeviceEntry> entries = new ArrayList<>();
		List<NetworkSnapshot.WiredEntry> wired = new ArrayList<>();
		List<NetworkSnapshot.AssociationEntry> associations = new ArrayList<>();
		for (DeviceId id : deviceIds()) {
			Device d = devices.get(id);
			List<NetworkSnapshot.InterfaceEntry> ifaces = new ArrayList<>();
			for (Iface iface : d.ifaces) {
				ifaces.add(new NetworkSnapshot.InterfaceEntry(iface.kind, iface.lanGroup, iface.enabled, Optional.ofNullable(iface.wireless)));
				if (iface.wired != null && iface.ref.compareTo(iface.wired.other(iface).ref) < 0) {
					wired.add(new NetworkSnapshot.WiredEntry(iface.ref, iface.wired.other(iface).ref, iface.wired.enabled));
				}
				if (iface.association != null) {
					associations.add(new NetworkSnapshot.AssociationEntry(iface.ref, iface.association.b.ref,
							Optional.ofNullable(iface.association.key)));
				}
			}
			List<NetworkSnapshot.GroupEntry> groups = new ArrayList<>();
			for (Group g : d.groups.values()) {
				groups.add(new NetworkSnapshot.GroupEntry(g.ref.group(), g.mode, Optional.ofNullable(g.subnet), g.automatic));
			}
			entries.add(new NetworkSnapshot.DeviceEntry(id, d.role, d.enabled, ifaces, d.mode, Optional.ofNullable(d.staticAddress),
					d.sequence, Optional.ofNullable(d.held), Optional.ofNullable(d.remembered), groups,
					messages.accessList(id).orElse(AccessList.ALLOW_ALL)));
		}
		wired.sort(Comparator.comparing(NetworkSnapshot.WiredEntry::a));
		return new NetworkSnapshot(nextSequence, entries, wired, associations);
	}

	/**
	 * Loads a snapshot into this engine, which must be empty. Every device comes back
	 * <b>offline</b>: the lifecycle brings each one online when its host is live, in any order, and
	 * reservations and static addresses give it the same address as before. Nothing is queued, no
	 * handler or policy exists, and no events are produced: the restored state is the baseline for
	 * later events.
	 *
	 * <p>Validation is deterministic and never throws for bad data; see docs/NETWORK_SYSTEM.md §9.3:
	 * <ul>
	 *   <li>a repeated device id, invalid interfaces, or more devices than the limit: the entry is rejected;</li>
	 *   <li>a router subnet that is invalid or overlaps one already restored (static subnets are
	 *       placed first, then by LAN group): the group gets a new automatic subnet;</li>
	 *   <li>an invalid static address: the device falls back to automatic mode;</li>
	 *   <li>a reservation outside every router subnet, or already held (static devices claim first,
	 *       by sequence, then automatic devices by id): the reservation is dropped;</li>
	 *   <li>a cable or association to a missing or wrong interface, or a second one on the same
	 *       interface: rejected;</li>
	 *   <li>a router with no data for LAN group 0: group 0 gets the default (an automatic subnet).</li>
	 * </ul>
	 * Every rejected or changed value is listed in the report with its original.
	 *
	 * @param snapshot the snapshot
	 * @return what was restored, rejected and repaired
	 * @throws IllegalStateException if the engine is not empty
	 */
	public RestoreReport restore(NetworkSnapshot snapshot) {
		Objects.requireNonNull(snapshot, "snapshot");
		if (!devices.isEmpty() || messages.queued() > 0) {
			throw new IllegalStateException("restore needs an empty engine");
		}
		List<RestoreReport.Issue> issues = new ArrayList<>();
		Map<Device, NetworkSnapshot.DeviceEntry> accepted = new LinkedHashMap<>();
		for (NetworkSnapshot.DeviceEntry entry : snapshot.devices()) {
			String problem = devices.containsKey(entry.id()) ? "duplicate device id"
					: devices.size() >= maxDevices ? "device limit reached" : interfaceProblem(entry);
			if (problem != null) {
				issues.add(issue(RestoreReport.Action.REJECTED, entry.id(), problem, entry));
				continue;
			}
			List<InterfaceSpec> specs = entry.interfaces().stream().map(i -> new InterfaceSpec(i.kind(), i.lanGroup())).toList();
			Device device = new Device(entry.id(), entry.role(), specs);
			device.enabled = entry.enabled();
			for (int i = 0; i < specs.size(); i++) {
				NetworkSnapshot.InterfaceEntry spec = entry.interfaces().get(i);
				device.ifaces[i].enabled = spec.enabled();
				if (spec.wireless().isPresent()) {
					if (spec.kind() == InterfaceKind.WIRELESS_AP) {
						device.ifaces[i].wireless = spec.wireless().get();
					} else {
						issues.add(issue(RestoreReport.Action.REPAIRED, entry.id(), "wireless network on interface " + i
								+ ", which is not an access point, dropped", spec));
					}
				}
			}
			devices.put(entry.id(), device);
			accepted.put(device, entry);
			if (device.role == NetworkRole.ROUTER) {
				group(device, 0);
				for (Iface iface : device.ifaces) {
					group(device, iface.lanGroup).ifaces.add(iface);
				}
			} else {
				device.node = new Node(device, null);
				dirtyNodes.add(device.node);
			}
		}
		restoreSubnets(accepted, issues);
		int wired = 0;
		for (NetworkSnapshot.WiredEntry entry : snapshot.wired()) {
			String problem = linkProblem(entry.a(), InterfaceKind.WIRED, entry.b(), InterfaceKind.WIRED);
			if (problem == null && (iface(entry.a()).wired != null || iface(entry.b()).wired != null)) {
				problem = "an end already has a cable";
			}
			if (problem != null) {
				issues.add(issue(RestoreReport.Action.REJECTED, entry.a().device(), problem, entry));
				continue;
			}
			Link link = new Link(iface(entry.a()), iface(entry.b()), false);
			link.enabled = entry.enabled();
			link.a.wired = link;
			link.b.wired = link;
			wired++;
		}
		int associations = 0;
		for (NetworkSnapshot.AssociationEntry entry : snapshot.associations()) {
			String problem = linkProblem(entry.client(), InterfaceKind.WIRELESS_CLIENT, entry.accessPoint(), InterfaceKind.WIRELESS_AP);
			if (problem == null) {
				Iface client = iface(entry.client());
				Iface ap = iface(entry.accessPoint());
				problem = ap.wireless == null ? "the access point hosts no wireless network"
						: client.association != null ? "the client already has an association"
						: ap.clients.size() >= NetworkLimits.MAX_ACCESS_POINT_CLIENTS ? "the access point is full" : null;
			}
			if (problem != null) {
				issues.add(issue(RestoreReport.Action.REJECTED, entry.client().device(), problem, entry));
				continue;
			}
			Link link = new Link(iface(entry.client()), iface(entry.accessPoint()), true);
			link.key = entry.key().orElse(null);
			link.inRange = true; // re-checked with the coverage callback when an end comes online
			link.a.association = link;
			link.b.clients.put(link.a.ref, link);
			associations++;
		}
		restoreAddresses(accepted, snapshot.nextSequence(), issues);
		for (Map.Entry<Device, NetworkSnapshot.DeviceEntry> entry : accepted.entrySet()) {
			if (!entry.getValue().access().equals(AccessList.ALLOW_ALL)) {
				messages.setAccessList(entry.getKey().id, entry.getValue().access());
			}
			routingDirty.addAll(entry.getKey().groups.values());
		}
		settle();
		resetEventBaseline();
		return new RestoreReport(accepted.size(), wired, associations, issues);
	}

	private static RestoreReport.Issue issue(RestoreReport.Action action, DeviceId device, String reason, Object original) {
		return new RestoreReport.Issue(action, Optional.ofNullable(device), reason, original);
	}

	private static String interfaceProblem(NetworkSnapshot.DeviceEntry entry) {
		int count = entry.interfaces().size();
		if (count == 0 || count > NetworkLimits.MAX_INTERFACES) {
			return "invalid interface count " + count;
		}
		for (NetworkSnapshot.InterfaceEntry i : entry.interfaces()) {
			if (i.lanGroup() < 0 || i.lanGroup() >= NetworkLimits.MAX_LAN_GROUPS || (entry.role() != NetworkRole.ROUTER && i.lanGroup() != 0)) {
				return "invalid LAN group " + i.lanGroup() + " for a " + entry.role();
			}
		}
		return null;
	}

	private String linkProblem(InterfaceRef a, InterfaceKind aKind, InterfaceRef b, InterfaceKind bKind) {
		if (checkIface(a) != null || checkIface(b) != null) {
			return "unknown device or interface";
		}
		if (iface(a).kind != aKind || iface(b).kind != bKind) {
			return "incompatible interfaces";
		}
		return a.device().equals(b.device()) ? "both ends on the same device" : null;
	}

	/** Router LAN groups: modes and subnets, then the repairs that need a new automatic subnet. */
	private void restoreSubnets(Map<Device, NetworkSnapshot.DeviceEntry> accepted, List<RestoreReport.Issue> issues) {
		record Wanted(Group group, NetworkSnapshot.GroupEntry entry) {
		}
		List<Wanted> wanted = new ArrayList<>();
		List<Group> needAutomatic = new ArrayList<>();
		for (Map.Entry<Device, NetworkSnapshot.DeviceEntry> e : accepted.entrySet()) {
			Device device = e.getKey();
			Set<Integer> seen = new HashSet<>();
			for (NetworkSnapshot.GroupEntry entry : e.getValue().groups()) {
				if (device.role != NetworkRole.ROUTER || entry.group() < 0 || entry.group() >= NetworkLimits.MAX_LAN_GROUPS || !seen.add(entry.group())) {
					issues.add(issue(RestoreReport.Action.REPAIRED, device.id, device.role != NetworkRole.ROUTER ? "LAN group on a non-router dropped"
							: "invalid or repeated LAN group " + entry.group() + " dropped", entry));
					continue;
				}
				Group group = group(device, entry.group());
				group.mode = entry.mode();
				if (entry.mode() == LanGroupMode.TRANSIT) {
					if (entry.subnet().isPresent()) {
						issues.add(issue(RestoreReport.Action.REPAIRED, device.id, "subnet of transit group " + entry.group() + " dropped", entry));
					}
				} else if (entry.subnet().isPresent()) {
					wanted.add(new Wanted(group, entry));
				} else if (entry.automatic()) {
					needAutomatic.add(group); // allocation had found nothing; try again
				}
			}
			if (device.role == NetworkRole.ROUTER && !seen.contains(0)) {
				Group first = device.groups.get(0);
				first.mode = LanGroupMode.SUBNET;
				needAutomatic.add(first);
				issues.add(issue(RestoreReport.Action.REPAIRED, device.id, "no data for LAN group 0; default automatic subnet",
						new NetworkSnapshot.GroupEntry(0, LanGroupMode.SUBNET, Optional.empty(), true)));
			}
		}
		wanted.sort(Comparator.<Wanted, Boolean>comparing(w -> w.entry().automatic()).thenComparing(w -> w.group().ref));
		for (Wanted w : wanted) {
			Ipv4Subnet subnet = w.entry().subnet().orElseThrow();
			String problem = !isValidRouterSubnet(subnet) ? "invalid router subnet " + subnet
					: subnets.overlaps(subnet, null) ? "router subnet " + subnet + " overlaps another router's" : null;
			if (problem == null) {
				addSubnet(w.group(), subnet, w.entry().automatic());
			} else {
				issues.add(issue(RestoreReport.Action.REPAIRED, w.group().router.id, problem + "; new automatic subnet", w.entry()));
				needAutomatic.add(w.group());
			}
		}
		needAutomatic.sort(Comparator.comparing(g -> g.ref));
		for (Group group : needAutomatic) {
			Ipv4Subnet subnet = subnets.nextAutomatic(null, null);
			if (subnet != null) {
				addSubnet(group, subnet, true);
			}
		}
	}

	/** Address modes, static addresses, remembered addresses and reservations of endpoints and bridges. */
	private void restoreAddresses(Map<Device, NetworkSnapshot.DeviceEntry> accepted, long savedNext, List<RestoreReport.Issue> issues) {
		long next = Math.max(1, savedNext);
		List<Device> statics = new ArrayList<>();
		List<Device> automatics = new ArrayList<>();
		Map<Device, Ipv4Address> reserved = new IdentityHashMap<>();
		for (Map.Entry<Device, NetworkSnapshot.DeviceEntry> e : accepted.entrySet()) {
			Device device = e.getKey();
			NetworkSnapshot.DeviceEntry entry = e.getValue();
			if (device.role == NetworkRole.ROUTER) {
				if (entry.mode() != AddressMode.AUTOMATIC || entry.staticAddress().isPresent() || entry.reserved().isPresent()
						|| entry.remembered().isPresent()) {
					issues.add(issue(RestoreReport.Action.REPAIRED, device.id, "router device addresses dropped (routers address per LAN group)", entry));
				}
				continue;
			}
			device.sequence = Math.max(0, entry.sequence());
			next = Math.max(next, device.sequence + 1);
			Ipv4Address fixed = entry.staticAddress().orElse(null);
			if (entry.mode() == AddressMode.STATIC && fixed != null && fixed.isUsableUnicast()) {
				device.mode = AddressMode.STATIC;
				device.staticAddress = fixed;
				statics.add(device);
			} else {
				if (entry.mode() == AddressMode.STATIC || fixed != null) {
					issues.add(issue(RestoreReport.Action.REPAIRED, device.id, "invalid static address "
							+ entry.staticAddress().map(Object::toString).orElse("(none)") + "; automatic mode", entry));
				}
				automatics.add(device);
			}
			Ipv4Address remembered = entry.remembered().orElse(null);
			if (remembered != null && !remembered.isUsableUnicast()) {
				issues.add(issue(RestoreReport.Action.REPAIRED, device.id, "invalid remembered address " + remembered + " dropped", remembered));
				remembered = null;
			}
			device.remembered = remembered;
			entry.reserved().ifPresent(address -> reserved.put(device, address));
		}
		nextSequence = next;
		statics.sort(Comparator.<Device>comparingLong(d -> d.sequence).thenComparing(d -> d.id));
		automatics.sort(Comparator.comparing(d -> d.id));
		List<Device> order = new ArrayList<>(statics);
		order.addAll(automatics);
		for (Device device : order) {
			Ipv4Address address = reserved.get(device);
			if (address == null) {
				continue;
			}
			Group group = subnets.lookup(address);
			String problem;
			if (group == null || !group.subnet.isHostAddress(address)) {
				problem = "reserved address " + address + " is in no router subnet";
			} else if (device.mode == AddressMode.STATIC && !address.equals(device.staticAddress)) {
				problem = "reserved address " + address + " differs from the static address";
			} else if (!group.pool.isFree(address)) {
				problem = "reserved address " + address + " is already held by " + group.pool.holder(address);
			} else {
				claim(device, group, address);
				continue;
			}
			issues.add(issue(RestoreReport.Action.REPAIRED, device.id, problem + "; reservation dropped", address));
		}
	}

	// ---------------------------------------------------------------- events (M4.5)

	/**
	 * Returns the {@link NetworkEvent}s for everything that changed since the last call, in the
	 * contract order of {@link NetworkEvent}, and starts collecting again. Only real differences from
	 * the state last returned are reported. Call once per tick in the {@code NETWORK} phase, after
	 * {@link #tick()}; anything not drained stays marked (memory bounded by the number of devices,
	 * connections and LAN groups touched).
	 *
	 * @return the events, possibly empty
	 */
	public List<NetworkEvent> drainEvents() {
		return events.pending() ? events.drain(probe) : List.of();
	}

	/**
	 * Drains the events and posts each to a bus. Listener exceptions are the bus's business (the
	 * NexTech bus logs them and carries on). Changes a listener makes are collected for the next
	 * call; a call from inside a listener posts nothing and returns 0, so dispatch never recurses.
	 *
	 * @param bus the bus
	 * @return the number of events posted
	 */
	public int publishEvents(EventBus bus) {
		Objects.requireNonNull(bus, "bus");
		if (publishing) {
			return 0;
		}
		publishing = true;
		try {
			List<NetworkEvent> list = drainEvents();
			for (NetworkEvent event : list) {
				bus.post(event);
			}
			return list.size();
		} finally {
			publishing = false;
		}
	}

	private void resetEventBaseline() {
		List<NetworkEventTracker.LinkKey> links = new ArrayList<>();
		List<LanGroupRef> groups = new ArrayList<>();
		for (Device d : devices.values()) {
			for (Iface iface : d.ifaces) {
				for (Link link : iface.links()) {
					links.add(linkKey(link));
				}
			}
			for (Group g : d.groups.values()) {
				groups.add(g.ref);
			}
		}
		events.resetBaseline(probe, devices.keySet(), links, groups);
	}

	/** The tracker's read access to the current state. */
	private final class EngineProbe implements NetworkEventTracker.Probe {
		@Override
		public NetworkEventTracker.DeviceView device(DeviceId id) {
			Device d = devices.get(id);
			if (d == null) {
				return null;
			}
			boolean attached = false;
			LanGroupRef gateway = null;
			if (d.node != null && usable(d)) {
				attached = d.role == NetworkRole.ENDPOINT ? activeIface(d) != null : java.util.Arrays.stream(d.ifaces).anyMatch(NetworkEngine::ifaceUp);
				Group g = d.node.network == null ? null : d.node.network.gateway;
				gateway = g == null ? null : g.ref;
			}
			return new NetworkEventTracker.DeviceView(d.identity, d.role, d.online, d.enabled, d.state, d.address, attached, gateway);
		}

		@Override
		public ConnectionState link(NetworkEventTracker.LinkKey key) {
			if (checkIface(key.a()) != null || checkIface(key.b()) != null) {
				return ConnectionState.NONE;
			}
			Iface a = iface(key.a());
			Link link = key.wireless() ? a.association : a.wired;
			if (link == null || link.other(a) != iface(key.b())) {
				return ConnectionState.NONE;
			}
			return linkActive(link) ? ConnectionState.UP : ConnectionState.DOWN;
		}

		@Override
		public NetworkEventTracker.GroupView group(LanGroupRef ref) {
			Group g = NetworkEngine.this.group(ref);
			return g == null ? null : new NetworkEventTracker.GroupView(g, g.mode, g.subnet, g.domain);
		}

		@Override
		public List<LanGroupRef> domainMembers(LanGroupRef ref) {
			Group g = NetworkEngine.this.group(ref);
			if (g.domain == null) {
				return List.of(ref);
			}
			List<LanGroupRef> members = new ArrayList<>();
			for (Group member : g.domain.groups) {
				members.add(member.ref);
			}
			members.sort(null);
			return List.copyOf(members);
		}
	}

	// ---------------------------------------------------------------- views

	private static LanGroupInfo groupInfo(Group group) {
		return new LanGroupInfo(group.ref, group.mode, Optional.ofNullable(group.subnet),
				Optional.ofNullable(group.pool).map(AddressPool::routerAddress), group.automatic);
	}

	private InterfaceInfo ifaceInfo(Iface iface) {
		List<InterfaceRef> links = new ArrayList<>();
		List<InterfaceRef> active = new ArrayList<>();
		for (Link link : iface.links()) {
			InterfaceRef other = link.other(iface).ref;
			links.add(other);
			if (linkActive(link)) {
				active.add(other);
			}
		}
		links.sort(null);
		active.sort(null);
		return new InterfaceInfo(iface.ref, iface.kind, iface.lanGroup, iface.enabled, ifaceUp(iface), links, active,
				Optional.ofNullable(iface.wireless));
	}

	private static NetworkInfo networkInfo(Network network) {
		List<DeviceId> members = new ArrayList<>();
		List<LanGroupRef> groups = new ArrayList<>();
		for (Node node : network.nodes) {
			if (node.group == null) {
				members.add(node.device.id);
			} else {
				groups.add(node.group.ref);
			}
		}
		members.sort(null);
		groups.sort(null);
		Group gateway = network.gateway;
		return new NetworkInfo(members, groups, Optional.ofNullable(gateway).map(g -> g.ref),
				Optional.ofNullable(gateway).map(g -> g.subnet));
	}

	// ---------------------------------------------------------------- link state

	private static boolean usable(Device device) {
		return device.online && device.enabled;
	}

	private static boolean ifaceUsable(Iface iface) {
		return iface.enabled && usable(iface.device);
	}

	private static boolean linkActive(Link link) {
		if (!ifaceUsable(link.a) || !ifaceUsable(link.b)) {
			return false;
		}
		if (!link.wireless) {
			return link.enabled;
		}
		WirelessNetworkConfig config = link.b.wireless;
		return config != null && config.enabled() && Objects.equals(config.key().orElse(null), link.key) && link.inRange;
	}

	private static boolean ifaceUp(Iface iface) {
		if (!ifaceUsable(iface)) {
			return false;
		}
		for (Link link : iface.links()) {
			if (linkActive(link)) {
				return true;
			}
		}
		return false;
	}

	/** The interface an endpoint takes part through: the lowest-index interface that is up. */
	private static Iface activeIface(Device device) {
		for (Iface iface : device.ifaces) {
			if (ifaceUp(iface)) {
				return iface;
			}
		}
		return null;
	}

	/** Returns the far end of a link if the link joins two nodes now, otherwise {@code null}. */
	private static Iface effectiveFar(Link link, Iface near) {
		if (!linkActive(link)) {
			return null;
		}
		Iface far = link.other(near);
		if (far.device.role == NetworkRole.ENDPOINT && activeIface(far.device) != far) {
			return null;
		}
		return far;
	}

	private static Node nodeOf(Iface iface) {
		return iface.device.role == NetworkRole.ROUTER ? iface.device.groups.get(iface.lanGroup).node : iface.device.node;
	}

	/** The interfaces through which a node takes part. */
	private static List<Iface> joiningIfaces(Node node) {
		if (node.group != null) {
			return node.group.ifaces;
		}
		if (node.device.role == NetworkRole.ENDPOINT) {
			Iface active = activeIface(node.device);
			return active == null ? List.of() : List.of(active);
		}
		return List.of(node.device.ifaces);
	}

	private static List<Node> neighbours(Node node) {
		List<Node> result = new ArrayList<>();
		for (Iface iface : joiningIfaces(node)) {
			for (Link link : iface.links()) {
				Iface far = effectiveFar(link, iface);
				if (far != null) {
					result.add(nodeOf(far));
				}
			}
		}
		return result;
	}

	private boolean inRange(Device client, Device ap) {
		if (coverage == null) {
			return true;
		}
		try {
			return coverage.inRange(client.id, ap.id);
		} catch (RuntimeException e) {
			return false;
		}
	}

	private void refreshRange(Device device) {
		for (Iface iface : device.ifaces) {
			for (Link link : iface.links()) {
				if (link.wireless) {
					boolean now = inRange(link.a.device, link.b.device);
					if (now != link.inRange) {
						link.inRange = now;
						touchLink(link);
					}
				}
			}
		}
	}

	private void removeLink(Link link) {
		touchLink(link);
		if (link.wireless) {
			link.a.association = null;
			link.b.clients.remove(link.a.ref);
		} else {
			link.a.wired = null;
			link.b.wired = null;
		}
	}

	private Group group(Device router, int number) {
		Group group = router.groups.get(number);
		if (group == null) {
			group = new Group(new LanGroupRef(router.id, number), router);
			router.groups.put(number, group);
			router.groupOrder = router.groups.values().toArray(new Group[0]);
			dirtyNodes.add(group.node);
			events.group(group.ref);
		}
		return group;
	}

	private NetworkConfigResult checkIface(InterfaceRef ref) {
		Device device = devices.get(ref.device());
		if (device == null) {
			return NetworkConfigResult.UNKNOWN_DEVICE;
		}
		return ref.index() < device.ifaces.length ? null : NetworkConfigResult.UNKNOWN_INTERFACE;
	}

	private Iface iface(InterfaceRef ref) {
		return devices.get(ref.device()).ifaces[ref.index()];
	}

	// ---------------------------------------------------------------- incremental membership

	/**
	 * Marks a device whose availability or interfaces changed: its nodes, and the nodes of every
	 * device linked to it (their active interface may change).
	 */
	private void touchDevice(Device device) {
		dirtyNodes.addAll(device.nodes());
		for (Iface iface : device.ifaces) {
			for (Link link : iface.links()) {
				dirtyNodes.add(nodeOf(link.other(iface)));
				events.link(linkKey(link));
			}
		}
	}

	private void touchLink(Link link) {
		dirtyNodes.add(nodeOf(link.a));
		dirtyNodes.add(nodeOf(link.b));
		events.link(linkKey(link));
	}

	private static NetworkEventTracker.LinkKey linkKey(Link link) {
		return link.wireless ? new NetworkEventTracker.LinkKey(link.a.ref, link.b.ref, true) : NetworkEventTracker.LinkKey.wired(link.a.ref, link.b.ref);
	}

	private void markNetwork(Node node) {
		if (node.network != null) {
			dirtyNetworks.add(node.network);
		}
	}

	/** Rebuilds the networks touched since the last call, then re-checks addresses until stable. */
	private void settle() {
		changes++;
		if (batchDepth > 0) {
			return; // settled once when the outermost batch ends
		}
		while (!dirtyNodes.isEmpty() || !dirtyNetworks.isEmpty()) {
			if (!dirtyNodes.isEmpty()) {
				rebuild();
			}
			Network next = dirtyNetworks.pollFirst();
			if (next != null) {
				reconcile(next);
			}
		}
		if (!routingDirty.isEmpty()) {
			rebuildDomains();
		}
	}

	/**
	 * Rebuilds membership around the dirty nodes. Every network that contains a dirty node, or that
	 * a search from one reaches, is dissolved and its nodes searched again. Untouched networks keep
	 * their objects.
	 */
	private void rebuild() {
		rebuilds++;
		List<Node> seeds = new ArrayList<>();
		Set<Network> dissolved = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		for (Node node : dirtyNodes) {
			dissolve(node.network, dissolved, seeds);
			seeds.add(node);
		}
		dirtyNodes.clear();
		long mark = ++epoch;
		List<Network> created = new ArrayList<>();
		ArrayDeque<Node> queue = new ArrayDeque<>();
		for (int i = 0; i < seeds.size(); i++) {
			Node seed = seeds.get(i);
			if (seed.removed || seed.epoch == mark) {
				continue;
			}
			Network network = new Network();
			seed.epoch = mark;
			queue.add(seed);
			while (!queue.isEmpty()) {
				Node node = queue.poll();
				node.network = network;
				network.nodes.add(node);
				for (Node next : neighbours(node)) {
					if (next.epoch != mark) {
						dissolve(next.network, dissolved, seeds);
						next.epoch = mark;
						queue.add(next);
					}
				}
			}
			created.add(network);
		}
		for (Network network : created) {
			Node min = null;
			Group gateway = null;
			for (Node node : network.nodes) {
				if (min == null || NODE_ORDER.compare(node, min) < 0) {
					min = node;
				}
				Group g = node.group;
				if (g != null) {
					network.routerGroups.add(g);
					if (g.pool != null && (gateway == null || g.ref.compareTo(gateway.ref) < 0)) {
						gateway = g;
					}
				}
			}
			network.routerGroups.sort(Comparator.comparing(g -> g.ref));
			network.min = min;
			network.gateway = gateway;
			networks.add(network);
			dirtyNetworks.add(network);
		}
		// Routing cares only about how router groups are grouped into networks.
		List<List<LanGroupRef>> before = routerGrouping(dissolved);
		List<List<LanGroupRef>> after = routerGrouping(created);
		if (!before.equals(after)) {
			for (Network network : dissolved) {
				routingDirty.addAll(network.routerGroups);
			}
			for (Network network : created) {
				routingDirty.addAll(network.routerGroups);
			}
		}
	}

	private static List<List<LanGroupRef>> routerGrouping(java.util.Collection<Network> networks) {
		List<List<LanGroupRef>> grouping = new ArrayList<>();
		for (Network network : networks) {
			if (!network.routerGroups.isEmpty()) {
				grouping.add(network.routerGroups.stream().map(g -> g.ref).toList());
			}
		}
		grouping.sort(Comparator.comparing(list -> list.getFirst()));
		return grouping;
	}

	// ---------------------------------------------------------------- routing domains

	/** Groups linked to a group in the router graph: its router's other groups, and the groups sharing its network. */
	private static List<Group> domainNeighbours(Group group) {
		if (!usable(group.router)) {
			return List.of();
		}
		List<Group> result = new ArrayList<>(group.router.groups.values());
		for (Group other : group.node.network.routerGroups) {
			if (usable(other.router)) {
				result.add(other);
			}
		}
		return result;
	}

	/** Recomputes the routing domains around the routing-dirty groups, as {@link #rebuild} does for networks. */
	private void rebuildDomains() {
		List<Group> seeds = new ArrayList<>();
		Set<Domain> dissolved = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		for (Group group : routingDirty) {
			dissolveDomain(group.domain, dissolved, seeds);
			seeds.add(group);
		}
		routingDirty.clear();
		long mark = ++domainEpoch;
		ArrayDeque<Group> queue = new ArrayDeque<>();
		for (int i = 0; i < seeds.size(); i++) {
			Group seed = seeds.get(i);
			if (seed.node.removed || seed.domainMark == mark) {
				continue;
			}
			Domain domain = new Domain(nextDomainVersion++);
			seed.domainMark = mark;
			queue.add(seed);
			while (!queue.isEmpty()) {
				Group group = queue.poll();
				group.domain = domain;
				domain.groups.add(group);
				events.routing(group.ref);
				for (Group next : domainNeighbours(group)) {
					if (next.domainMark != mark) {
						dissolveDomain(next.domain, dissolved, seeds);
						next.domainMark = mark;
						queue.add(next);
					}
				}
			}
		}
	}

	private static void dissolveDomain(Domain domain, Set<Domain> dissolved, List<Group> seeds) {
		if (domain != null && dissolved.add(domain)) {
			seeds.addAll(domain.groups);
		}
	}

	private void dissolve(Network network, Set<Network> dissolved, List<Node> seeds) {
		if (network != null && network.min != null && dissolved.add(network)) {
			networks.remove(network);
			dirtyNetworks.remove(network);
			seeds.addAll(network.nodes);
		}
	}

	// ---------------------------------------------------------------- addresses

	private void claim(Device device, Group group, Ipv4Address address) {
		group.pool.claim(address, device.id);
		group.claimants.put(device.id, device);
		device.held = address;
		device.heldGroup = group;
	}

	/** Releases the device's pool address; the freed address may let a waiting device in that network have it. */
	private void releaseClaim(Device device) {
		Group group = device.heldGroup;
		if (group == null) {
			return;
		}
		group.pool.release(device.held, device.id);
		group.claimants.remove(device.id);
		device.held = null;
		device.heldGroup = null;
		markNetwork(group.node);
	}

	private void addSubnet(Group group, Ipv4Subnet subnet, boolean automatic) {
		subnets.put(subnet, group);
		group.mode = LanGroupMode.SUBNET;
		group.subnet = subnet;
		group.automatic = automatic;
		group.pool = new AddressPool(subnet, group.router.id);
		dirtyNodes.add(group.node);
		events.group(group.ref);
	}

	/** Removes a group's subnet; every address and reservation in it is dropped (remembered addresses stay). */
	private void dropSubnet(Group group) {
		if (group.subnet == null) {
			return;
		}
		for (Device claimant : group.claimants.values()) {
			claimant.held = null;
			claimant.heldGroup = null;
			markNetwork(claimant.node);
		}
		group.claimants.clear();
		subnets.remove(group.subnet);
		group.subnet = null;
		group.pool = null;
		group.automatic = false;
		dirtyNodes.add(group.node);
		events.group(group.ref);
	}

	private void report(Device device, AddressState state, Group gateway, Ipv4Address address) {
		events.device(device.id);
		device.state = state;
		device.gateway = gateway;
		device.address = address;
	}

	private static Ipv4Address pickAddress(Device device, AddressPool pool) {
		if (device.remembered != null && pool.isFree(device.remembered)) {
			return device.remembered;
		}
		return pool.lowestFree();
	}

	/** Re-checks the addresses of every endpoint and bridge in a network (see the class comment). */
	private void reconcile(Network network) {
		List<Device> online = new ArrayList<>();
		for (Node node : network.nodes) {
			if (node.group != null) {
				continue;
			}
			Device device = node.device;
			if (usable(device)) {
				online.add(device);
			} else if (device.mode == AddressMode.AUTOMATIC) {
				report(device, device.held != null ? AddressState.ASSIGNED : AddressState.UNASSIGNED, device.heldGroup, device.held);
			} else {
				report(device, AddressState.ASSIGNED, device.heldGroup, device.staticAddress);
			}
		}
		online.sort(Comparator.comparing(d -> d.id));
		List<Device> statics = new ArrayList<>();
		List<Device> automatics = new ArrayList<>();
		Group gateway = network.gateway;
		for (Device device : online) {
			boolean holds = gateway != null && device.heldGroup == gateway
					&& (device.mode == AddressMode.AUTOMATIC || device.held.equals(device.staticAddress));
			if (holds) {
				report(device, AddressState.ASSIGNED, gateway, device.held);
			} else if (device.mode == AddressMode.STATIC) {
				statics.add(device);
			} else {
				automatics.add(device);
			}
		}
		statics.sort(Comparator.comparingLong(d -> d.sequence));
		if (gateway != null) {
			for (Device device : statics) {
				Ipv4Address address = device.staticAddress;
				if (!gateway.subnet.isHostAddress(address)) {
					report(device, AddressState.INVALID, gateway, null);
				} else if (gateway.pool.holder(address) == null) {
					releaseClaim(device);
					claim(device, gateway, address);
					report(device, AddressState.ASSIGNED, gateway, address);
				} else {
					report(device, AddressState.CONFLICT, gateway, null);
				}
			}
			for (Device device : automatics) {
				Ipv4Address address = pickAddress(device, gateway.pool);
				if (address == null) {
					report(device, AddressState.UNASSIGNED, null, null);
				} else {
					releaseClaim(device);
					claim(device, gateway, address);
					device.remembered = address;
					report(device, AddressState.ASSIGNED, gateway, address);
				}
			}
		} else {
			Set<Ipv4Address> taken = new HashSet<>();
			for (Device device : statics) {
				boolean first = taken.add(device.staticAddress);
				report(device, first ? AddressState.ASSIGNED : AddressState.CONFLICT, null, first ? device.staticAddress : null);
			}
			for (Device device : automatics) {
				report(device, AddressState.UNASSIGNED, null, null);
			}
		}
	}

	// ---------------------------------------------------------------- verification

	/**
	 * Checks every internal invariant, including that the incrementally maintained networks equal
	 * a from-scratch computation. For tests and diagnostics; O(devices + links + addresses).
	 *
	 * @throws IllegalStateException describing the first broken invariant
	 */
	public void verify() {
		check(dirtyNodes.isEmpty() && dirtyNetworks.isEmpty(), null, "unsettled changes");
		List<Node> live = new ArrayList<>();
		for (Device d : devices.values()) {
			live.addAll(d.nodes());
			check(d.role == NetworkRole.ROUTER ? d.node == null && d.groups.containsKey(0) : d.node != null && d.groups.isEmpty(), d, "nodes");
			for (Iface iface : d.ifaces) {
				check(iface.device == d && d.ifaces[iface.ref.index()] == iface, d, "interface identity");
				check(d.role == NetworkRole.ROUTER ? d.groups.get(iface.lanGroup).ifaces.contains(iface) : iface.lanGroup == 0, d, "interface group");
				check(iface.wired == null || iface.kind == InterfaceKind.WIRED, d, "cable kind");
				check(iface.association == null || iface.kind == InterfaceKind.WIRELESS_CLIENT, d, "association kind");
				check(iface.clients.isEmpty() && iface.wireless == null || iface.kind == InterfaceKind.WIRELESS_AP, d, "AP kind");
				check(iface.clients.size() <= NetworkLimits.MAX_ACCESS_POINT_CLIENTS, d, "AP clients");
				for (Link link : iface.links()) {
					Iface far = link.other(iface);
					check(devices.get(far.device.id) == far.device && far.device != d, d, "link to removed or same device");
					check(link.wireless ? far.clients.get(iface.ref) == link || far.association == link : far.wired == link, d, "link symmetry");
				}
			}
			for (Group g : d.groups.values()) {
				check(g.router == d && g.node.group == g && !g.node.removed, d, "group identity");
				check((g.subnet == null) == (g.pool == null) && (g.mode == LanGroupMode.SUBNET || g.subnet == null), d, "group subnet");
				if (g.subnet != null) {
					check(isValidRouterSubnet(g.subnet) && subnets.lookup(g.subnet.network()) == g, d, "subnet table");
					check(d.id.equals(g.pool.holder(g.subnet.firstHost())), d, "router address");
					check(g.pool.usedCount() == g.claimants.size() + 1, d, "pool count");
				} else {
					check(g.claimants.isEmpty() && !g.automatic, d, "claims without subnet");
				}
				for (Device c : g.claimants.values()) {
					check(c.heldGroup == g && c.id.equals(g.pool.holder(c.held)) && devices.get(c.id) == c, c, "claimant");
				}
			}
			if (d.heldGroup != null) {
				check(d.heldGroup.claimants.get(d.id) == d && devices.get(d.heldGroup.router.id) == d.heldGroup.router, d, "held group");
			}
			check(d.held == null || d.mode == AddressMode.AUTOMATIC || d.held.equals(d.staticAddress), d, "static claim address");
			check((d.mode == AddressMode.STATIC) == (d.staticAddress != null), d, "mode");
		}
		// Membership equals a from-scratch computation.
		Map<Node, Integer> component = new IdentityHashMap<>();
		int components = 0;
		for (Node start : live) {
			if (component.containsKey(start)) {
				continue;
			}
			int c = components++;
			ArrayDeque<Node> queue = new ArrayDeque<>(List.of(start));
			component.put(start, c);
			while (!queue.isEmpty()) {
				for (Node next : neighbours(queue.poll())) {
					check(!next.removed, next.device, "edge to removed node");
					if (component.putIfAbsent(next, c) == null) {
						queue.add(next);
					}
				}
			}
		}
		check(networks.size() == components, null, "network count " + networks.size() + " vs " + components);
		for (Network network : networks) {
			Integer c = component.get(network.min);
			Node min = null;
			Group gateway = null;
			for (Node node : network.nodes) {
				check(node.network == network && !node.removed && Objects.equals(component.get(node), c), node.device, "network membership");
				min = min == null || NODE_ORDER.compare(node, min) < 0 ? node : min;
				if (node.group != null && node.group.pool != null && (gateway == null || node.group.ref.compareTo(gateway.ref) < 0)) {
					gateway = node.group;
				}
			}
			check(min == network.min && gateway == network.gateway, null, "network min or gateway");
		}
		int sized = 0;
		for (Network network : networks) {
			sized += network.nodes.size();
		}
		check(sized == live.size(), null, "nodes outside networks");
		// Address rules.
		for (Network network : networks) {
			Group g = network.gateway;
			Set<Ipv4Address> unmanagedTaken = new HashSet<>();
			for (Node node : network.nodes) {
				Device d = node.device;
				if (node.group != null) {
					check(d.state == AddressState.UNASSIGNED && d.address == null && d.held == null && d.mode == AddressMode.AUTOMATIC, d, "router address fields");
					continue;
				}
				if (!usable(d)) {
					check(d.state == AddressState.ASSIGNED || (d.mode == AddressMode.AUTOMATIC && d.held == null && d.state == AddressState.UNASSIGNED), d, "offline state");
					check(d.gateway == d.heldGroup, d, "offline gateway");
					continue;
				}
				if (g != null) {
					switch (d.state) {
						case ASSIGNED -> check(d.heldGroup == g && d.gateway == g && d.held.equals(d.address), d, "managed assigned");
						case UNASSIGNED -> check(d.mode == AddressMode.AUTOMATIC && g.pool.lowestFree() == null && d.gateway == null, d, "unassigned with free pool");
						case INVALID -> check(d.mode == AddressMode.STATIC && !g.subnet.isHostAddress(d.staticAddress) && d.gateway == g, d, "invalid");
						case CONFLICT -> check(d.mode == AddressMode.STATIC && g.pool.holder(d.staticAddress) != null
								&& !d.id.equals(g.pool.holder(d.staticAddress)) && d.gateway == g, d, "conflict");
					}
				} else if (d.mode == AddressMode.AUTOMATIC) {
					check(d.state == AddressState.UNASSIGNED && d.address == null, d, "automatic without gateway");
				} else {
					check(d.state == AddressState.ASSIGNED || d.state == AddressState.CONFLICT, d, "unmanaged static state");
					if (d.state == AddressState.ASSIGNED) {
						check(unmanagedTaken.add(d.staticAddress) && d.staticAddress.equals(d.address), d, "duplicate unmanaged address");
					}
				}
			}
			if (g == null) {
				for (Node node : network.nodes) {
					Device d = node.device;
					if (node.group == null && usable(d) && d.state == AddressState.CONFLICT) {
						check(unmanagedTaken.contains(d.staticAddress), d, "conflict without holder");
					}
				}
			}
		}
		verifyRouting(live);
		messages.verify();
		Ipv4Subnet previous = null;
		int groupsWithSubnet = 0;
		for (Device d : devices.values()) {
			check(java.util.Arrays.equals(d.groupOrder, d.groups.values().toArray(new Group[0])), null, "router group order of " + d.id);
			for (Group g : d.groups.values()) {
				groupsWithSubnet += g.subnet == null ? 0 : 1;
			}
		}
		for (Ipv4Subnet s : subnets.subnets()) {
			check(previous == null || Integer.compareUnsigned(previous.broadcast().bits(), s.network().bits()) < 0, null, "overlapping subnets");
			previous = s;
		}
		check(subnets.size() == groupsWithSubnet, null, "subnet table size");
	}

	/** Router groups per network, routing domains against a from-scratch computation, and every valid cached route. */
	private void verifyRouting(List<Node> live) {
		check(routingDirty.isEmpty(), null, "unsettled routing changes");
		for (Network network : networks) {
			List<Group> expected = new ArrayList<>();
			for (Node node : network.nodes) {
				if (node.group != null) {
					expected.add(node.group);
				}
			}
			expected.sort(Comparator.comparing(g -> g.ref));
			check(expected.equals(network.routerGroups), null, "router groups of a network");
		}
		Map<Group, Integer> component = new IdentityHashMap<>();
		int components = 0;
		Set<Domain> domains = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		for (Node node : live) {
			Group start = node.group;
			if (start == null || component.containsKey(start)) {
				continue;
			}
			int c = components++;
			ArrayDeque<Group> queue = new ArrayDeque<>(List.of(start));
			component.put(start, c);
			List<Group> members = new ArrayList<>();
			while (!queue.isEmpty()) {
				Group group = queue.poll();
				members.add(group);
				for (Group next : domainNeighbours(group)) {
					if (component.putIfAbsent(next, c) == null) {
						queue.add(next);
					}
				}
			}
			Domain domain = start.domain;
			check(domain != null && domains.add(domain), start.router, "routing domain shared or missing");
			check(domain.groups.size() == members.size(), start.router, "routing domain size");
			for (Group member : members) {
				check(member.domain == domain, member.router, "routing domain membership");
			}
		}
		Set<Long> versions = new HashSet<>();
		for (Domain domain : domains) {
			check(versions.add(domain.version), null, "duplicate domain version");
		}
		for (Map.Entry<RouteKey, CachedRoute> entry : routeCache.entrySet()) {
			Group from = group(entry.getKey().source());
			Group to = group(entry.getKey().destination());
			if (from == null || to == null || from.domain != to.domain || from.domain.version != entry.getValue().version()) {
				continue;
			}
			RouteInfo fresh = search(from.node.network, to.node.network);
			routeSearches--;
			check(fresh.equals(entry.getValue().route()), from.router, "stale cached route " + entry.getKey());
		}
	}

	private Group group(LanGroupRef ref) {
		Device router = devices.get(ref.router());
		return router == null ? null : router.groups.get(ref.group());
	}

	private static void check(boolean condition, Device device, String what) {
		if (!condition) {
			throw new IllegalStateException("Network invariant broken (" + what + ")" + (device == null ? "" : " for " + device.id));
		}
	}
}
