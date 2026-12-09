package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.AddressState;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Ipv4Subnet;
import dev.nextech.api.network.LanGroupInfo;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkInfo;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.WirelessNetworkConfig;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Random operation sequences over addressing and topology: every invariant after every step
 * (including incremental networks equal to a from-scratch rebuild), duplicate-freedom through the
 * public view, and determinism.
 */
class NetworkEngineRandomizedTest {
	static final int IDS = 40;
	static final List<Ipv4Subnet> SUBNETS = List.of(Ipv4Subnet.parse("192.168.1.0/24"), Ipv4Subnet.parse("192.168.2.0/24"),
			Ipv4Subnet.parse("192.168.0.0/16"), Ipv4Subnet.parse("10.0.0.0/24"), Ipv4Subnet.parse("10.0.0.0/28"),
			Ipv4Subnet.parse("10.0.0.16/30"), Ipv4Subnet.parse("10.0.0.0/16"), Ipv4Subnet.parse("172.16.4.0/24"),
			Ipv4Subnet.parse("127.0.0.0/24"), Ipv4Subnet.parse("10.0.0.0/31"));
	static final List<String> KEYS = java.util.Arrays.asList(null, "k1", "k2");

	static DeviceId id(int n) {
		return new DeviceId(new UUID(n * 0x9E3779B97F4A7C15L, n));
	}

	/** Device shapes by id: routers with two LAN groups and an AP, bridges with an AP, endpoints with two ports and a client. */
	static NetworkRole role(int n) {
		return n % 7 == 0 ? NetworkRole.ROUTER : n % 7 <= 2 ? NetworkRole.BRIDGE : NetworkRole.ENDPOINT;
	}

	static List<InterfaceSpec> specs(int n) {
		return switch (role(n)) {
			case ROUTER -> List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(0), InterfaceSpec.wired(0), InterfaceSpec.wired(1),
					InterfaceSpec.wired(1), InterfaceSpec.accessPoint(0));
			case BRIDGE -> List.of(InterfaceSpec.wired(), InterfaceSpec.wired(), InterfaceSpec.wired(), InterfaceSpec.wired(),
					InterfaceSpec.accessPoint());
			case ENDPOINT -> List.of(InterfaceSpec.wired(), InterfaceSpec.wired(), InterfaceSpec.wirelessClient());
		};
	}

	/** A device's wireless interface: the router's and bridge's access point, the endpoint's client. */
	static InterfaceRef wirelessIface(Random random) {
		int n = random.nextInt(IDS);
		return new InterfaceRef(id(n), switch (role(n)) {
			case ROUTER -> 5;
			case BRIDGE -> 4;
			case ENDPOINT -> 2;
		});
	}

	static Ipv4Address randomAddress(Random random) {
		Ipv4Subnet s = SUBNETS.get(random.nextInt(SUBNETS.size()));
		long size = s.size();
		long offset = random.nextInt(4) == 0 ? (random.nextBoolean() ? 0 : size - 1) : random.nextInt((int) Math.min(size, 12));
		return new Ipv4Address((int) (s.network().unsigned() + offset));
	}

	static InterfaceRef randomIface(Random random) {
		return new InterfaceRef(id(random.nextInt(IDS)), random.nextInt(7));
	}

	/** Runs a random sequence and returns a digest of every result and the final state. */
	static String run(long seed, int steps, boolean checkEveryStep, Set<NetworkConfigResult> seen) {
		Random random = new Random(seed);
		NetworkEngine engine = new NetworkEngine(IDS);
		Set<DeviceId> outOfRange = new HashSet<>();
		engine.setWirelessCoverage((client, ap) -> !outOfRange.contains(client));
		StringBuilder log = new StringBuilder();
		for (int step = 0; step < steps; step++) {
			int n = random.nextInt(IDS);
			DeviceId d = id(n);
			LanGroupRef group = new LanGroupRef(id(random.nextInt(IDS)), random.nextInt(4) == 0 ? 1 : 0);
			NetworkConfigResult result = switch (random.nextInt(22)) {
				case 0, 1 -> engine.register(d, role(n), random.nextInt(25) == 0 ? List.of(InterfaceSpec.wired(3)) : specs(n));
				case 2 -> engine.unregister(d);
				case 3, 4 -> engine.setOnline(d, random.nextInt(4) > 0);
				case 5 -> engine.setEnabled(d, random.nextInt(4) > 0);
				case 6, 7, 8 -> engine.connect(randomIface(random), randomIface(random));
				case 9 -> engine.disconnect(randomIface(random));
				case 10 -> engine.setConnectionEnabled(randomIface(random), random.nextInt(3) > 0);
				case 11 -> engine.setInterfaceEnabled(randomIface(random), random.nextInt(3) > 0);
				case 12 -> engine.setWirelessNetwork(random.nextBoolean() ? randomIface(random) : wirelessIface(random), new WirelessNetworkConfig("w",
						Optional.ofNullable(KEYS.get(random.nextInt(3))), random.nextInt(4) > 0));
				case 13 -> engine.associate(randomIface(random), randomIface(random), KEYS.get(random.nextInt(3)));
				case 14 -> engine.associate(wirelessIface(random), wirelessIface(random), KEYS.get(random.nextInt(3)));
				case 15 -> random.nextBoolean() ? engine.disassociate(randomIface(random)) : engine.clearWirelessNetwork(randomIface(random));
				case 16 -> {
					if (!outOfRange.remove(d)) {
						outOfRange.add(d);
					}
					yield engine.coverageChanged(d);
				}
				case 17 -> {
					// Half the time reuse an address some device holds, to exercise duplicate checks.
					Optional<Ipv4Address> used = engine.info(id(random.nextInt(IDS))).flatMap(NetworkDeviceInfo::address);
					yield engine.setStatic(d, random.nextBoolean() && used.isPresent() ? used.get() : randomAddress(random));
				}
				case 18 -> random.nextBoolean() ? engine.setAutomatic(d) : engine.releaseAddress(d);
				case 19 -> engine.setLanGroupSubnet(group, SUBNETS.get(random.nextInt(SUBNETS.size())));
				case 20 -> engine.setLanGroupAutomatic(group);
				default -> engine.setLanGroupTransit(group);
			};
			seen.add(result);
			log.append(result.ordinal()).append(',');
			if (checkEveryStep || step % 101 == 0) {
				engine.verify();
				checkObservableInvariants(engine);
			}
		}
		engine.verify();
		for (int n = 0; n < IDS; n++) {
			log.append(engine.info(id(n)).map(Object::toString).orElse("-")).append('\n');
		}
		for (NetworkInfo network : engine.networks()) {
			log.append(network).append('\n');
		}
		return log.toString();
	}

	/** Through the public view only: no managed address held twice, and membership is consistent. */
	static void checkObservableInvariants(NetworkEngine engine) {
		Map<Ipv4Address, DeviceId> holders = new HashMap<>();
		Set<DeviceId> inNetworks = new HashSet<>();
		for (NetworkInfo network : engine.networks()) {
			for (DeviceId member : network.devices()) {
				assertTrue(inNetworks.add(member), "device in two networks: " + member);
				assertEquals(Optional.of(network), engine.networkOf(member));
			}
		}
		for (int n = 0; n < IDS; n++) {
			Optional<NetworkDeviceInfo> view = engine.info(id(n));
			if (view.isEmpty()) {
				continue;
			}
			NetworkDeviceInfo info = view.get();
			for (LanGroupInfo g : info.lanGroups()) {
				g.address().ifPresent(a -> assertEquals(null, holders.put(a, info.id()), "duplicate router address " + a));
			}
			if (info.state() == AddressState.ASSIGNED && info.gateway().isPresent()) {
				Ipv4Address a = info.address().orElseThrow();
				assertEquals(null, holders.put(a, info.id()), "duplicate managed address " + a);
				assertEquals(Optional.of(info.id()), engine.findByAddress(a));
				assertEquals(info.gateway(), engine.subnetOwner(a));
			}
			if (info.online() && info.enabled() && info.role() != NetworkRole.ROUTER) {
				NetworkInfo network = engine.networkOf(info.id()).orElseThrow();
				if (info.state() == AddressState.ASSIGNED && network.managed()) {
					assertEquals(network.gateway(), info.gateway(), "address from the network's own gateway");
				}
			}
		}
	}

	@Test
	void randomOperationsKeepEveryInvariant() {
		Set<NetworkConfigResult> seen = EnumSet.noneOf(NetworkConfigResult.class);
		for (long seed = 1; seed <= 8; seed++) {
			run(seed, 4_000, true, seen);
		}
	}

	@Test
	void longRandomWalkCoversEveryResult() {
		Set<NetworkConfigResult> seen = EnumSet.noneOf(NetworkConfigResult.class);
		run(99, 60_000, false, seen);
		Set<NetworkConfigResult> expected = EnumSet.allOf(NetworkConfigResult.class);
		// These need more devices or subnets than this walk creates; they have their own tests.
		expected.removeAll(EnumSet.of(NetworkConfigResult.SUBNETS_EXHAUSTED, NetworkConfigResult.ACCESS_POINT_FULL,
				NetworkConfigResult.LIMIT_REACHED));
		// Message handler and policy results (M4.4): this walk changes topology only; NetworkMessagingTest covers them.
		expected.removeAll(EnumSet.of(NetworkConfigResult.CHANNEL_IN_USE, NetworkConfigResult.NOT_LISTENING,
				NetworkConfigResult.POLICY_IN_USE, NetworkConfigResult.UNKNOWN_POLICY));
		expected.removeAll(seen);
		assertEquals(Set.of(), expected, "results never produced");
	}

	@Test
	void sameOperationsGiveTheSameResult() {
		Set<NetworkConfigResult> seen = EnumSet.noneOf(NetworkConfigResult.class);
		String first = run(1234, 10_000, false, seen);
		assertEquals(first, run(1234, 10_000, false, seen));
		assertNotEquals(first, run(1235, 10_000, false, seen));
	}

	@Test
	void registrationAndCablingOrderDoNotChangeMembership() {
		String reference = null;
		Random random = new Random(8);
		List<int[]> cables = new ArrayList<>();
		for (int s = 1; s <= 4; s++) {
			cables.add(new int[] {s, 0, 0, s - 1});
			for (int e = 0; e < 3; e++) {
				cables.add(new int[] {10 + s * 3 + e, 0, s, e + 1});
			}
		}
		cables.add(new int[] {1, 4, 4, 4});
		List<Integer> order = new ArrayList<>();
		for (int i = 0; i < cables.size(); i++) {
			order.add(i);
		}
		for (int attempt = 0; attempt < 6; attempt++) {
			NetworkEngine engine = new NetworkEngine();
			List<Integer> ids = new ArrayList<>(List.of(0, 1, 2, 3, 4));
			for (int s = 1; s <= 4; s++) {
				for (int e = 0; e < 3; e++) {
					ids.add(10 + s * 3 + e);
				}
			}
			Collections.shuffle(ids, random);
			for (int n : ids) {
				NetworkRole role = n == 0 ? NetworkRole.ROUTER : n < 10 ? NetworkRole.BRIDGE : NetworkRole.ENDPOINT;
				engine.register(id(n), role, role == NetworkRole.ENDPOINT ? List.of(InterfaceSpec.wired()) : java.util.Collections.nCopies(5, InterfaceSpec.wired()));
				engine.setOnline(id(n), true);
			}
			for (int i : order) {
				int[] c = cables.get(i);
				assertEquals(NetworkConfigResult.OK, engine.connect(new InterfaceRef(id(c[0]), c[1]), new InterfaceRef(id(c[2]), c[3])));
			}
			engine.verify();
			String digest = engine.networks().toString();
			if (reference == null) {
				reference = digest;
				assertEquals(1, engine.networks().size());
			} else {
				assertEquals(reference, digest);
			}
			Collections.shuffle(order, random);
		}
	}
}
