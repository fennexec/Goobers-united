package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.AccessAction;
import dev.nextech.api.network.AccessList;
import dev.nextech.api.network.AccessRule;
import dev.nextech.api.network.AccessSelector;
import dev.nextech.api.network.AddressState;
import dev.nextech.api.network.DeliveryOutcome;
import dev.nextech.api.network.DeliveryResult;
import dev.nextech.api.network.InterfaceInfo;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Ipv4Subnet;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.Message;
import dev.nextech.api.network.MessageFault;
import dev.nextech.api.network.MessageLimits;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.MessageTickReport;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkInfo;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.RouteHop;
import dev.nextech.api.network.RouteInfo;
import dev.nextech.api.network.SendReceipt;
import dev.nextech.api.network.SendResult;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Random topology, access and handler changes with random sends and ticks. An independent model,
 * built only from the engine's public views and {@link ReferenceRoutes}, predicts every send result,
 * every delivery outcome (in order), every callback and the fault counts.
 */
class MessageDeliveryRandomizedTest {
	static final NamespacedId RECORD = NamespacedId.of("test", "record");
	static final NamespacedId ECHO = NamespacedId.of("test", "echo");
	static final NamespacedId THROW = NamespacedId.of("test", "throw");
	static final NamespacedId SILENT = NamespacedId.of("test", "silent");
	static final NamespacedId FILTERED = NamespacedId.of("test", "filtered");
	static final NamespacedId[] CHANNELS = {RECORD, ECHO, THROW, SILENT, FILTERED};
	static final MessageLimits LIMITS = new MessageLimits(48, 3, 24, 4, 3);
	static final int ROUTERS = 6;
	static final int HOSTS = 16;

	record ModelMessage(long id, DeviceId source, DeviceId destination, Ipv4Address address, NamespacedId channel, int size, long sentTick) {
	}

	/** A resolved path, or a failure. */
	record Path(SendResult failure, DeviceId destination, Ipv4Address sourceAddress, Ipv4Address destinationAddress, List<DeviceId> routers) {
		static Path failed(SendResult failure) {
			return new Path(failure, null, null, null, List.of());
		}
	}

	static DeviceId id(int n) {
		return new DeviceId(new UUID(0x4E4554L, n));
	}

	final class Run {
		final NetworkEngine engine = new NetworkEngine(1000, 64, LIMITS);
		final Random random;
		final List<DeviceId> routers = new ArrayList<>();
		final List<DeviceId> hosts = new ArrayList<>();
		final DeviceId sw = id(50);
		final Map<DeviceId, AccessList> lists = new HashMap<>();
		final Set<DeviceId> recording = new HashSet<>();
		final List<ModelMessage> queue = new ArrayList<>();
		final Map<Long, List<DeliveryResult>> callbacks = new HashMap<>();
		final List<String> log = new ArrayList<>();
		final Set<SendResult> sendSeen = EnumSet.noneOf(SendResult.class);
		final Set<DeliveryResult> deliverySeen = EnumSet.noneOf(DeliveryResult.class);
		long tick;
		long nextId = 1;
		int policyFaults;

		Run(long seed) {
			random = new Random(seed);
			for (int i = 0; i < ROUTERS; i++) {
				DeviceId r = id(1 + i);
				List<InterfaceSpec> specs = new ArrayList<>(NetworkFixture.wiredPorts(4, 0));
				for (int k = 0; k < 3; k++) {
					specs.add(InterfaceSpec.wired(1 + k));
				}
				engine.register(r, NetworkRole.ROUTER, specs);
				engine.setOnline(r, true);
				routers.add(r);
			}
			engine.register(sw, NetworkRole.BRIDGE, NetworkFixture.wiredPorts(8, 0));
			engine.setOnline(sw, true);
			for (int i = 0; i < HOSTS; i++) {
				DeviceId h = id(100 + i);
				addHost(h);
				hosts.add(h);
				if (i % 8 == 7) {
					engine.setStatic(h, Ipv4Address.parse("10.0.0." + (1 + i / 8)));
					plugInto(h, sw);
				} else {
					plugInto(h, routers.get(i % ROUTERS));
				}
			}
			engine.addAccessPolicy(NamespacedId.of("test", "policy"), view -> {
				if (view.channel().equals(FILTERED) && view.size() % 7 == 0) {
					throw new IllegalStateException("policy");
				}
				return !(view.channel().equals(FILTERED) && view.size() % 5 == 0);
			});
		}

		void addHost(DeviceId h) {
			engine.register(h, NetworkRole.ENDPOINT);
			engine.setOnline(h, true);
			engine.listen(h, RECORD, m -> log.add("rec " + m.id()));
			engine.listen(h, ECHO, m -> echo(h, m));
			engine.listen(h, THROW, m -> {
				throw new IllegalArgumentException();
			});
			recording.add(h);
		}

		void plugInto(DeviceId host, DeviceId hub) {
			engine.disconnect(new InterfaceRef(host, 0));
			for (InterfaceInfo i : engine.info(hub).orElseThrow().interfaces()) {
				if (i.links().isEmpty() && i.lanGroup() == 0) {
					engine.connect(new InterfaceRef(host, 0), i.ref());
					return;
				}
			}
		}

		// ------------------------------------------------------------ the model

		Path path(DeviceId source, DeviceId destination, Ipv4Address address, boolean sending) {
			Optional<NetworkDeviceInfo> s = engine.info(source);
			if (s.isEmpty() || s.get().role() == NetworkRole.ROUTER) {
				return Path.failed(s.isEmpty() || !sending ? SendResult.SOURCE_NOT_FOUND : SendResult.NOT_AN_ENDPOINT);
			}
			if (!s.get().online() || !s.get().enabled()) {
				return Path.failed(SendResult.SOURCE_UNAVAILABLE);
			}
			if (s.get().state() != AddressState.ASSIGNED) {
				return Path.failed(SendResult.SOURCE_NO_ADDRESS);
			}
			Optional<NetworkDeviceInfo> d = engine.info(destination);
			if (d.isEmpty() || d.get().role() == NetworkRole.ROUTER) {
				return Path.failed(d.isEmpty() || !sending ? SendResult.DESTINATION_NOT_FOUND : SendResult.NOT_AN_ENDPOINT);
			}
			if (!d.get().online() || !d.get().enabled()) {
				return Path.failed(SendResult.DESTINATION_UNAVAILABLE);
			}
			if (d.get().state() != AddressState.ASSIGNED) {
				return Path.failed(address != null ? SendResult.ADDRESS_NOT_ASSIGNED : SendResult.DESTINATION_NO_ADDRESS);
			}
			if (address != null && !address.equals(d.get().address().orElseThrow())) {
				return Path.failed(SendResult.ADDRESS_NOT_ASSIGNED);
			}
			RouteInfo route = ReferenceRoutes.route(engine, routers, source, destination);
			SendResult failure = switch (route.status()) {
				case DIRECT, ROUTED -> null;
				case SOURCE_UNMANAGED, DESTINATION_UNMANAGED -> SendResult.UNMANAGED_NETWORK;
				case NO_ROUTE -> SendResult.NO_ROUTE;
				case HOP_LIMIT_EXCEEDED -> SendResult.HOP_LIMIT_EXCEEDED;
				default -> throw new AssertionError(route);
			};
			if (failure != null) {
				return Path.failed(failure);
			}
			return new Path(null, destination, s.get().address().orElseThrow(), d.get().address().orElseThrow(),
					route.hops().stream().map(RouteHop::router).toList());
		}

		Path resolve(DeviceId source, Ipv4Address address) {
			if (!address.isUsableUnicast()) {
				return Path.failed(SendResult.INVALID_ADDRESS);
			}
			NetworkInfo local = engine.networkOf(source).orElseThrow();
			if (!local.managed()) {
				for (DeviceId d : local.devices()) {
					NetworkDeviceInfo info = engine.info(d).orElseThrow();
					if (info.role() != NetworkRole.ROUTER && info.online() && info.enabled() && info.state() == AddressState.ASSIGNED
							&& info.address().orElseThrow().equals(address)) {
						return path(source, d, address, true);
					}
				}
			}
			Optional<LanGroupRef> owner = engine.subnetOwner(address);
			if (owner.isEmpty()) {
				return Path.failed(SendResult.ADDRESS_UNMANAGED);
			}
			if (!engine.lanGroup(owner.get()).orElseThrow().subnet().orElseThrow().isHostAddress(address)) {
				return Path.failed(SendResult.INVALID_ADDRESS);
			}
			Optional<DeviceId> holder = engine.findByAddress(address);
			if (holder.isEmpty()) {
				return Path.failed(SendResult.ADDRESS_NOT_ASSIGNED);
			}
			if (holder.get().equals(owner.get().router())) {
				return Path.failed(SendResult.NOT_AN_ENDPOINT);
			}
			return path(source, holder.get(), address, true);
		}

		static AccessAction decide(AccessList list, DeviceId s, Ipv4Address sa, DeviceId d, Ipv4Address da, NamespacedId channel) {
			boolean deny = false;
			boolean allow = false;
			for (AccessRule rule : list.rules()) {
				boolean match = rule.source().matches(s, sa) && rule.destination().matches(d, da)
						&& rule.channel().map(channel::equals).orElse(true);
				deny |= match && rule.action() == AccessAction.DENY;
				allow |= match && rule.action() == AccessAction.ALLOW;
			}
			return deny ? AccessAction.DENY : allow ? AccessAction.ALLOW : list.defaultAction();
		}

		boolean permitted(DeviceId source, Path path, NamespacedId channel, int size) {
			List<DeviceId> checked = new ArrayList<>();
			checked.add(path.destination());
			checked.addAll(path.routers());
			for (DeviceId device : checked) {
				AccessList list = lists.get(device);
				if (list != null && decide(list, source, path.sourceAddress(), path.destination(), path.destinationAddress(), channel) == AccessAction.DENY) {
					return false;
				}
			}
			if (channel.equals(FILTERED) && size % 7 == 0) {
				policyFaults++;
				return false;
			}
			return !(channel.equals(FILTERED) && size % 5 == 0);
		}

		SendResult expectSend(DeviceId source, DeviceId destination, Ipv4Address address, NamespacedId channel, int size) {
			Path sender = path(source, source, null, true);
			if (sender.failure() != null && EnumSet.of(SendResult.SOURCE_NOT_FOUND, SendResult.NOT_AN_ENDPOINT, SendResult.SOURCE_UNAVAILABLE,
					SendResult.SOURCE_NO_ADDRESS).contains(sender.failure())) {
				return sender.failure();
			}
			if (size > LIMITS.maxPayloadBytes()) {
				return SendResult.MESSAGE_TOO_LARGE;
			}
			Path path = destination != null ? path(source, destination, null, true) : resolve(source, address);
			if (path.failure() != null) {
				return path.failure();
			}
			if (!permitted(source, path, channel, size)) {
				return SendResult.ACCESS_DENIED;
			}
			long mine = queue.stream().filter(m -> m.source().equals(source)).count();
			if (mine >= LIMITS.maxOutbox() || queue.size() >= LIMITS.maxQueued()) {
				return SendResult.QUEUE_FULL;
			}
			return SendResult.ACCEPTED;
		}

		DeliveryResult expectDelivery(ModelMessage m) {
			if (tick - m.sentTick() > LIMITS.expiryTicks()) {
				return DeliveryResult.EXPIRED;
			}
			Path path = path(m.source(), m.destination(), m.address(), false);
			if (path.failure() != null) {
				return switch (path.failure()) {
					case ADDRESS_NOT_ASSIGNED -> DeliveryResult.ADDRESS_CHANGED;
					default -> DeliveryResult.valueOf(path.failure().name());
				};
			}
			if (!permitted(m.source(), path, m.channel(), m.size())) {
				return DeliveryResult.ACCESS_DENIED;
			}
			if (m.channel().equals(RECORD)) {
				return recording.contains(m.destination()) ? DeliveryResult.DELIVERED : DeliveryResult.NO_HANDLER;
			}
			return m.channel().equals(ECHO) ? DeliveryResult.DELIVERED
					: m.channel().equals(THROW) ? DeliveryResult.HANDLER_FAILED : DeliveryResult.NO_HANDLER;
		}

		// ------------------------------------------------------------ actions

		void send(DeviceId source, DeviceId destination, Ipv4Address address, NamespacedId channel, int size) {
			SendResult expected = expectSend(source, destination, address, channel, size);
			MessagePayload payload = MessagePayload.of(new byte[size]);
			SendReceipt receipt = destination != null
					? engine.send(source, destination, channel, payload, this::completed)
					: engine.send(source, address, channel, payload, this::completed);
			assertEquals(expected, receipt.result(), "send " + source + " -> " + (destination != null ? destination : address) + " " + channel);
			sendSeen.add(receipt.result());
			if (receipt.accepted()) {
				assertEquals(nextId++, receipt.messageId());
				DeviceId resolved = destination != null ? destination : resolve(source, address).destination();
				queue.add(new ModelMessage(receipt.messageId(), source, resolved, address, channel, size, tick));
			}
		}

		void completed(long id, DeliveryResult result) {
			callbacks.computeIfAbsent(id, k -> new ArrayList<>()).add(result);
		}

		/** The echo handler: the model knows every message up to this one is finished, then predicts the reply. */
		void echo(DeviceId self, Message m) {
			log.add("echo " + m.id());
			queue.removeIf(q -> q.id() <= m.id());
			send(self, m.source(), null, RECORD, m.payload().size());
		}

		void tick() {
			tick++;
			long boundary = nextId;
			List<ModelMessage> batch = new ArrayList<>();
			for (ModelMessage m : queue) {
				if (batch.size() < LIMITS.deliveriesPerTick() && m.id() < boundary) {
					batch.add(m);
				}
			}
			List<DeliveryResult> expected = new ArrayList<>();
			for (ModelMessage m : batch) {
				expected.add(expectDelivery(m));
			}
			MessageTickReport report = engine.tick();
			queue.removeIf(q -> !batch.isEmpty() && q.id() <= batch.getLast().id());
			assertEquals(tick, report.tick());
			assertEquals(batch.stream().map(ModelMessage::id).toList(), report.outcomes().stream().map(DeliveryOutcome::messageId).toList());
			assertEquals(expected, report.outcomes().stream().map(DeliveryOutcome::result).toList(), "tick " + tick);
			for (DeliveryOutcome outcome : report.outcomes()) {
				assertEquals(List.of(outcome.result()), callbacks.remove(outcome.messageId()), "one callback");
				deliverySeen.add(outcome.result());
				log.add(outcome.messageId() + "=" + outcome.result());
			}
			assertEquals(queue.size(), report.queued());
			// Faults since the last report: handlers this tick, policies at sends (replies included) and deliveries.
			long handlerFailures = expected.stream().filter(r -> r == DeliveryResult.HANDLER_FAILED).count();
			assertEquals(handlerFailures + policyFaults, report.faults().size() + report.faultsDropped(), "fault count");
			assertTrue(report.faults().stream().noneMatch(f -> f.kind() == MessageFault.Kind.CALLBACK));
			policyFaults = 0;
		}

		DeviceId anyHost() {
			return hosts.get(random.nextInt(HOSTS));
		}

		Ipv4Address someAddress() {
			int pick = random.nextInt(10);
			if (pick < 4) {
				Optional<Ipv4Address> a = engine.info(anyHost()).flatMap(NetworkDeviceInfo::address);
				if (a.isPresent()) {
					return a.get();
				}
			}
			Optional<Ipv4Subnet> subnet = engine.lanGroup(new LanGroupRef(routers.get(random.nextInt(ROUTERS)), 0)).orElseThrow().subnet();
			if (pick < 8 && subnet.isPresent()) {
				Ipv4Subnet s = subnet.get();
				return switch (pick) {
					case 4 -> s.network();
					case 5 -> s.broadcast();
					case 6 -> s.firstHost();
					default -> new Ipv4Address(s.network().bits() + 2 + random.nextInt(6));
				};
			}
			return pick == 8 ? Ipv4Address.parse("10.0.0." + (1 + random.nextInt(4))) : Ipv4Address.parse(random.nextBoolean() ? "127.0.0.1" : "0.0.0.0");
		}

		AccessSelector selector() {
			return switch (random.nextInt(4)) {
				case 0 -> AccessSelector.ANY;
				case 1 -> AccessSelector.device(anyHost());
				case 2 -> AccessSelector.subnet(Ipv4Subnet.parse("192.168." + (1 + random.nextInt(ROUTERS)) + ".0/24"));
				default -> AccessSelector.subnet(Ipv4Subnet.parse("10.0.0.0/8"));
			};
		}

		int steps;

		void step() {
			steps++;
			DeviceId r = routers.get(random.nextInt(ROUTERS));
			DeviceId h = anyHost();
			if (random.nextBoolean()) {
				// Repair something, so that the walk does not drift into a dead network.
				DeviceId fix = anyHost();
				engine.setOnline(routers.get(random.nextInt(ROUTERS)), true);
				engine.setOnline(fix, true);
				engine.setEnabled(fix, true);
				engine.setInterfaceEnabled(new InterfaceRef(fix, 0), true);
				if (!engine.isRegistered(fix)) {
					addHost(fix);
					plugInto(fix, r);
				}
			}
			switch (random.nextInt(12)) {
				case 0, 1 -> engine.connect(new InterfaceRef(r, 4 + random.nextInt(3)),
						random.nextInt(5) == 0 ? new InterfaceRef(sw, random.nextInt(8)) : new InterfaceRef(routers.get(random.nextInt(ROUTERS)), 4 + random.nextInt(3)));
				case 2 -> engine.disconnect(new InterfaceRef(r, 4 + random.nextInt(3)));
				case 3 -> engine.setOnline(r, random.nextInt(4) > 0);
				case 4 -> {
					if (random.nextBoolean()) {
						engine.setOnline(h, random.nextInt(4) > 0);
					} else {
						engine.setEnabled(h, random.nextInt(4) > 0);
					}
				}
				case 5 -> plugInto(h, random.nextInt(6) == 0 ? sw : r);
				case 6 -> engine.setInterfaceEnabled(new InterfaceRef(h, 0), random.nextInt(4) > 0);
				case 7 -> {
					DeviceId target = random.nextBoolean() ? h : r;
					List<AccessRule> rules = new ArrayList<>();
					for (int i = random.nextInt(3); i > 0; i--) {
						rules.add(new AccessRule(random.nextInt(3) == 0 ? AccessAction.ALLOW : AccessAction.DENY, selector(), selector(),
								random.nextBoolean() ? Optional.empty() : Optional.of(CHANNELS[random.nextInt(CHANNELS.length)])));
					}
					AccessList list = random.nextInt(3) == 0 ? AccessList.ALLOW_ALL
							: new AccessList(random.nextInt(4) == 0 ? AccessAction.DENY : AccessAction.ALLOW, rules);
					if (engine.setAccessList(target, list) != NetworkConfigResult.OK) {
						break;
					}
					if (list.equals(AccessList.ALLOW_ALL)) {
						lists.remove(target);
					} else {
						lists.put(target, list);
					}
				}
				case 8 -> {
					Optional<Ipv4Address> current = engine.info(h).flatMap(NetworkDeviceInfo::address);
					switch (random.nextInt(3)) {
						case 0 -> engine.setAutomatic(h);
						// Pinning the current address keeps it valid until the network changes.
						case 1 -> engine.setStatic(h, current.orElseGet(this::someAddress));
						default -> engine.setStatic(h, someAddress());
					}
				}
				case 9 -> {
					if (recording.contains(h)) {
						assertEquals(NetworkConfigResult.OK, engine.unlisten(h, RECORD));
						recording.remove(h);
					} else if (engine.listen(h, RECORD, m -> log.add("rec " + m.id())) == NetworkConfigResult.OK) {
						recording.add(h);
					}
				}
				case 10 -> {
					if (!engine.isRegistered(h)) {
						addHost(h);
						plugInto(h, r);
					} else if (random.nextInt(3) == 0) {
						engine.unregister(h);
						lists.remove(h);
						recording.remove(h);
					}
				}
				default -> {
				}
			}
			for (int i = random.nextInt(5); i > 0; i--) {
				DeviceId source = random.nextInt(12) == 0 ? r : anyHost();
				NamespacedId channel = CHANNELS[random.nextInt(CHANNELS.length)];
				int size = random.nextInt(56);
				if (random.nextBoolean()) {
					send(source, random.nextInt(15) == 0 ? r : anyHost(), null, channel, size);
				} else {
					send(source, null, someAddress(), channel, size);
				}
			}
			if (random.nextInt(8) == 0) {
				// A burst from one source, to reach the outbox and queue limits.
				DeviceId source = anyHost();
				for (int i = 0; i < 5; i++) {
					send(source, anyHost(), null, RECORD, 1);
				}
			}
			// Calm phases tick often; busy phases let the queue fill and messages expire.
			if (random.nextInt(steps / 100 % 2 == 0 ? 3 : 12) < 2) {
				tick();
			}
		}
	}

	Run run(long seed, int steps) {
		Run run = new Run(seed);
		for (int step = 0; step < steps; step++) {
			try {
				run.step();
			} catch (AssertionError e) {
				throw new AssertionError("seed " + seed + " step " + step + ": " + e.getMessage(), e);
			}
			if (step % 25 == 0) {
				run.engine.verify();
			}
		}
		for (int i = 0; i < LIMITS.expiryTicks() + 2 + LIMITS.maxQueued(); i++) {
			run.tick();
		}
		assertEquals(0, run.engine.queuedMessages(), "everything finishes");
		assertTrue(run.callbacks.isEmpty(), "every accepted message got its callback");
		run.engine.verify();
		return run;
	}

	@Test
	void randomScenariosMatchTheModel() {
		Set<SendResult> sendSeen = EnumSet.noneOf(SendResult.class);
		Set<DeliveryResult> deliverySeen = EnumSet.noneOf(DeliveryResult.class);
		for (long seed = 1; seed <= 8; seed++) {
			Run run = run(seed, 1500);
			sendSeen.addAll(run.sendSeen);
			deliverySeen.addAll(run.deliverySeen);
		}
		Set<SendResult> missingSend = EnumSet.allOf(SendResult.class);
		missingSend.removeAll(sendSeen);
		// A 33-router route needs more routers than this walk has; NetworkMessagingTest covers it.
		assertEquals(EnumSet.of(SendResult.HOP_LIMIT_EXCEEDED), missingSend, "send results never produced");
		Set<DeliveryResult> missingDelivery = EnumSet.allOf(DeliveryResult.class);
		missingDelivery.removeAll(deliverySeen);
		assertEquals(EnumSet.of(DeliveryResult.HOP_LIMIT_EXCEEDED), missingDelivery, "delivery results never produced");
	}

	@Test
	void identicalRunsGiveIdenticalResults() {
		assertEquals(run(42, 800).log, run(42, 800).log);
	}
}
