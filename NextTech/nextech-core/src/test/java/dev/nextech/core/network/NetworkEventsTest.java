package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.AddressState;
import dev.nextech.api.network.ConnectionState;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.LanGroupMode;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkEvent;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.WirelessNetworkConfig;
import dev.nextech.core.event.SimpleEventBus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static dev.nextech.api.network.NetworkConfigResult.OK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** M4.5: network events: content, contract order, duplicate suppression, listener safety. */
class NetworkEventsTest extends NetworkFixture {

	static NetworkEvent.ConnectionChanged cable(InterfaceRef x, InterfaceRef y, ConnectionState before, ConnectionState now) {
		return x.compareTo(y) < 0 ? new NetworkEvent.ConnectionChanged(x, y, false, before, now)
				: new NetworkEvent.ConnectionChanged(y, x, false, before, now);
	}

	static int rank(NetworkEvent e) {
		return switch (e) {
			case NetworkEvent.DeviceRegistered r -> 0;
			case NetworkEvent.AvailabilityChanged a -> 1;
			case NetworkEvent.LanGroupChanged l -> 2;
			case NetworkEvent.ConnectionChanged c -> 3;
			case NetworkEvent.MembershipChanged m -> 4;
			case NetworkEvent.AddressChanged a -> 5;
			case NetworkEvent.RoutesChanged r -> 6;
			case NetworkEvent.DeviceUnregistered u -> 7;
		};
	}

	@Test
	void aNewRouterReportsItsRegistrationSubnetAndRoutes() {
		assertEquals(OK, engine.register(id(1), NetworkRole.ROUTER));
		LanGroupRef group = g0(id(1));
		assertEquals(List.of(
				new NetworkEvent.DeviceRegistered(id(1), NetworkRole.ROUTER),
				new NetworkEvent.LanGroupChanged(group, LanGroupMode.TRANSIT, Optional.empty(), LanGroupMode.SUBNET, Optional.of(net("192.168.1.0/24"))),
				new NetworkEvent.RoutesChanged(List.of(group))), engine.drainEvents());
		assertEquals(OK, engine.setOnline(id(1), true));
		assertEquals(List.of(new NetworkEvent.AvailabilityChanged(id(1), NetworkRole.ROUTER, true, true)), engine.drainEvents(),
				"a lone router's routing domain did not change");
	}

	@Test
	void aHostJoiningReportsEachChangeOnceInContractOrder() {
		DeviceId router = router(1);
		engine.drainEvents();
		DeviceId host = endpoint(10);
		plug(host, router);
		assertEquals(List.of(
				new NetworkEvent.DeviceRegistered(host, NetworkRole.ENDPOINT),
				new NetworkEvent.AvailabilityChanged(host, NetworkRole.ENDPOINT, true, true),
				cable(port(host, 0), port(router, 0), ConnectionState.NONE, ConnectionState.UP),
				new NetworkEvent.MembershipChanged(host, false, Optional.empty(), true, Optional.of(g0(router))),
				new NetworkEvent.AddressChanged(host, AddressState.UNASSIGNED, Optional.empty(), AddressState.ASSIGNED, Optional.of(ip("192.168.1.2")))),
				engine.drainEvents());
		assertEquals(List.of(), engine.drainEvents(), "nothing is reported twice");
	}

	@Test
	void unchangedOrUndoneStateIsNotReported() {
		DeviceId router = router(1);
		DeviceId host = endpoint(10);
		plug(host, router);
		engine.drainEvents();
		assertEquals(OK, engine.setOnline(host, false));
		assertEquals(OK, engine.setOnline(host, true));
		assertEquals(OK, engine.disconnect(port(host, 0)));
		assertEquals(OK, engine.connect(port(host, 0), port(router, 0)));
		assertEquals(OK, engine.setEnabled(router, false));
		assertEquals(OK, engine.setEnabled(router, true));
		assertEquals(OK, engine.setLanGroupTransit(new LanGroupRef(router, 0)));
		assertEquals(OK, engine.setLanGroupSubnet(new LanGroupRef(router, 0), net("192.168.1.0/24")));
		engine.setOnline(host, true);
		engine.setStatic(host, ip("192.168.1.2"));
		engine.setAutomatic(host);
		assertEquals(List.of(), engine.drainEvents(), "every change was undone before the drain");
		assertEquals(OK, engine.setStatic(host, ip("192.168.1.50")));
		assertEquals(OK, engine.setStatic(host, ip("192.168.1.50")));
		List<NetworkEvent> events = engine.drainEvents();
		assertEquals(List.of(new NetworkEvent.AddressChanged(host, AddressState.ASSIGNED, Optional.of(ip("192.168.1.2")), AddressState.ASSIGNED,
				Optional.of(ip("192.168.1.50")))), events);
		assertEquals(NetworkEvent.AddressChanged.Kind.CHANGED, ((NetworkEvent.AddressChanged) events.getFirst()).kind());
	}

	@Test
	void aChunkUnloadReportsAvailabilityButNoAddressChange() {
		DeviceId router = router(1);
		DeviceId host = endpoint(10);
		plug(host, router);
		engine.drainEvents();
		assertEquals(OK, engine.setOnline(host, false));
		assertEquals(List.of(
				new NetworkEvent.AvailabilityChanged(host, NetworkRole.ENDPOINT, false, true),
				cable(port(host, 0), port(router, 0), ConnectionState.UP, ConnectionState.DOWN),
				new NetworkEvent.MembershipChanged(host, true, Optional.of(g0(router)), false, Optional.empty())), engine.drainEvents());
		assertEquals(OK, engine.releaseAddress(host));
		List<NetworkEvent> released = engine.drainEvents();
		assertEquals(1, released.size());
		assertEquals(NetworkEvent.AddressChanged.Kind.RELEASED, ((NetworkEvent.AddressChanged) released.getFirst()).kind());
	}

	@Test
	void unregisteringReportsConnectionsThenTheDeviceLast() {
		DeviceId router = router(1);
		DeviceId a = endpoint(10);
		DeviceId b = endpoint(11);
		plug(a, router);
		plug(b, router);
		engine.drainEvents();
		assertEquals(OK, engine.unregister(router));
		List<NetworkEvent> events = engine.drainEvents();
		assertEquals(new NetworkEvent.DeviceUnregistered(router, NetworkRole.ROUTER), events.getLast());
		assertTrue(events.contains(cable(port(a, 0), port(router, 0), ConnectionState.UP, ConnectionState.NONE)));
		assertTrue(events.contains(new NetworkEvent.AddressChanged(a, AddressState.ASSIGNED, Optional.of(ip("192.168.1.2")),
				AddressState.UNASSIGNED, Optional.empty())), "the hosts lost their gateway's addresses");
		assertTrue(events.stream().noneMatch(e -> e instanceof NetworkEvent.LanGroupChanged), "nothing else about the removed router");
		assertTrue(events.stream().noneMatch(e -> e instanceof NetworkEvent.AvailabilityChanged));
		assertSorted(events);
	}

	@Test
	void registeringAndUnregisteringBeforeTheDrainReportsNothing() {
		router(1);
		engine.drainEvents();
		endpoint(10);
		plug(id(10), id(1));
		assertEquals(OK, engine.unregister(id(10)));
		assertEquals(List.of(), engine.drainEvents());
		// Re-registering the same id is a new device: unregistered, then registered again.
		DeviceId again = endpoint(11);
		engine.drainEvents();
		assertEquals(OK, engine.unregister(again));
		assertEquals(OK, engine.register(again, NetworkRole.BRIDGE));
		assertEquals(List.of(new NetworkEvent.DeviceUnregistered(again, NetworkRole.ENDPOINT), new NetworkEvent.DeviceRegistered(again, NetworkRole.BRIDGE)),
				engine.drainEvents(), "the old device ends before the new one starts");
	}

	@Test
	void routersGoingAwayReportTheGatewaysWhoseRoutesChanged() {
		List<InterfaceSpec> ports = List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(1), InterfaceSpec.wired(2));
		DeviceId a = add(1, NetworkRole.ROUTER, ports);
		DeviceId b = add(2, NetworkRole.ROUTER, ports);
		DeviceId c = add(3, NetworkRole.ROUTER, ports);
		assertEquals(OK, engine.connect(port(a, 1), port(b, 1)));
		assertEquals(OK, engine.connect(port(b, 2), port(c, 1)));
		engine.drainEvents();
		assertEquals(OK, engine.setOnline(c, false));
		List<NetworkEvent> events = engine.drainEvents();
		assertEquals(new NetworkEvent.RoutesChanged(List.of(g0(a), g0(b), g0(c))), events.stream()
				.filter(e -> e instanceof NetworkEvent.RoutesChanged).findFirst().orElseThrow());
		// A subnet change leaves the routing domains as they are: only the LAN group is reported.
		assertEquals(OK, engine.setOnline(c, true));
		engine.drainEvents();
		assertEquals(OK, engine.setLanGroupAutomatic(new LanGroupRef(c, 2)));
		List<NetworkEvent> subnet = engine.drainEvents();
		assertTrue(subnet.stream().anyMatch(e -> e instanceof NetworkEvent.LanGroupChanged l && l.group().equals(new LanGroupRef(c, 2))));
		assertTrue(subnet.stream().noneMatch(e -> e instanceof NetworkEvent.RoutesChanged));
	}

	@Test
	void wirelessAssociationsAreReportedAsConnections() {
		DeviceId ap = add(1, NetworkRole.BRIDGE, List.of(InterfaceSpec.accessPoint()));
		DeviceId client = add(2, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wirelessClient()));
		assertEquals(OK, engine.setWirelessNetwork(port(ap, 0), WirelessNetworkConfig.secured("Net", "secret")));
		engine.drainEvents();
		assertEquals(OK, engine.associate(port(client, 0), port(ap, 0), "secret"));
		assertTrue(engine.drainEvents().contains(new NetworkEvent.ConnectionChanged(port(client, 0), port(ap, 0), true, ConnectionState.NONE,
				ConnectionState.UP)));
		assertEquals(OK, engine.setWirelessNetwork(port(ap, 0), WirelessNetworkConfig.secured("Net", "changed")));
		assertTrue(engine.drainEvents().contains(new NetworkEvent.ConnectionChanged(port(client, 0), port(ap, 0), true, ConnectionState.UP,
				ConnectionState.DOWN)));
	}

	@Test
	void restoringPostsNoEvents() {
		DeviceId router = router(1);
		plug(endpoint(10), router);
		NetworkSnapshot saved = engine.snapshot();
		engine = new NetworkEngine();
		engine.restore(saved);
		assertEquals(List.of(), engine.drainEvents(), "the restored state is the starting point");
		assertEquals(OK, engine.setOnline(router, true));
		assertEquals(List.of(new NetworkEvent.AvailabilityChanged(router, NetworkRole.ROUTER, true, true)), engine.drainEvents());
	}

	@Test
	void listenerExceptionsDoNotStopOtherListenersOrTheNetwork() {
		List<Object> failed = new ArrayList<>();
		SimpleEventBus bus = new SimpleEventBus((event, error) -> failed.add(event));
		List<NetworkEvent> seen = new ArrayList<>();
		bus.subscribe(NetworkEvent.class, e -> {
			throw new IllegalStateException("listener bug");
		});
		bus.subscribe(NetworkEvent.class, seen::add);
		DeviceId router = router(1);
		plug(endpoint(10), router);
		int posted = engine.publishEvents(bus);
		assertTrue(posted > 0);
		assertEquals(posted, seen.size(), "the second listener got everything");
		assertEquals(posted, failed.size(), "each failure was reported to the bus's error handler");
		engine.verify();
		assertEquals(0, engine.publishEvents(bus), "nothing left over");
	}

	@Test
	void listenersChangingTheNetworkNeverRecurse() {
		SimpleEventBus bus = new SimpleEventBus((event, error) -> {
			throw new AssertionError(error);
		});
		DeviceId router = router(1);
		DeviceId host = endpoint(10);
		plug(host, router);
		engine.publishEvents(bus);
		List<Integer> nested = new ArrayList<>();
		List<NetworkEvent> seen = new ArrayList<>();
		bus.subscribe(NetworkEvent.class, seen::add);
		bus.subscribe(NetworkEvent.AvailabilityChanged.class, e -> {
			if (e.device().equals(router) && !e.online()) {
				engine.setOnline(router, true); // bring it straight back
				nested.add(engine.publishEvents(bus));
			}
		});
		assertEquals(OK, engine.setOnline(router, false));
		int first = engine.publishEvents(bus);
		assertEquals(List.of(0), nested, "a publish from inside a listener posts nothing");
		assertEquals(first, seen.size());
		seen.clear();
		int second = engine.publishEvents(bus);
		assertTrue(second > 0, "the listener's change is posted by the next publish");
		assertTrue(seen.contains(new NetworkEvent.AvailabilityChanged(router, NetworkRole.ROUTER, true, true)));
		assertEquals(0, engine.publishEvents(bus));
	}

	@Test
	void identicalHistoriesGiveIdenticalEvents() {
		List<List<NetworkEvent>> runs = new ArrayList<>();
		for (int run = 0; run < 2; run++) {
			engine = new NetworkEngine();
			List<NetworkEvent> all = new ArrayList<>();
			DeviceId router = router(1);
			DeviceId sw = bridge(2);
			plug(sw, router);
			for (int n = 10; n < 20; n++) {
				plug(endpoint(n), sw);
			}
			all.addAll(engine.drainEvents());
			engine.setOnline(sw, false);
			engine.setStatic(id(12), ip("192.168.1.99"));
			engine.unregister(id(15));
			all.addAll(engine.drainEvents());
			engine.setOnline(sw, true);
			all.addAll(engine.drainEvents());
			runs.add(all);
		}
		assertEquals(runs.get(0), runs.get(1));
	}

	@Test
	void everyDrainIsInContractOrder() {
		DeviceId r1 = router(1);
		DeviceId sw = bridge(2);
		plug(sw, r1);
		for (int n = 10; n < 16; n++) {
			plug(endpoint(n), sw);
		}
		assertSorted(engine.drainEvents());
		engine.unregister(id(11));
		engine.setOnline(r1, false);
		router(3);
		engine.setStatic(id(12), ip("10.0.0.1"));
		engine.setLanGroupSubnet(g0(r1), net("172.16.5.0/24"));
		List<NetworkEvent> mixed = engine.drainEvents();
		assertEquals(8, mixed.stream().mapToInt(NetworkEventsTest::rank).distinct().count(), "every kind in one drain: " + mixed);
		assertSorted(mixed);
	}

	@Test
	void eventValuesAreValidated() {
		assertThrows(IllegalArgumentException.class, () -> new NetworkEvent.ConnectionChanged(port(id(1), 0), port(id(2), 0), false,
				ConnectionState.UP, ConnectionState.UP));
		assertThrows(IllegalArgumentException.class, () -> new NetworkEvent.RoutesChanged(List.of()));
		assertEquals(NetworkEvent.AddressChanged.Kind.ASSIGNED, new NetworkEvent.AddressChanged(id(1), AddressState.UNASSIGNED, Optional.empty(),
				AddressState.ASSIGNED, Optional.of(ip("10.0.0.1"))).kind());
		assertEquals(NetworkEvent.AddressChanged.Kind.STATE, new NetworkEvent.AddressChanged(id(1), AddressState.UNASSIGNED, Optional.empty(),
				AddressState.CONFLICT, Optional.empty()).kind());
	}

	/** Kinds in contract order; within a kind, sorted by device, then interface or group. */
	static void assertSorted(List<NetworkEvent> events) {
		for (int i = 1; i < events.size(); i++) {
			NetworkEvent previous = events.get(i - 1);
			NetworkEvent current = events.get(i);
			if (previous instanceof NetworkEvent.DeviceUnregistered u && current instanceof NetworkEvent.DeviceRegistered r
					&& u.device().equals(r.device())) {
				continue; // the re-registration pair
			}
			if (previous instanceof NetworkEvent.DeviceRegistered && current instanceof NetworkEvent.DeviceUnregistered u && i + 1 < events.size()
					&& events.get(i + 1) instanceof NetworkEvent.DeviceRegistered r && u.device().equals(r.device())) {
				continue;
			}
			int c = Integer.compare(rank(previous), rank(current));
			assertTrue(c <= 0, "kind order at " + i + ": " + events);
			if (c == 0) {
				assertTrue(withinKind(previous, current) < 0, "order within a kind at " + i + ": " + events);
			}
		}
	}

	private static int withinKind(NetworkEvent x, NetworkEvent y) {
		return switch (x) {
			case NetworkEvent.LanGroupChanged l -> l.group().compareTo(((NetworkEvent.LanGroupChanged) y).group());
			case NetworkEvent.ConnectionChanged c -> {
				NetworkEvent.ConnectionChanged d = (NetworkEvent.ConnectionChanged) y;
				int byA = c.a().compareTo(d.a());
				yield byA != 0 ? byA : c.b().compareTo(d.b());
			}
			case NetworkEvent.RoutesChanged r -> 0;
			default -> device(x).compareTo(device(y));
		};
	}

	private static DeviceId device(NetworkEvent e) {
		return switch (e) {
			case NetworkEvent.DeviceRegistered r -> r.device();
			case NetworkEvent.AvailabilityChanged a -> a.device();
			case NetworkEvent.MembershipChanged m -> m.device();
			case NetworkEvent.AddressChanged a -> a.device();
			case NetworkEvent.DeviceUnregistered u -> u.device();
			default -> throw new IllegalArgumentException(e.toString());
		};
	}
}
