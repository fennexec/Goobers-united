package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.RouteHop;
import dev.nextech.api.network.RouteInfo;
import dev.nextech.api.network.RouteStatus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static dev.nextech.api.network.NetworkConfigResult.OK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkRoutingTest extends NetworkFixture {
	/** LAN ports 0–3 are in group 0; uplink k (0–5) is port 4 + k, alone in group 1 + k. */
	static final int UPLINKS = 6;

	final List<DeviceId> routers = new ArrayList<>();

	DeviceId backbone(int n) {
		List<InterfaceSpec> specs = new ArrayList<>(wiredPorts(4, 0));
		for (int k = 0; k < UPLINKS; k++) {
			specs.add(InterfaceSpec.wired(1 + k));
		}
		DeviceId r = add(n, NetworkRole.ROUTER, specs);
		routers.add(r);
		return r;
	}

	/** Cables uplink {@code ka} of router a to uplink {@code kb} of router b. */
	void link(DeviceId a, int ka, DeviceId b, int kb) {
		assertEquals(OK, engine.connect(port(a, 4 + ka), port(b, 4 + kb)));
	}

	DeviceId host(int n, DeviceId router) {
		DeviceId d = endpoint(n);
		plug(d, router);
		return d;
	}

	static LanGroupRef g(DeviceId router, int group) {
		return new LanGroupRef(router, group);
	}

	static RouteHop hop(DeviceId router, int in, int out) {
		return new RouteHop(router, g(router, in), g(router, out));
	}

	List<DeviceId> path(RouteInfo route) {
		return route.hops().stream().map(RouteHop::router).toList();
	}

	RouteInfo checked(DeviceId from, DeviceId to) {
		RouteInfo route = engine.route(from, to);
		assertEquals(ReferenceRoutes.route(engine, routers, from, to), route, "reference disagrees");
		return route;
	}

	/** A chain of {@code count} routers, each with a host; returns the hosts. */
	List<DeviceId> chain(int first, int count) {
		List<DeviceId> hosts = new ArrayList<>();
		DeviceId previous = null;
		for (int i = 0; i < count; i++) {
			DeviceId r = backbone(first + i);
			hosts.add(host(10_000 + first + i, r));
			if (previous != null) {
				link(previous, 1, r, 0);
			}
			previous = r;
		}
		return hosts;
	}

	// ------------------------------------------------------------ basic reach

	@Test
	void twoNetworksThroughTwoRouters() {
		DeviceId r1 = backbone(1);
		DeviceId r2 = backbone(2);
		DeviceId a = host(10, r1);
		DeviceId b = host(11, r2);
		assertEquals(RouteInfo.of(RouteStatus.NO_ROUTE), checked(a, b));
		link(r1, 0, r2, 0);
		RouteInfo route = checked(a, b);
		assertEquals(RouteStatus.ROUTED, route.status());
		assertEquals(List.of(hop(r1, 0, 1), hop(r2, 1, 0)), route.hops());
		assertEquals(2, route.routerCount());
		assertTrue(route.reachable());
		assertEquals(List.of(hop(r2, 0, 1), hop(r1, 1, 0)), checked(b, a).hops());
		assertEquals(route, engine.route(a, addr(b).orElseThrow()), "by address");
		assertEquals(route, engine.route(a, ip("192.168.2.1")), "the router's own LAN address");
		assertEquals(RouteInfo.of(RouteStatus.DIRECT), checked(a, host(12, r1)));
		assertFalse(engine.sameNetwork(a, b), "routing never merges LAN membership");
		assertEquals(List.of(a, id(12)), engine.networkOf(a).orElseThrow().devices());
		assertEquals(List.of(g(r1, 1), g(r2, 1)), engine.networkOf(g(r1, 1)).orElseThrow().routerGroups(),
				"the uplink is its own (transit) network");
	}

	@Test
	void oneRouterForwardsBetweenItsLanGroups() {
		List<InterfaceSpec> specs = new ArrayList<>(wiredPorts(2, 0));
		specs.addAll(wiredPorts(2, 1));
		specs.addAll(wiredPorts(2, 2));
		DeviceId r = add(1, NetworkRole.ROUTER, specs);
		routers.add(r);
		engine.setLanGroupAutomatic(g(r, 1));
		DeviceId a = endpoint(2);
		DeviceId b = endpoint(3);
		DeviceId c = endpoint(4);
		engine.connect(port(a, 0), port(r, 0));
		engine.connect(port(b, 0), port(r, 2));
		engine.connect(port(c, 0), port(r, 4));
		assertEquals(List.of(hop(r, 0, 1)), checked(a, b).hops());
		assertEquals(RouteInfo.of(RouteStatus.DESTINATION_UNMANAGED), checked(a, c), "group 2 is transit");
		assertEquals(RouteInfo.of(RouteStatus.SOURCE_UNMANAGED), checked(c, a));
		assertFalse(engine.sameNetwork(a, b));
	}

	@Test
	void multiRouterChainAndSeveralNetworks() {
		List<DeviceId> hosts = chain(1, 5);
		RouteInfo route = checked(hosts.getFirst(), hosts.getLast());
		assertEquals(5, route.routerCount());
		assertEquals(routers, path(route));
		assertEquals(hop(routers.get(2), 1, 2), route.hops().get(2), "enters through uplink 0 (group 1), leaves through uplink 1 (group 2)");
		for (DeviceId x : hosts) {
			for (DeviceId y : hosts) {
				RouteInfo r = checked(x, y);
				assertTrue(r.reachable());
			}
		}
	}

	// ------------------------------------------------------------ choice of route

	@Test
	void fewestRoutersWinsOverALongerPath() {
		List<DeviceId> hosts = chain(1, 4);
		assertEquals(4, checked(hosts.get(0), hosts.get(3)).routerCount());
		link(routers.get(0), 2, routers.get(3), 2);
		RouteInfo shortcut = checked(hosts.get(0), hosts.get(3));
		assertEquals(List.of(routers.get(0), routers.get(3)), path(shortcut));
		assertEquals(List.of(hop(routers.get(0), 0, 3), hop(routers.get(3), 3, 0)), shortcut.hops());
		engine.disconnect(port(routers.get(0), 4 + 2));
		assertEquals(4, checked(hosts.get(0), hosts.get(3)).routerCount(), "the long way again");
	}

	@Test
	void equalLengthTiesAreBrokenByDeviceIdThenGroup() {
		// Routers X and Y share the transit network after S; X has the smaller id.
		DeviceId s0 = backbone(1);
		DeviceId y = backbone(30);
		DeviceId x = backbone(20);
		DeviceId t = backbone(2);
		DeviceId sw = bridge(40);
		engine.connect(port(y, 4), port(sw, 0));
		engine.connect(port(x, 4), port(sw, 1));
		engine.connect(port(s0, 4), port(sw, 2));
		link(y, 1, t, 0);
		link(x, 1, t, 1);
		DeviceId a = host(100, s0);
		DeviceId b = host(101, t);
		assertEquals(List.of(s0, x, t), path(checked(a, b)), "smaller id first, although it was cabled later");
		assertEquals(List.of(t, y, s0), path(checked(b, a)), "backwards, t reaches y through its lower group (1) before x (2)");
		engine.setOnline(x, false);
		assertEquals(List.of(s0, y, t), path(checked(a, b)));
		engine.setOnline(x, true);
		assertEquals(List.of(s0, x, t), path(checked(a, b)));
	}

	@Test
	void anEarlierRoutersLowerEgressGroupComesBeforeALaterRoutersId() {
		// Diamond S -> {Y via S's group 1, X via S's group 2} -> T. The search leaves S through group 1 first.
		DeviceId s0 = backbone(1);
		DeviceId y = backbone(30);
		DeviceId x = backbone(20);
		DeviceId t = backbone(2);
		link(s0, 0, y, 0);
		link(s0, 1, x, 0);
		link(y, 1, t, 0);
		link(x, 1, t, 1);
		DeviceId a = host(100, s0);
		DeviceId b = host(101, t);
		assertEquals(List.of(hop(s0, 0, 1), hop(y, 1, 2), hop(t, 1, 0)), checked(a, b).hops());

		// Two uplinks of t into the same transit switch: the lower group is the egress.
		DeviceId sw = bridge(40);
		DeviceId u = backbone(3);
		DeviceId c = host(102, u);
		engine.connect(port(t, 4 + 3), port(sw, 0));
		engine.connect(port(t, 4 + 2), port(sw, 1));
		engine.connect(port(u, 4), port(sw, 2));
		assertEquals(List.of(hop(t, 0, 3), hop(u, 1, 0)), checked(b, c).hops());
	}

	@Test
	void cyclesAndLoopsTerminateWithTheShortestRoute() {
		List<DeviceId> hosts = chain(1, 8);
		link(routers.getLast(), 1, routers.getFirst(), 0);
		RouteInfo route = checked(hosts.get(0), hosts.get(6));
		assertEquals(List.of(routers.get(0), routers.get(7), routers.get(6)), path(route), "around the ring the short way");
		link(routers.get(2), 2, routers.get(5), 2);
		link(routers.get(2), 3, routers.get(5), 3);
		for (DeviceId x : hosts) {
			for (DeviceId y : hosts) {
				RouteInfo r = checked(x, y);
				assertTrue(r.routerCount() <= 5, "ring of 8 with a chord");
				assertEquals(r.routerCount(), r.hops().stream().map(RouteHop::router).distinct().count(), "no router twice");
			}
		}
	}

	// ------------------------------------------------------------ failures

	@Test
	void disconnectedOfflineAndDisabledRoutersAreRoutedAround() {
		List<DeviceId> hosts = chain(1, 3);
		DeviceId a = hosts.get(0);
		DeviceId c = hosts.get(2);
		DeviceId mid = routers.get(1);
		assertEquals(3, checked(a, c).routerCount());
		engine.setOnline(mid, false);
		assertEquals(RouteInfo.of(RouteStatus.NO_ROUTE), checked(a, c));
		assertEquals(RouteInfo.of(RouteStatus.DESTINATION_UNAVAILABLE), engine.route(a, ip("192.168.2.1")), "the router owning that subnet");
		engine.setOnline(mid, true);
		assertEquals(3, checked(a, c).routerCount());
		engine.setEnabled(mid, false);
		assertEquals(RouteInfo.of(RouteStatus.NO_ROUTE), checked(a, c));
		engine.setEnabled(mid, true);
		engine.setInterfaceEnabled(port(mid, 5), false);
		assertEquals(RouteInfo.of(RouteStatus.NO_ROUTE), checked(a, c), "uplink interface disabled");
		DeviceId bypass = backbone(9);
		link(routers.get(0), 2, bypass, 0);
		link(bypass, 1, routers.get(2), 2);
		assertEquals(List.of(routers.get(0), bypass, routers.get(2)), path(checked(a, c)), "an alternative path");
		engine.setInterfaceEnabled(port(mid, 5), true);
		assertEquals(List.of(routers.get(0), mid, routers.get(2)), path(checked(a, c)), "back to the lower id");
		engine.setConnectionEnabled(port(mid, 4), false);
		assertEquals(bypass, path(checked(a, c)).get(1));
		engine.unregister(bypass);
		assertEquals(RouteInfo.of(RouteStatus.NO_ROUTE), checked(a, c));
		engine.disconnect(port(mid, 4));
		link(routers.get(0), 1, mid, 0);
		assertEquals(3, checked(a, c).routerCount(), "recabled");
	}

	@Test
	void unreachableAndInvalidEndsAreReported() {
		DeviceId r = backbone(1);
		DeviceId a = host(10, r);
		DeviceId sw = bridge(2);
		DeviceId u = endpoint(3);
		plug(u, sw);
		assertEquals(RouteInfo.of(RouteStatus.DESTINATION_UNMANAGED), checked(a, u));
		assertEquals(RouteInfo.of(RouteStatus.SOURCE_UNMANAGED), checked(u, a));
		assertEquals(RouteInfo.of(RouteStatus.DIRECT), checked(u, sw), "unmanaged networks still work inside");
		assertEquals(RouteInfo.of(RouteStatus.SOURCE_NOT_FOUND), engine.route(id(999), a));
		assertEquals(RouteInfo.of(RouteStatus.SOURCE_NOT_FOUND), engine.route(r, a), "routers are reached by address");
		assertEquals(RouteInfo.of(RouteStatus.DESTINATION_NOT_FOUND), engine.route(a, id(999)));
		assertEquals(RouteInfo.of(RouteStatus.DESTINATION_NOT_FOUND), engine.route(a, r));
		assertEquals(RouteInfo.of(RouteStatus.DESTINATION_NOT_FOUND), engine.route(a, ip("8.8.8.8")));
		engine.setOnline(u, false);
		assertEquals(RouteInfo.of(RouteStatus.DESTINATION_UNAVAILABLE), engine.route(a, u));
		assertEquals(RouteInfo.of(RouteStatus.SOURCE_UNAVAILABLE), engine.route(u, a));
		DeviceId island = backbone(4);
		DeviceId b = host(11, island);
		assertEquals(RouteInfo.of(RouteStatus.NO_ROUTE), checked(a, b));
		assertEquals(RouteInfo.of(RouteStatus.NO_ROUTE), engine.route(a, ip("192.168.2.9")));
	}

	@Test
	void routesLongerThan32RoutersAreRefused() {
		List<DeviceId> hosts = chain(1, 33);
		RouteInfo longest = checked(hosts.get(0), hosts.get(31));
		assertEquals(32, longest.routerCount());
		assertEquals(RouteStatus.ROUTED, longest.status());
		assertEquals(RouteInfo.of(RouteStatus.HOP_LIMIT_EXCEEDED), checked(hosts.get(0), hosts.get(32)));
		assertEquals(RouteInfo.of(RouteStatus.HOP_LIMIT_EXCEEDED), checked(hosts.get(32), hosts.get(0)));
		link(routers.get(0), 2, routers.get(16), 2);
		assertEquals(18, checked(hosts.get(0), hosts.get(32)).routerCount(), "a shortcut brings it within the limit: 0, 16..32");
	}

	// ------------------------------------------------------------ cache and invalidation

	@Test
	void routesAreCachedAndOnlyAffectedDomainsAreInvalidated() {
		List<DeviceId> west = chain(1, 3);
		List<DeviceId> east = chain(50, 3);
		DeviceId w0 = west.get(0);
		DeviceId w2 = west.get(2);
		DeviceId e0 = east.get(0);
		DeviceId e2 = east.get(2);
		checked(w0, w2);
		checked(e0, e2);
		long searches = engine.routeSearches();
		assertEquals(checked(w0, w2), engine.route(w0, w2));
		assertEquals(searches, engine.routeSearches(), "answered from the cache");
		assertTrue(engine.routeCacheHits() >= 2);

		// A device joining a LAN does not touch routing.
		host(20_000, routers.get(1));
		engine.setOnline(id(20_000), false);
		engine.route(w0, w2);
		assertEquals(searches, engine.routeSearches(), "LAN churn keeps routes");

		// A router change in the east domain leaves the west cache valid.
		engine.setOnline(routers.get(4), false);
		engine.route(w0, w2);
		assertEquals(searches, engine.routeSearches(), "other domain unaffected");
		assertEquals(RouteInfo.of(RouteStatus.NO_ROUTE), checked(e0, e2));
		engine.setOnline(routers.get(4), true);
		engine.route(e0, e2);
		assertEquals(searches + 1, engine.routeSearches(), "east recomputed");

		// Different domains are unreachable without a search.
		assertEquals(RouteInfo.of(RouteStatus.NO_ROUTE), engine.route(w0, e0));
		assertEquals(searches + 1, engine.routeSearches());

		// A change in the west domain invalidates its routes, which are recomputed on demand.
		link(routers.get(0), 2, routers.get(2), 2);
		assertEquals(2, checked(w0, w2).routerCount());
		assertEquals(searches + 2, engine.routeSearches());
		engine.verify();
	}

	@Test
	void theRouteCacheIsBounded() {
		NetworkEngine small = new NetworkEngine(1000, 4);
		List<DeviceId> hosts = new ArrayList<>();
		DeviceId previous = null;
		for (int i = 0; i < 6; i++) {
			DeviceId r = id(1 + i);
			small.register(r, NetworkRole.ROUTER, List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(1), InterfaceSpec.wired(2)));
			small.setOnline(r, true);
			DeviceId h = id(100 + i);
			small.register(h, NetworkRole.ENDPOINT);
			small.setOnline(h, true);
			small.connect(port(h, 0), port(r, 0));
			if (previous != null) {
				small.connect(port(previous, 2), port(r, 1));
			}
			previous = r;
			hosts.add(h);
		}
		for (DeviceId x : hosts) {
			for (DeviceId y : hosts) {
				small.route(x, y);
			}
		}
		assertEquals(4, small.cachedRoutes());
		assertEquals(5, small.route(hosts.get(0), hosts.get(4)).routerCount());
		small.verify();
	}

	// ------------------------------------------------------------ large and random topologies

	@Test
	void largeGridMatchesTheReference() {
		int side = 15;
		DeviceId[][] grid = new DeviceId[side][side];
		List<DeviceId> hosts = new ArrayList<>();
		for (int i = 0; i < side; i++) {
			for (int j = 0; j < side; j++) {
				grid[i][j] = backbone(1 + i * side + j);
				hosts.add(host(10_000 + i * side + j, grid[i][j]));
				if (i > 0) {
					link(grid[i - 1][j], 1, grid[i][j], 0);
				}
				if (j > 0) {
					link(grid[i][j - 1], 3, grid[i][j], 2);
				}
			}
		}
		assertEquals(side * side, engine.subnetCount());
		Random random = new Random(17);
		for (int k = 0; k < 300; k++) {
			DeviceId x = hosts.get(random.nextInt(hosts.size()));
			DeviceId y = hosts.get(random.nextInt(hosts.size()));
			RouteInfo route = checked(x, y);
			assertTrue(route.reachable());
		}
		assertEquals(2 * side - 1, checked(hosts.getFirst(), hosts.getLast()).routerCount(), "corner to corner");
		engine.setOnline(grid[1][0], false);
		engine.setOnline(grid[0][1], false);
		assertEquals(RouteInfo.of(RouteStatus.NO_ROUTE), checked(hosts.getLast(), hosts.getFirst()), "corner cut off");
		engine.verify();
	}

	/**
	 * Random topology changes over routers with LAN hosts, switches, offline and disabled devices;
	 * after each change, routes between random host pairs (by id and by address) equal the reference.
	 */
	@Test
	void randomTopologyChangesMatchTheReference() {
		for (long seed = 1; seed <= 6; seed++) {
			NetworkEngine e = new NetworkEngine();
			List<DeviceId> rs = new ArrayList<>();
			List<DeviceId> hosts = new ArrayList<>();
			int count = 14;
			for (int i = 0; i < count; i++) {
				DeviceId r = id(1 + i);
				List<InterfaceSpec> specs = new ArrayList<>(wiredPorts(2, 0));
				for (int k = 0; k < UPLINKS; k++) {
					specs.add(InterfaceSpec.wired(1 + k % 3));
				}
				e.register(r, NetworkRole.ROUTER, specs);
				e.setOnline(r, true);
				rs.add(r);
				DeviceId h = id(100 + i);
				e.register(h, NetworkRole.ENDPOINT);
				e.setOnline(h, true);
				e.connect(port(h, 0), port(r, 0));
				hosts.add(h);
			}
			DeviceId sw = id(500);
			e.register(sw, NetworkRole.BRIDGE, wiredPorts(8, 0));
			e.setOnline(sw, true);
			Random random = new Random(seed);
			for (int step = 0; step < 400; step++) {
				DeviceId r = rs.get(random.nextInt(count));
				int p = 2 + random.nextInt(UPLINKS);
				switch (random.nextInt(9)) {
					case 0, 1, 2 -> e.connect(port(r, p), port(rs.get(random.nextInt(count)), 2 + random.nextInt(UPLINKS)));
					case 3 -> e.connect(port(r, p), port(sw, random.nextInt(8)));
					case 4 -> e.disconnect(port(r, p));
					case 5 -> e.setOnline(r, random.nextInt(4) > 0);
					case 6 -> e.setInterfaceEnabled(port(r, p), random.nextInt(3) > 0);
					case 7 -> {
						int group = 1 + random.nextInt(3);
						if (random.nextBoolean()) {
							e.setLanGroupTransit(new LanGroupRef(r, group));
						} else {
							e.setLanGroupAutomatic(new LanGroupRef(r, group));
						}
					}
					default -> e.setEnabled(hosts.get(random.nextInt(count)), random.nextInt(4) > 0);
				}
				for (int k = 0; k < 6; k++) {
					DeviceId x = hosts.get(random.nextInt(count));
					DeviceId y = hosts.get(random.nextInt(count));
					assertEquals(ReferenceRoutes.route(e, rs, x, y), e.route(x, y), "seed " + seed + " step " + step);
					var address = e.info(y).orElseThrow().address();
					if (address.isPresent()) {
						assertEquals(ReferenceRoutes.route(e, rs, x, address.get()), e.route(x, address.get()));
					}
				}
				if (step % 10 == 0) {
					e.verify();
				}
			}
			e.verify();
			assertNotEquals(0, e.routeCacheHits() + e.routeSearches());
		}
	}
}
