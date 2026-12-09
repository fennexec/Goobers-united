package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.AccessAction;
import dev.nextech.api.network.AccessList;
import dev.nextech.api.network.AccessRule;
import dev.nextech.api.network.AccessSelector;
import dev.nextech.api.network.DeliveryOutcome;
import dev.nextech.api.network.DeliveryResult;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Message;
import dev.nextech.api.network.MessageFault;
import dev.nextech.api.network.MessageLimits;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.MessageTickReport;
import dev.nextech.api.network.MessageView;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkLimits;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.SendReceipt;
import dev.nextech.api.network.SendResult;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static dev.nextech.api.network.NetworkConfigResult.OK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkMessagingTest extends NetworkFixture {
	static final NamespacedId PING = NamespacedId.of("test", "ping");
	static final NamespacedId OTHER = NamespacedId.of("test", "other");
	static final MessagePayload HELLO = MessagePayload.ofUtf8("hello");

	/** Messages received, per device. */
	final Map<DeviceId, List<Message>> inbox = new HashMap<>();
	/** Final results reported to callbacks, by message id. */
	final Map<Long, List<DeliveryResult>> callbacks = new HashMap<>();

	/** LAN ports 0–3 in group 0 (automatic subnet); uplink k (0–5) is port 4 + k in transit group 1 + k. */
	DeviceId backbone(int n) {
		List<InterfaceSpec> specs = new ArrayList<>(wiredPorts(4, 0));
		for (int k = 0; k < 6; k++) {
			specs.add(InterfaceSpec.wired(1 + k));
		}
		return add(n, NetworkRole.ROUTER, specs);
	}

	void link(DeviceId a, int ka, DeviceId b, int kb) {
		assertEquals(OK, engine.connect(port(a, 4 + ka), port(b, 4 + kb)));
	}

	/** An endpoint plugged into a hub that records its messages on {@link #PING}. */
	DeviceId host(int n, DeviceId hub) {
		DeviceId d = endpoint(n);
		plug(d, hub);
		listen(d, PING);
		return d;
	}

	void listen(DeviceId device, NamespacedId channel) {
		assertEquals(OK, engine.listen(device, channel, m -> inbox.computeIfAbsent(device, k -> new ArrayList<>()).add(m)));
	}

	List<Message> received(DeviceId device) {
		return inbox.getOrDefault(device, List.of());
	}

	SendReceipt send(DeviceId from, DeviceId to) {
		return engine.send(from, to, PING, HELLO, this::record);
	}

	SendReceipt send(DeviceId from, Ipv4Address to) {
		return engine.send(from, to, PING, HELLO, this::record);
	}

	void record(long id, DeliveryResult result) {
		callbacks.computeIfAbsent(id, k -> new ArrayList<>()).add(result);
	}

	long accepted(SendReceipt receipt) {
		assertEquals(SendResult.ACCEPTED, receipt.result());
		return receipt.messageId();
	}

	/** Runs one tick and returns the result of each message it finished, checking callbacks agree. */
	List<DeliveryResult> tick() {
		MessageTickReport report = engine.tick();
		List<DeliveryResult> results = new ArrayList<>();
		for (DeliveryOutcome outcome : report.outcomes()) {
			results.add(outcome.result());
			List<DeliveryResult> called = callbacks.get(outcome.messageId());
			if (called != null) {
				assertEquals(List.of(outcome.result()), called, "exactly one callback with the final result");
			}
		}
		assertEquals(engine.queuedMessages(), report.queued());
		return results;
	}

	DeliveryResult deliverOne(SendReceipt receipt) {
		long id = accepted(receipt);
		MessageTickReport report = engine.tick();
		assertEquals(1, report.outcomes().size());
		assertEquals(id, report.outcomes().getFirst().messageId());
		return report.outcomes().getFirst().result();
	}

	// ------------------------------------------------------------ delivery paths

	@Test
	void directDeliveryWithinANetwork() {
		DeviceId r = backbone(1);
		DeviceId a = host(10, r);
		DeviceId b = host(11, r);
		SendReceipt receipt = send(a, b);
		assertEquals(new SendReceipt(1, SendResult.ACCEPTED), receipt);
		assertEquals(1, engine.queuedMessages());
		assertTrue(received(b).isEmpty(), "nothing is delivered before the network tick");
		MessageTickReport report = engine.tick();
		assertEquals(1, report.tick());
		assertEquals(List.of(new DeliveryOutcome(1, a, b, PING, DeliveryResult.DELIVERED)), report.outcomes());
		assertEquals(0, report.queued());
		assertEquals(List.of(new Message(1, a, ip("192.168.1.2"), b, ip("192.168.1.3"), PING, HELLO, 0)), received(b));
		assertEquals(List.of(DeliveryResult.DELIVERED), callbacks.get(1L));
		assertEquals(List.of(), tick(), "nothing left");
		assertEquals(DeliveryResult.DELIVERED, deliverOne(send(a, a)), "a device may message itself");
	}

	@Test
	void directDeliveryInAnUnmanagedNetworkByStaticAddress() {
		DeviceId sw = bridge(1);
		DeviceId a = host(10, sw);
		DeviceId b = host(11, sw);
		assertEquals(OK, engine.setStatic(a, ip("10.9.0.1")));
		assertEquals(OK, engine.setStatic(b, ip("10.9.0.2")));
		assertEquals(DeliveryResult.DELIVERED, deliverOne(send(a, ip("10.9.0.2"))));
		assertEquals(DeliveryResult.DELIVERED, deliverOne(send(b, a)));
		assertEquals(SendResult.ADDRESS_UNMANAGED, send(a, ip("10.9.0.3")).result(), "nobody uses it, and no router owns it");
	}

	@Test
	void deliveryAcrossOneRouter() {
		List<InterfaceSpec> specs = new ArrayList<>(wiredPorts(2, 0));
		specs.addAll(wiredPorts(2, 1));
		DeviceId r = add(1, NetworkRole.ROUTER, specs);
		assertEquals(OK, engine.setLanGroupAutomatic(g(r, 1)));
		DeviceId a = endpoint(10);
		DeviceId b = endpoint(11);
		engine.connect(port(a, 0), port(r, 0));
		engine.connect(port(b, 0), port(r, 2));
		listen(b, PING);
		assertFalse(engine.sameNetwork(a, b));
		assertEquals(DeliveryResult.DELIVERED, deliverOne(send(a, b)));
		assertEquals(DeliveryResult.DELIVERED, deliverOne(send(a, addr(b).orElseThrow())));
		assertEquals(2, received(b).size());
	}

	static dev.nextech.api.network.LanGroupRef g(DeviceId router, int group) {
		return new dev.nextech.api.network.LanGroupRef(router, group);
	}

	/** A chain of routers, each with one listening host; returns the hosts. */
	List<DeviceId> chain(List<DeviceId> routers, int first, int count) {
		List<DeviceId> hosts = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			DeviceId r = backbone(first + i);
			if (!routers.isEmpty()) {
				link(routers.getLast(), 1, r, 0);
			}
			routers.add(r);
			hosts.add(host(1000 + first + i, r));
		}
		return hosts;
	}

	@Test
	void deliveryAcrossMultipleRouters() {
		List<DeviceId> routers = new ArrayList<>();
		List<DeviceId> hosts = chain(routers, 1, 5);
		DeviceId a = hosts.getFirst();
		DeviceId e = hosts.getLast();
		assertEquals(5, engine.route(a, e).routerCount());
		assertEquals(DeliveryResult.DELIVERED, deliverOne(send(a, e)));
		assertEquals(DeliveryResult.DELIVERED, deliverOne(send(e, addr(a).orElseThrow())));
		Message m = received(a).getFirst();
		assertEquals(e, m.source());
		assertEquals(addr(e).orElseThrow(), m.sourceAddress());
	}

	@Test
	void routesLongerThanTheLimitAreRefused() {
		List<DeviceId> routers = new ArrayList<>();
		List<DeviceId> hosts = chain(routers, 1, 33);
		assertEquals(SendResult.ACCEPTED, send(hosts.getFirst(), hosts.get(31)).result());
		assertEquals(SendResult.HOP_LIMIT_EXCEEDED, send(hosts.getFirst(), hosts.get(32)).result());
	}

	// ------------------------------------------------------------ addresses and ownership

	@Test
	void sendingByAddressResolvesTheDeviceUsingIt() {
		DeviceId r = backbone(1);
		DeviceId a = host(10, r);
		DeviceId b = host(11, r);
		assertEquals(ip("192.168.1.3"), addr(b).orElseThrow());
		assertEquals(DeliveryResult.DELIVERED, deliverOne(send(a, ip("192.168.1.3"))));
		assertEquals(b, received(b).getFirst().destination());
		assertEquals(SendResult.NOT_AN_ENDPOINT, send(a, ip("192.168.1.1")).result(), "the router's own address");
		assertEquals(SendResult.INVALID_ADDRESS, send(a, ip("192.168.1.0")).result(), "network address");
		assertEquals(SendResult.INVALID_ADDRESS, send(a, ip("192.168.1.255")).result(), "broadcast address");
		for (String invalid : List.of("0.0.0.0", "127.0.0.1", "224.0.0.1", "255.255.255.255")) {
			assertEquals(SendResult.INVALID_ADDRESS, send(a, ip(invalid)).result(), invalid);
		}
		assertEquals(SendResult.ADDRESS_NOT_ASSIGNED, send(a, ip("192.168.1.77")).result(), "a subnet is not a device");
		assertEquals(SendResult.ADDRESS_UNMANAGED, send(a, ip("8.8.8.8")).result());
		assertEquals(SendResult.ADDRESS_UNMANAGED, send(a, ip("192.168.2.5")).result(), "no router has that subnet");
	}

	@Test
	void theDestinationMustOwnTheAddress() {
		DeviceId r1 = backbone(1);
		DeviceId r2 = backbone(2);
		link(r1, 0, r2, 0);
		DeviceId a = host(10, r1);
		DeviceId b = host(11, r1);
		Ipv4Address old = addr(b).orElseThrow();
		// Offline: still reserved, but not reachable.
		engine.setOnline(b, false);
		assertEquals(SendResult.DESTINATION_UNAVAILABLE, send(a, old).result());
		engine.setOnline(b, true);
		// Unplugged: the reservation stays, but nobody uses the address.
		unplug(b);
		assertEquals(Optional.of(b), engine.findByAddress(old), "still reserved");
		assertEquals(SendResult.ADDRESS_NOT_ASSIGNED, send(a, old).result());
		assertEquals(SendResult.DESTINATION_NO_ADDRESS, send(a, b).result());
		// Moved to another router: the new address works, the old one does not.
		plug(b, r2);
		Ipv4Address now = addr(b).orElseThrow();
		assertEquals(SendResult.ADDRESS_NOT_ASSIGNED, send(a, old).result());
		assertEquals(DeliveryResult.DELIVERED, deliverOne(send(a, now)));
	}

	@Test
	void aMessageSentByAddressFollowsTheDeviceNotTheAddress() {
		DeviceId r = backbone(1);
		DeviceId a = host(10, r);
		DeviceId b = host(11, r);
		Ipv4Address old = addr(b).orElseThrow();
		long toOld = accepted(send(a, old));
		long toB = accepted(send(a, b));
		assertEquals(OK, engine.setStatic(b, ip("192.168.1.50")));
		DeviceId c = host(12, r);
		assertEquals(old, addr(c).orElseThrow(), "the address went to someone else");
		MessageTickReport report = engine.tick();
		assertEquals(List.of(new DeliveryOutcome(toOld, a, b, PING, DeliveryResult.ADDRESS_CHANGED),
				new DeliveryOutcome(toB, a, b, PING, DeliveryResult.DELIVERED)), report.outcomes());
		assertTrue(received(c).isEmpty(), "never delivered to the new holder");
		assertEquals(List.of(old), received(b).stream().map(Message::destinationAddress).toList(), "addressed as when sent");
	}

	@Test
	void aLocalUnmanagedAddressWinsOverAnyRouterSubnet() {
		DeviceId r = backbone(1);
		DeviceId remote = host(10, r);
		assertEquals(ip("192.168.1.2"), addr(remote).orElseThrow());
		DeviceId sw = bridge(2);
		DeviceId a = host(20, sw);
		DeviceId b = host(21, sw);
		engine.setStatic(a, ip("192.168.1.9"));
		engine.setStatic(b, ip("192.168.1.2"));
		assertEquals(DeliveryResult.DELIVERED, deliverOne(send(a, ip("192.168.1.2"))));
		assertEquals(1, received(b).size());
		assertTrue(received(remote).isEmpty());
		assertEquals(SendResult.ADDRESS_NOT_ASSIGNED, send(a, ip("192.168.1.3")).result(), "not local, and free in the router subnet");
		engine.unregister(b);
		assertEquals(SendResult.UNMANAGED_NETWORK, send(a, ip("192.168.1.2")).result(), "now the remote device, but unreachable from here");
	}

	// ------------------------------------------------------------ availability

	@Test
	void offlineAndDisabledEndsAreRefusedAndRechecked() {
		DeviceId r = backbone(1);
		DeviceId a = host(10, r);
		DeviceId b = host(11, r);
		engine.setOnline(a, false);
		assertEquals(SendResult.SOURCE_UNAVAILABLE, send(a, b).result());
		engine.setOnline(a, true);
		engine.setEnabled(b, false);
		assertEquals(SendResult.DESTINATION_UNAVAILABLE, send(a, b).result());
		engine.setEnabled(b, true);

		accepted(send(a, b));
		engine.setOnline(b, false);
		assertEquals(List.of(DeliveryResult.DESTINATION_UNAVAILABLE), tick());
		engine.setOnline(b, true);
		accepted(send(a, b));
		engine.setEnabled(a, false);
		assertEquals(List.of(DeliveryResult.SOURCE_UNAVAILABLE), tick());
		engine.setEnabled(a, true);
		accepted(send(a, b));
		engine.setOnline(b, false);
		engine.setOnline(b, true);
		assertEquals(List.of(DeliveryResult.DELIVERED), tick(), "back before the tick");

		accepted(send(a, b));
		accepted(send(b, a));
		engine.unregister(b);
		assertEquals(List.of(DeliveryResult.DESTINATION_NOT_FOUND, DeliveryResult.SOURCE_NOT_FOUND), tick(), "unregistered ends");
		assertEquals(SendResult.SOURCE_NOT_FOUND, send(id(999), a).result());
		assertEquals(SendResult.DESTINATION_NOT_FOUND, send(a, id(999)).result());
		assertEquals(SendResult.NOT_AN_ENDPOINT, send(r, a).result());
		assertEquals(SendResult.NOT_AN_ENDPOINT, send(a, r).result());
		DeviceId loose = endpoint(12);
		assertEquals(SendResult.SOURCE_NO_ADDRESS, send(loose, a).result());
		assertEquals(SendResult.DESTINATION_NO_ADDRESS, send(a, loose).result());
	}

	@Test
	void unreachableDestinations() {
		DeviceId r1 = backbone(1);
		DeviceId r2 = backbone(2);
		DeviceId a = host(10, r1);
		DeviceId b = host(11, r2);
		assertEquals(SendResult.NO_ROUTE, send(a, b).result());
		assertEquals(SendResult.NO_ROUTE, send(a, addr(b).orElseThrow()).result());
		DeviceId sw = bridge(3);
		DeviceId u = host(12, sw);
		engine.setStatic(u, ip("10.1.1.1"));
		assertEquals(SendResult.UNMANAGED_NETWORK, send(a, u).result());
		assertEquals(SendResult.UNMANAGED_NETWORK, send(u, a).result());
		assertEquals(SendResult.ADDRESS_UNMANAGED, send(a, ip("10.1.1.1")).result(), "unmanaged addresses are not reachable from outside");
	}

	@Test
	void routesBrokenBeforeDeliveryFail() {
		List<DeviceId> routers = new ArrayList<>();
		List<DeviceId> hosts = chain(routers, 1, 3);
		DeviceId a = hosts.get(0);
		DeviceId c = hosts.get(2);
		accepted(send(a, c));
		engine.disconnect(port(routers.get(1), 4));
		assertEquals(List.of(DeliveryResult.NO_ROUTE), tick());
		link(routers.get(0), 1, routers.get(1), 0);
		accepted(send(a, c));
		engine.setOnline(routers.get(1), false);
		assertEquals(List.of(DeliveryResult.NO_ROUTE), tick(), "router went offline");
		engine.setOnline(routers.get(1), true);
		accepted(send(a, c));
		engine.setOnline(routers.get(1), false);
		DeviceId bypass = backbone(9);
		link(routers.get(0), 2, bypass, 0);
		link(bypass, 1, routers.get(2), 2);
		assertEquals(List.of(DeliveryResult.DELIVERED), tick(), "an alternative path appeared before delivery");
		engine.setOnline(routers.get(1), true);
		accepted(send(a, c));
		unplug(c);
		assertEquals(List.of(DeliveryResult.DESTINATION_NO_ADDRESS), tick());
	}

	@Test
	void disabledInterfacesBreakDelivery() {
		List<DeviceId> routers = new ArrayList<>();
		List<DeviceId> hosts = chain(routers, 1, 2);
		DeviceId a = hosts.get(0);
		DeviceId b = hosts.get(1);
		accepted(send(a, b));
		engine.setInterfaceEnabled(port(routers.get(1), 4), false);
		assertEquals(List.of(DeliveryResult.NO_ROUTE), tick(), "router uplink disabled");
		assertEquals(SendResult.NO_ROUTE, send(a, b).result());
		engine.setInterfaceEnabled(port(routers.get(1), 4), true);
		accepted(send(a, b));
		accepted(send(a, addr(b).orElseThrow()));
		engine.setInterfaceEnabled(port(b, 0), false);
		assertEquals(List.of(DeliveryResult.DESTINATION_NO_ADDRESS, DeliveryResult.ADDRESS_CHANGED), tick(), "host interface disabled");
		assertEquals(SendResult.DESTINATION_NO_ADDRESS, send(a, b).result());
		engine.setInterfaceEnabled(port(b, 0), true);
		assertEquals(DeliveryResult.DELIVERED, deliverOne(send(a, b)));
	}

	// ------------------------------------------------------------ handlers

	@Test
	void missingHandlersAndHandlerRegistration() {
		DeviceId r = backbone(1);
		DeviceId a = host(10, r);
		DeviceId b = host(11, r);
		assertEquals(DeliveryResult.NO_HANDLER, deliverOne(engine.send(a, b, OTHER, HELLO)));
		assertEquals(NetworkConfigResult.CHANNEL_IN_USE, engine.listen(b, PING, m -> { }));
		assertEquals(NetworkConfigResult.WRONG_ROLE, engine.listen(r, PING, m -> { }));
		assertEquals(NetworkConfigResult.UNKNOWN_DEVICE, engine.listen(id(999), PING, m -> { }));
		assertEquals(OK, engine.unlisten(b, PING));
		assertEquals(NetworkConfigResult.NOT_LISTENING, engine.unlisten(b, PING));
		assertEquals(NetworkConfigResult.UNKNOWN_DEVICE, engine.unlisten(id(999), PING));
		assertEquals(DeliveryResult.NO_HANDLER, deliverOne(send(a, b)));
		for (int i = 0; i < NetworkLimits.MAX_HANDLERS_PER_DEVICE; i++) {
			assertEquals(OK, engine.listen(b, NamespacedId.of("test", "c" + i), m -> { }));
		}
		assertEquals(NetworkConfigResult.LIMIT_REACHED, engine.listen(b, PING, m -> { }));
		engine.unregister(a);
		assertEquals(OK, engine.register(a, NetworkRole.ENDPOINT));
		engine.setOnline(a, true);
		plug(a, r);
		assertEquals(DeliveryResult.NO_HANDLER, deliverOne(send(b, a)), "handlers do not survive unregistering");
	}

	@Test
	void handlerExceptionsAreContained() {
		DeviceId r = backbone(1);
		DeviceId a = host(10, r);
		DeviceId b = host(11, r);
		engine.listen(b, OTHER, m -> {
			throw new IllegalArgumentException("boom");
		});
		long bad = accepted(engine.send(a, b, OTHER, HELLO, this::record));
		accepted(send(a, b));
		long badCallback = accepted(engine.send(a, b, PING, HELLO, (id, result) -> {
			throw new IllegalStateException("callback");
		}));
		MessageTickReport report = engine.tick();
		assertEquals(List.of(DeliveryResult.HANDLER_FAILED, DeliveryResult.DELIVERED, DeliveryResult.DELIVERED),
				report.outcomes().stream().map(DeliveryOutcome::result).toList(), "the tick goes on");
		assertEquals(List.of(new MessageFault(bad, MessageFault.Kind.HANDLER, b, Optional.empty(), "java.lang.IllegalArgumentException"),
				new MessageFault(badCallback, MessageFault.Kind.CALLBACK, a, Optional.empty(), "java.lang.IllegalStateException")), report.faults());
		assertEquals(List.of(DeliveryResult.HANDLER_FAILED), callbacks.get(bad));
		assertTrue(engine.tick().faults().isEmpty(), "faults are reported once");

		// A handler that re-enters the tick fails; the engine is unharmed.
		engine.listen(b, NamespacedId.of("test", "reenter"), m -> engine.tick());
		assertEquals(DeliveryResult.HANDLER_FAILED, deliverOne(engine.send(a, b, NamespacedId.of("test", "reenter"), HELLO)));

		// Faults are bounded per report.
		for (int i = 0; i < 40; i++) {
			accepted(engine.send(a, b, OTHER, HELLO));
			accepted(engine.send(b, b, OTHER, HELLO));
		}
		report = engine.tick();
		assertEquals(80, report.outcomes().size());
		assertEquals(NetworkLimits.MAX_FAULTS_PER_REPORT, report.faults().size());
		assertEquals(80 - NetworkLimits.MAX_FAULTS_PER_REPORT, report.faultsDropped());
	}

	@Test
	void repliesAreDeliveredInALaterTick() {
		DeviceId r = backbone(1);
		DeviceId a = host(10, r);
		DeviceId b = endpoint(11);
		plug(b, r);
		List<String> log = new ArrayList<>();
		engine.listen(b, PING, m -> {
			log.add("b got " + m.id());
			assertEquals(SendResult.ACCEPTED, engine.send(b, m.source(), OTHER, m.payload()).result());
			log.add("b replied");
		});
		engine.listen(a, OTHER, m -> {
			log.add("a got reply " + m.id());
			engine.send(a, b, PING, HELLO);
		});
		accepted(send(a, b));
		assertEquals(List.of(DeliveryResult.DELIVERED), tick(), "the reply is not handled in the same tick");
		assertEquals(List.of("b got 1", "b replied"), log);
		assertEquals(1, engine.queuedMessages());
		assertEquals(List.of(DeliveryResult.DELIVERED), tick());
		assertEquals(List.of(DeliveryResult.DELIVERED), tick());
		assertEquals(List.of("b got 1", "b replied", "a got reply 2", "b got 3", "b replied"), log, "one step of the ping-pong per tick");
	}

	// ------------------------------------------------------------ access control

	@Test
	void destinationAllowAndDenyRules() {
		DeviceId r = backbone(1);
		DeviceId a = host(10, r);
		DeviceId b = host(11, r);
		DeviceId c = host(12, r);
		assertEquals(Optional.of(AccessList.ALLOW_ALL), engine.accessList(c));
		assertEquals(Optional.empty(), engine.accessList(id(999)));
		assertEquals(NetworkConfigResult.UNKNOWN_DEVICE, engine.setAccessList(id(999), AccessList.ALLOW_ALL));
		// Deny one sender.
		AccessList denyA = new AccessList(AccessAction.ALLOW, List.of(AccessRule.from(AccessAction.DENY, AccessSelector.device(a))));
		assertEquals(OK, engine.setAccessList(c, denyA));
		assertEquals(Optional.of(denyA), engine.accessList(c));
		assertEquals(SendResult.ACCESS_DENIED, send(a, c).result());
		assertEquals(SendResult.ACCEPTED, send(b, c).result());
		// Allow list: default deny, one allowed sender.
		engine.setAccessList(c, new AccessList(AccessAction.DENY, List.of(AccessRule.from(AccessAction.ALLOW, AccessSelector.device(a)))));
		assertEquals(SendResult.ACCEPTED, send(a, c).result());
		assertEquals(SendResult.ACCESS_DENIED, send(b, c).result());
		// Deny wins over allow, in either order.
		AccessRule allowA = AccessRule.from(AccessAction.ALLOW, AccessSelector.device(a));
		AccessRule denySubnet = AccessRule.from(AccessAction.DENY, AccessSelector.subnet(net("192.168.1.0/24")));
		for (List<AccessRule> rules : List.of(List.of(allowA, denySubnet), List.of(denySubnet, allowA))) {
			engine.setAccessList(c, new AccessList(AccessAction.ALLOW, rules));
			assertEquals(SendResult.ACCESS_DENIED, send(a, c).result());
		}
		// Channel rules.
		engine.setAccessList(c, new AccessList(AccessAction.ALLOW,
				List.of(new AccessRule(AccessAction.DENY, AccessSelector.ANY, AccessSelector.ANY, Optional.of(OTHER)))));
		assertEquals(SendResult.ACCEPTED, send(a, c).result());
		assertEquals(SendResult.ACCESS_DENIED, engine.send(a, c, OTHER, HELLO).result());
		// Rules changed after sending are applied at delivery.
		engine.setAccessList(c, AccessList.ALLOW_ALL);
		tick();
		accepted(send(a, c));
		engine.setAccessList(c, denyA);
		assertEquals(List.of(DeliveryResult.ACCESS_DENIED), tick());
		engine.setAccessList(c, AccessList.ALLOW_ALL);
		assertEquals(Optional.of(AccessList.ALLOW_ALL), engine.accessList(c));
		engine.unregister(c);
		assertEquals(Optional.empty(), engine.accessList(c));
	}

	@Test
	void routerRulesApplyToMessagesCrossingThem() {
		List<DeviceId> routers = new ArrayList<>();
		List<DeviceId> hosts = chain(routers, 1, 3);
		DeviceId a = hosts.get(0);
		DeviceId c = hosts.get(2);
		DeviceId mid = routers.get(1);
		DeviceId b = hosts.get(1);
		DeviceId b2 = host(2000, mid);
		AccessRule noC = new AccessRule(AccessAction.DENY, AccessSelector.ANY, AccessSelector.device(c), Optional.empty());
		engine.setAccessList(mid, new AccessList(AccessAction.ALLOW, List.of(noC)));
		assertEquals(SendResult.ACCESS_DENIED, send(a, c).result(), "crosses mid");
		assertEquals(SendResult.ACCEPTED, send(a, b).result(), "ends at mid's LAN: mid is on the route, rule does not match");
		assertEquals(SendResult.ACCEPTED, send(b, b2).result(), "direct inside mid's LAN, no router crossed");
		AccessList closed = new AccessList(AccessAction.DENY, List.of());
		engine.setAccessList(mid, closed);
		assertEquals(SendResult.ACCESS_DENIED, send(a, b).result(), "mid forwards nothing");
		assertEquals(SendResult.ACCEPTED, send(b, b2).result(), "router rules never apply inside a LAN");
		// A denying router on the chosen route denies, even if another route exists: routing ignores access rules.
		DeviceId bypass = backbone(9);
		link(routers.get(0), 2, bypass, 0);
		link(bypass, 1, routers.get(2), 2);
		assertEquals(List.of(routers.get(0), mid, routers.get(2)), engine.route(a, c).hops().stream().map(h -> h.router()).toList());
		assertEquals(SendResult.ACCESS_DENIED, send(a, c).result());
		tick();
		// Rules set after sending apply at delivery; the router going away re-routes and re-checks.
		engine.setAccessList(mid, AccessList.ALLOW_ALL);
		accepted(send(a, c));
		engine.setAccessList(bypass, closed);
		engine.setOnline(mid, false);
		assertEquals(List.of(DeliveryResult.ACCESS_DENIED), tick(), "now crossing the closed bypass");
	}

	@Test
	void globalPoliciesSeeNoPayloadAndFailClosed() {
		List<DeviceId> routers = new ArrayList<>();
		List<DeviceId> hosts = chain(routers, 1, 2);
		DeviceId a = hosts.get(0);
		DeviceId b = hosts.get(1);
		List<MessageView> seen = new ArrayList<>();
		NamespacedId first = NamespacedId.of("test", "a_first");
		NamespacedId second = NamespacedId.of("test", "b_second");
		assertEquals(OK, engine.addAccessPolicy(second, view -> {
			seen.add(view);
			return true;
		}));
		assertEquals(OK, engine.addAccessPolicy(first, view -> !view.channel().equals(OTHER)));
		assertEquals(NetworkConfigResult.POLICY_IN_USE, engine.addAccessPolicy(first, view -> true));
		assertEquals(SendResult.ACCESS_DENIED, engine.send(a, b, OTHER, HELLO).result());
		assertTrue(seen.isEmpty(), "the first policy (by id) denied; the second was not asked");
		accepted(send(a, b));
		assertEquals(List.of(new MessageView(a, addr(a).orElseThrow(), b, addr(b).orElseThrow(), PING, HELLO.size(), routers)), seen);
		assertEquals(List.of(DeliveryResult.DELIVERED), tick());
		assertEquals(2, seen.size(), "asked again at delivery");

		NamespacedId broken = NamespacedId.of("test", "broken");
		engine.addAccessPolicy(broken, view -> {
			throw new UnsupportedOperationException();
		});
		assertEquals(SendResult.ACCESS_DENIED, send(a, b).result(), "an exception denies");
		MessageTickReport report = engine.tick();
		assertEquals(List.of(new MessageFault(0, MessageFault.Kind.POLICY, b, Optional.of(broken), "java.lang.UnsupportedOperationException")),
				report.faults(), "send-time faults appear in the next report");
		assertEquals(OK, engine.removeAccessPolicy(broken));
		assertEquals(NetworkConfigResult.UNKNOWN_POLICY, engine.removeAccessPolicy(broken));
		engine.removeAccessPolicy(first);
		engine.removeAccessPolicy(second);
		for (int i = 0; i < NetworkLimits.MAX_ACCESS_POLICIES; i++) {
			assertEquals(OK, engine.addAccessPolicy(NamespacedId.of("test", "p" + i), view -> true));
		}
		assertEquals(NetworkConfigResult.LIMIT_REACHED, engine.addAccessPolicy(first, view -> true));
		assertEquals(SendResult.ACCEPTED, send(a, b).result());
	}

	// ------------------------------------------------------------ limits

	@Test
	void oversizedMessagesAreRefused() {
		DeviceId r = backbone(1);
		DeviceId a = host(10, r);
		DeviceId b = host(11, r);
		assertEquals(SendResult.ACCEPTED, engine.send(a, b, PING, MessagePayload.of(new byte[4096])).result());
		assertEquals(SendResult.MESSAGE_TOO_LARGE, engine.send(a, b, PING, MessagePayload.of(new byte[4097])).result());
		assertEquals(SendResult.MESSAGE_TOO_LARGE, engine.send(a, ip("192.168.1.3"), PING, MessagePayload.of(new byte[65_536])).result());
		engine.setOnline(a, false);
		assertEquals(SendResult.SOURCE_UNAVAILABLE, engine.send(a, b, PING, MessagePayload.of(new byte[4097])).result(), "source checks come first");
		assertThrows(IllegalArgumentException.class, () -> MessagePayload.of(new byte[NetworkLimits.MAX_PAYLOAD_BYTES + 1]));
	}

	@Test
	void queuesAreBounded() {
		engine = new NetworkEngine(1000, 64, new MessageLimits(64, 2, 5, 100, 50));
		DeviceId r = backbone(1);
		DeviceId a = host(10, r);
		DeviceId b = host(11, r);
		DeviceId c = host(12, r);
		accepted(send(a, c));
		accepted(send(a, c));
		assertEquals(SendResult.QUEUE_FULL, send(a, c).result(), "a's outbox holds 2");
		accepted(send(b, c));
		accepted(send(b, c));
		accepted(send(c, a));
		assertEquals(SendResult.QUEUE_FULL, send(c, a).result(), "the engine queue holds 5");
		assertEquals(5, engine.queuedMessages());
		assertEquals(SendResult.DESTINATION_NO_ADDRESS, send(c, endpoint(13)).result(), "other checks come before the queue check");
		assertEquals(5, tick().size());
		accepted(send(a, c));
		accepted(send(a, c));
	}

	@Test
	void messagesExpire() {
		engine = new NetworkEngine(1000, 64, new MessageLimits(64, 64, 64, 1, 2));
		DeviceId r = backbone(1);
		DeviceId a = host(10, r);
		DeviceId b = host(11, r);
		for (int i = 0; i < 5; i++) {
			accepted(send(a, b));
		}
		assertEquals(List.of(DeliveryResult.DELIVERED), tick(), "tick 1: age 1");
		assertEquals(List.of(DeliveryResult.DELIVERED), tick(), "tick 2: age 2");
		assertEquals(List.of(DeliveryResult.EXPIRED), tick(), "tick 3: age 3 > 2");
		assertEquals(List.of(DeliveryResult.EXPIRED), tick());
		assertEquals(List.of(DeliveryResult.EXPIRED), tick());
		assertEquals(5, engine.tickCount());
		assertEquals(2, received(b).size());
		accepted(send(a, b));
		engine.setOnline(b, false);
		assertEquals(List.of(DeliveryResult.DESTINATION_UNAVAILABLE), tick(), "no retry: a failure is final");
		engine.setOnline(b, true);
		assertEquals(List.of(), tick());
		assertEquals(2, received(b).size());
	}

	@Test
	void deliveriesPerTickAreBoundedAndOrderIsDeterministic() {
		engine = new NetworkEngine(1000, 64, new MessageLimits(64, 64, 100, 10, 50));
		List<List<DeliveryOutcome>> runs = new ArrayList<>();
		for (int run = 0; run < 2; run++) {
			if (run == 1) {
				engine = new NetworkEngine(1000, 64, new MessageLimits(64, 64, 100, 10, 50));
				inbox.clear();
			}
			List<DeviceId> routers = new ArrayList<>();
			List<DeviceId> hosts = chain(routers, 1, 4);
			for (int i = 0; i < 25; i++) {
				DeviceId from = hosts.get(i % 4);
				DeviceId to = hosts.get((i * 7 + 1) % 4);
				accepted(engine.send(from, to, PING, MessagePayload.ofUtf8("m" + i)));
			}
			List<DeliveryOutcome> all = new ArrayList<>();
			for (int expected : new int[] {10, 10, 5, 0}) {
				MessageTickReport report = engine.tick();
				assertEquals(expected, report.outcomes().size());
				all.addAll(report.outcomes());
			}
			for (int i = 0; i < all.size(); i++) {
				assertEquals(i + 1, all.get(i).messageId(), "submission order");
			}
			List<String> order = new ArrayList<>();
			for (DeviceId h : hosts) {
				for (Message m : received(h)) {
					order.add(m.id() + ":" + m.payload().asUtf8());
				}
			}
			assertEquals(25, order.size());
			runs.add(all);
		}
		assertEquals(runs.get(0), runs.get(1), "identical runs give identical results");
	}

	@Test
	void invalidLimitsAndArgumentsAreRejected() {
		assertThrows(IllegalArgumentException.class, () -> new MessageLimits(0, 1, 1, 1, 1));
		assertThrows(IllegalArgumentException.class, () -> new MessageLimits(NetworkLimits.MAX_PAYLOAD_BYTES + 1, 1, 1, 1, 1));
		assertThrows(IllegalArgumentException.class, () -> new MessageLimits(1, 2, 1, 1, 1), "outbox larger than queue");
		assertThrows(IllegalArgumentException.class, () -> new MessageLimits(1, 1, 1, 0, 1));
		assertThrows(IllegalArgumentException.class, () -> new MessageLimits(1, 1, 1, 1, NetworkLimits.MAX_EXPIRY_TICKS + 1));
		assertEquals(MessageLimits.DEFAULT, engine.messageLimits());
		DeviceId a = endpoint(1);
		assertThrows(NullPointerException.class, () -> engine.send(a, (DeviceId) null, PING, HELLO));
		assertThrows(NullPointerException.class, () -> engine.send(a, a, null, HELLO));
		assertThrows(NullPointerException.class, () -> engine.send(a, a, PING, null));
		assertThrows(IllegalArgumentException.class,
				() -> new AccessList(AccessAction.ALLOW, java.util.Collections.nCopies(NetworkLimits.MAX_ACCESS_RULES + 1, AccessRule.from(AccessAction.DENY, AccessSelector.ANY))));
		assertEquals(0, engine.queuedMessages(), "nothing queued by rejected calls");
	}
}
