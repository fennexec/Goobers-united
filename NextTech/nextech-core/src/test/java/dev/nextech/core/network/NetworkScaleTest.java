package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.AddressState;
import dev.nextech.api.network.DeliveryOutcome;
import dev.nextech.api.network.DeliveryResult;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Ipv4Subnet;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.MessageLimits;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.MessageTickReport;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkEvent;
import dev.nextech.api.network.NetworkLimits;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.RouteStatus;
import dev.nextech.api.network.SendReceipt;
import dev.nextech.api.network.SendResult;
import dev.nextech.api.network.WirelessNetworkConfig;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;

import static dev.nextech.api.network.NetworkConfigResult.OK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M4.6: correctness at benchmark scale (up to 10 000 devices and 1 000 routers): references for
 * routes and delivery, address consistency through unload cycles and restarts, limits, events and
 * determinism, and the lifecycle batch giving the same result as one call at a time.
 */
class NetworkScaleTest {
	static final NamespacedId CHANNEL = NamespacedId.of("test", "scale");

	static DeviceId id(int n) {
		return new DeviceId(new UUID(0x5CA1EL, n));
	}

	static InterfaceRef port(DeviceId d, int i) {
		return new InterfaceRef(d, i);
	}

	static void ok(NetworkConfigResult result) {
		assertEquals(OK, result);
	}

	/**
	 * Routers in a grid joined through transit uplink groups 1–4, each with {@code hosts} hosts.
	 * Devices are registered offline and brought online in one batch (the lifecycle path).
	 */
	static final class Campus {
		final NetworkEngine engine;
		final int side;
		final List<DeviceId> routers = new ArrayList<>();
		final List<DeviceId> hosts = new ArrayList<>();
		final int hostsPerRouter;

		Campus(NetworkEngine engine, int routerCount, int hostsPerRouter) {
			this.engine = engine;
			this.hostsPerRouter = hostsPerRouter;
			side = (int) Math.ceil(Math.sqrt(routerCount));
			for (int r = 0; r < routerCount; r++) {
				List<InterfaceSpec> specs = new ArrayList<>();
				for (int k = 0; k < hostsPerRouter; k++) {
					specs.add(InterfaceSpec.wired(0));
				}
				for (int k = 1; k <= 4; k++) {
					specs.add(InterfaceSpec.wired(k));
				}
				DeviceId router = id(1 + r);
				ok(engine.register(router, NetworkRole.ROUTER, specs));
				for (int k = 1; k <= 4; k++) {
					ok(engine.setLanGroupTransit(new LanGroupRef(router, k)));
				}
				routers.add(router);
				if (r >= side) {
					ok(engine.connect(uplink(routers.get(r - side), 2), uplink(router, 1)));
				}
				if (r % side > 0) {
					ok(engine.connect(uplink(routers.get(r - 1), 4), uplink(router, 3)));
				}
				for (int k = 0; k < hostsPerRouter; k++) {
					DeviceId host = id(1_000_000 + r * hostsPerRouter + k);
					ok(engine.register(host, NetworkRole.ENDPOINT));
					ok(engine.connect(port(host, 0), port(router, k)));
					hosts.add(host);
				}
			}
			List<DeviceId> all = engine.deviceIds();
			engine.batch(() -> all.forEach(d -> engine.setOnline(d, true)));
		}

		InterfaceRef uplink(DeviceId router, int group) {
			return port(router, hostsPerRouter + group - 1);
		}
	}

	/** One router with a /16, a tree of 64-port bridges and endpoints, brought online in one batch. */
	static final class Lan {
		final NetworkEngine engine;
		final DeviceId router = id(1);
		final List<DeviceId> bridges = new ArrayList<>();
		final List<DeviceId> hosts = new ArrayList<>();

		Lan(NetworkEngine engine, int devices) {
			this.engine = engine;
			ok(engine.register(router, NetworkRole.ROUTER, List.of(InterfaceSpec.wired(0))));
			ok(engine.setLanGroupSubnet(new LanGroupRef(router, 0), Ipv4Subnet.parse("10.0.0.0/16")));
			int bridgeCount = Math.max(1, (devices - 1 + 61) / 62);
			List<InterfaceRef> free = new ArrayList<>();
			for (int b = 0; b < bridgeCount; b++) {
				DeviceId bridge = id(10 + b);
				List<InterfaceSpec> specs = new ArrayList<>();
				for (int p = 0; p < 64; p++) {
					specs.add(InterfaceSpec.wired());
				}
				ok(engine.register(bridge, NetworkRole.BRIDGE, specs));
				ok(engine.connect(port(bridge, 0), b == 0 ? port(router, 0) : port(bridges.get((b - 1) / 2), 1 + (b - 1) % 2)));
				bridges.add(bridge);
				for (int p = 3; p < 64; p++) {
					free.add(port(bridge, p));
				}
			}
			for (int h = 0; h < devices - 1 - bridgeCount; h++) {
				DeviceId host = id(1_000_000 + h);
				ok(engine.register(host, NetworkRole.ENDPOINT));
				ok(engine.connect(port(host, 0), free.get(h)));
				hosts.add(host);
			}
			List<DeviceId> all = engine.deviceIds();
			engine.batch(() -> all.forEach(d -> engine.setOnline(d, true)));
		}
	}

	static Map<DeviceId, NetworkDeviceInfo> views(NetworkEngine engine) {
		Map<DeviceId, NetworkDeviceInfo> views = new TreeMap<>();
		for (DeviceId d : engine.deviceIds()) {
			views.put(d, engine.info(d).orElseThrow());
		}
		return views;
	}

	static Map<DeviceId, Ipv4Address> addresses(NetworkEngine engine, List<DeviceId> devices) {
		Map<DeviceId, Ipv4Address> map = new TreeMap<>();
		for (DeviceId d : devices) {
			engine.info(d).orElseThrow().address().ifPresent(a -> map.put(d, a));
		}
		return map;
	}

	// ------------------------------------------------------------------ batching (the M4.6 fix)

	/** A varied topology for the batch comparison: routers, bridges, wireless, statics and conflicts. */
	static void buildMixed(NetworkEngine engine, long seed) {
		Random random = new Random(seed);
		engine.setWirelessCoverage((client, ap) -> (client.hashCode() + ap.hashCode()) % 7 != 0);
		List<DeviceId> hubs = new ArrayList<>();
		for (int r = 0; r < 12; r++) {
			DeviceId router = id(1 + r);
			ok(engine.register(router, NetworkRole.ROUTER, List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(0), InterfaceSpec.wired(0),
					InterfaceSpec.wired(0), InterfaceSpec.accessPoint(0), InterfaceSpec.wired(1), InterfaceSpec.wired(2), InterfaceSpec.wired(3))));
			ok(engine.setWirelessNetwork(port(router, 4), WirelessNetworkConfig.secured("w" + r, "k")));
			if (r % 4 == 3) {
				ok(engine.setLanGroupTransit(new LanGroupRef(router, 2)));
			}
			hubs.add(router);
		}
		for (int b = 0; b < 8; b++) {
			DeviceId bridge = id(100 + b);
			List<InterfaceSpec> specs = new ArrayList<>();
			for (int p = 0; p < 12; p++) {
				specs.add(InterfaceSpec.wired());
			}
			ok(engine.register(bridge, NetworkRole.BRIDGE, specs));
			hubs.add(bridge);
		}
		for (int k = 0; k < 40; k++) {
			DeviceId a = hubs.get(random.nextInt(hubs.size()));
			DeviceId b = hubs.get(random.nextInt(hubs.size()));
			engine.connect(port(a, a.equals(hubs.get(0)) ? 5 : random.nextInt(8)), port(b, random.nextInt(8)));
		}
		for (int h = 0; h < 300; h++) {
			DeviceId host = id(1000 + h);
			boolean wireless = h % 5 == 0;
			ok(engine.register(host, NetworkRole.ENDPOINT, wireless ? List.of(InterfaceSpec.wirelessClient()) : List.of(InterfaceSpec.wired())));
			DeviceId hub = hubs.get(random.nextInt(hubs.size()));
			if (wireless) {
				DeviceId ap = hubs.get(random.nextInt(12));
				engine.associate(port(host, 0), port(ap, 4), "k");
			} else {
				engine.connect(port(host, 0), port(hub, random.nextInt(hub.equals(hubs.get(0)) ? 4 : 12)));
			}
			if (h % 9 == 0) {
				engine.setStatic(host, new Ipv4Address(Ipv4Address.parse("192.168.1.10").bits() + random.nextInt(6)));
			}
		}
	}

	/**
	 * The lifecycle batch settles once, so its result depends only on the state before the tick and
	 * the set of changes in it, never on their order inside the tick. (One call at a time can differ:
	 * a device that goes offline later in the same tick may first be re-addressed by an intermediate
	 * state; the batch keeps its reservation.) A single change gives the same result either way.
	 */
	@Test
	void batchedLifecycleChangesDoNotDependOnTheirOrderInsideTheTick() {
		for (long seed = 1; seed <= 6; seed++) {
			NetworkEngine byId = new NetworkEngine();
			NetworkEngine shuffled = new NetworkEngine();
			NetworkEngine single = new NetworkEngine();
			buildMixed(byId, seed);
			buildMixed(shuffled, seed);
			buildMixed(single, seed);
			List<DeviceId> ids = byId.deviceIds();
			assertEquals(ids, shuffled.deviceIds());
			Random random = new Random(seed * 31);
			for (int round = 0; round < 60; round++) {
				TreeMap<DeviceId, Integer> changes = new TreeMap<>();
				int count = round == 0 ? ids.size() : 1 + random.nextInt(round % 5 == 0 ? 150 : 12);
				for (int k = 0; k < count; k++) {
					DeviceId d = round == 0 ? ids.get(k) : ids.get(random.nextInt(ids.size()));
					changes.put(d, round == 0 ? 1 : random.nextInt(40) == 0 ? 3 : random.nextInt(9) == 0 ? 2 : random.nextInt(2));
				}
				List<Map.Entry<DeviceId, Integer>> order = new ArrayList<>(changes.entrySet());
				Collections.shuffle(order, random);
				byId.batch(() -> changes.forEach((d, what) -> apply(byId, d, what)));
				shuffled.batch(() -> order.forEach(e -> apply(shuffled, e.getKey(), e.getValue())));
				String where = "seed " + seed + " round " + round;
				assertEquals(views(byId), views(shuffled), where);
				assertEquals(byId.networks(), shuffled.networks(), where);
				assertEquals(byId.snapshot(), shuffled.snapshot(), where);
				assertEquals(byId.drainEvents(), shuffled.drainEvents(), where);
				NetworkEngineRandomizedTest.checkObservableInvariants(byId);
				if (round % 10 == 0) {
					byId.verify();
					shuffled.verify();
				}
				// One change per tick: the batch and the plain call agree.
				DeviceId one = ids.get(random.nextInt(ids.size()));
				int what = random.nextInt(3);
				apply(single, one, what);
				NetworkEngine twin = twins.computeIfAbsent(seed, s -> {
					NetworkEngine e = new NetworkEngine();
					buildMixed(e, s);
					return e;
				});
				twin.batch(() -> apply(twin, one, what));
				assertEquals(views(single), views(twin), where + " single change");
			}
			byId.verify();
		}
	}

	final Map<Long, NetworkEngine> twins = new HashMap<>();

	static void apply(NetworkEngine engine, DeviceId d, int what) {
		switch (what) {
			case 0 -> engine.setOnline(d, false);
			case 1 -> engine.setOnline(d, true);
			case 2 -> engine.coverageChanged(d);
			default -> engine.unregister(d);
		}
	}

	@Test
	void manyDevicesOfALargeLanLoadingTogetherCostOneRebuild() {
		Lan lan = new Lan(new NetworkEngine(), 10_000);
		List<DeviceId> some = lan.hosts.subList(0, 500);
		long rebuilds = lan.engine.rebuildCount();
		lan.engine.batch(() -> some.forEach(h -> lan.engine.setOnline(h, false)));
		lan.engine.batch(() -> some.forEach(h -> lan.engine.setOnline(h, true)));
		assertEquals(rebuilds + 2, lan.engine.rebuildCount(), "one membership rebuild per batch, not one per device");
		some.forEach(h -> lan.engine.setOnline(h, false));
		assertEquals(rebuilds + 2 + some.size(), lan.engine.rebuildCount(), "outside a batch, one per call");
		lan.engine.batch(() -> some.forEach(h -> lan.engine.setOnline(h, true)));
		for (DeviceId h : some) {
			assertEquals(AddressState.ASSIGNED, lan.engine.info(h).orElseThrow().state());
		}
	}

	/**
	 * Rebuild marks are compared for equality. With {@code int} marks, a node last visited 2³²
	 * rebuilds ago looked visited again (about 25 days at 2 000 rebuilds per second), and was left
	 * out of its network. Each mark below equals, in {@code int} arithmetic, the mark of the
	 * rebuilds that built the topology.
	 */
	@Test
	void rebuildMarksDoNotWrapAround() {
		Campus reference = new Campus(new NetworkEngine(), 16, 3);
		Campus campus = new Campus(new NetworkEngine(), 16, 3);
		// The last rebuild (the batch that brought everything online) visited every node with mark
		// E = rebuildCount(). Step k moves the counter so the next mark is (k + 1) · 2³² + E: new as a
		// long, but equal to E in int arithmetic. It then changes a LAN no rebuild has visited since.
		long last = campus.engine.rebuildCount();
		for (int k = 0; k < campus.hosts.size(); k++) {
			campus.engine.setRebuildCountersForTest(((k + 1L) << 32) + last - 1);
			ok(campus.engine.setConnectionEnabled(port(campus.hosts.get(k), 0), false));
			ok(reference.engine.setConnectionEnabled(port(reference.hosts.get(k), 0), false));
			campus.engine.verify();
			assertEquals(reference.engine.networks(), campus.engine.networks(), "host " + k);
			assertEquals(views(reference.engine), views(campus.engine), "host " + k);
		}
	}

	// ------------------------------------------------------------------ routing at scale

	@Test
	void routesInAThousandRouterCampusMatchTheReferenceThroughFailures() {
		Campus campus = new Campus(new NetworkEngine(), 1_000, 9);
		assertEquals(10_000, campus.engine.deviceCount());
		assertEquals(1_000, campus.engine.subnetCount());
		Random random = new Random(5);
		compareRoutes(campus, random, 80);
		// 5 % of the routers fail together (one lifecycle batch), then recover in two batches.
		List<DeviceId> failed = new ArrayList<>();
		for (int k = 0; k < 50; k++) {
			failed.add(campus.routers.get(random.nextInt(campus.routers.size())));
		}
		campus.engine.batch(() -> failed.forEach(r -> campus.engine.setOnline(r, false)));
		compareRoutes(campus, random, 80);
		campus.engine.batch(() -> failed.subList(0, 25).forEach(r -> campus.engine.setOnline(r, true)));
		compareRoutes(campus, random, 40);
		campus.engine.batch(() -> failed.forEach(r -> campus.engine.setOnline(r, true)));
		compareRoutes(campus, random, 40);
		// The hop limit holds at scale: from the first router to the last (row 31, column 7) is 39 routers.
		DeviceId first = campus.hosts.getFirst();
		assertEquals(RouteStatus.HOP_LIMIT_EXCEEDED, campus.engine.route(first, campus.hosts.getLast()).status());
		assertEquals(SendResult.HOP_LIMIT_EXCEEDED, campus.engine.send(first, campus.hosts.getLast(), CHANNEL, MessagePayload.EMPTY).result());
		campus.engine.verify();
	}

	static void compareRoutes(Campus campus, Random random, int pairs) {
		for (int k = 0; k < pairs; k++) {
			DeviceId a = campus.hosts.get(random.nextInt(campus.hosts.size()));
			DeviceId b = campus.hosts.get(random.nextInt(campus.hosts.size()));
			assertEquals(ReferenceRoutes.route(campus.engine, campus.routers, a, b), campus.engine.route(a, b), a + " → " + b);
		}
	}

	@Test
	void theRouteCacheStaysBoundedAtScale() {
		Campus campus = new Campus(new NetworkEngine(NetworkLimits.MAX_DEVICES, 1_000), 400, 4);
		Random random = new Random(9);
		for (int k = 0; k < 6_000; k++) {
			campus.engine.route(campus.hosts.get(random.nextInt(campus.hosts.size())), campus.hosts.get(random.nextInt(campus.hosts.size())));
			assertTrue(campus.engine.cachedRoutes() <= 1_000);
		}
		assertEquals(1_000, campus.engine.cachedRoutes());
		compareRoutes(campus, random, 200);
	}

	/**
	 * A route search allocates only its result (M4.6: the previous search allocated maps over every
	 * network it visited, ~150 KB per miss over 1 000 routers). Measured with the thread's allocation
	 * counter over uncached searches in a 400-router campus.
	 */
	@Test
	void anUncachedRouteSearchAllocatesOnlyItsResult() {
		Campus campus = new Campus(new NetworkEngine(NetworkLimits.MAX_DEVICES, 1), 400, 2);
		DeviceId a = campus.hosts.getFirst();
		DeviceId b = campus.hosts.get(campus.hosts.size() / 2 + 10);
		DeviceId c = campus.hosts.getLast();
		com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
		for (int i = 0; i < 2_000; i++) {
			campus.engine.route(a, i % 2 == 0 ? b : c); // warm up; the one-entry cache misses every time
		}
		long searches = campus.engine.routeSearches();
		long before = mx.getThreadAllocatedBytes(Thread.currentThread().threadId());
		for (int i = 0; i < 1_000; i++) {
			campus.engine.route(a, i % 2 == 0 ? b : c);
		}
		long perSearch = (mx.getThreadAllocatedBytes(Thread.currentThread().threadId()) - before) / 1_000;
		assertEquals(searches + 1_000, campus.engine.routeSearches(), "every query searched");
		assertTrue(perSearch < 4_096, "bytes per search: " + perSearch);
		compareRoutes(campus, new Random(2), 50);
	}

	// ------------------------------------------------------------------ addresses at scale

	@Test
	void aTenThousandDeviceLanKeepsUniqueAddressesThroughUnloadCycles() {
		Lan lan = new Lan(new NetworkEngine(), 10_000);
		Map<DeviceId, Ipv4Address> original = addresses(lan.engine, lan.hosts);
		assertEquals(lan.hosts.size(), original.size(), "every host addressed");
		assertEquals(original.size(), new HashSet<>(original.values()).size(), "unique");
		for (Map.Entry<DeviceId, Ipv4Address> e : original.entrySet()) {
			assertEquals(e.getKey(), lan.engine.findByAddress(e.getValue()).orElseThrow());
		}
		Random random = new Random(21);
		for (int cycle = 0; cycle < 12; cycle++) {
			List<DeviceId> unloaded = new ArrayList<>();
			for (int k = 0; k < 1_000; k++) {
				unloaded.add(lan.hosts.get(random.nextInt(lan.hosts.size())));
			}
			if (cycle % 3 == 2) {
				unloaded.add(lan.bridges.get(random.nextInt(lan.bridges.size()))); // a bridge takes its subtree away too
			}
			lan.engine.batch(() -> unloaded.forEach(d -> lan.engine.setOnline(d, false)));
			// Newcomers while devices are away must not take reserved addresses.
			DeviceId newcomer = id(5_000_000 + cycle);
			ok(lan.engine.register(newcomer, NetworkRole.ENDPOINT));
			ok(lan.engine.setOnline(newcomer, true));
			// a free bridge port: the last bridges' ports 1 and 2 have no child bridges
			ok(lan.engine.connect(port(newcomer, 0), port(lan.bridges.getLast(), 1)));
			Collections.shuffle(unloaded, random);
			int half = unloaded.size() / 2;
			lan.engine.batch(() -> unloaded.subList(0, half).forEach(d -> lan.engine.setOnline(d, true)));
			lan.engine.batch(() -> unloaded.subList(half, unloaded.size()).forEach(d -> lan.engine.setOnline(d, true)));
			assertEquals(original, addresses(lan.engine, lan.hosts), "cycle " + cycle);
			lan.engine.info(newcomer).orElseThrow().address().ifPresent(a -> assertFalse(original.containsValue(a), "newcomer took a reserved address"));
			ok(lan.engine.unregister(newcomer));
		}
		NetworkEngineRandomizedTest.checkObservableInvariants(lan.engine);
		lan.engine.verify();
	}

	// ------------------------------------------------------------------ persistence at scale

	@Test
	void aTenThousandDeviceCampusSurvivesRestartsInAnyLoadOrder() {
		Campus campus = new Campus(new NetworkEngine(), 1_000, 9);
		// Variety: statics (some conflicting), disabled devices and cables, offline devices.
		Random random = new Random(33);
		for (int k = 0; k < 300; k++) {
			DeviceId host = campus.hosts.get(random.nextInt(campus.hosts.size()));
			campus.engine.setStatic(host, campus.engine.info(host).orElseThrow().address().orElse(Ipv4Address.parse("192.168.1.200")));
		}
		for (int k = 0; k < 100; k++) {
			campus.engine.setConnectionEnabled(port(campus.hosts.get(random.nextInt(campus.hosts.size())), 0), false);
			campus.engine.setEnabled(campus.hosts.get(random.nextInt(campus.hosts.size())), false);
		}
		Map<DeviceId, NetworkDeviceInfo> before = views(campus.engine);
		NetworkSnapshot snapshot = campus.engine.snapshot();
		for (int restart = 0; restart < 3; restart++) {
			NetworkEngine restored = new NetworkEngine();
			RestoreReport report = restored.restore(snapshot);
			assertEquals(List.of(), report.issues());
			assertEquals(snapshot, restored.snapshot(), "restore then snapshot is exact");
			List<DeviceId> order = new ArrayList<>(restored.deviceIds());
			Collections.shuffle(order, new Random(restart));
			int at = 0;
			while (at < order.size()) {
				// Chunks load in uneven groups: one lifecycle batch per tick.
				int size = 1 + new Random(restart * 1000L + at).nextInt(restart == 0 ? 1 : 900);
				List<DeviceId> tick = order.subList(at, Math.min(order.size(), at + size));
				restored.batch(() -> tick.forEach(d -> restored.setOnline(d, true)));
				at += size;
			}
			assertEquals(before, views(restored), "restart " + restart + " gives the same network");
			restored.verify();
		}
	}

	// ------------------------------------------------------------------ messaging at scale

	@Test
	void twentyThousandMessagesAreDeliveredOnceInOrderAcrossARouterGrid() {
		MessageLimits limits = new MessageLimits(64, 16, 100_000, 5_000, 200);
		// 16 × 16 routers: the longest path (31 routers) is within the hop limit.
		Campus campus = new Campus(new NetworkEngine(NetworkLimits.MAX_DEVICES, 16_384, limits), 256, 9);
		Map<DeviceId, List<Long>> received = new HashMap<>();
		for (DeviceId h : campus.hosts) {
			ok(campus.engine.listen(h, CHANNEL, m -> received.computeIfAbsent(h, x -> new ArrayList<>()).add(m.id())));
		}
		Random random = new Random(4);
		Map<Long, DeviceId> expected = new HashMap<>();
		List<Long> accepted = new ArrayList<>();
		List<DeliveryOutcome> outcomes = new ArrayList<>();
		int sent = 0;
		while (sent < 20_000) {
			for (int k = 0; k < 2_500; k++, sent++) {
				DeviceId a = campus.hosts.get(random.nextInt(campus.hosts.size()));
				DeviceId b = campus.hosts.get(random.nextInt(campus.hosts.size()));
				SendReceipt receipt = campus.engine.send(a, b, CHANNEL, MessagePayload.of(new byte[k % 64]));
				if (receipt.result() == SendResult.ACCEPTED) {
					expected.put(receipt.messageId(), b);
					accepted.add(receipt.messageId());
				} else {
					assertEquals(SendResult.QUEUE_FULL, receipt.result(), "only a full outbox may refuse");
				}
			}
			MessageTickReport report = campus.engine.tick();
			assertTrue(report.outcomes().size() <= limits.deliveriesPerTick());
			outcomes.addAll(report.outcomes());
		}
		while (campus.engine.queuedMessages() > 0) {
			MessageTickReport report = campus.engine.tick();
			assertTrue(report.outcomes().size() <= limits.deliveriesPerTick());
			outcomes.addAll(report.outcomes());
		}
		assertTrue(accepted.size() > 19_000, "accepted " + accepted.size());
		// Reference: a FIFO queue with everything online and allowed delivers each message once, in send order.
		assertEquals(accepted, outcomes.stream().map(DeliveryOutcome::messageId).toList());
		assertTrue(outcomes.stream().allMatch(o -> o.result() == DeliveryResult.DELIVERED));
		int handled = 0;
		for (Map.Entry<DeviceId, List<Long>> e : received.entrySet()) {
			List<Long> ids = e.getValue();
			for (int i = 0; i < ids.size(); i++) {
				assertEquals(e.getKey(), expected.get(ids.get(i)), "delivered to its destination");
				assertTrue(i == 0 || ids.get(i - 1) < ids.get(i), "in order per destination");
			}
			handled += ids.size();
		}
		assertEquals(accepted.size(), handled, "each handled exactly once");
		campus.engine.verify();
	}

	@Test
	void queueOutboxAndExpiryLimitsHoldAtScale() {
		MessageLimits limits = new MessageLimits(64, 4, 5_000, 500, 5);
		Lan lan = new Lan(new NetworkEngine(NetworkLimits.MAX_DEVICES, 16_384, limits), 3_000);
		int hosts = lan.hosts.size();
		for (DeviceId h : lan.hosts) {
			ok(lan.engine.listen(h, CHANNEL, m -> { }));
		}
		Map<SendResult, Integer> results = new TreeMap<>();
		// Every host tries 5 sends: the 5th is refused by the outbox (4); the global queue (5 000) also fills.
		for (int round = 0; round < 5; round++) {
			for (int h = 0; h < hosts; h++) {
				SendResult r = lan.engine.send(lan.hosts.get(h), lan.hosts.get((h + 1) % hosts), CHANNEL, MessagePayload.EMPTY).result();
				results.merge(r, 1, Integer::sum);
			}
		}
		assertEquals(5_000, lan.engine.queuedMessages());
		assertEquals(Map.of(SendResult.ACCEPTED, 5_000, SendResult.QUEUE_FULL, 5 * hosts - 5_000), results);
		int delivered = 0;
		int expired = 0;
		for (int tick = 1; lan.engine.queuedMessages() > 0; tick++) {
			MessageTickReport report = lan.engine.tick();
			assertTrue(report.outcomes().size() <= 500, "deliveries per tick");
			for (DeliveryOutcome o : report.outcomes()) {
				if (o.result() == DeliveryResult.DELIVERED) {
					delivered++;
					assertTrue(tick <= 5, "delivered after expiry at tick " + tick);
				} else {
					assertEquals(DeliveryResult.EXPIRED, o.result());
					expired++;
					assertTrue(tick > 5);
				}
			}
		}
		assertEquals(2_500, delivered, "5 ticks × 500");
		assertEquals(2_500, expired);
		// Every outbox slot was released: each host can send again.
		for (int h = 0; h < 1_000; h++) {
			assertEquals(SendResult.ACCEPTED, lan.engine.send(lan.hosts.get(h), lan.hosts.get(h + 1), CHANNEL, MessagePayload.EMPTY).result());
		}
		lan.engine.verify();
	}

	@Test
	void deviceAndAccessPointLimitsHoldAtTheirBoundary() {
		NetworkEngine engine = new NetworkEngine(10_000);
		for (int d = 0; d < 10_000; d++) {
			ok(engine.register(id(d), NetworkRole.ENDPOINT, List.of(InterfaceSpec.wirelessClient())));
		}
		assertEquals(NetworkConfigResult.LIMIT_REACHED, engine.register(id(10_000), NetworkRole.ROUTER));
		ok(engine.unregister(id(0)));
		ok(engine.register(id(10_001), NetworkRole.ROUTER, List.of(InterfaceSpec.accessPoint(0))));
		ok(engine.setOnline(id(10_001), true));
		ok(engine.setWirelessNetwork(port(id(10_001), 0), WirelessNetworkConfig.open("big")));
		for (int c = 1; c <= NetworkLimits.MAX_ACCESS_POINT_CLIENTS; c++) {
			ok(engine.setOnline(id(c), true));
			ok(engine.associate(port(id(c), 0), port(id(10_001), 0), null));
		}
		ok(engine.setOnline(id(257), true));
		assertEquals(NetworkConfigResult.ACCESS_POINT_FULL, engine.associate(port(id(257), 0), port(id(10_001), 0), null));
		// The router's /24 has 253 host addresses for 256 clients: the last three wait without one.
		long addressed = java.util.stream.IntStream.rangeClosed(1, 256).filter(c -> engine.info(id(c)).orElseThrow().address().isPresent()).count();
		assertEquals(253, addressed);
		engine.verify();
	}

	// ------------------------------------------------------------------ events at scale

	@Test
	void eventsAtScaleDescribeTheStateExactlyOnce() {
		NetworkEventsRandomizedTest model = new NetworkEventsRandomizedTest();
		Campus campus = new Campus(new NetworkEngine(), 300, 9);
		model.engine = campus.engine;
		campus.engine.drainEvents();
		model.model = model.views();
		Random random = new Random(12);
		List<DeviceId> ids = campus.engine.deviceIds();
		int total = 0;
		for (int round = 0; round < 40; round++) {
			List<DeviceId> batch = new ArrayList<>();
			for (int k = 0; k < 1 + random.nextInt(200); k++) {
				batch.add(ids.get(random.nextInt(ids.size())));
			}
			boolean online = random.nextBoolean();
			campus.engine.batch(() -> batch.forEach(d -> campus.engine.setOnline(d, online)));
			if (round % 7 == 3) {
				InterfaceRef[] cable = {campus.uplink(campus.routers.get(random.nextInt(250)), 2)};
				campus.engine.setConnectionEnabled(cable[0], random.nextBoolean());
			}
			List<NetworkEvent> events = campus.engine.drainEvents();
			total += events.size();
			NetworkEventsTest.assertSorted(events);
			assertEquals(events.size(), new HashSet<>(events).size(), "no event twice in one drain");
			for (NetworkEvent e : events) {
				model.model.apply(e);
			}
			model.compare();
			assertEquals(List.of(), campus.engine.drainEvents(), "nothing left, nothing repeated");
		}
		assertTrue(total > 1_000, "events " + total);
	}

	// ------------------------------------------------------------------ determinism

	/** A full scenario: build, lifecycle churn, cable changes, messages, restart. Returns a digest of everything observable. */
	static String scenarioDigest() {
		MessageDigest sha;
		try {
			sha = MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
		Campus campus = new Campus(new NetworkEngine(), 200, 9);
		NetworkEngine engine = campus.engine;
		Random random = new Random(77);
		List<DeviceId> ids = engine.deviceIds();
		for (int round = 0; round < 60; round++) {
			List<DeviceId> batch = new ArrayList<>();
			for (int k = 0; k < 1 + random.nextInt(60); k++) {
				batch.add(ids.get(random.nextInt(ids.size())));
			}
			boolean online = random.nextInt(3) > 0;
			engine.batch(() -> batch.forEach(d -> engine.setOnline(d, online)));
			engine.setConnectionEnabled(campus.uplink(campus.routers.get(random.nextInt(campus.routers.size())), 1 + random.nextInt(4)),
					random.nextBoolean());
			for (int k = 0; k < 200; k++) {
				DeviceId a = campus.hosts.get(random.nextInt(campus.hosts.size()));
				DeviceId b = campus.hosts.get(random.nextInt(campus.hosts.size()));
				update(sha, engine.send(a, b, CHANNEL, MessagePayload.of(new byte[k % 32])).toString());
			}
			update(sha, engine.tick().toString());
			update(sha, engine.drainEvents().toString());
			if (round % 20 == 19) {
				NetworkSnapshot snapshot = engine.snapshot();
				update(sha, snapshot.toString());
			}
		}
		NetworkEngine restored = new NetworkEngine();
		update(sha, restored.restore(engine.snapshot()).toString());
		restored.batch(() -> restored.deviceIds().forEach(d -> restored.setOnline(d, true)));
		update(sha, views(restored).toString());
		update(sha, restored.networks().toString());
		return HexFormat.of().formatHex(sha.digest());
	}

	static void update(MessageDigest sha, String text) {
		sha.update(text.getBytes(StandardCharsets.UTF_8));
	}

	@Test
	void identicalScenariosGiveIdenticalDigestsAlsoInAnotherJvm() throws IOException, InterruptedException {
		String here = scenarioDigest();
		assertEquals(here, scenarioDigest(), "same JVM");
		// Another JVM with every identity hash code the same: nothing may depend on identity hashes
		// or on the order of identity-keyed collections.
		String java = ProcessHandle.current().info().command().orElse("java");
		Process process = new ProcessBuilder(java, "-XX:+UnlockExperimentalVMOptions", "-XX:hashCode=2", "-cp", System.getProperty("java.class.path"),
				DigestMain.class.getName()).redirectErrorStream(true).start();
		String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
		assertEquals(0, process.waitFor(), output);
		assertEquals(here, output.lines().reduce((a, b) -> b).orElse(""), "another JVM: " + output);
	}

	/** Prints {@link #scenarioDigest()}; run in a separate JVM by the determinism test. */
	static final class DigestMain {
		private DigestMain() {
		}

		public static void main(String[] args) {
			System.out.println(scenarioDigest());
		}
	}
}
