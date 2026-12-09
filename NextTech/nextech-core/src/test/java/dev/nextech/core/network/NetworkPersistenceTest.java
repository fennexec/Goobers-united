package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.AccessAction;
import dev.nextech.api.network.AccessList;
import dev.nextech.api.network.AccessRule;
import dev.nextech.api.network.AccessSelector;
import dev.nextech.api.network.AddressMode;
import dev.nextech.api.network.AddressState;
import dev.nextech.api.network.DeliveryResult;
import dev.nextech.api.network.InterfaceKind;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.LanGroupMode;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.MessageTickReport;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.SendResult;
import dev.nextech.api.network.WirelessNetworkConfig;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static dev.nextech.api.network.NetworkConfigResult.OK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** M4.5: snapshot, restore after a "restart" (a new engine), and the recovery rules of §9.3. */
class NetworkPersistenceTest extends NetworkFixture {
	static final NamespacedId PING = NamespacedId.of("test", "ping");

	/** Simulates a restart: snapshot, then a new engine restored from it (every device offline). */
	RestoreReport restart() {
		NetworkSnapshot snapshot = engine.snapshot();
		engine.verify();
		engine = new NetworkEngine();
		return engine.restore(snapshot);
	}

	void allOnline(List<DeviceId> ids) {
		for (DeviceId id : ids) {
			assertEquals(OK, engine.setOnline(id, true));
		}
	}

	/** Router 1 (group 0 automatic), switch 2, three automatic hosts and one static host. */
	List<DeviceId> homeNetwork() {
		DeviceId router = router(1);
		DeviceId sw = bridge(2);
		plug(sw, router);
		List<DeviceId> ids = new ArrayList<>(List.of(router, sw));
		for (int n = 10; n < 13; n++) {
			plug(endpoint(n), sw);
			ids.add(id(n));
		}
		DeviceId fixed = endpoint(20);
		plug(fixed, sw);
		assertEquals(OK, engine.setStatic(fixed, ip("192.168.1.200")));
		ids.add(fixed);
		return ids;
	}

	@Test
	void snapshotRoundTripIsExactAndDeterministic() {
		List<DeviceId> ids = homeNetwork();
		NetworkSnapshot before = engine.snapshot();
		assertEquals(before, engine.snapshot(), "snapshot is deterministic");
		RestoreReport report = restart();
		assertEquals(List.of(), report.issues());
		assertEquals(ids.size(), report.devices());
		assertEquals(5, report.wired());
		assertEquals(before, engine.snapshot(), "restore then snapshot gives the same configuration");
	}

	@Test
	void restoredDevicesAreOfflineAndKeepIdentityAndAddresses() {
		List<DeviceId> ids = homeNetwork();
		List<NetworkDeviceInfo> online = ids.stream().map(this::info).toList();
		restart();
		for (DeviceId id : ids) {
			assertTrue(engine.isRegistered(id));
			assertFalse(info(id).online(), "every device comes back offline");
		}
		// Offline devices report their reservation / static address (the switch holds .2).
		assertEquals(Optional.of(ip("192.168.1.3")), addr(id(10)));
		assertEquals(Optional.of(ip("192.168.1.200")), addr(id(20)));
		allOnline(ids);
		assertEquals(online, ids.stream().map(this::info).toList(), "same views after everything is back");
	}

	@Test
	void staticAddressPersists() {
		DeviceId router = router(1);
		DeviceId host = endpoint(5);
		plug(host, router);
		assertEquals(OK, engine.setStatic(host, ip("192.168.1.77")));
		restart();
		NetworkDeviceInfo offline = info(host);
		assertEquals(AddressMode.STATIC, offline.mode());
		assertEquals(Optional.of(ip("192.168.1.77")), offline.staticAddress());
		// The static claim is reserved while offline: a newcomer cannot take it.
		allOnline(List.of(router));
		assertEquals(OK, engine.register(id(6), NetworkRole.ENDPOINT));
		assertEquals(OK, engine.setOnline(id(6), true));
		plug(id(6), router);
		assertEquals(dev.nextech.api.network.NetworkConfigResult.ADDRESS_IN_USE, engine.setStatic(id(6), ip("192.168.1.77")));
		allOnline(List.of(host));
		assertEquals(AddressState.ASSIGNED, info(host).state());
		assertEquals(Optional.of(ip("192.168.1.77")), addr(host));
	}

	@Test
	void automaticReservationsSurviveAndAreNotReassigned() {
		List<DeviceId> ids = homeNetwork();
		restart();
		allOnline(List.of(id(1), id(2)));
		// A newcomer joins while the old hosts are still offline: it must not take their addresses.
		DeviceId newcomer = endpoint(30);
		plug(newcomer, id(2));
		// The switch holds .2 and the offline hosts .3 to .5.
		assertEquals(Optional.of(ip("192.168.1.6")), addr(newcomer), "lowest address not reserved by an offline host");
		allOnline(ids.subList(2, ids.size()));
		assertEquals(Optional.of(ip("192.168.1.3")), addr(id(10)));
		assertEquals(Optional.of(ip("192.168.1.4")), addr(id(11)));
		assertEquals(Optional.of(ip("192.168.1.5")), addr(id(12)));
	}

	@Test
	void differentLoadOrdersGiveIdenticalResults() {
		List<DeviceId> ids = homeNetwork();
		// A second, separate router network.
		DeviceId other = router(3);
		assertEquals(OK, engine.setLanGroupTransit(new LanGroupRef(other, 0)));
		assertEquals(OK, engine.setLanGroupAutomatic(new LanGroupRef(other, 0)));
		plug(endpoint(40), other);
		ids.add(other);
		ids.add(id(40));
		NetworkSnapshot saved = engine.snapshot();
		List<NetworkDeviceInfo> expected = ids.stream().map(this::info).toList();
		Random random = new Random(45);
		for (int run = 0; run < 12; run++) {
			List<DeviceId> order = new ArrayList<>(ids);
			Collections.shuffle(order, random);
			engine = new NetworkEngine();
			assertEquals(List.of(), engine.restore(saved).issues());
			// Half of the devices come online, some go away again, then everything is online.
			for (DeviceId id : order.subList(0, order.size() / 2)) {
				engine.setOnline(id, true);
			}
			engine.setOnline(order.getFirst(), false);
			allOnline(order);
			engine.verify();
			assertEquals(expected, ids.stream().map(this::info).toList(), "order " + order);
			assertEquals(saved, engine.snapshot(), "order " + order);
		}
	}

	@Test
	void routerSubnetsPersistAndAllocationContinues() {
		DeviceId a = router(1);
		DeviceId b = add(2, NetworkRole.ROUTER, List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(1), InterfaceSpec.wired(2)));
		assertEquals(OK, engine.setLanGroupSubnet(new LanGroupRef(b, 1), net("10.50.0.0/16")));
		assertEquals(OK, engine.setLanGroupAutomatic(new LanGroupRef(b, 2)));
		assertEquals(OK, engine.setLanGroupTransit(new LanGroupRef(a, 0)));
		restart();
		assertEquals(LanGroupMode.TRANSIT, engine.lanGroup(g0(a)).orElseThrow().mode());
		assertEquals(Optional.of(net("192.168.2.0/24")), engine.lanGroup(g0(b)).orElseThrow().subnet());
		assertTrue(engine.lanGroup(g0(b)).orElseThrow().automaticSubnet());
		assertEquals(Optional.of(net("10.50.0.0/16")), engine.lanGroup(new LanGroupRef(b, 1)).orElseThrow().subnet());
		assertFalse(engine.lanGroup(new LanGroupRef(b, 1)).orElseThrow().automaticSubnet());
		assertEquals(Optional.of(net("192.168.3.0/24")), engine.lanGroup(new LanGroupRef(b, 2)).orElseThrow().subnet());
		// The allocator knows every restored subnet: the next router gets the lowest free one, the
		// subnet router 1 gave up, and the one after skips the restored ones.
		DeviceId c = router(3);
		assertEquals(Optional.of(net("192.168.1.0/24")), engine.lanGroup(g0(c)).orElseThrow().subnet());
		assertEquals(Optional.of(net("192.168.4.0/24")), engine.lanGroup(g0(router(4))).orElseThrow().subnet());
		assertEquals(Optional.of(new LanGroupRef(b, 1)), engine.subnetOwner(ip("10.50.3.3")));
	}

	@Test
	void wiredConnectionsPersistWithTheirFlags() {
		DeviceId router = router(1);
		DeviceId sw = bridge(2);
		plug(sw, router);
		DeviceId h1 = endpoint(10);
		DeviceId h2 = endpoint(11);
		plug(h1, sw);
		plug(h2, sw);
		assertEquals(OK, engine.setConnectionEnabled(port(h2, 0), false));
		assertEquals(OK, engine.setInterfaceEnabled(port(sw, 5), false));
		assertEquals(OK, engine.setEnabled(h2, false));
		restart();
		assertEquals(List.of(port(sw, 1)), engine.interfaceInfo(port(h1, 0)).orElseThrow().links());
		assertFalse(engine.interfaceInfo(port(sw, 5)).orElseThrow().enabled());
		assertFalse(info(h2).enabled());
		allOnline(List.of(router, sw, h1, h2));
		assertTrue(engine.sameNetwork(h1, sw));
		assertEquals(List.of(), engine.interfaceInfo(port(h2, 0)).orElseThrow().activeLinks(), "disabled cable stays disabled");
		assertEquals(OK, engine.setEnabled(h2, true));
		assertEquals(OK, engine.setConnectionEnabled(port(h2, 0), true));
		assertTrue(engine.sameNetwork(h1, h2));
	}

	@Test
	void wirelessConfigurationAndAssociationsPersist() {
		DeviceId router = add(1, NetworkRole.ROUTER, List.of(InterfaceSpec.wired(), InterfaceSpec.accessPoint()));
		DeviceId open = add(2, NetworkRole.BRIDGE, List.of(InterfaceSpec.wired(), InterfaceSpec.accessPoint()));
		plug(open, router);
		DeviceId laptop = add(10, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wirelessClient()));
		DeviceId phone = add(11, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wirelessClient()));
		assertEquals(OK, engine.setWirelessNetwork(port(router, 1), WirelessNetworkConfig.secured("Home", "hunter22")));
		assertEquals(OK, engine.setWirelessNetwork(port(open, 1), new WirelessNetworkConfig("Cafe", Optional.empty(), false)));
		assertEquals(OK, engine.associate(port(laptop, 0), port(router, 1), "hunter22"));
		assertEquals(OK, engine.setWirelessNetwork(port(open, 1), WirelessNetworkConfig.open("Cafe")));
		assertEquals(OK, engine.associate(port(phone, 0), port(open, 1), null));
		assertEquals(OK, engine.setWirelessNetwork(port(open, 1), new WirelessNetworkConfig("Cafe", Optional.empty(), false)));
		Optional<dev.nextech.api.network.Ipv4Address> laptopAddress = addr(laptop);
		RestoreReport report = restart();
		assertEquals(2, report.associations());
		assertEquals(Optional.of(WirelessNetworkConfig.secured("Home", "hunter22")),
				engine.interfaceInfo(port(router, 1)).orElseThrow().wireless());
		allOnline(List.of(laptop, router, open, phone));
		assertEquals(laptopAddress, addr(laptop), "the laptop re-associates by itself and keeps its address");
		assertTrue(engine.networkOf(laptop).isPresent());
		assertEquals(List.of(port(open, 1)), engine.interfaceInfo(port(phone, 0)).orElseThrow().links(), "association remembered");
		assertEquals(List.of(), engine.interfaceInfo(port(phone, 0)).orElseThrow().activeLinks(), "network still disabled");
		assertEquals(OK, engine.setWirelessNetwork(port(open, 1), WirelessNetworkConfig.open("Cafe")));
		assertTrue(engine.sameNetwork(phone, open));
	}

	@Test
	void restoredAssociationsAreRecheckedAgainstCoverage() {
		DeviceId ap = add(1, NetworkRole.BRIDGE, List.of(InterfaceSpec.accessPoint()));
		DeviceId client = add(2, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wirelessClient()));
		assertEquals(OK, engine.setWirelessNetwork(port(ap, 0), WirelessNetworkConfig.open("Net")));
		assertEquals(OK, engine.associate(port(client, 0), port(ap, 0), null));
		restart();
		engine.setWirelessCoverage((c, a) -> false);
		allOnline(List.of(ap, client));
		assertFalse(engine.sameNetwork(ap, client), "out of range after the restart");
		engine.setWirelessCoverage(null);
		assertTrue(engine.sameNetwork(ap, client));
	}

	@Test
	void accessRulesPersist() {
		DeviceId router = router(1);
		DeviceId a = endpoint(10);
		DeviceId b = endpoint(11);
		DeviceId c = endpoint(12);
		plug(a, router);
		plug(b, router);
		plug(c, router);
		AccessList list = new AccessList(AccessAction.DENY, List.of(
				new AccessRule(AccessAction.ALLOW, AccessSelector.device(a), AccessSelector.ANY, Optional.of(PING)),
				new AccessRule(AccessAction.DENY, AccessSelector.subnet(net("10.0.0.0/8")), AccessSelector.ANY, Optional.empty())));
		assertEquals(OK, engine.setAccessList(b, list));
		AccessList routerList = new AccessList(AccessAction.ALLOW, List.of(AccessRule.from(AccessAction.DENY, AccessSelector.device(c))));
		assertEquals(OK, engine.setAccessList(router, routerList));
		restart();
		assertEquals(Optional.of(list), engine.accessList(b));
		assertEquals(Optional.of(routerList), engine.accessList(router));
		assertEquals(Optional.of(AccessList.ALLOW_ALL), engine.accessList(a));
		allOnline(List.of(router, a, b, c));
		assertEquals(SendResult.ACCEPTED, engine.send(a, b, PING, MessagePayload.EMPTY).result());
		assertEquals(SendResult.ACCESS_DENIED, engine.send(c, b, PING, MessagePayload.EMPTY).result());
	}

	@Test
	void pendingMessagesAreNotDeliveredAfterRestart() {
		DeviceId router = router(1);
		DeviceId a = endpoint(10);
		DeviceId b = endpoint(11);
		plug(a, router);
		plug(b, router);
		AtomicInteger received = new AtomicInteger();
		AtomicInteger callbacks = new AtomicInteger();
		assertEquals(OK, engine.listen(b, PING, m -> received.incrementAndGet()));
		for (int i = 0; i < 5; i++) {
			assertEquals(SendResult.ACCEPTED, engine.send(a, b, PING, MessagePayload.EMPTY, (id, r) -> callbacks.incrementAndGet()).result());
		}
		assertEquals(5, engine.queuedMessages());
		restart();
		allOnline(List.of(router, a, b));
		assertEquals(0, engine.queuedMessages(), "the queue is not configuration");
		assertEquals(OK, engine.listen(b, PING, m -> received.incrementAndGet()));
		for (int i = 0; i < 3; i++) {
			MessageTickReport report = engine.tick();
			assertEquals(List.of(), report.outcomes());
		}
		assertEquals(0, received.get());
		assertEquals(0, callbacks.get(), "callbacks of lost messages are never called");
	}

	@Test
	void handlersAreRegisteredAgainAfterRestart() {
		DeviceId router = router(1);
		DeviceId a = endpoint(10);
		DeviceId b = endpoint(11);
		plug(a, router);
		plug(b, router);
		assertEquals(OK, engine.listen(b, PING, m -> { }));
		restart();
		allOnline(List.of(router, a, b));
		long first = engine.send(a, b, PING, MessagePayload.EMPTY).messageId();
		assertEquals(DeliveryResult.NO_HANDLER, engine.tick().outcomes().getFirst().result(), "handlers are runtime objects");
		List<String> got = new ArrayList<>();
		assertEquals(OK, engine.listen(b, PING, m -> got.add(m.source() + ">" + m.destination())));
		long second = engine.send(a, b, PING, MessagePayload.EMPTY).messageId();
		assertEquals(DeliveryResult.DELIVERED, engine.tick().outcomes().getFirst().result());
		assertEquals(List.of(a + ">" + b), got);
		assertTrue(second > first);
	}

	@Test
	void sequenceNumbersContinueSoConflictOrderSurvives() {
		DeviceId sw = bridge(1);
		DeviceId early = endpoint(10);
		DeviceId late = endpoint(11);
		assertEquals(OK, engine.setStatic(early, ip("10.0.0.5")));
		assertEquals(OK, engine.setStatic(late, ip("10.0.0.5")));
		plug(late, sw);
		plug(early, sw);
		assertEquals(AddressState.ASSIGNED, info(early).state());
		assertEquals(AddressState.CONFLICT, info(late).state());
		restart();
		allOnline(List.of(late, sw, early));
		assertEquals(AddressState.ASSIGNED, info(early).state(), "the earlier assignment still wins");
		assertEquals(AddressState.CONFLICT, info(late).state());
		DeviceId newest = endpoint(12);
		assertEquals(OK, engine.setStatic(newest, ip("10.0.0.6")));
		assertTrue(engine.snapshot().devices().stream().filter(d -> d.id().equals(newest)).findFirst().orElseThrow().sequence()
				> engine.snapshot().devices().stream().filter(d -> d.id().equals(late)).findFirst().orElseThrow().sequence());
	}

	@Test
	void aMissingOrLowSequenceCounterIsRaisedPastRestoredSequences() {
		// next_sequence lost (the codec defaults it to 1), but a device holds sequence 7.
		NetworkSnapshot.DeviceEntry old = endpointEntry(id(5), AddressMode.STATIC, "10.0.0.9", 7, null);
		engine.restore(new NetworkSnapshot(1, List.of(old), List.of(), List.of()));
		DeviceId sw = bridge(1);
		DeviceId newer = endpoint(6);
		assertEquals(OK, engine.setStatic(newer, ip("10.0.0.9")));
		plug(newer, sw);
		assertEquals(OK, engine.setOnline(id(5), true));
		plug(id(5), sw);
		assertEquals(AddressState.ASSIGNED, info(id(5)).state(), "the address configured first still wins");
		assertEquals(AddressState.CONFLICT, info(newer).state());
		assertEquals(9, engine.snapshot().nextSequence());
	}

	@Test
	void missingDataGivesAnEmptyEngineAndDefaultsForNewDevices() {
		RestoreReport report = engine.restore(NetworkSnapshot.EMPTY);
		assertEquals(0, report.devices());
		assertEquals(0, engine.deviceCount());
		DeviceId router = router(1);
		assertEquals(Optional.of(net("192.168.1.0/24")), engine.lanGroup(g0(router)).orElseThrow().subnet());
		// A router saved without any LAN-group data gets the default group 0.
		NetworkSnapshot.DeviceEntry bare = new NetworkSnapshot.DeviceEntry(id(2), NetworkRole.ROUTER, true,
				List.of(new NetworkSnapshot.InterfaceEntry(InterfaceKind.WIRED, 0, true, Optional.empty())), AddressMode.AUTOMATIC,
				Optional.empty(), 0, Optional.empty(), Optional.empty(), List.of(), AccessList.ALLOW_ALL);
		engine = new NetworkEngine();
		report = engine.restore(new NetworkSnapshot(1, List.of(bare), List.of(), List.of()));
		assertEquals(1, report.issues(RestoreReport.Action.REPAIRED).size());
		assertEquals(LanGroupMode.SUBNET, engine.lanGroup(g0(id(2))).orElseThrow().mode());
		assertEquals(Optional.of(net("192.168.1.0/24")), engine.lanGroup(g0(id(2))).orElseThrow().subnet());
	}

	@Test
	void restoreNeedsAnEmptyEngine() {
		router(1);
		NetworkSnapshot snapshot = engine.snapshot();
		assertThrows(IllegalStateException.class, () -> engine.restore(snapshot));
	}

	// ------------------------------------------------------------------ recovery rules (§9.3)

	static NetworkSnapshot.DeviceEntry endpointEntry(DeviceId id, AddressMode mode, String fixed, long sequence, String reserved) {
		return new NetworkSnapshot.DeviceEntry(id, NetworkRole.ENDPOINT, true,
				List.of(new NetworkSnapshot.InterfaceEntry(InterfaceKind.WIRED, 0, true, Optional.empty())), mode,
				Optional.ofNullable(fixed).map(dev.nextech.api.network.Ipv4Address::parse), sequence,
				Optional.ofNullable(reserved).map(dev.nextech.api.network.Ipv4Address::parse), Optional.empty(), List.of(), AccessList.ALLOW_ALL);
	}

	static NetworkSnapshot.DeviceEntry routerEntry(DeviceId id, String subnet, boolean automatic) {
		return new NetworkSnapshot.DeviceEntry(id, NetworkRole.ROUTER, true,
				List.of(new NetworkSnapshot.InterfaceEntry(InterfaceKind.WIRED, 0, true, Optional.empty()),
						new NetworkSnapshot.InterfaceEntry(InterfaceKind.WIRED, 0, true, Optional.empty()),
						new NetworkSnapshot.InterfaceEntry(InterfaceKind.WIRED, 0, true, Optional.empty())),
				AddressMode.AUTOMATIC, Optional.empty(), 0, Optional.empty(), Optional.empty(),
				List.of(new NetworkSnapshot.GroupEntry(0, LanGroupMode.SUBNET, Optional.ofNullable(subnet).map(dev.nextech.api.network.Ipv4Subnet::parse),
						automatic)), AccessList.ALLOW_ALL);
	}

	@Test
	void duplicateDeviceIdsKeepTheFirstEntry() {
		NetworkSnapshot.DeviceEntry first = endpointEntry(id(5), AddressMode.STATIC, "10.0.0.1", 1, null);
		NetworkSnapshot.DeviceEntry second = endpointEntry(id(5), AddressMode.STATIC, "10.0.0.2", 2, null);
		RestoreReport report = engine.restore(new NetworkSnapshot(3, List.of(first, second), List.of(), List.of()));
		assertEquals(1, report.devices());
		assertEquals(List.of(second), report.issues(RestoreReport.Action.REJECTED).stream().map(RestoreReport.Issue::original).toList());
		assertEquals(Optional.of(ip("10.0.0.1")), info(id(5)).staticAddress());
		assertEquals(1, engine.deviceCount(), "no duplicate network identity");
	}

	@Test
	void overlappingSubnetsKeepTheStaticOneThenTheLowerGroup() {
		RestoreReport report = engine.restore(new NetworkSnapshot(1, List.of(
				routerEntry(id(1), "192.168.1.0/24", true),
				routerEntry(id(2), "192.168.1.0/24", false),
				routerEntry(id(3), "192.168.0.0/16", true),
				routerEntry(id(4), "8.8.8.0/31", false)), List.of(), List.of()));
		assertEquals(Optional.of(net("192.168.1.0/24")), engine.lanGroup(g0(id(2))).orElseThrow().subnet(), "the static subnet wins");
		// Repairs get the next free automatic subnets, in LAN-group order.
		assertEquals(Optional.of(net("192.168.2.0/24")), engine.lanGroup(g0(id(1))).orElseThrow().subnet(), "overlap: replaced");
		assertEquals(Optional.of(net("192.168.3.0/24")), engine.lanGroup(g0(id(3))).orElseThrow().subnet(), "overlap: replaced");
		assertEquals(Optional.of(net("192.168.4.0/24")), engine.lanGroup(g0(id(4))).orElseThrow().subnet(), "invalid: replaced");
		assertEquals(3, report.issues(RestoreReport.Action.REPAIRED).size());
		assertTrue(engine.lanGroup(g0(id(1))).orElseThrow().automaticSubnet());
	}

	@Test
	void invalidStaticAddressFallsBackToAutomatic() {
		RestoreReport report = engine.restore(new NetworkSnapshot(1, List.of(
				endpointEntry(id(5), AddressMode.STATIC, "127.0.0.1", 1, null),
				endpointEntry(id(6), AddressMode.STATIC, null, 1, null),
				endpointEntry(id(7), AddressMode.AUTOMATIC, "10.0.0.7", 1, null)), List.of(), List.of()));
		assertEquals(3, report.issues(RestoreReport.Action.REPAIRED).size());
		for (int n = 5; n <= 7; n++) {
			assertEquals(AddressMode.AUTOMATIC, info(id(n)).mode());
			assertEquals(Optional.empty(), info(id(n)).staticAddress());
		}
	}

	@Test
	void conflictingReservationsKeepTheLowerSequenceAndTheOtherWaits() {
		NetworkSnapshot.DeviceEntry router = routerEntry(id(1), "192.168.1.0/24", true);
		NetworkSnapshot.DeviceEntry later = endpointEntry(id(5), AddressMode.STATIC, "192.168.1.9", 7, "192.168.1.9");
		NetworkSnapshot.DeviceEntry earlier = endpointEntry(id(6), AddressMode.STATIC, "192.168.1.9", 3, "192.168.1.9");
		NetworkSnapshot.DeviceEntry automatic = endpointEntry(id(7), AddressMode.AUTOMATIC, null, 0, "192.168.1.9");
		NetworkSnapshot.DeviceEntry outside = endpointEntry(id(8), AddressMode.AUTOMATIC, null, 0, "172.20.0.4");
		NetworkSnapshot.DeviceEntry routerAddress = endpointEntry(id(9), AddressMode.AUTOMATIC, null, 0, "192.168.1.1");
		RestoreReport report = engine.restore(new NetworkSnapshot(8, List.of(router, later, earlier, automatic, outside, routerAddress),
				List.of(new NetworkSnapshot.WiredEntry(port(id(1), 0), port(id(5), 0), true),
						new NetworkSnapshot.WiredEntry(port(id(1), 1), port(id(6), 0), true),
						new NetworkSnapshot.WiredEntry(port(id(1), 2), port(id(7), 0), true)), List.of()));
		assertEquals(4, report.issues(RestoreReport.Action.REPAIRED).size(), report.issues().toString());
		assertEquals(Optional.of(id(6)), engine.findByAddress(ip("192.168.1.9")));
		allOnline(List.of(id(1), id(5), id(6), id(7)));
		assertEquals(AddressState.ASSIGNED, info(id(6)).state());
		assertEquals(AddressState.CONFLICT, info(id(5)).state());
		assertEquals(Optional.of(ip("192.168.1.2")), addr(id(7)), "the automatic loser gets a fresh address");
	}

	@Test
	void staleConnectionsAreRejected() {
		NetworkSnapshot.DeviceEntry a = endpointEntry(id(5), AddressMode.AUTOMATIC, null, 0, null);
		NetworkSnapshot.DeviceEntry b = endpointEntry(id(6), AddressMode.AUTOMATIC, null, 0, null);
		NetworkSnapshot.DeviceEntry c = endpointEntry(id(7), AddressMode.AUTOMATIC, null, 0, null);
		List<NetworkSnapshot.WiredEntry> wired = List.of(
				new NetworkSnapshot.WiredEntry(port(id(5), 0), port(id(6), 0), true),
				new NetworkSnapshot.WiredEntry(port(id(5), 0), port(id(7), 0), true), // second cable on 5/0
				new NetworkSnapshot.WiredEntry(port(id(7), 0), port(id(99), 0), true), // unknown device
				new NetworkSnapshot.WiredEntry(port(id(7), 0), port(id(7), 3), true), // unknown interface
				new NetworkSnapshot.WiredEntry(port(id(7), 0), port(id(7), 0), true)); // same device
		List<NetworkSnapshot.AssociationEntry> associations = List.of(
				new NetworkSnapshot.AssociationEntry(port(id(7), 0), port(id(5), 0), Optional.empty())); // wired, not wireless
		RestoreReport report = engine.restore(new NetworkSnapshot(1, List.of(a, b, c), wired, associations));
		assertEquals(1, report.wired());
		assertEquals(0, report.associations());
		assertEquals(5, report.issues(RestoreReport.Action.REJECTED).size(), report.issues().toString());
		assertEquals(List.of(port(id(6), 0)), engine.interfaceInfo(port(id(5), 0)).orElseThrow().links());
		assertEquals(List.of(), engine.interfaceInfo(port(id(7), 0)).orElseThrow().links());
	}

	@Test
	void inconsistentDeviceEntriesAreRejectedOrRepaired() {
		NetworkSnapshot.DeviceEntry noInterfaces = new NetworkSnapshot.DeviceEntry(id(1), NetworkRole.ENDPOINT, true, List.of(),
				AddressMode.AUTOMATIC, Optional.empty(), 0, Optional.empty(), Optional.empty(), List.of(), AccessList.ALLOW_ALL);
		NetworkSnapshot.DeviceEntry groupOnEndpoint = new NetworkSnapshot.DeviceEntry(id(2), NetworkRole.ENDPOINT, true,
				List.of(new NetworkSnapshot.InterfaceEntry(InterfaceKind.WIRED, 3, true, Optional.empty())), AddressMode.AUTOMATIC,
				Optional.empty(), 0, Optional.empty(), Optional.empty(), List.of(), AccessList.ALLOW_ALL);
		NetworkSnapshot.DeviceEntry wirelessOnWired = new NetworkSnapshot.DeviceEntry(id(3), NetworkRole.BRIDGE, true,
				List.of(new NetworkSnapshot.InterfaceEntry(InterfaceKind.WIRED, 0, true, Optional.of(WirelessNetworkConfig.open("x")))),
				AddressMode.AUTOMATIC, Optional.empty(), 0, Optional.empty(), Optional.empty(),
				List.of(new NetworkSnapshot.GroupEntry(0, LanGroupMode.SUBNET, Optional.empty(), false)), AccessList.ALLOW_ALL);
		NetworkSnapshot.DeviceEntry transitWithSubnet = new NetworkSnapshot.DeviceEntry(id(4), NetworkRole.ROUTER, true,
				List.of(new NetworkSnapshot.InterfaceEntry(InterfaceKind.WIRED, 0, true, Optional.empty())), AddressMode.STATIC,
				Optional.of(ip("10.1.1.1")), 0, Optional.empty(), Optional.empty(),
				List.of(new NetworkSnapshot.GroupEntry(0, LanGroupMode.TRANSIT, Optional.of(net("10.9.0.0/24")), false),
						new NetworkSnapshot.GroupEntry(0, LanGroupMode.SUBNET, Optional.empty(), false)), AccessList.ALLOW_ALL);
		RestoreReport report = engine.restore(new NetworkSnapshot(1, List.of(noInterfaces, groupOnEndpoint, wirelessOnWired, transitWithSubnet),
				List.of(), List.of()));
		assertEquals(2, report.issues(RestoreReport.Action.REJECTED).size());
		// wireless on a wired interface, a LAN group on a bridge, the transit subnet, the repeated group, router addresses
		assertEquals(5, report.issues(RestoreReport.Action.REPAIRED).size(), report.issues().toString());
		assertFalse(engine.isRegistered(id(1)));
		assertFalse(engine.isRegistered(id(2)));
		assertEquals(Optional.empty(), engine.interfaceInfo(port(id(3), 0)).orElseThrow().wireless());
		assertEquals(LanGroupMode.TRANSIT, engine.lanGroup(g0(id(4))).orElseThrow().mode());
		assertEquals(Optional.empty(), engine.lanGroup(g0(id(4))).orElseThrow().subnet());
	}

	@Test
	void restoreRespectsTheDeviceLimit() {
		engine = new NetworkEngine(2);
		RestoreReport report = engine.restore(new NetworkSnapshot(1, List.of(endpointEntry(id(1), AddressMode.AUTOMATIC, null, 0, null),
				endpointEntry(id(2), AddressMode.AUTOMATIC, null, 0, null), endpointEntry(id(3), AddressMode.AUTOMATIC, null, 0, null)),
				List.of(), List.of()));
		assertEquals(2, report.devices());
		assertEquals(1, report.issues(RestoreReport.Action.REJECTED).size());
	}

	@Test
	void randomTopologiesSurviveRestartUnchanged() {
		for (long seed = 1; seed <= 6; seed++) {
			engine = new NetworkEngine();
			Random random = new Random(seed);
			List<DeviceId> ids = new ArrayList<>();
			for (int r = 0; r < 4; r++) {
				ids.add(add(100 + r, NetworkRole.ROUTER, List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(0), InterfaceSpec.wired(1),
						InterfaceSpec.accessPoint(0))));
				engine.setWirelessNetwork(port(id(100 + r), 3), WirelessNetworkConfig.secured("net" + r, "key" + r));
			}
			for (int s = 0; s < 3; s++) {
				ids.add(bridge(200 + s));
			}
			for (int h = 0; h < 20; h++) {
				ids.add(add(300 + h, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wirelessClient())));
			}
			for (int step = 0; step < 300; step++) {
				DeviceId x = ids.get(random.nextInt(ids.size()));
				DeviceId y = ids.get(random.nextInt(ids.size()));
				int index = random.nextInt(4);
				switch (random.nextInt(9)) {
					case 0, 1 -> engine.connect(port(x, Math.min(index, info(x).interfaces().size() - 1)),
							port(y, Math.min(random.nextInt(4), info(y).interfaces().size() - 1)));
					case 2 -> engine.disconnect(port(x, 0));
					case 3 -> engine.setOnline(x, random.nextBoolean());
					case 4 -> engine.setStatic(x, ip("192.168." + (1 + random.nextInt(4)) + "." + (2 + random.nextInt(20))));
					case 5 -> engine.setAutomatic(x);
					case 6 -> engine.associate(port(x, 1), port(y, 3), random.nextBoolean() ? "key" + (y.uuid().getLeastSignificantBits() - 100) : null);
					case 7 -> engine.setAccessList(x, random.nextBoolean() ? AccessList.ALLOW_ALL
							: new AccessList(AccessAction.ALLOW, List.of(AccessRule.from(AccessAction.DENY, AccessSelector.device(y)))));
					default -> engine.setLanGroupSubnet(new LanGroupRef(x, random.nextInt(2)), net("10." + random.nextInt(8) + ".0.0/16"));
				}
			}
			engine.verify();
			List<DeviceId> online = ids.stream().filter(id -> info(id).online()).toList();
			List<NetworkDeviceInfo> expected = ids.stream().map(this::info).toList();
			NetworkSnapshot saved = engine.snapshot();
			restart();
			assertEquals(saved, engine.snapshot(), "seed " + seed);
			List<DeviceId> order = new ArrayList<>(online);
			Collections.shuffle(order, random);
			allOnline(order);
			engine.verify();
			assertEquals(expected, ids.stream().map(this::info).toList(), "seed " + seed);
		}
	}
}
