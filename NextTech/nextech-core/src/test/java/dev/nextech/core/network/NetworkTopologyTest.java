package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.AddressState;
import dev.nextech.api.network.InterfaceInfo;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkInfo;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.WirelessNetworkConfig;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static dev.nextech.api.network.NetworkConfigResult.ACCESS_POINT_FULL;
import static dev.nextech.api.network.NetworkConfigResult.ALREADY_CONNECTED;
import static dev.nextech.api.network.NetworkConfigResult.ADDRESS_IN_USE;
import static dev.nextech.api.network.NetworkConfigResult.INCOMPATIBLE_INTERFACES;
import static dev.nextech.api.network.NetworkConfigResult.INVALID_ADDRESS;
import static dev.nextech.api.network.NetworkConfigResult.INVALID_INTERFACES;
import static dev.nextech.api.network.NetworkConfigResult.NOT_CONNECTED;
import static dev.nextech.api.network.NetworkConfigResult.NO_WIRELESS_NETWORK;
import static dev.nextech.api.network.NetworkConfigResult.OK;
import static dev.nextech.api.network.NetworkConfigResult.OUT_OF_RANGE;
import static dev.nextech.api.network.NetworkConfigResult.SAME_DEVICE;
import static dev.nextech.api.network.NetworkConfigResult.UNKNOWN_DEVICE;
import static dev.nextech.api.network.NetworkConfigResult.UNKNOWN_INTERFACE;
import static dev.nextech.api.network.NetworkConfigResult.WRONG_KEY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkTopologyTest extends NetworkFixture {

	InterfaceInfo iface(InterfaceRef ref) {
		return engine.interfaceInfo(ref).orElseThrow();
	}

	NetworkInfo networkOf(DeviceId id) {
		return engine.networkOf(id).orElseThrow();
	}

	DeviceId laptop(int n) {
		return add(n, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wirelessClient()));
	}

	DeviceId accessPoint(int n) {
		return add(n, NetworkRole.BRIDGE, List.of(InterfaceSpec.wired(), InterfaceSpec.accessPoint()));
	}

	// ------------------------------------------------------------ interfaces and registration

	@Test
	void interfaceListsAreValidated() {
		assertEquals(INVALID_INTERFACES, engine.register(id(1), NetworkRole.ENDPOINT, List.of()));
		assertEquals(INVALID_INTERFACES, engine.register(id(1), NetworkRole.BRIDGE, wiredPorts(65, 0)));
		assertEquals(INVALID_INTERFACES, engine.register(id(1), NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(1))));
		assertFalse(engine.isRegistered(id(1)));
		assertEquals(OK, engine.register(id(1), NetworkRole.BRIDGE, wiredPorts(64, 0)));
		List<InterfaceSpec> specs = new ArrayList<>(wiredPorts(1, 0));
		specs.add(InterfaceSpec.wired(5));
		specs.add(InterfaceSpec.accessPoint(5));
		DeviceId r = add(2, NetworkRole.ROUTER, specs);
		assertEquals(List.of(0, 5), info(r).lanGroups().stream().map(g -> g.ref().group()).toList());
		assertEquals(3, info(r).interfaces().size());
		assertEquals(5, iface(port(r, 2)).lanGroup());
		assertEquals(Optional.empty(), engine.interfaceInfo(port(r, 3)));
	}

	@Test
	void devicesCanExposeSeveralKindsOfInterface() {
		DeviceId r = router(1);
		DeviceId ap = accessPoint(2);
		plug(ap, r);
		engine.setWirelessNetwork(port(ap, 1), WirelessNetworkConfig.open("home"));
		DeviceId pc = add(3, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wirelessClient()));
		assertEquals(OK, engine.associate(port(pc, 1), port(ap, 1), null));
		assertTrue(iface(port(pc, 1)).up());
		assertFalse(iface(port(pc, 0)).up());
		assertEquals(Optional.of(ip("192.168.1.3")), addr(pc));
		assertEquals(List.of(ap, pc), networkOf(pc).devices());
	}

	// ------------------------------------------------------------ wired connections

	@Test
	void wiredConnectionCreationAndRemoval() {
		DeviceId a = endpoint(1);
		DeviceId b = endpoint(2);
		assertFalse(engine.sameNetwork(a, b));
		assertEquals(OK, engine.connect(port(a, 0), port(b, 0)));
		assertTrue(engine.sameNetwork(a, b));
		InterfaceInfo end = iface(port(a, 0));
		assertTrue(end.up());
		assertEquals(List.of(port(b, 0)), end.links());
		assertEquals(List.of(port(b, 0)), end.activeLinks());
		NetworkInfo network = networkOf(a);
		assertEquals(List.of(a, b), network.devices());
		assertFalse(network.managed());
		assertEquals(OK, engine.disconnect(port(b, 0)), "either end removes the cable");
		assertFalse(engine.sameNetwork(a, b));
		assertFalse(iface(port(a, 0)).up());
		assertEquals(NOT_CONNECTED, engine.disconnect(port(a, 0)));
		assertEquals(List.of(a), networkOf(a).devices());
	}

	@Test
	void invalidConnectionsAreRejectedAndChangeNothing() {
		DeviceId r = router(1);
		DeviceId a = endpoint(2);
		DeviceId b = endpoint(3);
		DeviceId c = endpoint(4);
		DeviceId l = laptop(5);
		assertEquals(UNKNOWN_DEVICE, engine.connect(port(a, 0), port(id(99), 0)));
		assertEquals(UNKNOWN_INTERFACE, engine.connect(port(a, 0), port(b, 1)));
		assertEquals(INCOMPATIBLE_INTERFACES, engine.connect(port(a, 0), port(l, 0)));
		assertEquals(SAME_DEVICE, engine.connect(port(r, 0), port(r, 1)));
		assertEquals(OK, engine.connect(port(a, 0), port(b, 0)));
		assertEquals(ALREADY_CONNECTED, engine.connect(port(a, 0), port(b, 0)), "no duplicate cable");
		assertEquals(ALREADY_CONNECTED, engine.connect(port(b, 0), port(a, 0)));
		assertEquals(ALREADY_CONNECTED, engine.connect(port(c, 0), port(a, 0)));
		assertEquals(List.of(port(b, 0)), iface(port(a, 0)).links());
		assertTrue(iface(port(c, 0)).links().isEmpty());
		assertEquals(UNKNOWN_INTERFACE, engine.disconnect(port(c, 3)));
		assertEquals(UNKNOWN_DEVICE, engine.setInterfaceEnabled(port(id(99), 0), false));
	}

	@Test
	void connectionsMayBeMadeWhileDevicesAreOffline() {
		DeviceId r = router(1);
		assertEquals(OK, engine.register(id(2), NetworkRole.ENDPOINT));
		assertEquals(OK, engine.connect(port(id(2), 0), port(r, 0)));
		assertFalse(iface(port(r, 0)).up(), "configured but inactive");
		assertEquals(List.of(port(id(2), 0)), iface(port(r, 0)).links());
		assertTrue(iface(port(r, 0)).activeLinks().isEmpty());
		assertEquals(Optional.empty(), engine.networkOf(id(2)));
		engine.setOnline(id(2), true);
		assertEquals(Optional.of(ip("192.168.1.2")), addr(id(2)));
	}

	@Test
	void disabledInterfacesAndConnectionsCarryNothingButKeepConfiguration() {
		DeviceId r = router(1);
		DeviceId a = endpoint(2);
		plug(a, r);
		assertEquals(OK, engine.setInterfaceEnabled(port(a, 0), false));
		assertFalse(iface(port(a, 0)).enabled());
		assertEquals(List.of(port(r, 0)), iface(port(a, 0)).links());
		assertFalse(networkOf(a).managed());
		assertEquals(AddressState.UNASSIGNED, info(a).state());
		assertEquals(Optional.of(a), engine.findByAddress(ip("192.168.1.2")), "reservation kept");
		engine.setInterfaceEnabled(port(a, 0), true);
		assertEquals(Optional.of(ip("192.168.1.2")), addr(a));
		assertEquals(OK, engine.setConnectionEnabled(port(r, 0), false));
		assertFalse(engine.networkOf(a).orElseThrow().managed());
		assertEquals(OK, engine.setConnectionEnabled(port(a, 0), true));
		assertTrue(networkOf(a).managed());
		assertEquals(NOT_CONNECTED, engine.setConnectionEnabled(port(r, 5), false));
	}

	@Test
	void offlineAndDisabledDevicesLeaveTheNetworkAndComeBackUnchanged() {
		DeviceId r = router(1);
		DeviceId s = bridge(2);
		DeviceId a = endpoint(3);
		DeviceId b = endpoint(4);
		plug(s, r);
		plug(a, s);
		plug(b, s);
		assertEquals(Optional.of(ip("192.168.1.3")), addr(a));
		engine.setOnline(s, false);
		assertFalse(engine.sameNetwork(a, b), "the switch carried both");
		assertEquals(Optional.empty(), engine.networkOf(s));
		assertEquals(AddressState.UNASSIGNED, info(a).state());
		assertEquals(AddressState.ASSIGNED, info(s).state(), "an offline device keeps its reservation");
		engine.setOnline(s, true);
		assertTrue(engine.sameNetwork(a, b));
		assertEquals(Optional.of(ip("192.168.1.3")), addr(a));
		assertEquals(Optional.of(ip("192.168.1.4")), addr(b));
		assertEquals(OK, engine.setEnabled(s, false));
		assertFalse(info(s).enabled());
		assertFalse(engine.sameNetwork(a, b));
		engine.setEnabled(s, true);
		assertTrue(engine.sameNetwork(a, b));
		engine.setOnline(r, false);
		assertFalse(networkOf(a).managed());
		assertTrue(engine.sameNetwork(a, b), "the switch still joins them");
		assertEquals(Optional.empty(), engine.networkOf(g0(r)));
		engine.setOnline(r, true);
		assertEquals(Optional.of(ip("192.168.1.3")), addr(a));
	}

	// ------------------------------------------------------------ bridges, loops, splits

	@Test
	void bridgesJoinEverythingAndLoopsDoNotDuplicateMembership() {
		DeviceId r = router(1);
		DeviceId s1 = bridge(2);
		DeviceId s2 = bridge(3);
		DeviceId s3 = bridge(4);
		plug(s1, r);
		plug(s1, s2);
		plug(s2, s3);
		plug(s3, s1);
		plug(s1, s2);
		DeviceId a = endpointOn(5, s2);
		DeviceId b = endpointOn(6, s3);
		NetworkInfo network = networkOf(a);
		Optional<?> bAddress = addr(b);
		assertEquals(List.of(s1, s2, s3, a, b), network.devices(), "each device once despite the loop and the parallel cable");
		assertEquals(List.of(g0(r)), network.routerGroups());
		assertEquals(Optional.of(g0(r)), network.gateway());
		Set<Object> addresses = new HashSet<>();
		for (DeviceId d : network.devices()) {
			assertTrue(addresses.add(addr(d).orElseThrow()), "unique address");
		}
		engine.disconnect(port(s2, 0));
		assertTrue(engine.sameNetwork(a, b), "a parallel cable remains");
		engine.disconnect(port(s2, 2));
		assertTrue(engine.sameNetwork(a, b), "the loop still connects them");
		engine.disconnect(port(s2, 1));
		assertFalse(engine.sameNetwork(a, b), "now cut");
		assertEquals(List.of(s2, a), networkOf(a).devices());
		assertEquals(AddressState.UNASSIGNED, info(a).state());
		assertEquals(bAddress, addr(b), "the managed side is unchanged");
		assertEquals(1, engine.networks().stream().filter(NetworkInfo::managed).count());
	}

	DeviceId endpointOn(int n, DeviceId hub) {
		DeviceId d = endpoint(n);
		plug(d, hub);
		return d;
	}

	@Test
	void splitAndRejoinKeepAddresses() {
		DeviceId r = router(1);
		DeviceId s1 = bridge(2);
		DeviceId s2 = bridge(3);
		plug(s1, r);
		plug(s2, s1);
		DeviceId e = endpointOn(4, s2);
		Optional<?> before = addr(e);
		engine.disconnect(port(s2, 0));
		assertEquals(AddressState.UNASSIGNED, info(e).state());
		assertEquals(List.of(s2, e), networkOf(e).devices());
		assertEquals(List.of(s1), networkOf(s1).devices());
		DeviceId other = endpointOn(5, s1);
		engine.connect(port(s2, 0), freePort(s1));
		assertEquals(before, addr(e), "the reservation brought the same address back");
		assertTrue(engine.sameNetwork(e, other));
	}

	// ------------------------------------------------------------ router LAN groups

	@Test
	void routerLanGroupsAreSeparateNetworks() {
		List<InterfaceSpec> specs = new ArrayList<>(wiredPorts(2, 0));
		specs.addAll(wiredPorts(2, 1));
		DeviceId r = add(1, NetworkRole.ROUTER, specs);
		LanGroupRef g1 = new LanGroupRef(r, 1);
		DeviceId a = endpoint(2);
		DeviceId b = endpoint(3);
		engine.connect(port(a, 0), port(r, 0));
		engine.connect(port(b, 0), port(r, 2));
		assertFalse(engine.sameNetwork(a, b), "no forwarding between LAN groups");
		assertEquals(List.of(a), engine.networkOf(g0(r)).orElseThrow().devices());
		assertEquals(List.of(b), engine.networkOf(g1).orElseThrow().devices());
		assertFalse(engine.networkOf(g1).orElseThrow().managed());
		engine.setLanGroupAutomatic(g1);
		assertEquals(Optional.of(ip("192.168.2.2")), addr(b));
		assertEquals(Optional.of(ip("192.168.1.2")), addr(a));
		assertEquals(Optional.empty(), engine.networkOf(r), "routers are looked up per LAN group");

		// Joining both groups through an outside switch merges them; the lowest group manages.
		DeviceId s = bridge(4);
		engine.connect(port(s, 0), port(r, 1));
		engine.connect(port(s, 1), port(r, 3));
		assertTrue(engine.sameNetwork(a, b));
		NetworkInfo merged = networkOf(a);
		assertEquals(List.of(g0(r), g1), merged.routerGroups());
		assertEquals(Optional.of(g0(r)), merged.gateway());
		assertEquals(Optional.of(ip("192.168.1.3")), addr(s), "the switch joined group 0 with its first cable");
		assertEquals(Optional.of(ip("192.168.1.4")), addr(b), "b moved into the gateway's subnet");
	}

	@Test
	void mergingTwoManagedNetworksUsesTheLowestGateway() {
		DeviceId r1 = router(1);
		DeviceId r2 = router(2);
		DeviceId a = endpointOn(3, r1);
		DeviceId b = endpointOn(4, r2);
		assertEquals(Optional.of(ip("192.168.2.2")), addr(b));
		engine.connect(freePort(r1), freePort(r2));
		assertEquals(Optional.of(g0(r1)), networkOf(b).gateway());
		assertEquals(Optional.of(ip("192.168.1.2")), addr(a));
		assertEquals(Optional.of(ip("192.168.1.3")), addr(b));
		assertEquals(Optional.empty(), engine.findByAddress(ip("192.168.2.2")), "old reservation released");
	}

	@Test
	void anEndpointJoinsThroughOneInterfaceOnly() {
		DeviceId r1 = router(1);
		DeviceId r2 = router(2);
		DeviceId pc = add(3, NetworkRole.ENDPOINT, wiredPorts(2, 0));
		engine.connect(port(pc, 0), port(r1, 0));
		engine.connect(port(pc, 1), port(r2, 0));
		assertTrue(iface(port(pc, 1)).up());
		assertEquals(Optional.of(g0(r1)), networkOf(pc).gateway(), "lowest-index up interface");
		assertEquals(List.of(), engine.networkOf(g0(r2)).orElseThrow().devices(), "the endpoint does not bridge the two networks");
		assertEquals(Optional.of(ip("192.168.1.2")), addr(pc));
		engine.disconnect(port(pc, 0));
		assertEquals(Optional.of(g0(r2)), networkOf(pc).gateway(), "falls back to the next interface");
		assertEquals(Optional.of(ip("192.168.2.2")), addr(pc));
		engine.connect(port(pc, 0), port(r1, 0));
		assertEquals(Optional.of(ip("192.168.1.2")), addr(pc), "back again: lowest free in the first network");
	}

	/**
	 * A change at X alters which interface its peer P uses, although P and X were never in the same
	 * network: P must be re-examined (peers of a changed device are always marked).
	 */
	@Test
	void aPeersActiveInterfaceChangeIsNoticed() {
		DeviceId y = bridge(1);
		DeviceId z = bridge(2);
		DeviceId x = add(3, NetworkRole.ENDPOINT, wiredPorts(2, 0));
		DeviceId p = add(4, NetworkRole.ENDPOINT, wiredPorts(2, 0));
		engine.connect(port(x, 0), port(y, 0));
		engine.connect(port(x, 1), port(p, 0));
		engine.connect(port(p, 1), port(z, 0));
		assertTrue(engine.sameNetwork(x, y));
		assertEquals(List.of(p), networkOf(p).devices(), "P uses its cable to X, which X does not use");
		assertFalse(engine.sameNetwork(p, z));
		engine.setOnline(x, false);
		assertTrue(engine.sameNetwork(p, z), "P falls back to its second cable");
		engine.setOnline(x, true);
		assertEquals(List.of(p), networkOf(p).devices());
		engine.verify();
	}

	// ------------------------------------------------------------ wireless

	@Test
	void wirelessAssociationAndDisconnection() {
		DeviceId r = router(1);
		DeviceId ap = accessPoint(2);
		plug(ap, r);
		InterfaceRef apIf = port(ap, 1);
		DeviceId l = laptop(3);
		InterfaceRef client = port(l, 0);
		assertEquals(NO_WIRELESS_NETWORK, engine.associate(client, apIf, null));
		assertEquals(OK, engine.setWirelessNetwork(apIf, WirelessNetworkConfig.secured("base", "s3cret")));
		assertEquals(WRONG_KEY, engine.associate(client, apIf, null));
		assertEquals(WRONG_KEY, engine.associate(client, apIf, "guess"));
		assertEquals(OK, engine.associate(client, apIf, "s3cret"));
		assertEquals(OK, engine.associate(client, apIf, "s3cret"), "repeating is a no-op");
		assertTrue(engine.sameNetwork(l, ap));
		assertEquals(Optional.of(ip("192.168.1.3")), addr(l));
		assertEquals(List.of(client), iface(apIf).activeLinks());
		assertEquals(Optional.of(WirelessNetworkConfig.secured("base", "s3cret")), iface(apIf).wireless());
		assertEquals(OK, engine.disassociate(client));
		assertFalse(engine.sameNetwork(l, ap));
		assertEquals(NOT_CONNECTED, engine.disassociate(client));
		assertTrue(iface(apIf).links().isEmpty());
	}

	@Test
	void wirelessCompatibilityIsChecked() {
		DeviceId ap = accessPoint(1);
		DeviceId ap2 = accessPoint(2);
		DeviceId l = laptop(3);
		DeviceId e = endpoint(4);
		engine.setWirelessNetwork(port(ap, 1), WirelessNetworkConfig.open("x"));
		assertEquals(INCOMPATIBLE_INTERFACES, engine.associate(port(e, 0), port(ap, 1), null));
		assertEquals(INCOMPATIBLE_INTERFACES, engine.associate(port(l, 0), port(ap, 0), null));
		assertEquals(INCOMPATIBLE_INTERFACES, engine.associate(port(ap2, 1), port(ap, 1), null));
		assertEquals(INCOMPATIBLE_INTERFACES, engine.connect(port(ap, 1), port(ap2, 1)));
		assertEquals(INCOMPATIBLE_INTERFACES, engine.setWirelessNetwork(port(l, 0), WirelessNetworkConfig.open("y")));
		DeviceId both = add(5, NetworkRole.BRIDGE, List.of(InterfaceSpec.wirelessClient(), InterfaceSpec.accessPoint()));
		engine.setWirelessNetwork(port(both, 1), WirelessNetworkConfig.open("self"));
		assertEquals(SAME_DEVICE, engine.associate(port(both, 0), port(both, 1), null));
		assertEquals(OK, engine.associate(port(both, 0), port(ap, 1), null), "a bridge may be a wireless client too");
	}

	@Test
	void associationsAreRememberedAndReestablished() {
		DeviceId r = router(1);
		DeviceId ap = accessPoint(2);
		plug(ap, r);
		InterfaceRef apIf = port(ap, 1);
		engine.setWirelessNetwork(apIf, WirelessNetworkConfig.secured("base", "k1"));
		DeviceId l = laptop(3);
		engine.associate(port(l, 0), apIf, "k1");
		engine.setOnline(ap, false);
		assertFalse(engine.sameNetwork(l, ap));
		assertEquals(List.of(port(l, 0)), iface(apIf).links(), "remembered");
		engine.setOnline(ap, true);
		assertTrue(engine.sameNetwork(l, ap), "re-established automatically");
		engine.setWirelessNetwork(apIf, new WirelessNetworkConfig("base", Optional.of("k1"), false));
		assertFalse(engine.sameNetwork(l, ap), "disabled network");
		assertEquals(NO_WIRELESS_NETWORK, engine.associate(port(l, 0), apIf, "k1"));
		engine.setWirelessNetwork(apIf, WirelessNetworkConfig.secured("base", "k2"));
		assertFalse(engine.sameNetwork(l, ap), "a new key deactivates old associations");
		assertEquals(OK, engine.associate(port(l, 0), apIf, "k2"));
		assertTrue(engine.sameNetwork(l, ap));
		assertEquals(OK, engine.clearWirelessNetwork(apIf));
		assertTrue(iface(apIf).links().isEmpty());
		assertTrue(iface(port(l, 0)).links().isEmpty(), "forgotten on both sides");
	}

	@Test
	void rangeIsDecidedByTheCoverageCallback() {
		DeviceId ap = accessPoint(1);
		InterfaceRef apIf = port(ap, 1);
		engine.setWirelessNetwork(apIf, WirelessNetworkConfig.open("net"));
		DeviceId near = laptop(2);
		DeviceId far = laptop(3);
		Set<DeviceId> outOfRange = new HashSet<>(Set.of(far));
		engine.setWirelessCoverage((client, accessPoint) -> !outOfRange.contains(client));
		assertEquals(OUT_OF_RANGE, engine.associate(port(far, 0), apIf, null));
		assertEquals(OK, engine.associate(port(near, 0), apIf, null));
		outOfRange.add(near);
		assertTrue(engine.sameNetwork(near, ap), "nothing changes until told");
		engine.coverageChanged(near);
		assertFalse(engine.sameNetwork(near, ap));
		outOfRange.remove(near);
		engine.coverageChanged(ap);
		assertTrue(engine.sameNetwork(near, ap));
		engine.setWirelessCoverage((client, accessPoint) -> {
			throw new IllegalStateException("broken callback");
		});
		assertFalse(engine.sameNetwork(near, ap), "a failing callback means out of range");
		engine.setWirelessCoverage(null);
		assertTrue(engine.sameNetwork(near, ap));
		assertEquals(UNKNOWN_DEVICE, engine.coverageChanged(id(99)));
	}

	@Test
	void accessPointClientLimitAndMovingBetweenAccessPoints() {
		DeviceId ap = accessPoint(1);
		DeviceId ap2 = accessPoint(2);
		engine.setWirelessNetwork(port(ap, 1), WirelessNetworkConfig.open("a"));
		engine.setWirelessNetwork(port(ap2, 1), WirelessNetworkConfig.open("b"));
		for (int i = 0; i < 256; i++) {
			assertEquals(OK, engine.associate(port(laptop(100 + i), 0), port(ap, 1), null));
		}
		DeviceId extra = laptop(999);
		assertEquals(ACCESS_POINT_FULL, engine.associate(port(extra, 0), port(ap, 1), null));
		assertEquals(OK, engine.associate(port(extra, 0), port(ap2, 1), null));
		assertEquals(OK, engine.associate(port(id(100), 0), port(ap2, 1), null), "moving frees a slot");
		assertEquals(255, iface(port(ap, 1)).links().size());
		assertEquals(OK, engine.associate(port(extra, 0), port(ap, 1), null));
		assertTrue(engine.sameNetwork(extra, id(101)));
		assertFalse(engine.sameNetwork(extra, id(100)));
	}

	// ------------------------------------------------------------ addresses against the right network

	@Test
	void staticAddressesAreValidatedAgainstTheDevicesNetwork() {
		DeviceId r1 = router(1);
		DeviceId r2 = router(2);
		DeviceId a = endpointOn(3, r1);
		assertEquals(INVALID_ADDRESS, engine.setStatic(a, ip("192.168.2.9")), "inside another router's subnet, not this one");
		assertEquals(OK, engine.setStatic(a, ip("192.168.1.9")));
		unplug(a);
		plug(a, r2);
		assertEquals(AddressState.INVALID, info(a).state(), "moved into a network whose subnet does not contain it");
		assertEquals(Optional.of(g0(r2)), info(a).gateway());
		assertEquals(Optional.of(a), engine.findByAddress(ip("192.168.1.9")), "the reservation in its old subnet stays");

		DeviceId s = bridge(4);
		DeviceId u = endpointOn(5, s);
		DeviceId v = endpointOn(6, s);
		assertEquals(OK, engine.setStatic(u, ip("192.168.1.9")), "unmanaged networks may use any address");
		assertEquals(ADDRESS_IN_USE, engine.setStatic(v, ip("192.168.1.9")), "but not twice in the same network");
		assertEquals(OK, engine.setStatic(v, ip("192.168.1.10")));
		assertEquals(AddressState.ASSIGNED, info(u).state());
		assertEquals(AddressState.UNASSIGNED, info(s).state(), "automatic without a router");
	}

	// ------------------------------------------------------------ determinism

	@Test
	void simultaneousJoinsAreAddressedInIdOrderWhateverTheBuildOrder() {
		String reference = null;
		for (int variant = 0; variant < 4; variant++) {
			NetworkEngine e = new NetworkEngine();
			List<Integer> order = new ArrayList<>(List.of(10, 11, 12, 13, 14, 15));
			java.util.Collections.rotate(order, variant);
			if (variant % 2 == 1) {
				java.util.Collections.reverse(order);
			}
			e.register(id(1), NetworkRole.ROUTER, wiredPorts(4, 0));
			e.register(id(2), NetworkRole.BRIDGE, wiredPorts(8, 0));
			for (int n : order) {
				e.register(id(n), NetworkRole.ENDPOINT);
				e.setOnline(id(n), true);
				e.connect(port(id(n), 0), port(id(2), n - 10));
			}
			e.setOnline(id(1), true);
			e.setOnline(id(2), true);
			e.connect(port(id(2), 7), port(id(1), 0));
			StringBuilder digest = new StringBuilder();
			for (int n = 10; n <= 15; n++) {
				digest.append(e.info(id(n)).orElseThrow().address().orElseThrow()).append(' ');
			}
			e.verify();
			if (reference == null) {
				reference = digest.toString();
				assertEquals("192.168.1.3 192.168.1.4 192.168.1.5 192.168.1.6 192.168.1.7 192.168.1.8 ", reference,
						"the switch (id 2) first, then the endpoints by id");
			} else {
				assertEquals(reference, digest.toString());
			}
		}
	}
}
