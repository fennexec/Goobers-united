package dev.nextech.mod.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.event.EventBus;
import dev.nextech.api.network.InterfaceInfo;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkEvent;
import dev.nextech.api.network.WirelessNetworkConfig;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.content.network.AccessPointState;
import dev.nextech.mod.content.network.LaptopState;
import dev.nextech.mod.content.network.NetworkKind;
import dev.nextech.mod.content.network.RouterState;
import dev.nextech.mod.content.network.TerminalState;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Upkeep of the network blocks: a new router gives every face an automatic subnet once; wireless
 * coverage and joining (M5.4). An access point covers a sphere of its range (64 blocks by
 * default, 8–256, kept in its device state) in its own dimension; loaded hosts only, nothing is
 * loaded. A new access point gets an open network named after it. Terminals and laptops with no cable join the
 * nearest access point in range whose network is open or uses the terminal's key; a terminal that
 * gets a cable leaves its wireless network.
 */
public final class NetworkBlocks {
	/** Join attempts run this often, ticks. */
	public static final int JOIN_INTERVAL = 20;

	private final DeviceManager devices;
	private final NetworkEngine engine;
	private final Set<DeviceId> accessPoints = new LinkedHashSet<>();
	private final Set<DeviceId> terminals = new LinkedHashSet<>();
	private final Set<DeviceId> laptops = new LinkedHashSet<>();
	/** Servers (M11.2 discovery). */
	private final Set<DeviceId> servers = new LinkedHashSet<>();
	private final Set<DeviceId> fresh = new LinkedHashSet<>();
	private final Set<DeviceId> routers = new LinkedHashSet<>();
	private final EventBus.Subscription availability;
	private final EventBus.Subscription unregistered;
	private long ticks;

	NetworkBlocks(DeviceManager devices, NetworkEngine engine, EventBus bus) {
		this.devices = devices;
		this.engine = engine;
		engine.setWirelessCoverage(this::inRange);
		for (DeviceId id : engine.deviceIds()) {
			track(id);
		}
		availability = bus.subscribe(NetworkEvent.AvailabilityChanged.class, e -> {
			if (e.online()) {
				track(e.device());
			}
		});
		unregistered = bus.subscribe(NetworkEvent.DeviceUnregistered.class, e -> {
			accessPoints.remove(e.device());
			terminals.remove(e.device());
			laptops.remove(e.device());
			servers.remove(e.device());
			fresh.remove(e.device());
			routers.remove(e.device());
		});
	}

	private void track(DeviceId id) {
		Optional<NetworkKind> kind = kindOf(id);
		if (kind.isEmpty()) {
			return;
		}
		if (kind.get() == NetworkKind.ACCESS_POINT) {
			accessPoints.add(id);
			fresh.add(id);
		} else if (kind.get() == NetworkKind.TERMINAL) {
			terminals.add(id);
		} else if (kind.get() == NetworkKind.LAPTOP) {
			laptops.add(id);
		} else if (kind.get() == NetworkKind.SERVER) {
			servers.add(id);
		} else if (kind.get() == NetworkKind.ROUTER) {
			routers.add(id);
		}
	}

	private Optional<NetworkKind> kindOf(DeviceId id) {
		Optional<DeviceInfo> info = devices.find(id);
		if (info.isEmpty()) {
			return Optional.empty();
		}
		for (NetworkKind kind : NetworkKind.values()) {
			if (kind.type().id().equals(info.get().typeId())) {
				return Optional.of(kind);
			}
		}
		return Optional.empty();
	}

	/**
	 * Returns the terminals that are online now.
	 *
	 * @return a snapshot, in the order they were first seen
	 */
	public List<DeviceId> onlineTerminals() {
		return online(terminals, new ArrayList<>());
	}

	/**
	 * Returns the terminals and laptops that are online now.
	 *
	 * @return a snapshot: terminals, then laptops, each in the order they were first seen
	 */
	public List<DeviceId> onlineEndpoints() {
		return online(laptops, online(terminals, new ArrayList<>()));
	}

	/**
	 * Returns the servers that are online now (M11.2 discovery: the laptop then keeps those it can route to).
	 *
	 * @return a snapshot, in the order they were first seen
	 */
	public List<DeviceId> onlineServers() {
		return online(servers, new ArrayList<>());
	}

	private List<DeviceId> online(Set<DeviceId> ids, List<DeviceId> out) {
		for (DeviceId id : ids) {
			if (engine.info(id).map(i -> i.online()).orElse(false)) {
				out.add(id);
			}
		}
		return out;
	}

	/**
	 * Whether a client is in an access point's range: both hosts loaded, same dimension, within the
	 * access point's range.
	 *
	 * @param client      the client device
	 * @param accessPoint the access point device
	 * @return whether it is covered
	 */
	public boolean inRange(DeviceId client, DeviceId accessPoint) {
		Optional<DeviceHostBlockEntity> c = devices.liveHost(client);
		Optional<DeviceHostBlockEntity> a = devices.liveHost(accessPoint);
		if (c.isEmpty() || a.isEmpty() || c.get().getLevel() == null || c.get().getLevel() != a.get().getLevel()) {
			return false;
		}
		long range = range(accessPoint);
		return c.get().getBlockPos().distSqr(a.get().getBlockPos()) <= range * range;
	}

	/**
	 * An access point's range.
	 *
	 * @param accessPoint the access point
	 * @return the range in blocks
	 */
	public int range(DeviceId accessPoint) {
		return devices.states().get(accessPoint, AccessPointState.SPEC).range();
	}

	/**
	 * Sets an access point's range and re-checks coverage.
	 *
	 * @param accessPoint the access point
	 * @param range       8–256 blocks
	 */
	public void setRange(DeviceId accessPoint, int range) {
		devices.states().put(accessPoint, AccessPointState.SPEC, new AccessPointState(range));
		engine.coverageChanged(accessPoint);
		for (DeviceId terminal : terminals) {
			engine.coverageChanged(terminal);
		}
		for (DeviceId laptop : laptops) {
			engine.coverageChanged(laptop);
		}
	}

	/** Names new access points' networks and lets unconnected terminals join. NETWORK phase. */
	void tick() {
		for (DeviceId router : routers) {
			configureFaces(router);
		}
		routers.clear();
		if (++ticks % JOIN_INTERVAL != 0) {
			return;
		}
		for (DeviceId ap : fresh) {
			InterfaceRef ref = new InterfaceRef(ap, NetworkKind.ACCESS_POINT.accessPointInterface());
			Optional<InterfaceInfo> info = engine.interfaceInfo(ref);
			if (info.isPresent() && info.get().wireless().isEmpty()) {
				String name = "NexTech-" + ap.uuid().toString().substring(0, 4).toUpperCase(java.util.Locale.ROOT);
				NetworkConfigResult result = engine.setWirelessNetwork(ref, WirelessNetworkConfig.open(name));
				NexTechLog.MAIN.debug("Access point {} network {}: {}", ap, name, result);
			}
		}
		fresh.clear();
		for (DeviceId terminal : terminals) {
			join(terminal, devices.states().get(terminal, TerminalState.SPEC).wifiKey().orElse(null));
		}
		for (DeviceId laptop : laptops) {
			join(laptop, devices.states().get(laptop, LaptopState.SPEC).wifiKey().orElse(null));
		}
	}

	private void configureFaces(DeviceId router) {
		if (!engine.isRegistered(router) || devices.states().get(router, RouterState.SPEC).facesConfigured()) {
			return;
		}
		for (int group = 1; group < 6; group++) {
			NetworkConfigResult result = engine.setLanGroupAutomatic(new LanGroupRef(router, group));
			if (result != NetworkConfigResult.OK) {
				NexTechLog.MAIN.warn("Router {} face {}: no automatic subnet ({})", router, group, result);
			}
		}
		devices.states().put(router, RouterState.SPEC, new RouterState(true));
	}

	private void join(DeviceId terminal, String key) {
		boolean cabled = engine.interfaceInfo(new InterfaceRef(terminal, 0)).map(i -> !i.links().isEmpty()).orElse(true);
		InterfaceRef client = new InterfaceRef(terminal, NetworkKind.TERMINAL.wirelessClientInterface());
		Optional<InterfaceInfo> info = engine.interfaceInfo(client);
		if (info.isEmpty() || !engine.info(terminal).map(i -> i.online()).orElse(false)) {
			return;
		}
		if (cabled) {
			if (!info.get().links().isEmpty()) {
				engine.disassociate(client); // a cable wins: leave the wireless network
			}
			return;
		}
		if (!info.get().activeLinks().isEmpty()) {
			return;
		}
		Optional<DeviceHostBlockEntity> host = devices.liveHost(terminal);
		if (host.isEmpty()) {
			return;
		}
		DeviceId best = null;
		double bestDistance = Double.MAX_VALUE;
		for (DeviceId ap : accessPoints) {
			Optional<InterfaceInfo> apInfo = engine.interfaceInfo(new InterfaceRef(ap, NetworkKind.ACCESS_POINT.accessPointInterface()));
			if (apInfo.isEmpty() || !engine.info(ap).map(i -> i.online()).orElse(false) // unpowered or unloaded: not joinable
					|| apInfo.get().wireless().isEmpty() || !apInfo.get().wireless().get().enabled()
					|| !apInfo.get().wireless().get().key().equals(Optional.ofNullable(key)) || !inRange(terminal, ap)) {
				continue;
			}
			double d = devices.liveHost(ap).map(h -> h.getBlockPos().distSqr(host.get().getBlockPos())).orElse(Double.MAX_VALUE);
			if (d < bestDistance) {
				bestDistance = d;
				best = ap;
			}
		}
		if (best != null) {
			engine.associate(client, new InterfaceRef(best, NetworkKind.ACCESS_POINT.accessPointInterface()), key);
		}
	}

	void close() {
		availability.close();
		unregistered.close();
	}
}
