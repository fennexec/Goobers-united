package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLifecycleEvent;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.device.OrphanReason;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.AccessAction;
import dev.nextech.api.network.AccessList;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkEvent;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.RouteInfo;
import dev.nextech.api.network.RouteStatus;
import dev.nextech.api.network.WirelessNetworkConfig;
import dev.nextech.core.device.DeviceRegistry;
import dev.nextech.core.device.HostReport;
import dev.nextech.core.device.HostResolution;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import static dev.nextech.api.network.NetworkConfigResult.OK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M4.5: the network follows the real M1 {@link DeviceRegistry} through {@link NetworkLifecycle}.
 * Hosts are "placed", "unloaded", "reloaded", "moved" and "broken" through the registry exactly as
 * the device manager does; the network only sees M1's events and asks M1 whether a device is live.
 */
class NetworkLifecycleTest {
	static final NamespacedId TYPE = NamespacedId.of("test", "device");
	static final NamespacedId OVERWORLD = NamespacedId.of("minecraft", "overworld");

	NetworkEngine engine = new NetworkEngine();
	NetworkLifecycle lifecycle = new NetworkLifecycle(engine);
	final List<DeviceLifecycleEvent> lifecycleLog = new ArrayList<>();
	long nextUuid = 1;
	final DeviceRegistry registry = new DeviceRegistry(() -> new UUID(0xD5L, nextUuid++), () -> 0, event -> {
		lifecycleLog.add(event);
		lifecycle.accept(event);
	});
	final Map<DeviceId, DeviceLocation> where = new HashMap<>();
	final Predicate<DeviceId> live = id -> registry.get(id).map(r -> r.status() == DeviceStatus.ACTIVE).orElse(false);

	static DeviceLocation at(int x) {
		return new DeviceLocation(OVERWORLD, x, 64, 0);
	}

	/** A host appears in the world (M1), and its owner registers it with the network (as M5 will). */
	DeviceId place(int x, NetworkRole role, List<InterfaceSpec> interfaces) {
		HostResolution resolution = registry.reconcileHost(new HostReport(null, TYPE, at(x), null));
		DeviceId id = resolution.record().id();
		where.put(id, at(x));
		assertEquals(OK, engine.register(id, role, interfaces));
		apply();
		return id;
	}

	DeviceId router(int x) {
		return place(x, NetworkRole.ROUTER, NetworkFixture.wiredPorts(8, 0));
	}

	DeviceId host(int x) {
		return place(x, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired()));
	}

	void unload(DeviceId id) {
		assertTrue(registry.markDormant(id, where.get(id)));
		apply();
	}

	void reload(DeviceId id) {
		registry.reconcileHost(new HostReport(id, TYPE, where.get(id), null));
		apply();
	}

	void apply() {
		lifecycle.apply(live);
	}

	void cable(DeviceId a, int ai, DeviceId b, int bi) {
		assertEquals(OK, engine.connect(NetworkFixture.port(a, ai), NetworkFixture.port(b, bi)));
	}

	NetworkDeviceInfo info(DeviceId id) {
		return engine.info(id).orElseThrow();
	}

	@AfterEach
	void invariantsHold() {
		engine.verify();
	}

	@Test
	void placedDevicesComeOnlineThroughTheLifecycle() {
		DeviceId router = router(0);
		DeviceId host = host(1);
		cable(host, 0, router, 0);
		assertTrue(info(router).online());
		assertTrue(info(host).online());
		assertEquals(Optional.of(NetworkFixture.ip("192.168.1.2")), info(host).address());
	}

	@Test
	void unloadAndReloadKeepTheAddress() {
		DeviceId router = router(0);
		DeviceId a = host(1);
		DeviceId b = host(2);
		cable(a, 0, router, 0);
		cable(b, 0, router, 1);
		engine.drainEvents();
		unload(a);
		assertFalse(info(a).online());
		assertEquals(Optional.of(NetworkFixture.ip("192.168.1.2")), info(a).address(), "the reservation stays while dormant");
		List<NetworkEvent> events = engine.drainEvents();
		assertTrue(events.stream().noneMatch(e -> e instanceof NetworkEvent.AddressChanged), events.toString());
		assertTrue(events.contains(new NetworkEvent.AvailabilityChanged(a, NetworkRole.ENDPOINT, false, true)));
		// A device joining while the other is unloaded gets a free address, not the reserved one.
		DeviceId c = host(3);
		cable(c, 0, router, 2);
		assertEquals(Optional.of(NetworkFixture.ip("192.168.1.4")), info(c).address());
		reload(a);
		assertTrue(info(a).online());
		assertEquals(Optional.of(NetworkFixture.ip("192.168.1.2")), info(a).address(), "same address after the reload");
		assertEquals(List.of(NetworkFixture.port(router, 0)), engine.interfaceInfo(NetworkFixture.port(a, 0)).orElseThrow().activeLinks());
	}

	@Test
	void routerUnloadAndReloadInvalidateRoutes() {
		// Two LANs joined through a middle router: A ── M ── B (uplinks on LAN group 1).
		List<InterfaceSpec> ports = List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(1), InterfaceSpec.wired(1));
		DeviceId a = place(0, NetworkRole.ROUTER, ports);
		DeviceId m = place(1, NetworkRole.ROUTER, List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(1), InterfaceSpec.wired(2)));
		DeviceId b = place(2, NetworkRole.ROUTER, ports);
		DeviceId h1 = host(3);
		DeviceId h2 = host(4);
		cable(h1, 0, a, 0);
		cable(h2, 0, b, 0);
		cable(a, 1, m, 1);
		cable(m, 2, b, 1);
		RouteInfo before = engine.route(h1, h2);
		assertEquals(RouteStatus.ROUTED, before.status());
		assertEquals(List.of(a, m, b), before.hops().stream().map(h -> h.router()).toList());
		engine.drainEvents();
		long searches = engine.routeSearches();
		unload(m);
		assertEquals(RouteStatus.NO_ROUTE, engine.route(h1, h2).status(), "the routing domain split");
		List<NetworkEvent> down = engine.drainEvents();
		assertTrue(down.contains(new NetworkEvent.AvailabilityChanged(m, NetworkRole.ROUTER, false, true)));
		NetworkEvent.RoutesChanged routes = down.stream().filter(e -> e instanceof NetworkEvent.RoutesChanged)
				.map(e -> (NetworkEvent.RoutesChanged) e).findFirst().orElseThrow();
		assertEquals(List.of(new LanGroupRef(a, 0), new LanGroupRef(b, 0), new LanGroupRef(m, 0)).stream().sorted().toList(), routes.gateways());
		assertEquals(Optional.of(NetworkFixture.ip("192.168.1.2")), info(h1).address(), "LAN addresses are untouched");
		reload(m);
		assertEquals(before, engine.route(h1, h2), "the same route returns");
		assertTrue(engine.routeSearches() > searches, "the stale cached route was searched again");
		assertTrue(engine.drainEvents().stream().anyMatch(e -> e instanceof NetworkEvent.RoutesChanged));
	}

	@Test
	void deletingADeviceCleansUpItsNetworkState() {
		DeviceId router = router(0);
		DeviceId doomed = host(1);
		DeviceId other = host(2);
		cable(doomed, 0, router, 0);
		cable(other, 0, router, 1);
		assertEquals(OK, engine.setAccessList(doomed, new AccessList(AccessAction.DENY, List.of())));
		assertEquals(OK, engine.listen(doomed, NetworkPersistenceTest.PING, m -> { }));
		engine.drainEvents();
		assertTrue(registry.remove(doomed, where.get(doomed)));
		apply();
		assertFalse(engine.isRegistered(doomed));
		assertEquals(Optional.empty(), engine.accessList(doomed));
		assertEquals(List.of(), engine.interfaceInfo(NetworkFixture.port(router, 0)).orElseThrow().links(), "the cable went with it");
		assertEquals(Optional.empty(), engine.findByAddress(NetworkFixture.ip("192.168.1.2")), "its reservation was released");
		List<NetworkEvent> events = engine.drainEvents();
		assertEquals(new NetworkEvent.DeviceUnregistered(doomed, NetworkRole.ENDPOINT), events.getLast());
		assertTrue(events.contains(new NetworkEvent.ConnectionChanged(NetworkFixture.port(doomed, 0).compareTo(NetworkFixture.port(router, 0)) < 0
				? NetworkFixture.port(doomed, 0) : NetworkFixture.port(router, 0), NetworkFixture.port(doomed, 0).compareTo(NetworkFixture.port(router, 0)) < 0
				? NetworkFixture.port(router, 0) : NetworkFixture.port(doomed, 0), false,
				dev.nextech.api.network.ConnectionState.UP, dev.nextech.api.network.ConnectionState.NONE)));
		assertTrue(events.stream().noneMatch(e -> e instanceof NetworkEvent.AddressChanged a && a.device().equals(doomed)));
		DeviceId newcomer = host(3);
		cable(newcomer, 0, router, 0);
		assertEquals(Optional.of(NetworkFixture.ip("192.168.1.2")), info(newcomer).address(), "the freed address is reused");
	}

	@Test
	void relocationKeepsIdentityAndConfigurationAndRechecksRange() {
		DeviceId ap = place(0, NetworkRole.BRIDGE, List.of(InterfaceSpec.wired(), InterfaceSpec.accessPoint()));
		DeviceId router = router(1);
		cable(ap, 0, router, 0);
		DeviceId laptop = place(2, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wirelessClient()));
		AtomicBoolean near = new AtomicBoolean(true);
		AtomicInteger asked = new AtomicInteger();
		engine.setWirelessCoverage((client, accessPoint) -> {
			asked.incrementAndGet();
			return near.get();
		});
		assertEquals(OK, engine.setWirelessNetwork(NetworkFixture.port(ap, 1), WirelessNetworkConfig.open("Net")));
		assertEquals(OK, engine.associate(NetworkFixture.port(laptop, 0), NetworkFixture.port(ap, 1), null));
		Optional<dev.nextech.api.network.Ipv4Address> address = info(laptop).address();
		assertTrue(address.isPresent());
		NetworkSnapshot before = engine.snapshot();
		near.set(false);
		int askedBefore = asked.get();
		DeviceLocation far = at(5000);
		assertTrue(registry.relocate(laptop, far));
		where.put(laptop, far);
		apply();
		assertTrue(asked.get() > askedBefore, "the move re-checked the coverage");
		assertTrue(engine.isRegistered(laptop));
		assertEquals(before, engine.snapshot(), "identity and configuration unchanged by the move");
		assertFalse(engine.networkOf(laptop).map(n -> n.devices().contains(ap)).orElse(false), "out of range at the new place");
		assertEquals(Optional.empty(), info(laptop).address(), "online outside its reservation's network: no usable address");
		assertEquals(Optional.of(laptop), engine.findByAddress(address.orElseThrow()), "but the reservation is kept");
		near.set(true);
		assertTrue(registry.relocate(laptop, at(3)));
		apply();
		assertTrue(engine.sameNetwork(laptop, ap));
		assertEquals(address, info(laptop).address());
	}

	@Test
	void orphanedDevicesGoOfflineAndComeBackWhenReclaimed() {
		DeviceId router = router(0);
		DeviceId host = host(1);
		cable(host, 0, router, 0);
		assertTrue(registry.markOrphaned(host, OrphanReason.HOST_LOST));
		apply();
		assertFalse(info(host).online());
		assertTrue(engine.isRegistered(host), "an orphan keeps its network identity");
		// The host is found again somewhere else (M1 reclaims the orphan there).
		registry.reconcileHost(new HostReport(host, TYPE, at(7), null));
		apply();
		assertTrue(info(host).online());
		assertEquals(Optional.of(NetworkFixture.ip("192.168.1.2")), info(host).address());
	}

	@Test
	void aCopiedHostNeverDuplicatesTheNetworkIdentity() {
		DeviceId router = router(0);
		DeviceId original = host(1);
		cable(original, 0, router, 0);
		NetworkSnapshot before = engine.snapshot();
		// A copy of the original block (same stored id) appears elsewhere while the original is loaded.
		HostResolution copy = registry.reconcileHost(new HostReport(original, TYPE, at(9), null));
		assertEquals(HostResolution.Outcome.DUPLICATE_REASSIGNED, copy.outcome());
		DeviceId copyId = copy.record().id();
		apply();
		assertFalse(engine.isRegistered(copyId), "the copy is a new, unregistered network device");
		assertEquals(before, engine.snapshot(), "the original's address and cable are untouched");
		// When its owner registers the copy (M5), it starts with a default configuration.
		assertEquals(OK, engine.register(copyId, NetworkRole.ENDPOINT));
		lifecycle.liveChanged(copyId); // a newly registered device is checked like any live-host change
		apply();
		assertTrue(info(copyId).online());
		assertEquals(List.of(), engine.interfaceInfo(NetworkFixture.port(copyId, 0)).orElseThrow().links());
		assertEquals(Optional.empty(), info(copyId).address());
		assertEquals(Optional.of(original), engine.findByAddress(NetworkFixture.ip("192.168.1.2")));
	}

	@Test
	void devicesTheNetworkDoesNotKnowAreIgnored() {
		HostResolution r = registry.reconcileHost(new HostReport(null, TYPE, at(0), null));
		assertTrue(registry.markDormant(r.record().id(), at(0)));
		assertEquals(0, lifecycle.apply(live));
		assertEquals(0, engine.deviceCount());
		assertTrue(lifecycleLog.size() >= 2, "M1 did post events: " + lifecycleLog);
	}

	@Test
	void applyAsksOnlyAboutChangedDevices() {
		List<DeviceId> hosts = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			hosts.add(host(i));
		}
		AtomicInteger questions = new AtomicInteger();
		unload(hosts.get(3));
		registry.reconcileHost(new HostReport(hosts.get(3), TYPE, where.get(hosts.get(3)), null));
		lifecycle.apply(id -> {
			questions.incrementAndGet();
			return live.test(id);
		});
		assertEquals(1, questions.get(), "one changed device, one question; nothing scans the world");
		assertEquals(0, lifecycle.pending());
	}

	@Test
	void oneApplyRebuildsMembershipOnceHoweverManyDevicesChanged() {
		DeviceId router = router(0);
		DeviceId sw = place(1, NetworkRole.BRIDGE, NetworkFixture.wiredPorts(16, 0));
		cable(sw, 0, router, 0);
		List<DeviceId> hosts = new ArrayList<>();
		for (int i = 0; i < 15; i++) {
			DeviceId h = host(10 + i);
			cable(h, 0, sw, 1 + i);
			hosts.add(h);
		}
		List<NetworkDeviceInfo> before = hosts.stream().map(this::info).toList();
		for (DeviceId h : hosts) {
			assertTrue(registry.markDormant(h, where.get(h))); // a chunk unloads: 15 events in one tick
		}
		long rebuilds = engine.rebuildCount();
		apply();
		assertEquals(rebuilds + 1, engine.rebuildCount(), "the whole tick settles once (M4.6)");
		for (DeviceId h : hosts) {
			registry.reconcileHost(new HostReport(h, TYPE, where.get(h), null));
		}
		apply();
		assertEquals(rebuilds + 2, engine.rebuildCount());
		assertEquals(before, hosts.stream().map(this::info).toList(), "same addresses after the reload");
	}

	@Test
	void restartWithAnyLoadOrderRestoresTheSameNetwork() {
		DeviceId router = router(0);
		DeviceId sw = place(1, NetworkRole.BRIDGE, NetworkFixture.wiredPorts(8, 0));
		cable(sw, 0, router, 0);
		List<DeviceId> ids = new ArrayList<>(List.of(router, sw));
		for (int i = 0; i < 6; i++) {
			DeviceId h = host(10 + i);
			cable(h, 0, sw, 1 + i);
			ids.add(h);
		}
		assertEquals(OK, engine.setStatic(ids.get(4), NetworkFixture.ip("192.168.1.100")));
		List<NetworkDeviceInfo> expected = ids.stream().map(this::info).toList();
		NetworkSnapshot saved = engine.snapshot();
		Random random = new Random(7);
		for (int run = 0; run < 10; run++) {
			// Server stop: every chunk unloads. Start: a new engine, restored, then hosts load in any order.
			for (DeviceId id : ids) {
				if (live.test(id)) {
					registry.markDormant(id, where.get(id));
				}
			}
			lifecycle.apply(live);
			engine = new NetworkEngine();
			lifecycle = new NetworkLifecycle(engine);
			assertEquals(List.of(), engine.restore(saved).issues());
			lifecycle.recheckAll();
			lifecycle.apply(live);
			assertTrue(ids.stream().noneMatch(id -> info(id).online()));
			List<DeviceId> order = new ArrayList<>(ids);
			Collections.shuffle(order, random);
			for (DeviceId id : order) {
				reload(id);
			}
			assertEquals(expected, ids.stream().map(this::info).toList(), "load order " + order);
			engine.verify();
		}
	}

	@Test
	void hostsAlreadyLiveAtStartComeOnlineAfterARestore() {
		DeviceId router = router(0);
		DeviceId host = host(1);
		cable(host, 0, router, 0);
		NetworkSnapshot saved = engine.snapshot();
		engine = new NetworkEngine();
		lifecycle = new NetworkLifecycle(engine);
		engine.restore(saved);
		lifecycle.recheckAll();
		assertEquals(2, lifecycle.apply(live));
		assertTrue(info(host).online());
		assertEquals(Optional.of(NetworkFixture.ip("192.168.1.2")), info(host).address());
	}
}
