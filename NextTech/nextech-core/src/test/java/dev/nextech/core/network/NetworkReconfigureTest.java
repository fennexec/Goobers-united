package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.AccessAction;
import dev.nextech.api.network.AccessList;
import dev.nextech.api.network.AddressMode;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.LanGroupMode;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkEvent;
import dev.nextech.api.network.NetworkInfo;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.WirelessNetworkConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.function.Supplier;

import static dev.nextech.api.network.NetworkConfigResult.OK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M5.1: {@link NetworkEngine#planReconfigure} and {@link NetworkEngine#commitReconfigure}
 * (docs/NETWORK_SYSTEM.md §17.3 S2, M5-Q5). Expectations are worked out by hand; every committed
 * state is also checked by {@link NetworkEngine#verify()} and by restoring its snapshot into a fresh
 * engine (it must restore without issues to the same snapshot). Failure injection checks that a
 * failed commit leaves configuration, derived state, handlers and events exactly as before.
 */
class NetworkReconfigureTest extends NetworkFixture {
	static final NamespacedId CHANNEL = NamespacedId.of("test", "chan");

	@AfterEach
	void invariantsHold() {
		engine.verify();
	}

	/** The committed state is a valid, complete configuration: it restores without issues to itself. */
	void assertRestorable() {
		NetworkSnapshot live = engine.snapshot();
		NetworkEngine fresh = new NetworkEngine();
		RestoreReport report = fresh.restore(live);
		assertTrue(report.issues().isEmpty(), report.issues().toString());
		assertEquals(live, fresh.snapshot());
		fresh.verify();
	}

	ReconfigureResult reconfigure(DeviceId id, NetworkRole role, List<InterfaceSpec> specs) {
		ReconfigurePlan plan = engine.planReconfigure(id, role, specs);
		assertEquals(ReconfigurePlan.Status.CHANGE, plan.status());
		return engine.commitReconfigure(plan);
	}

	// ------------------------------------------------------------------ planning

	@Test
	void unchangedDeclarationIsANoOp() {
		DeviceId host = endpoint(1);
		NetworkSnapshot before = engine.snapshot();
		ReconfigurePlan plan = engine.planReconfigure(host, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired()));
		assertEquals(ReconfigurePlan.Status.UNCHANGED, plan.status());
		assertTrue(plan.quarantine().isEmpty());
		assertEquals(ReconfigureResult.Status.NOT_APPLICABLE, engine.commitReconfigure(plan).status());
		assertEquals(before, engine.snapshot());
	}

	@Test
	void invalidOrUnknownDeclarationsChangeNothing() {
		DeviceId host = endpoint(1);
		NetworkSnapshot before = engine.snapshot();
		assertEquals(ReconfigurePlan.Status.INVALID_INTERFACES, engine.planReconfigure(host, NetworkRole.ENDPOINT, List.of()).status());
		assertEquals(ReconfigurePlan.Status.INVALID_INTERFACES,
				engine.planReconfigure(host, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(1))).status(), "LAN groups only on routers");
		assertEquals(ReconfigurePlan.Status.INVALID_INTERFACES, engine.planReconfigure(host, NetworkRole.BRIDGE, wiredPorts(65, 0)).status());
		ReconfigurePlan unknown = engine.planReconfigure(id(99), NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired()));
		assertEquals(ReconfigurePlan.Status.UNKNOWN_DEVICE, unknown.status());
		assertEquals(ReconfigureResult.Status.NOT_APPLICABLE, engine.commitReconfigure(unknown).status());
		assertEquals(before, engine.snapshot());
	}

	// ------------------------------------------------------------------ compatible configuration is kept

	@Test
	void addingAnInterfaceKeepsAddressCableAndAccessRules() {
		DeviceId router = router(1);
		DeviceId host = endpoint(2);
		plug(host, router);
		AccessList rules = new AccessList(AccessAction.DENY, List.of());
		assertEquals(OK, engine.setAccessList(host, rules));
		Optional<dev.nextech.api.network.Ipv4Address> address = addr(host);
		assertTrue(address.isPresent());
		ReconfigurePlan plan = engine.planReconfigure(host, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wirelessClient()));
		assertTrue(plan.quarantine().isEmpty(), "nothing to set aside: " + plan.quarantine());
		assertTrue(engine.commitReconfigure(plan).applied());
		assertEquals(address, addr(host), "same address");
		assertEquals(2, info(host).interfaces().size());
		assertEquals(1, info(host).interfaces().get(0).links().size(), "the cable is kept");
		assertEquals(Optional.of(rules), engine.accessList(host));
		assertTrue(info(host).online());
		assertRestorable();
	}

	@Test
	void removingAnInterfaceQuarantinesItsCableOnly() {
		DeviceId router = router(1);
		DeviceId bridge = add(2, NetworkRole.BRIDGE, wiredPorts(3, 0));
		DeviceId a = endpoint(3);
		DeviceId b = endpoint(4);
		assertEquals(OK, engine.connect(port(bridge, 0), port(router, 0)));
		assertEquals(OK, engine.connect(port(a, 0), port(bridge, 1)));
		assertEquals(OK, engine.connect(port(b, 0), port(bridge, 2)));
		assertEquals(OK, engine.setConnectionEnabled(port(b, 0), false));
		Optional<dev.nextech.api.network.Ipv4Address> address = addr(a);
		assertTrue(address.isPresent());
		ReconfigurePlan plan = engine.planReconfigure(bridge, NetworkRole.BRIDGE, wiredPorts(2, 0));
		assertEquals(List.of(new QuarantinedSetting(bridge, QuarantinedSetting.Scope.WIRED, 2,
				new NetworkSnapshot.WiredEntry(port(bridge, 2), port(b, 0), false))), plan.quarantine(), "the cable with its enabled flag; the default interface itself is not");
		assertTrue(engine.commitReconfigure(plan).applied());
		assertTrue(info(b).interfaces().get(0).links().isEmpty(), "the peer is unplugged");
		assertEquals(1, info(a).interfaces().get(0).links().size(), "the other cable stays");
		assertEquals(address, addr(a), "still addressed by the router through the bridge");
		assertRestorable();
	}

	@Test
	void aKindChangeAtTheSameIndexIsIncompatible() {
		DeviceId router = router(1);
		DeviceId host = add(2, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wired()));
		assertEquals(OK, engine.connect(port(host, 1), port(router, 0)));
		ReconfigurePlan plan = engine.planReconfigure(host, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.accessPoint()));
		assertEquals(1, plan.quarantine().size());
		assertEquals(QuarantinedSetting.Scope.WIRED, plan.quarantine().getFirst().scope());
		assertEquals(1, plan.quarantine().getFirst().index());
		assertTrue(engine.commitReconfigure(plan).applied());
		assertEquals(dev.nextech.api.network.InterfaceKind.WIRELESS_AP, info(host).interfaces().get(1).kind());
		assertTrue(info(host).interfaces().get(1).links().isEmpty());
		assertRestorable();
	}

	@Test
	void droppedAccessPointQuarantinesItsSettingsAndAssociations() {
		DeviceId router = router(1);
		DeviceId ap = add(2, NetworkRole.BRIDGE, List.of(InterfaceSpec.wired(), InterfaceSpec.accessPoint()));
		DeviceId client = add(3, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wirelessClient()));
		assertEquals(OK, engine.connect(port(ap, 0), port(router, 0)));
		WirelessNetworkConfig home = WirelessNetworkConfig.secured("home", "k3y");
		assertEquals(OK, engine.setWirelessNetwork(port(ap, 1), home));
		assertEquals(OK, engine.associate(port(client, 0), port(ap, 1), "k3y"));
		assertTrue(addr(client).isPresent());
		ReconfigurePlan plan = engine.planReconfigure(ap, NetworkRole.BRIDGE, List.of(InterfaceSpec.wired()));
		assertEquals(List.of(
				new QuarantinedSetting(ap, QuarantinedSetting.Scope.INTERFACE, 1, new NetworkSnapshot.InterfaceEntry(
						dev.nextech.api.network.InterfaceKind.WIRELESS_AP, 0, true, Optional.of(home))),
				new QuarantinedSetting(ap, QuarantinedSetting.Scope.ASSOCIATION, 1,
						new NetworkSnapshot.AssociationEntry(port(client, 0), port(ap, 1), Optional.of("k3y")))), plan.quarantine());
		assertTrue(engine.commitReconfigure(plan).applied());
		assertTrue(info(client).interfaces().get(0).links().isEmpty(), "the client's association is gone");
		assertTrue(addr(client).isEmpty(), "no longer reaches the router");
		assertRestorable();
	}

	@Test
	void aDisabledDroppedInterfaceIsQuarantined() {
		DeviceId host = add(1, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wired()));
		assertEquals(OK, engine.setInterfaceEnabled(port(host, 1), false));
		ReconfigurePlan plan = engine.planReconfigure(host, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired()));
		assertEquals(List.of(new QuarantinedSetting(host, QuarantinedSetting.Scope.INTERFACE, 1,
				new NetworkSnapshot.InterfaceEntry(dev.nextech.api.network.InterfaceKind.WIRED, 0, false, Optional.empty()))), plan.quarantine());
	}

	@Test
	void aRouterKeepsTheGroupsItStillDeclares() {
		DeviceId router = add(1, NetworkRole.ROUTER, List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(0), InterfaceSpec.wired(1)));
		LanGroupRef g1 = new LanGroupRef(router, 1);
		assertEquals(OK, engine.setLanGroupSubnet(g1, net("10.5.0.0/24")));
		DeviceId inside = endpoint(2);
		DeviceId other = endpoint(3);
		assertEquals(OK, engine.connect(port(inside, 0), port(router, 0)));
		assertEquals(OK, engine.connect(port(other, 0), port(router, 2)));
		Optional<dev.nextech.api.network.Ipv4Address> insideAddress = addr(inside);
		assertEquals(Optional.of(ip("10.5.0.2")), addr(other));
		ReconfigurePlan plan = engine.planReconfigure(router, NetworkRole.ROUTER, wiredPorts(2, 0));
		assertEquals(List.of(
				new QuarantinedSetting(router, QuarantinedSetting.Scope.LAN_GROUP, 1,
						new NetworkSnapshot.GroupEntry(1, LanGroupMode.SUBNET, Optional.of(net("10.5.0.0/24")), false)),
				new QuarantinedSetting(router, QuarantinedSetting.Scope.WIRED, 2,
						new NetworkSnapshot.WiredEntry(port(router, 2), port(other, 0), true))), plan.quarantine(), "wired entries in interface order, as saved");
		assertTrue(engine.commitReconfigure(plan).applied());
		assertEquals(insideAddress, addr(inside), "group 0 and its devices are untouched");
		assertTrue(engine.lanGroup(g1).isEmpty(), "group 1 is gone");
		assertTrue(addr(other).isEmpty(), "the unplugged device has no gateway any more");
		assertTrue(engine.subnetOwner(ip("10.5.0.1")).isEmpty(), "the subnet is free again");
		assertRestorable();
	}

	@Test
	void anEndpointBecomingABridgeKeepsItsAddress() {
		DeviceId router = router(1);
		DeviceId host = endpoint(2);
		plug(host, router);
		Optional<dev.nextech.api.network.Ipv4Address> address = addr(host);
		ReconfigurePlan plan = engine.planReconfigure(host, NetworkRole.BRIDGE, List.of(InterfaceSpec.wired()));
		assertTrue(plan.quarantine().isEmpty(), plan.quarantine().toString());
		assertTrue(engine.commitReconfigure(plan).applied());
		assertEquals(NetworkRole.BRIDGE, info(host).role());
		assertEquals(address, addr(host));
		assertRestorable();
	}

	// ------------------------------------------------------------------ role changes to and from routers

	@Test
	void anEndpointBecomingARouterQuarantinesItsAddressingAndReportsTheRoleChange() {
		DeviceId router = router(1);
		DeviceId host = endpoint(2);
		plug(host, router);
		assertEquals(OK, engine.setStatic(host, ip("192.168.1.50")));
		NetworkDeviceInfo before = info(host);
		engine.drainEvents();
		ReconfigurePlan plan = engine.planReconfigure(host, NetworkRole.ROUTER, List.of(InterfaceSpec.wired()));
		assertEquals(1, plan.quarantine().size());
		QuarantinedSetting addressing = plan.quarantine().getFirst();
		assertEquals(QuarantinedSetting.Scope.ADDRESSING, addressing.scope());
		QuarantinedSetting.Addressing original = (QuarantinedSetting.Addressing) addressing.original();
		assertEquals(AddressMode.STATIC, original.mode());
		assertEquals(Optional.of(ip("192.168.1.50")), original.staticAddress());
		assertEquals(before.address(), original.reserved());
		assertTrue(engine.commitReconfigure(plan).applied());
		NetworkDeviceInfo now = info(host);
		assertEquals(NetworkRole.ROUTER, now.role());
		assertEquals(AddressMode.AUTOMATIC, now.mode());
		assertTrue(engine.lanGroup(g0(host)).orElseThrow().subnet().isPresent(), "a new router gets an automatic subnet");
		assertTrue(engine.findByAddress(ip("192.168.1.50")).isEmpty(), "the old reservation is released");
		List<NetworkEvent> events = engine.drainEvents();
		int gone = events.indexOf(new NetworkEvent.DeviceUnregistered(host, NetworkRole.ENDPOINT));
		int back = events.indexOf(new NetworkEvent.DeviceRegistered(host, NetworkRole.ROUTER));
		assertTrue(gone >= 0 && back > gone, "old role ends, new role begins: " + events);
		assertRestorable();
	}

	@Test
	void aRouterBecomingAnEndpointQuarantinesItsGroups() {
		DeviceId router = router(1);
		DeviceId host = endpoint(2);
		plug(host, router);
		LanGroupRef group = g0(router);
		dev.nextech.api.network.Ipv4Subnet subnet = engine.lanGroup(group).orElseThrow().subnet().orElseThrow();
		ReconfigurePlan plan = engine.planReconfigure(router, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired()));
		assertEquals(List.of(new QuarantinedSetting(router, QuarantinedSetting.Scope.LAN_GROUP, 0,
				new NetworkSnapshot.GroupEntry(0, LanGroupMode.SUBNET, Optional.of(subnet), true))), plan.quarantine());
		assertTrue(engine.commitReconfigure(plan).applied());
		assertEquals(NetworkRole.ENDPOINT, info(router).role());
		assertTrue(info(router).lanGroups().isEmpty());
		assertTrue(addr(host).isEmpty(), "no gateway any more");
		assertTrue(engine.sameNetwork(host, router), "port 0 and its cable are kept");
		assertRestorable();
	}

	// ------------------------------------------------------------------ handlers, staleness, repetition

	@Test
	void aCommitRemovesTheDeviceHandlers() {
		DeviceId host = endpoint(1);
		assertEquals(OK, engine.listen(host, CHANNEL, message -> {
		}));
		assertEquals(1, engine.handlerCount(host));
		assertTrue(reconfigure(host, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wired())).applied());
		assertEquals(0, engine.handlerCount(host));
	}

	@Test
	void anOutdatedPlanIsRefusedAndChangesNothing() {
		DeviceId router = router(1);
		DeviceId host = add(2, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wired()));
		ReconfigurePlan plan = engine.planReconfigure(host, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired()));
		assertTrue(plan.quarantine().isEmpty());
		assertEquals(OK, engine.connect(port(host, 1), port(router, 0))); // now the plan would drop a cable it did not list
		NetworkSnapshot before = engine.snapshot();
		assertEquals(ReconfigureResult.Status.STALE_PLAN, engine.commitReconfigure(plan).status());
		assertEquals(before, engine.snapshot());
		NetworkEngine other = new NetworkEngine();
		assertEquals(OK, other.register(host, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wired())));
		ReconfigurePlan foreign = other.planReconfigure(host, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired()));
		assertEquals(ReconfigureResult.Status.STALE_PLAN, engine.commitReconfigure(foreign).status(), "a plan of another engine");
		assertEquals(before, engine.snapshot());
	}

	@Test
	void repeatingAReconfigurationChangesNothingMore() {
		DeviceId router = router(1);
		DeviceId host = add(2, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wired()));
		assertEquals(OK, engine.connect(port(host, 1), port(router, 0)));
		ReconfigurePlan first = engine.planReconfigure(host, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired()));
		assertEquals(1, first.quarantine().size());
		assertTrue(engine.commitReconfigure(first).applied());
		NetworkSnapshot after = engine.snapshot();
		assertEquals(ReconfigureResult.Status.STALE_PLAN, engine.commitReconfigure(first).status(), "a used plan does nothing");
		assertEquals(after, engine.snapshot());
		ReconfigurePlan again = engine.planReconfigure(host, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired()));
		assertEquals(ReconfigurePlan.Status.UNCHANGED, again.status(), "the same declaration again: nothing to set aside");
		ReconfigurePlan back = engine.planReconfigure(host, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wired()));
		assertTrue(back.quarantine().isEmpty(), "the cable was set aside once and is not set aside again");
	}

	// ------------------------------------------------------------------ failure injection

	/** One reconfiguration scenario: builds the engine state and returns the plan's declaration. */
	record Scenario(String name, Supplier<Change> setup) {
	}

	record Change(DeviceId device, NetworkRole role, List<InterfaceSpec> specs) {
	}

	List<Scenario> scenarios() {
		List<Scenario> list = new ArrayList<>();
		list.add(new Scenario("bridge drops a port with a cable", () -> {
			DeviceId router = router(1);
			DeviceId bridge = add(2, NetworkRole.BRIDGE, wiredPorts(3, 0));
			DeviceId a = endpoint(3);
			assertEquals(OK, engine.connect(port(bridge, 0), port(router, 0)));
			assertEquals(OK, engine.connect(port(a, 0), port(bridge, 2)));
			assertEquals(OK, engine.listen(a, CHANNEL, m -> {
			}));
			return new Change(bridge, NetworkRole.BRIDGE, List.of(InterfaceSpec.wired(), InterfaceSpec.accessPoint()));
		}));
		list.add(new Scenario("router drops a LAN group with claimants", () -> {
			DeviceId router = add(1, NetworkRole.ROUTER, List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(1), InterfaceSpec.wired(2)));
			assertEquals(OK, engine.setLanGroupSubnet(new LanGroupRef(router, 1), net("10.7.0.0/24")));
			DeviceId a = endpoint(2);
			DeviceId b = endpoint(3);
			assertEquals(OK, engine.connect(port(a, 0), port(router, 1)));
			assertEquals(OK, engine.connect(port(b, 0), port(router, 0)));
			assertTrue(addr(a).isPresent());
			return new Change(router, NetworkRole.ROUTER, List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(3)));
		}));
		list.add(new Scenario("endpoint with a reservation becomes a router", () -> {
			DeviceId router = router(1);
			DeviceId host = add(2, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wired()));
			assertEquals(OK, engine.connect(port(host, 0), port(router, 0)));
			assertEquals(OK, engine.listen(host, CHANNEL, m -> {
			}));
			assertTrue(addr(host).isPresent());
			return new Change(host, NetworkRole.ROUTER, List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(1)));
		}));
		list.add(new Scenario("router with claimants becomes an endpoint", () -> {
			DeviceId router = router(1);
			DeviceId a = endpoint(2);
			DeviceId b = endpoint(3);
			plug(a, router);
			plug(b, router);
			return new Change(router, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired()));
		}));
		list.add(new Scenario("access point with associations drops its radio", () -> {
			DeviceId router = router(1);
			DeviceId ap = add(2, NetworkRole.BRIDGE, List.of(InterfaceSpec.wired(), InterfaceSpec.accessPoint()));
			DeviceId c1 = add(3, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wirelessClient()));
			DeviceId c2 = add(4, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wirelessClient()));
			assertEquals(OK, engine.connect(port(ap, 0), port(router, 0)));
			assertEquals(OK, engine.setWirelessNetwork(port(ap, 1), WirelessNetworkConfig.open("w")));
			assertEquals(OK, engine.associate(port(c1, 0), port(ap, 1), null));
			assertEquals(OK, engine.associate(port(c2, 0), port(ap, 1), null));
			return new Change(ap, NetworkRole.BRIDGE, List.of(InterfaceSpec.wired(), InterfaceSpec.wired()));
		}));
		return list;
	}

	List<NetworkDeviceInfo> allInfo() {
		return engine.deviceIds().stream().map(this::info).toList();
	}

	List<Integer> allHandlers() {
		return engine.deviceIds().stream().map(engine::handlerCount).toList();
	}

	/** Thrown by the fault hook; an {@link Error} is rolled back too, then rethrown. */
	static final class InjectedError extends Error {
		InjectedError(String message) {
			super(message);
		}
	}

	/** Everything a failed commit must leave exactly as it was. */
	record EngineState(NetworkSnapshot snapshot, List<NetworkDeviceInfo> infos, List<NetworkInfo> networks, List<Integer> handlers,
			long changes, int subnetCursor) {
	}

	EngineState state() {
		return new EngineState(engine.snapshot(), allInfo(), engine.networks(), allHandlers(), engine.changeCount(), engine.subnetCursorForTest());
	}

	/** Counts the fault-hook calls of a successful commit of the scenario's change. */
	int faultPoints(Scenario scenario) {
		engine = new NetworkEngine();
		Change change = scenario.setup().get();
		int[] calls = {0};
		engine.setReconfigureFaultsForTest(step -> calls[0]++);
		assertTrue(engine.commitReconfigure(engine.planReconfigure(change.device(), change.role(), change.specs())).applied(), scenario.name());
		return calls[0];
	}

	/**
	 * Fails the commit at fault-hook call {@code failAt} (1-based), or in {@code onApplied} when
	 * {@code failAt} is past the last call, and checks that nothing changed.
	 */
	void failAndCheck(Scenario scenario, int failAt, int points, boolean error) {
		engine = new NetworkEngine();
		Change change = scenario.setup().get();
		engine.drainEvents();
		EngineState before = state();
		int[] calls = {0};
		String where = scenario.name() + ", fault point " + failAt + " of " + (points + 1) + (error ? " (Error)" : "");
		engine.setReconfigureFaultsForTest(step -> {
			if (++calls[0] == failAt) {
				if (error) {
					throw new InjectedError("injected at step " + step);
				}
				throw new IllegalStateException("injected at step " + step);
			}
		});
		Runnable onApplied = () -> {
			if (failAt > points) {
				throw new IllegalStateException("injected in onApplied");
			}
		};
		ReconfigurePlan plan = engine.planReconfigure(change.device(), change.role(), change.specs());
		assertEquals(ReconfigurePlan.Status.CHANGE, plan.status(), where);
		if (error) {
			assertThrows(InjectedError.class, () -> engine.commitReconfigure(plan, onApplied), where);
		} else {
			ReconfigureResult result = engine.commitReconfigure(plan, onApplied);
			assertEquals(ReconfigureResult.Status.FAILED, result.status(), where);
			assertTrue(result.failure().orElseThrow().contains("injected"), where);
		}
		engine.verify();
		EngineState after = state();
		assertEquals(before.snapshot(), after.snapshot(), "configuration: " + where);
		assertEquals(before.infos(), after.infos(), "devices, addresses and links: " + where);
		assertEquals(before.networks(), after.networks(), "networks: " + where);
		assertEquals(before.handlers(), after.handlers(), "handlers: " + where);
		assertEquals(before.changes(), after.changes(), "change counter (the world save must see no change): " + where);
		assertEquals(before.subnetCursor(), after.subnetCursor(), "subnet allocator position: " + where);
		assertEquals(List.of(), engine.drainEvents(), "nothing published: " + where);
		// The engine is still fully usable: the same change now succeeds.
		engine.setReconfigureFaultsForTest(step -> {
		});
		ReconfigurePlan retry = engine.planReconfigure(change.device(), change.role(), change.specs());
		assertEquals(plan.quarantine(), retry.quarantine(), where);
		assertTrue(engine.commitReconfigure(retry).applied(), where);
		engine.verify();
		assertRestorable();
	}

	@Test
	void aFailureAtAnyChangeLeavesEverythingAsBefore() {
		int cases = 0;
		for (Scenario scenario : scenarios()) {
			int points = faultPoints(scenario);
			assertTrue(points >= NetworkEngine.STEP_APPLIED, scenario.name() + ": " + points + " fault points");
			for (int failAt = 1; failAt <= points + 1; failAt++) { // + 1: the onApplied callback
				failAndCheck(scenario, failAt, points, false);
				cases++;
			}
		}
		assertTrue(cases > 50, "fault points exercised: " + cases);
	}

	@Test
	void anErrorIsRolledBackAndRethrown() {
		for (Scenario scenario : scenarios()) {
			int points = faultPoints(scenario);
			for (int failAt : new int[] {1, (points + 1) / 2, points}) {
				failAndCheck(scenario, failAt, points, true);
			}
		}
	}

	@Test
	void aFailedChangeThenGoingOfflinePublishesExactlyWhatGoingOfflinePublishes() {
		for (Scenario scenario : scenarios()) {
			int points = faultPoints(scenario);
			engine = new NetworkEngine();
			Change change = scenario.setup().get();
			engine.drainEvents();
			int[] calls = {0};
			engine.setReconfigureFaultsForTest(step -> {
				if (++calls[0] == (points + 1) / 2) {
					throw new IllegalStateException("injected");
				}
			});
			assertEquals(ReconfigureResult.Status.FAILED,
					engine.commitReconfigure(engine.planReconfigure(change.device(), change.role(), change.specs())).status());
			engine.setOnline(change.device(), false); // what failing closed does next
			List<NetworkEvent> failed = engine.drainEvents();

			engine = new NetworkEngine();
			Change control = scenario.setup().get();
			engine.drainEvents();
			engine.setOnline(control.device(), false);
			assertEquals(engine.drainEvents(), failed, scenario.name() + ": the attempt adds nothing to the offline transition");
		}
	}

	// ------------------------------------------------------------------ randomized

	@Test
	void randomReconfigurationsKeepTheEngineConsistentAndDeterministic() {
		List<NetworkSnapshot> first = randomRun(new Random(51));
		List<NetworkSnapshot> second = randomRun(new Random(51));
		assertEquals(first, second, "same seed, same results");
	}

	private List<NetworkSnapshot> randomRun(Random random) {
		engine = new NetworkEngine();
		List<NetworkSnapshot> results = new ArrayList<>();
		List<DeviceId> ids = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			ids.add(router(100 + i));
		}
		for (int i = 0; i < 6; i++) {
			ids.add(add(200 + i, NetworkRole.BRIDGE, randomSpecs(random, NetworkRole.BRIDGE)));
		}
		for (int i = 0; i < 20; i++) {
			ids.add(add(300 + i, NetworkRole.ENDPOINT, randomSpecs(random, NetworkRole.ENDPOINT)));
		}
		for (int round = 0; round < 300; round++) {
			DeviceId a = ids.get(random.nextInt(ids.size()));
			DeviceId b = ids.get(random.nextInt(ids.size()));
			int action = random.nextInt(4);
			if (action < 2) {
				engine.connect(port(a, random.nextInt(info(a).interfaces().size())), port(b, random.nextInt(info(b).interfaces().size())));
			} else if (action == 2) {
				engine.setOnline(a, random.nextBoolean());
			} else {
				NetworkRole role = NetworkRole.values()[random.nextInt(3)];
				ReconfigurePlan plan = engine.planReconfigure(a, role, randomSpecs(random, role));
				if (plan.status() == ReconfigurePlan.Status.CHANGE) {
					assertTrue(engine.commitReconfigure(plan).applied());
				}
			}
			engine.verify();
			if (round % 50 == 0) {
				assertRestorable();
				results.add(engine.snapshot());
			}
		}
		results.add(engine.snapshot());
		assertNotEquals(0, results.size());
		return results;
	}

	private static List<InterfaceSpec> randomSpecs(Random random, NetworkRole role) {
		int count = 1 + random.nextInt(4);
		List<InterfaceSpec> specs = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			int group = role == NetworkRole.ROUTER ? random.nextInt(3) : 0;
			specs.add(switch (random.nextInt(3)) {
				case 0 -> InterfaceSpec.wired(group);
				case 1 -> InterfaceSpec.accessPoint(group);
				default -> role == NetworkRole.ROUTER ? InterfaceSpec.wired(group) : InterfaceSpec.wirelessClient();
			});
		}
		return specs;
	}
}
