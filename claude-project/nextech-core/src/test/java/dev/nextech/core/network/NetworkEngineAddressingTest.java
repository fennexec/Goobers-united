package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.AddressMode;
import dev.nextech.api.network.AddressState;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.LanGroupInfo;
import dev.nextech.api.network.LanGroupMode;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkRole;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static dev.nextech.api.network.NetworkConfigResult.ADDRESS_IN_USE;
import static dev.nextech.api.network.NetworkConfigResult.ALREADY_REGISTERED;
import static dev.nextech.api.network.NetworkConfigResult.INVALID_ADDRESS;
import static dev.nextech.api.network.NetworkConfigResult.INVALID_SUBNET;
import static dev.nextech.api.network.NetworkConfigResult.LIMIT_REACHED;
import static dev.nextech.api.network.NetworkConfigResult.NOT_AUTOMATIC;
import static dev.nextech.api.network.NetworkConfigResult.OK;
import static dev.nextech.api.network.NetworkConfigResult.SUBNETS_EXHAUSTED;
import static dev.nextech.api.network.NetworkConfigResult.SUBNET_IN_USE;
import static dev.nextech.api.network.NetworkConfigResult.UNKNOWN_DEVICE;
import static dev.nextech.api.network.NetworkConfigResult.WRONG_ROLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M4.1 addressing rules, ported to M4.2: devices get addresses by being cabled into a router's
 * network instead of through the removed {@code assignAutomatic} stand-in.
 */
class NetworkEngineAddressingTest extends NetworkFixture {

	// ------------------------------------------------------------ identity

	@Test
	void registrationIsKeyedByDeviceIdAndDuplicatesChangeNothing() {
		DeviceId r = router(1);
		DeviceId a = endpoint(2);
		plug(a, r);
		assertEquals(ALREADY_REGISTERED, engine.register(a, NetworkRole.BRIDGE));
		assertEquals(NetworkRole.ENDPOINT, info(a).role());
		assertEquals(Optional.of(ip("192.168.1.2")), addr(a));
		assertEquals(2, engine.deviceCount());
		assertTrue(engine.isRegistered(a));
		assertFalse(engine.isRegistered(id(99)));
		assertEquals(Optional.empty(), engine.info(id(99)));
	}

	@Test
	void unregisterRemovesAllConfigurationAndAReturningIdStartsFresh() {
		DeviceId r = router(1);
		DeviceId a = endpoint(2);
		plug(a, r);
		engine.setStatic(a, ip("192.168.1.50"));
		assertEquals(OK, engine.unregister(a));
		assertFalse(engine.isRegistered(a));
		assertEquals(Optional.empty(), engine.findByAddress(ip("192.168.1.50")));
		assertEquals(UNKNOWN_DEVICE, engine.unregister(a));
		assertTrue(info(r).interfaces().getFirst().links().isEmpty(), "its cable was removed");
		endpoint(2);
		assertEquals(AddressMode.AUTOMATIC, info(a).mode());
		assertEquals(AddressState.UNASSIGNED, info(a).state());
		plug(a, r);
		assertEquals(Optional.of(ip("192.168.1.2")), addr(a));
	}

	@Test
	void identityAndAddressSurviveGoingOfflineAndOnline() {
		DeviceId r = router(1);
		DeviceId a = endpoint(2);
		plug(a, r);
		assertEquals(OK, engine.setOnline(a, false));
		assertFalse(info(a).online());
		assertEquals(Optional.of(ip("192.168.1.2")), addr(a));
		assertEquals(AddressState.ASSIGNED, info(a).state());
		DeviceId b = endpoint(3);
		plug(b, r);
		assertEquals(Optional.of(ip("192.168.1.3")), addr(b), "offline reservation is not given away");
		engine.setOnline(a, true);
		assertTrue(info(a).online());
		assertEquals(Optional.of(ip("192.168.1.2")), addr(a));
		assertEquals(UNKNOWN_DEVICE, engine.setOnline(id(77), true));
	}

	@Test
	void deviceLimitIsEnforced() {
		NetworkEngine small = new NetworkEngine(2);
		assertEquals(OK, small.register(id(1), NetworkRole.ENDPOINT));
		assertEquals(OK, small.register(id(2), NetworkRole.BRIDGE));
		assertEquals(LIMIT_REACHED, small.register(id(3), NetworkRole.ENDPOINT));
		small.unregister(id(1));
		assertEquals(OK, small.register(id(3), NetworkRole.ENDPOINT));
		small.verify();
	}

	// ------------------------------------------------------------ router subnets

	@Test
	void routersGetWorldUniqueAutomaticSubnetsInOrder() {
		DeviceId r1 = router(1);
		DeviceId r2 = router(2);
		LanGroupInfo g = info(r1).lanGroups().getFirst();
		assertEquals(LanGroupMode.SUBNET, g.mode());
		assertEquals(Optional.of(net("192.168.1.0/24")), g.subnet());
		assertEquals(Optional.of(ip("192.168.1.1")), g.address());
		assertTrue(g.automaticSubnet());
		assertEquals(Optional.of(net("192.168.2.0/24")), engine.lanGroup(g0(r2)).orElseThrow().subnet());
		assertEquals(Optional.of(r1), engine.findByAddress(ip("192.168.1.1")));
		assertEquals(Optional.of(g0(r2)), engine.subnetOwner(ip("192.168.2.77")));
		engine.unregister(r1);
		DeviceId r3 = router(3);
		assertEquals(Optional.of(net("192.168.1.0/24")), engine.lanGroup(g0(r3)).orElseThrow().subnet(), "freed subnet is reused");
		assertEquals(2, engine.subnetCount());
	}

	@Test
	void staticRouterSubnetsAreValidatedAndMustNotOverlap() {
		DeviceId r1 = router(1);
		DeviceId r2 = router(2);
		assertEquals(OK, engine.setLanGroupSubnet(g0(r1), net("10.20.0.0/16")));
		assertEquals(Optional.of(ip("10.20.0.1")), engine.lanGroup(g0(r1)).orElseThrow().address());
		assertFalse(engine.lanGroup(g0(r1)).orElseThrow().automaticSubnet());
		assertEquals(SUBNET_IN_USE, engine.setLanGroupSubnet(g0(r2), net("10.20.5.0/24")));
		assertEquals(SUBNET_IN_USE, engine.setLanGroupSubnet(new LanGroupRef(r2, 1), net("10.20.0.0/16")));
		assertEquals(OK, engine.setLanGroupSubnet(g0(r1), net("10.20.5.0/24")), "a group may shrink inside its own subnet");
		assertEquals(OK, engine.setLanGroupSubnet(g0(r2), net("10.20.0.4/30")));
		assertEquals(INVALID_SUBNET, engine.setLanGroupSubnet(g0(r2), net("10.0.0.0/15")));
		assertEquals(INVALID_SUBNET, engine.setLanGroupSubnet(g0(r2), net("10.0.0.0/31")));
		assertEquals(INVALID_SUBNET, engine.setLanGroupSubnet(g0(r2), net("127.0.0.0/16")));
		assertEquals(INVALID_SUBNET, engine.setLanGroupSubnet(g0(r2), net("224.1.0.0/16")));
		assertEquals(INVALID_SUBNET, engine.setLanGroupSubnet(g0(r2), net("0.0.1.0/24")));
		assertEquals(Optional.of(net("10.20.0.4/30")), engine.lanGroup(g0(r2)).orElseThrow().subnet(), "rejections change nothing");
		DeviceId e = endpoint(3);
		assertEquals(WRONG_ROLE, engine.setLanGroupSubnet(g0(e), net("10.30.0.0/24")));
		assertEquals(UNKNOWN_DEVICE, engine.setLanGroupSubnet(g0(id(50)), net("10.30.0.0/24")));
	}

	@Test
	void automaticAllocationSkipsStaticSubnetsAndAGroupCanReturnToAutomatic() {
		DeviceId r1 = router(1);
		assertEquals(OK, engine.setLanGroupSubnet(g0(r1), net("192.168.2.0/24")));
		DeviceId r2 = router(2);
		assertEquals(Optional.of(net("192.168.1.0/24")), engine.lanGroup(g0(r2)).orElseThrow().subnet());
		DeviceId r3 = router(3);
		assertEquals(Optional.of(net("192.168.3.0/24")), engine.lanGroup(g0(r3)).orElseThrow().subnet());
		assertEquals(OK, engine.setLanGroupAutomatic(g0(r1)));
		LanGroupInfo g = engine.lanGroup(g0(r1)).orElseThrow();
		assertEquals(Optional.of(net("192.168.2.0/24")), g.subnet(), "its own subnet is the lowest free candidate");
		assertTrue(g.automaticSubnet());
		assertEquals(OK, engine.setLanGroupAutomatic(g0(r1)));
	}

	@Test
	void subnetsExhaustedIsReportedAndChangesNothing() {
		int n = 100;
		assertEquals(OK, engine.setLanGroupSubnet(g0(router(n++)), net("192.168.0.0/16")));
		for (int b = 0; b < 256; b++) {
			assertEquals(OK, engine.setLanGroupSubnet(g0(router(n++)), net("10." + b + ".0.0/16")));
		}
		for (int b = 16; b < 32; b++) {
			assertEquals(OK, engine.setLanGroupSubnet(g0(router(n++)), net("172." + b + ".0.0/16")));
		}
		DeviceId late = router(n);
		LanGroupInfo g = engine.lanGroup(g0(late)).orElseThrow();
		assertEquals(LanGroupMode.SUBNET, g.mode());
		assertEquals(Optional.empty(), g.subnet());
		assertEquals(SUBNETS_EXHAUSTED, engine.setLanGroupAutomatic(g0(late)));
		assertEquals(OK, engine.setLanGroupSubnet(g0(late), net("100.64.0.0/24")), "non-default ranges are still allowed");
	}

	@Test
	void transitGroupsHaveNoSubnetAndManageNoAddresses() {
		List<InterfaceSpec> specs = new ArrayList<>(wiredPorts(2, 0));
		specs.addAll(wiredPorts(2, 1));
		DeviceId r = add(1, NetworkRole.ROUTER, specs);
		LanGroupRef g1 = new LanGroupRef(r, 1);
		assertEquals(LanGroupMode.TRANSIT, engine.lanGroup(g1).orElseThrow().mode(), "groups other than 0 start as transit");
		assertEquals(OK, engine.setLanGroupAutomatic(g1));
		assertEquals(Optional.of(net("192.168.2.0/24")), engine.lanGroup(g1).orElseThrow().subnet());
		assertEquals(OK, engine.setLanGroupTransit(g0(r)));
		LanGroupInfo g = engine.lanGroup(g0(r)).orElseThrow();
		assertEquals(LanGroupMode.TRANSIT, g.mode());
		assertEquals(Optional.empty(), g.subnet());
		assertEquals(Optional.empty(), g.address());
		assertEquals(2, info(r).lanGroups().size());
		assertEquals(Optional.empty(), engine.findByAddress(ip("192.168.1.1")));
		DeviceId e = endpoint(2);
		DeviceId f = endpoint(3);
		engine.connect(port(e, 0), port(r, 0));
		engine.connect(port(f, 0), port(r, 2));
		assertEquals(AddressState.UNASSIGNED, info(e).state(), "a transit group assigns nothing");
		assertEquals(Optional.of(ip("192.168.2.2")), addr(f));
		assertEquals(Optional.of(g1), info(f).gateway());
	}

	// ------------------------------------------------------------ automatic addressing

	@Test
	void automaticAssignmentIsLowestFreeInJoinOrder() {
		DeviceId r = router(1);
		DeviceId a = endpoint(2);
		DeviceId b = endpoint(3);
		DeviceId c = endpoint(4);
		plug(a, r);
		plug(b, r);
		plug(c, r);
		assertEquals(Optional.of(ip("192.168.1.3")), addr(b));
		assertEquals(Optional.of(ip("192.168.1.4")), addr(c));
		engine.unregister(b);
		DeviceId d = endpoint(5);
		plug(d, r);
		assertEquals(Optional.of(ip("192.168.1.3")), addr(d), "lowest free address is reused");
		assertEquals(Optional.of(d), engine.findByAddress(ip("192.168.1.3")));
		assertEquals(AddressState.ASSIGNED, info(d).state());
		assertEquals(Optional.of(g0(r)), info(d).gateway());
	}

	@Test
	void bridgesGetAddressesLikeEndpoints() {
		DeviceId r = router(1);
		DeviceId s = bridge(2);
		plug(s, r);
		assertEquals(Optional.of(ip("192.168.1.2")), addr(s));
	}

	@Test
	void addressesAreStickyAcrossNetworksAndRouterReplacement() {
		DeviceId r1 = router(1);
		DeviceId r2 = router(2);
		DeviceId a = endpoint(3);
		DeviceId filler = endpoint(4);
		plug(filler, r1);
		plug(a, r1);
		assertEquals(Optional.of(ip("192.168.1.3")), addr(a));
		unplug(a);
		assertEquals(AddressState.UNASSIGNED, info(a).state(), "unplugged: no usable address");
		assertEquals(Optional.of(a), engine.findByAddress(ip("192.168.1.3")), "but the reservation is kept");
		plug(a, r2);
		assertEquals(Optional.of(ip("192.168.2.2")), addr(a));
		assertEquals(Optional.empty(), engine.findByAddress(ip("192.168.1.3")), "an address in another network releases the old reservation");
		engine.unregister(filler);
		unplug(a);
		plug(a, r1);
		assertEquals(Optional.of(ip("192.168.1.2")), addr(a), "only the most recent address is remembered");

		// Replacing the router (its automatic subnet comes back) gives devices their addresses again.
		DeviceId b = endpoint(6);
		plug(b, r1);
		assertEquals(Optional.of(ip("192.168.1.3")), addr(b));
		engine.unregister(r1);
		assertEquals(AddressState.UNASSIGNED, info(a).state());
		assertEquals(Optional.empty(), info(a).gateway());
		DeviceId r3 = router(5);
		engine.connect(port(b, 0), port(r3, 0));
		assertEquals(Optional.of(ip("192.168.1.3")), addr(b), "remembered address preferred over the lowest free one");
		engine.connect(port(a, 0), port(r3, 1));
		assertEquals(Optional.of(ip("192.168.1.2")), addr(a));
	}

	@Test
	void adminReleaseFreesTheReservationAndForgetsIt() {
		DeviceId r = router(1);
		DeviceId a = endpoint(2);
		DeviceId b = endpoint(3);
		plug(b, r);
		plug(a, r);
		engine.unregister(b);
		unplug(a);
		assertEquals(Optional.of(a), engine.findByAddress(ip("192.168.1.3")));
		assertEquals(OK, engine.releaseAddress(a));
		assertEquals(Optional.empty(), engine.findByAddress(ip("192.168.1.3")));
		plug(a, r);
		assertEquals(Optional.of(ip("192.168.1.2")), addr(a), "the forgotten address is not preferred");
		assertEquals(WRONG_ROLE, engine.releaseAddress(r));
		engine.setStatic(a, ip("192.168.1.9"));
		assertEquals(NOT_AUTOMATIC, engine.releaseAddress(a));
	}

	@Test
	void poolExhaustionLeavesTheDeviceUnassignedAndKeepsItsOldReservation() {
		DeviceId r1 = router(1);
		DeviceId small = router(2);
		assertEquals(OK, engine.setLanGroupSubnet(g0(small), net("10.0.0.4/30")));
		DeviceId a = endpoint(3);
		DeviceId b = endpoint(4);
		plug(a, small);
		assertEquals(Optional.of(ip("10.0.0.6")), addr(a));
		plug(b, r1);
		unplug(b);
		plug(b, small);
		assertEquals(AddressState.UNASSIGNED, info(b).state());
		assertEquals(Optional.of(b), engine.findByAddress(ip("192.168.1.2")), "the old reservation stays");
		engine.unregister(a);
		assertEquals(Optional.of(ip("10.0.0.6")), addr(b), "freed address goes to the waiting device");
		assertEquals(Optional.empty(), engine.findByAddress(ip("192.168.1.2")));
	}

	@Test
	void roleAndModeErrors() {
		DeviceId r = router(1);
		DeviceId e = endpoint(3);
		assertEquals(WRONG_ROLE, engine.setStatic(r, ip("10.0.0.5")));
		assertEquals(WRONG_ROLE, engine.setAutomatic(r));
		assertEquals(UNKNOWN_DEVICE, engine.setStatic(id(80), ip("10.0.0.5")));
		assertEquals(WRONG_ROLE, engine.setLanGroupTransit(g0(e)));
		assertEquals(WRONG_ROLE, engine.setLanGroupAutomatic(g0(e)));
		assertEquals(Optional.empty(), info(r).address());
		assertEquals(AddressState.UNASSIGNED, info(r).state());
	}

	// ------------------------------------------------------------ static addressing

	@Test
	void staticAddressInsideTheRouterSubnetIsReserved() {
		DeviceId r = router(1);
		DeviceId a = endpoint(2);
		DeviceId b = endpoint(3);
		plug(a, r);
		assertEquals(OK, engine.setStatic(a, ip("192.168.1.2")), "a device may keep its automatic address as static");
		assertEquals(OK, engine.setStatic(a, ip("192.168.1.5")));
		NetworkDeviceInfo i = info(a);
		assertEquals(AddressMode.STATIC, i.mode());
		assertEquals(Optional.of(ip("192.168.1.5")), i.staticAddress());
		assertEquals(Optional.of(ip("192.168.1.5")), i.address());
		assertEquals(AddressState.ASSIGNED, i.state());
		assertEquals(Optional.of(g0(r)), i.gateway());
		plug(b, r);
		assertEquals(Optional.of(ip("192.168.1.2")), addr(b));
		assertEquals(OK, engine.setStatic(a, ip("192.168.1.5")), "setting the same address again is a no-op");
	}

	@Test
	void invalidStaticAddressesAreRejected() {
		DeviceId r = router(1);
		DeviceId a = endpoint(2);
		plug(a, r);
		for (String bad : new String[] {"192.168.1.0", "192.168.1.255", "192.168.2.7", "127.0.0.1", "0.0.0.5", "224.0.0.9", "255.255.255.255", "240.1.2.3"}) {
			assertEquals(INVALID_ADDRESS, engine.setStatic(a, ip(bad)), bad);
		}
		assertEquals(AddressMode.AUTOMATIC, info(a).mode());
		assertEquals(Optional.empty(), info(a).staticAddress());
	}

	@Test
	void duplicateStaticAddressesAreRejectedEvenForOfflineHolders() {
		DeviceId r = router(1);
		DeviceId a = endpoint(2);
		DeviceId b = endpoint(3);
		DeviceId c = endpoint(4);
		plug(a, r);
		plug(b, r);
		plug(c, r);
		engine.setOnline(a, false);
		assertEquals(ADDRESS_IN_USE, engine.setStatic(b, ip("192.168.1.2")), "offline automatic reservation");
		assertEquals(ADDRESS_IN_USE, engine.setStatic(b, ip("192.168.1.1")), "router address");
		assertEquals(OK, engine.setStatic(b, ip("192.168.1.40")));
		assertEquals(ADDRESS_IN_USE, engine.setStatic(c, ip("192.168.1.40")), "static holder");
		assertEquals(Optional.of(b), engine.findByAddress(ip("192.168.1.40")));
		assertEquals(AddressMode.AUTOMATIC, info(c).mode(), "the rejection changed nothing");
	}

	@Test
	void unmanagedStaticAddressesAreAcceptedWithoutGateway() {
		DeviceId a = endpoint(1);
		assertEquals(OK, engine.setStatic(a, ip("172.20.0.5")));
		assertEquals(AddressState.ASSIGNED, info(a).state());
		assertEquals(Optional.empty(), info(a).gateway());
		assertEquals(Optional.empty(), engine.findByAddress(ip("172.20.0.5")), "unmanaged addresses are not world-unique");
	}

	@Test
	void switchingModesReleasesTheOtherAddress() {
		DeviceId r = router(1);
		DeviceId a = endpoint(2);
		DeviceId b = endpoint(3);
		plug(a, r);
		assertEquals(OK, engine.setStatic(a, ip("192.168.1.20")));
		plug(b, r);
		assertEquals(Optional.of(ip("192.168.1.2")), addr(b), "the automatic address was released");
		assertEquals(OK, engine.setAutomatic(a));
		assertEquals(Optional.of(ip("192.168.1.3")), addr(a), "automatic again: lowest free in its network");
		assertEquals(Optional.empty(), info(a).staticAddress());
		assertEquals(Optional.empty(), engine.findByAddress(ip("192.168.1.20")));
		assertEquals(OK, engine.setAutomatic(a));
	}

	// ------------------------------------------------------------ conflicts and subnet changes

	@Test
	void conflictsResolveByAssignmentOrderAndRecover() {
		DeviceId s = bridge(10);
		DeviceId a = endpoint(1);
		DeviceId b = endpoint(2);
		DeviceId c = endpoint(3);
		engine.setStatic(b, ip("10.5.0.10"));
		engine.setStatic(a, ip("10.5.0.10"));
		engine.setStatic(c, ip("10.5.0.10"));
		assertEquals(AddressState.ASSIGNED, info(a).state(), "separate networks: no clash");
		plug(a, s);
		plug(b, s);
		plug(c, s);
		assertEquals(AddressState.ASSIGNED, info(b).state(), "first configured keeps the address");
		assertEquals(AddressState.CONFLICT, info(a).state());
		assertEquals(AddressState.CONFLICT, info(c).state());
		assertEquals(ADDRESS_IN_USE, engine.setStatic(endpointOn(4, s), ip("10.5.0.10")));

		DeviceId r = router(20);
		assertEquals(OK, engine.setLanGroupSubnet(g0(r), net("10.5.0.0/24")));
		plug(r, s);
		assertEquals(AddressState.ASSIGNED, info(b).state(), "managed now: still the first configured");
		assertEquals(AddressState.CONFLICT, info(a).state());
		assertEquals(Optional.empty(), info(a).address());
		assertEquals(Optional.of(g0(r)), info(a).gateway());
		assertEquals(Optional.of(b), engine.findByAddress(ip("10.5.0.10")));
		engine.unregister(b);
		assertEquals(AddressState.ASSIGNED, info(a).state(), "next in assignment order recovers");
		assertEquals(AddressState.CONFLICT, info(c).state());
		engine.setAutomatic(a);
		assertEquals(AddressState.ASSIGNED, info(c).state());
		assertEquals(Optional.of(c), engine.findByAddress(ip("10.5.0.10")));
	}

	DeviceId endpointOn(int n, DeviceId hub) {
		DeviceId d = endpoint(n);
		plug(d, hub);
		return d;
	}

	@Test
	void routerAddressCollisionAndInvalidAddressesRecoverWhenTheSubnetGoes() {
		DeviceId a = endpoint(1);
		DeviceId b = endpoint(2);
		engine.setStatic(a, ip("192.168.1.1"));
		engine.setStatic(b, ip("192.168.1.255"));
		DeviceId r = router(3);
		plug(a, r);
		plug(b, r);
		assertEquals(AddressState.CONFLICT, info(a).state(), "the router always keeps its own address");
		assertEquals(AddressState.INVALID, info(b).state(), "broadcast address of the subnet");
		assertEquals(Optional.of(r), engine.findByAddress(ip("192.168.1.1")));
		engine.setLanGroupTransit(g0(r));
		assertEquals(AddressState.ASSIGNED, info(a).state());
		assertEquals(AddressState.ASSIGNED, info(b).state());
		assertEquals(Optional.empty(), info(a).gateway());
	}

	@Test
	void changingARouterSubnetReaddressesItsNetwork() {
		DeviceId r = router(1);
		DeviceId a = endpoint(2);
		DeviceId b = endpoint(3);
		DeviceId s = endpoint(4);
		DeviceId outside = endpoint(5);
		plug(a, r);
		plug(b, r);
		plug(s, r);
		engine.setStatic(s, ip("192.168.1.30"));
		engine.setStatic(outside, ip("10.9.0.2"));
		plug(outside, r);
		assertEquals(AddressState.INVALID, info(outside).state());
		assertEquals(OK, engine.setLanGroupSubnet(g0(r), net("10.9.0.0/24")));
		assertEquals(AddressState.ASSIGNED, info(outside).state(), "static devices are placed first");
		assertEquals(Optional.of(ip("10.9.0.3")), addr(a), "10.9.0.2 was already claimed by a static device");
		assertEquals(Optional.of(ip("10.9.0.4")), addr(b));
		assertEquals(AddressState.INVALID, info(s).state(), "its address is outside the new subnet");
		assertEquals(Optional.empty(), engine.findByAddress(ip("192.168.1.2")));
	}

	@Test
	void removingARouterUnassignsItsAutomaticDevicesButKeepsStatics() {
		DeviceId r = router(1);
		DeviceId a = endpoint(2);
		DeviceId s = endpoint(3);
		plug(a, r);
		plug(s, r);
		engine.setStatic(s, ip("192.168.1.100"));
		engine.unregister(r);
		assertEquals(AddressState.UNASSIGNED, info(a).state());
		assertEquals(AddressMode.STATIC, info(s).mode());
		assertEquals(AddressState.ASSIGNED, info(s).state());
		assertEquals(Optional.empty(), info(s).gateway());
		assertEquals(0, engine.subnetCount());
	}
}
