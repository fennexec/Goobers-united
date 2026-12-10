package dev.nextech.core.network;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.CapabilityKey;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.DeliveryCallback;
import dev.nextech.api.network.DeliveryOutcome;
import dev.nextech.api.network.DeliveryResult;
import dev.nextech.api.network.Message;
import dev.nextech.api.network.MessageHandler;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.MessageReceiver;
import dev.nextech.api.network.MessageTickReport;
import dev.nextech.api.network.NetworkEndpoint;
import dev.nextech.api.network.NetworkLimits;
import dev.nextech.api.network.NetworkSender;
import dev.nextech.api.network.SendReceipt;
import dev.nextech.api.network.SendResult;
import dev.nextech.core.network.HandlerInstaller.EndpointState;
import dev.nextech.core.network.HandlerInstaller.InstallState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M5.2 handler installation, endpoints and callbacks (docs/NETWORK_SYSTEM.md §17.8), against a real
 * engine. Bindings, admission and the server thread are simulated; each test tick checks the
 * installer's and the sender index's invariants.
 */
class HandlerInstallerTest extends NetworkFixture {
	static final NamespacedId PING = NamespacedId.of("test", "ping");
	static final NamespacedId PONG = NamespacedId.of("test", "pong");
	static final MessagePayload HELLO = MessagePayload.ofUtf8("hello");

	/** A binding: a fixed capability container. */
	static final class Token implements BindingToken {
		final Map<CapabilityKey<?>, Object> caps = new HashMap<>();
		private final CapabilityContainer container = new CapabilityContainer() {
			@Override
			@SuppressWarnings("unchecked")
			public <T> Optional<T> get(CapabilityKey<T> key) {
				return Optional.ofNullable((T) caps.get(key));
			}

			@Override
			public Set<CapabilityKey<?>> keys() {
				return caps.keySet();
			}
		};

		@Override
		public CapabilityContainer capabilities() {
			return container;
		}
	}

	static final class Recv implements MessageReceiver {
		Map<NamespacedId, MessageHandler> handlers;
		RuntimeException fail;
		int calls;

		Recv(Map<NamespacedId, MessageHandler> handlers) {
			this.handlers = handlers;
		}

		@Override
		public Map<NamespacedId, MessageHandler> handlers() {
			calls++;
			if (fail != null) {
				throw fail;
			}
			return handlers;
		}
	}

	static final class Snd implements NetworkSender {
		final List<NetworkEndpoint> endpoints = new ArrayList<>();
		Consumer<NetworkEndpoint> onAttach = e -> {
		};

		@Override
		public void attached(NetworkEndpoint endpoint) {
			endpoints.add(endpoint);
			onAttach.accept(endpoint);
		}

		NetworkEndpoint endpoint() {
			return endpoints.getLast();
		}
	}

	final Map<DeviceId, BindingToken> live = new HashMap<>();
	final Set<DeviceId> admitted = new HashSet<>();
	final Set<DeviceId> failingLookups = new HashSet<>();
	final Map<DeviceId, List<Message>> inbox = new HashMap<>();
	boolean onThread = true;
	int budget = HandlerInstaller.DEFAULT_BUDGET;
	HandlerInstaller installer;
	HandlerInstaller.Report last;
	DeviceId hub;

	@BeforeEach
	void setUp() {
		installer = new HandlerInstaller(engine, admitted::contains, this::lookup, () -> onThread);
		hub = router(10_000);
	}

	BindingToken lookup(DeviceId id) {
		if (failingLookups.contains(id)) {
			throw new IllegalStateException("lookup failed");
		}
		return live.get(id);
	}

	@AfterEach
	void installerInvariants() {
		if (!installer.isClosed()) {
			installer.verify();
		}
	}

	MessageHandler recorder(DeviceId id) {
		return m -> inbox.computeIfAbsent(id, k -> new ArrayList<>()).add(m);
	}

	Recv receiver(DeviceId id, NamespacedId... channels) {
		Map<NamespacedId, MessageHandler> map = new LinkedHashMap<>();
		for (NamespacedId c : channels) {
			map.put(c, recorder(id));
		}
		return new Recv(map);
	}

	static Token token(MessageReceiver receiver, NetworkSender sender) {
		Token t = new Token();
		t.caps.put(NexTechCapabilities.NETWORK_DEVICE, new Object());
		if (receiver != null) {
			t.caps.put(NexTechCapabilities.MESSAGE_RECEIVER, receiver);
		}
		if (sender != null) {
			t.caps.put(NexTechCapabilities.NETWORK_SENDER, sender);
		}
		return t;
	}

	/** An online endpoint on the hub, not yet bound. */
	DeviceId device(int n) {
		DeviceId d = endpoint(n);
		plug(d, hub);
		return d;
	}

	/** Binds the device's host (M1 notification) and admits it (admission hook), as one network phase would. */
	Token bind(DeviceId id, MessageReceiver receiver, NetworkSender sender) {
		Token t = token(receiver, sender);
		live.put(id, t);
		installer.liveChanged(id);
		admitted.add(id);
		installer.needsInstallation(id);
		return t;
	}

	/** The host unloads: notification, then availability takes the device offline. */
	void unload(DeviceId id) {
		live.remove(id);
		admitted.remove(id);
		installer.liveChanged(id);
		engine.setOnline(id, false);
		installer.offline(id);
	}

	void tick() {
		last = installer.tick(budget);
		installer.verify();
	}

	List<DeliveryOutcome> deliver() {
		MessageTickReport report = engine.tick();
		return report.outcomes();
	}

	InstallState state(DeviceId id) {
		return installer.status(id).state();
	}

	// ------------------------------------------------------------------ installation

	@Test
	void anAdmittedOnlineDeviceGetsItsHandlersAndEndpoint() {
		DeviceId a = device(1);
		DeviceId b = device(2);
		Snd sa = new Snd();
		Recv rb = receiver(b, PING, PONG);
		bind(a, null, sa);
		bind(b, rb, null);
		tick();
		assertEquals(InstallState.INSTALLED_NO_HANDLERS, state(a));
		assertEquals(EndpointState.USABLE, installer.status(a).endpoint());
		assertEquals(InstallState.INSTALLED, state(b));
		assertEquals(2, installer.status(b).handlers());
		assertEquals(2, engine.handlerCount(b));
		assertEquals(1, rb.calls, "handlers() read once per installation");
		assertEquals(1, sa.endpoints.size(), "attached once");
		NetworkEndpoint ep = sa.endpoint();
		assertEquals(a, ep.device());
		assertTrue(ep.isValid());
		List<DeliveryResult> results = new ArrayList<>();
		SendReceipt receipt = ep.send(b, PING, HELLO, (id, r) -> results.add(r));
		assertEquals(SendResult.ACCEPTED, receipt.result());
		deliver();
		assertEquals(List.of(DeliveryResult.DELIVERED), results);
		assertEquals(1, inbox.get(b).size());
		assertEquals(a, inbox.get(b).getFirst().source(), "the endpoint sends as its own device");
	}

	@Test
	void nothingIsInstalledForADeviceThatIsNotAdmittedOrOffline() {
		DeviceId a = device(1);
		live.put(a, token(receiver(a, PING), null));
		installer.needsInstallation(a);
		tick();
		assertEquals(0, engine.handlerCount(a), "not admitted");
		admitted.add(a);
		engine.setOnline(a, false);
		installer.needsInstallation(a);
		tick();
		assertEquals(0, engine.handlerCount(a), "offline");
		assertEquals(InstallState.OFFLINE, state(a));
	}

	@Test
	void theEndpointIsProvisionalWhileAttachedRuns() {
		DeviceId a = device(1);
		DeviceId b = device(2);
		bind(b, receiver(b, PING), null);
		Snd sa = new Snd();
		List<Object> seen = new ArrayList<>();
		sa.onAttach = ep -> {
			seen.add(ep.isValid());
			seen.add(ep.send(b, PING, HELLO).result());
			seen.add(ep.send(b, PING, HELLO, (id, r) -> seen.add("callback " + r)).result());
		};
		bind(a, null, sa);
		tick();
		assertEquals(List.of(false, SendResult.SOURCE_UNAVAILABLE, SendResult.SOURCE_UNAVAILABLE), seen);
		assertEquals(InstallState.INSTALLED_NO_HANDLERS, state(a), "a provisional send does not revoke");
		assertTrue(sa.endpoint().isValid());
		assertEquals(0, engine.queuedMessages(), "nothing was queued");
		assertTrue(deliver().isEmpty());
		assertEquals(3, seen.size(), "no callback stored");
	}

	@Test
	void aDeviceWithoutHandlersCostsOneUnitAndAFullDeviceIsNeverSplit() {
		budget = 100;
		List<DeviceId> ids = new ArrayList<>();
		for (int i = 0; i < 3; i++) {
			DeviceId d = device(1 + i);
			NamespacedId[] channels = new NamespacedId[NetworkLimits.MAX_HANDLERS_PER_DEVICE];
			for (int c = 0; c < channels.length; c++) {
				channels[c] = NamespacedId.of("test", "c" + c);
			}
			bind(d, receiver(d, channels), null);
			ids.add(d);
		}
		DeviceId plain = device(50);
		bind(plain, null, null);
		tick();
		assertEquals(1, last.installed(), "64 + 64 > 100: the second device waits whole");
		assertEquals(64, last.installUnits());
		for (int t = 0; t < 3; t++) {
			for (DeviceId d : ids) {
				int n = engine.handlerCount(d);
				assertTrue(n == 0 || n == 64, "never part of a device's handlers");
			}
			tick();
		}
		for (DeviceId d : ids) {
			assertEquals(64, engine.handlerCount(d));
		}
		assertEquals(InstallState.INSTALLED_NO_HANDLERS, state(plain));
		assertEquals(0, installer.pendingCount());
	}

	@Test
	void theBudgetIsClamped() {
		assertEquals(HandlerInstaller.MIN_BUDGET, HandlerInstaller.clampBudget(0));
		assertEquals(64, HandlerInstaller.clampBudget(-5));
		assertEquals(4096, HandlerInstaller.clampBudget(1_000_000));
		assertEquals(300, HandlerInstaller.clampBudget(300));
		budget = 1; // clamped to 64: a full device still fits
		DeviceId d = device(1);
		NamespacedId[] channels = new NamespacedId[64];
		for (int c = 0; c < 64; c++) {
			channels[c] = NamespacedId.of("test", "c" + c);
		}
		bind(d, receiver(d, channels), null);
		tick();
		assertEquals(64, engine.handlerCount(d));
	}

	@Test
	void manyDevicesInstallOverSeveralTicksInIdOrder() {
		budget = 64;
		List<DeviceId> ids = new ArrayList<>();
		for (int i = 0; i < 200; i++) {
			DeviceId d = endpoint(1 + i); // no cable needed to install
			bind(d, receiver(d, PING), null);
			ids.add(d);
		}
		tick();
		assertEquals(64, last.installed());
		for (int i = 0; i < 64; i++) {
			assertEquals(1, engine.handlerCount(ids.stream().sorted().toList().get(i)));
		}
		int ticks = 1;
		while (installer.pendingCount() > 0) {
			tick();
			assertTrue(last.installUnits() <= 64);
			ticks++;
		}
		assertEquals(4, ticks);
		assertEquals(200, installer.installedCount());
	}

	// ------------------------------------------------------------------ invalid declarations and failures

	static Map<NamespacedId, MessageHandler> nullKey() {
		Map<NamespacedId, MessageHandler> m = new HashMap<>();
		m.put(null, msg -> {
		});
		return m;
	}

	@Test
	void anInvalidDeclarationInstallsNothingAndIsNotRetriedUntilTheNextBinding() {
		DeviceId d = device(1);
		Map<NamespacedId, MessageHandler> tooMany = new TreeMap<>();
		for (int c = 0; c <= NetworkLimits.MAX_HANDLERS_PER_DEVICE; c++) {
			tooMany.put(NamespacedId.of("test", "c" + c), m -> {
			});
		}
		Map<NamespacedId, MessageHandler> nullValue = new HashMap<>();
		nullValue.put(PING, null);
		for (Map<NamespacedId, MessageHandler> bad : List.of(tooMany, nullKey(), nullValue)) {
			Recv r = new Recv(bad);
			bind(d, r, null);
			tick();
			assertEquals(InstallState.FAILED, state(d), bad.toString());
			assertEquals(0, engine.handlerCount(d));
			assertTrue(engine.info(d).orElseThrow().online(), "the device stays online");
			for (int t = 0; t < 100; t++) {
				tick();
			}
			assertEquals(1, r.calls, "not retried without a new binding");
		}
		Recv nullMap = new Recv(null);
		bind(d, nullMap, null);
		tick();
		assertEquals(InstallState.FAILED, state(d));
		Recv good = receiver(d, PING);
		bind(d, good, null);
		tick();
		assertEquals(InstallState.INSTALLED, state(d), "a new binding is tried again");
	}

	@Test
	void aRouterCannotReceiveOrSend() {
		DeviceId r = router(7);
		bind(r, receiver(r, PING), null);
		tick();
		assertEquals(InstallState.FAILED, state(r));
		assertEquals(0, engine.handlerCount(r));
		Snd s = new Snd();
		bind(r, null, s);
		tick();
		assertEquals(InstallState.FAILED, state(r));
		assertTrue(s.endpoints.isEmpty());
	}

	@Test
	void aThrowingDeclarationOrAttachIsRetriedWithBackoff() {
		DeviceId d = device(1);
		Recv r = receiver(d, PING);
		r.fail = new IllegalStateException("boom");
		bind(d, r, null);
		tick();
		assertEquals(InstallState.FAILED, state(d));
		assertTrue(installer.status(d).detail().contains("retry at tick 21"), installer.status(d).detail());
		List<Integer> attempts = new ArrayList<>();
		for (int t = 2; t <= 100; t++) {
			int before = r.calls;
			tick();
			if (r.calls > before) {
				attempts.add(t);
			}
		}
		assertEquals(List.of(21, 61), attempts, "20, then 40 ticks");
		r.fail = null;
		for (int t = 0; t < 80; t++) {
			tick();
		}
		assertEquals(InstallState.INSTALLED, state(d), "the next retry succeeds");

		DeviceId e = device(2);
		Snd s = new Snd();
		s.onAttach = ep -> {
			throw new IllegalStateException("attach failed");
		};
		bind(e, receiver(e, PING), s);
		tick();
		assertEquals(InstallState.FAILED, state(e));
		assertEquals(0, engine.handlerCount(e), "no handler survives a failed attach");
		assertFalse(s.endpoint().isValid(), "the endpoint of a failed installation is dead");
		assertEquals(SendResult.SOURCE_UNAVAILABLE, s.endpoint().send(d, PING, HELLO).result());
	}

	@Test
	void anErrorInAttachedLeavesNoHandlersAndPropagates() {
		DeviceId d = device(1);
		Snd s = new Snd();
		s.onAttach = ep -> {
			throw new AssertionError("error");
		};
		bind(d, receiver(d, PING), s);
		assertThrows(AssertionError.class, () -> installer.tick(budget));
		assertEquals(0, engine.handlerCount(d));
		assertTrue(installer.installation(d).isEmpty());
		installer.verify();
	}

	@Test
	void aReentrantRevocationDuringAttachedAbortsTheInstallation() {
		DeviceId d = device(1);
		Snd s = new Snd();
		s.onAttach = ep -> installer.liveChanged(d);
		bind(d, receiver(d, PING), s);
		tick();
		assertEquals(0, engine.handlerCount(d));
		assertTrue(installer.installation(d).isEmpty());
		assertEquals(1L, installer.counters().get("reentrantAborts"));
		assertFalse(s.endpoint().isValid());
	}

	// ------------------------------------------------------------------ revocation and staleness

	@Test
	void unloadingRevokesHandlersAndEndpointAtOnce() {
		DeviceId a = device(1);
		DeviceId b = device(2);
		Snd sa = new Snd();
		bind(a, receiver(a, PING), sa);
		bind(b, receiver(b, PING), null);
		tick();
		NetworkEndpoint ep = sa.endpoint();
		installer.liveChanged(a); // the notification alone ends it, before any tick
		assertEquals(0, engine.handlerCount(a));
		assertFalse(ep.isValid());
		assertEquals(SendResult.SOURCE_UNAVAILABLE, ep.send(b, PING, HELLO).result());
		unload(a);
		tick();
		assertEquals(InstallState.OFFLINE, state(a));
	}

	@Test
	void aRebindGivesANewEndpointAndKillsTheOldOne() {
		DeviceId a = device(1);
		DeviceId b = device(2);
		Snd first = new Snd();
		bind(a, null, first);
		bind(b, receiver(b, PING), null);
		tick();
		Snd second = new Snd();
		bind(a, null, second);
		tick();
		assertFalse(first.endpoint().isValid());
		assertEquals(SendResult.SOURCE_UNAVAILABLE, first.endpoint().send(b, PING, HELLO).result());
		assertTrue(second.endpoint().isValid());
		assertEquals(SendResult.ACCEPTED, second.endpoint().send(b, PING, HELLO).result());
	}

	@Test
	void aSilentUnbindIsCaughtOnUse() {
		DeviceId a = device(1);
		DeviceId b = device(2);
		Snd sa = new Snd();
		Recv rb = receiver(b, PING);
		bind(a, null, sa);
		bind(b, rb, null);
		tick();
		assertEquals(SendResult.ACCEPTED, sa.endpoint().send(b, PING, HELLO).result());
		live.put(b, token(rb, null)); // b's host was bound again without a notification
		List<DeliveryOutcome> outcomes = deliver();
		assertEquals(DeliveryResult.HANDLER_FAILED, outcomes.getFirst().result(), "the stale handler is blocked");
		assertTrue(inbox.getOrDefault(b, List.of()).isEmpty());
		assertEquals(0, engine.handlerCount(b), "and revoked");
		assertEquals(1L, installer.counters().get("staleHandlersBlocked"));

		live.remove(a); // a's host disappeared without a notification
		assertFalse(sa.endpoint().isValid());
		assertEquals(SendResult.SOURCE_UNAVAILABLE, sa.endpoint().send(b, PING, HELLO).result());
		assertTrue(installer.installation(a).isEmpty(), "revoked on use");
	}

	@Test
	void aChangedSenderInTheSameBindingIsStale() {
		DeviceId a = device(1);
		DeviceId b = device(2);
		Snd sa = new Snd();
		Token t = bind(a, null, sa);
		bind(b, receiver(b, PING), null);
		tick();
		t.caps.put(NexTechCapabilities.NETWORK_SENDER, new Snd());
		assertEquals(SendResult.SOURCE_UNAVAILABLE, sa.endpoint().send(b, PING, HELLO).result());
		assertTrue(installer.installation(a).isEmpty());
	}

	@Test
	void forgettingADeviceRemovesEverything() {
		DeviceId a = device(1);
		bind(a, receiver(a, PING), new Snd());
		tick();
		live.remove(a);
		installer.forget(a);
		engine.unregister(a);
		tick();
		assertEquals(0, installer.installedCount());
		assertEquals(0L, installer.counters().get("claims"));
	}

	// ------------------------------------------------------------------ shared senders and the gate

	@Test
	void devicesSharingASenderGetNoEndpointUntilOnlyOneRemains() {
		DeviceId a = device(1);
		DeviceId b = device(2);
		DeviceId c = device(3);
		bind(c, receiver(c, PING), null);
		Snd shared = new Snd();
		bind(a, receiver(a, PING), shared);
		bind(b, receiver(b, PING), shared);
		tick();
		assertEquals(InstallState.SHARED_SENDER_CONFLICT, state(a));
		assertEquals(InstallState.SHARED_SENDER_CONFLICT, state(b));
		assertEquals(0, engine.handlerCount(a), "no handlers either");
		assertEquals(0, engine.handlerCount(b));
		assertTrue(shared.endpoints.isEmpty());
		for (int t = 0; t < 50; t++) {
			tick();
		}
		assertTrue(shared.endpoints.isEmpty(), "not retried while shared");
		unload(b);
		tick();
		assertEquals(InstallState.INSTALLED, state(a), "installed when the conflict ends");
		assertEquals(1, shared.endpoints.size());
		assertEquals(SendResult.ACCEPTED, shared.endpoint().send(c, PING, HELLO).result());
	}

	@Test
	void aLaterSharerRevokesTheInstalledHolder() {
		DeviceId a = device(1);
		DeviceId b = device(2);
		DeviceId c = device(3);
		bind(c, receiver(c, PING), null);
		Snd shared = new Snd();
		bind(a, receiver(a, PING), shared);
		tick();
		NetworkEndpoint ep = shared.endpoint();
		assertTrue(ep.isValid());
		bind(b, null, shared);
		tick();
		assertFalse(ep.isValid());
		assertEquals(SendResult.SOURCE_UNAVAILABLE, ep.send(c, PING, HELLO).result());
		assertEquals(0, engine.handlerCount(a));
		assertEquals(InstallState.SHARED_SENDER_CONFLICT, state(a));
		assertEquals(InstallState.SHARED_SENDER_CONFLICT, state(b));
		assertEquals(1L, installer.counters().get("conflictRevocations"));
		unload(a);
		tick();
		assertEquals(InstallState.INSTALLED_NO_HANDLERS, state(b));
		assertTrue(shared.endpoint().isValid());
		assertEquals(b, shared.endpoint().device());
	}

	@Test
	void endpointsAreSuspendedWhileANewBindingIsChecked() {
		DeviceId a = device(1);
		DeviceId b = device(2);
		DeviceId c = device(3);
		Snd sa = new Snd();
		bind(a, null, sa);
		bind(b, receiver(b, PING), null);
		tick();
		assertTrue(sa.endpoint().isValid());
		live.put(c, token(null, new Snd()));
		installer.liveChanged(c); // a new sender binding: it might share a's sender
		assertFalse(sa.endpoint().isValid());
		assertEquals(EndpointState.SUSPENDED, installer.status(a).endpoint());
		assertEquals(SendResult.SOURCE_UNAVAILABLE, sa.endpoint().send(b, PING, HELLO).result());
		assertTrue(installer.installation(a).isPresent(), "a suspended send does not revoke");
		tick();
		assertTrue(sa.endpoint().isValid());
		assertEquals(1L, installer.counters().get("suspendedSends"));
	}

	@Test
	void aFailedLookupKeepsTheGateClosedUntilItWorks() {
		DeviceId a = device(1);
		DeviceId c = device(3);
		Snd sa = new Snd();
		bind(a, null, sa);
		tick();
		failingLookups.add(c);
		installer.liveChanged(c);
		for (int t = 0; t < 5; t++) {
			tick();
			assertFalse(installer.gateOpen(), "fail closed");
			assertFalse(sa.endpoint().isValid());
		}
		failingLookups.remove(c);
		tick();
		assertTrue(installer.gateOpen());
		assertTrue(sa.endpoint().isValid());
	}

	@Test
	void aBindingWithoutASenderDoesNotHoldTheGate() {
		DeviceId a = device(1);
		Snd sa = new Snd();
		bind(a, null, sa);
		tick();
		DeviceId c = device(3);
		installer.liveChanged(c); // nothing bound: the lookup finds nothing
		assertTrue(installer.gateOpen());
	}

	// ------------------------------------------------------------------ threads and shutdown

	@Test
	void endpointsAndTheServiceRefuseOtherThreads() {
		DeviceId a = device(1);
		Snd sa = new Snd();
		bind(a, null, sa);
		tick();
		EngineNetworkService service = new EngineNetworkService(engine, () -> onThread, installer::isClosed);
		assertTrue(service.isOnline(a));
		onThread = false;
		assertThrows(IllegalStateException.class, () -> sa.endpoint().isValid());
		assertThrows(IllegalStateException.class, () -> sa.endpoint().send(a, PING, HELLO));
		assertThrows(IllegalStateException.class, () -> service.isOnline(a));
		assertThrows(IllegalStateException.class, () -> service.device(a));
		assertThrows(IllegalStateException.class, service::messageLimits);
		onThread = true;
		assertTrue(sa.endpoint().isValid(), "nothing changed");
	}

	@Test
	void afterCloseEndpointsAreDeadAndSendsThrow() {
		DeviceId a = device(1);
		Snd sa = new Snd();
		bind(a, receiver(a, PING), sa);
		tick();
		EngineNetworkService service = new EngineNetworkService(engine, () -> onThread, installer::isClosed);
		installer.close();
		assertFalse(sa.endpoint().isValid());
		assertThrows(IllegalStateException.class, () -> sa.endpoint().send(a, PING, HELLO));
		assertThrows(IllegalStateException.class, () -> service.isOnline(a));
		assertEquals(0, engine.handlerCount(a));
		assertThrows(IllegalStateException.class, () -> installer.tick(budget));
	}

	@Test
	void theServiceReadsTheEngine() {
		DeviceId a = device(1);
		DeviceId b = device(2);
		EngineNetworkService service = new EngineNetworkService(engine, () -> true, () -> false);
		assertEquals(engine.info(a), service.device(a));
		assertEquals(engine.networkOf(a), service.networkOf(a));
		assertEquals(engine.route(a, b), service.route(a, b));
		assertEquals(engine.route(a, addr(b).orElseThrow()), service.route(a, addr(b).orElseThrow()));
		assertEquals(engine.messageLimits(), service.messageLimits());
		assertFalse(service.isOnline(id(999)));
		assertTrue(service.device(id(999)).isEmpty());
	}

	// ------------------------------------------------------------------ callbacks

	@Test
	void aCallbackOfARevokedInstallationIsSuppressedAndItsSlotFreed() {
		DeviceId a = device(1);
		DeviceId b = device(2);
		Snd sa = new Snd();
		bind(a, null, sa);
		bind(b, receiver(b, PING), null);
		tick();
		HandlerInstaller.Installation inst = installer.installation(a).orElseThrow();
		List<DeliveryResult> called = new ArrayList<>();
		assertEquals(SendResult.ACCEPTED, sa.endpoint().send(b, PING, HELLO, (id, r) -> called.add(r)).result());
		assertEquals(1, slotsInUse(inst));
		installer.liveChanged(a);
		assertNull(inst.callbacks, "the table goes at revocation");
		assertNull(inst.free);
		deliver();
		assertTrue(called.isEmpty(), "suppressed");
		assertEquals(1L, installer.counters().get("suppressedCallbacks"));
	}

	@Test
	void aRefusedSendReleasesItsSlotAndCallbacksRunOnce() {
		DeviceId a = device(1);
		DeviceId b = device(2);
		Snd sa = new Snd();
		bind(a, null, sa);
		bind(b, receiver(b, PING), null);
		tick();
		HandlerInstaller.Installation inst = installer.installation(a).orElseThrow();
		int max = engine.messageLimits().maxOutbox();
		for (int i = 0; i < 3 * max; i++) {
			assertEquals(SendResult.DESTINATION_NOT_FOUND, sa.endpoint().send(id(777), PING, HELLO, (id, r) -> {
			}).result());
		}
		assertEquals(0, slotsInUse(inst), "refusals keep no slot");
		List<DeliveryResult> called = new ArrayList<>();
		for (int round = 0; round < 3; round++) {
			for (int i = 0; i < max; i++) {
				assertEquals(SendResult.ACCEPTED, sa.endpoint().send(b, PING, HELLO, (id, r) -> called.add(r)).result());
			}
			assertEquals(max, slotsInUse(inst));
			assertEquals(SendResult.QUEUE_FULL, sa.endpoint().send(b, PING, HELLO, (id, r) -> called.add(r)).result());
			while (engine.queuedMessages() > 0) {
				deliver();
			}
			assertEquals(0, slotsInUse(inst), "every completion frees its slot");
		}
		assertEquals(3 * max, called.size(), "one call per accepted message");
	}

	@Test
	void aThrowingCallbackIsAnM4CallbackFault() {
		DeviceId a = device(1);
		DeviceId b = device(2);
		Snd sa = new Snd();
		bind(a, null, sa);
		bind(b, receiver(b, PING), null);
		tick();
		sa.endpoint().send(b, PING, HELLO, (id, r) -> {
			throw new IllegalStateException("callback");
		});
		MessageTickReport report = engine.tick();
		assertEquals(1, report.faults().size());
		assertEquals(dev.nextech.api.network.MessageFault.Kind.CALLBACK, report.faults().getFirst().kind());
		assertTrue(sa.endpoint().isValid());
	}

	static int slotsInUse(HandlerInstaller.Installation inst) {
		int n = 0;
		for (Object o : inst.callbacks) {
			if (o != null) {
				n++;
			}
		}
		assertEquals(inst.callbacks.length, n + inst.freeTop);
		return n;
	}

	/** Acceptance (deterministic): the wrapper the engine holds cannot reach the table or the callback. */
	@Test
	void theGuardedCallbackHoldsOnlyTheInstallationSlotGenerationAndFlag() {
		Map<String, Class<?>> fields = new TreeMap<>();
		for (Field f : HandlerInstaller.GuardedCallback.class.getDeclaredFields()) {
			assertFalse(f.isSynthetic(), "no captured outer instance: " + f);
			assertFalse(Modifier.isStatic(f.getModifiers()), "no static state: " + f);
			fields.put(f.getName(), f.getType());
		}
		assertEquals(Map.of("inst", HandlerInstaller.Installation.class, "slot", int.class, "generation", long.class, "done", boolean.class),
				fields);
		assertTrue(Modifier.isStatic(HandlerInstaller.GuardedCallback.class.getModifiers()), "a static nested class");
		for (Field f : HandlerInstaller.Installation.class.getDeclaredFields()) {
			assertFalse(DeliveryCallback.class.isAssignableFrom(f.getType()), "the installation keeps callbacks only in its table: " + f);
		}
	}

	/**
	 * Supplementary (depends on the garbage collector, rev 6.1 test 1b): once revoked, neither the callback
	 * nor the callback table is reachable from the queued message. A collection missed within 20 attempts
	 * is reported as an aborted (skipped) test, not as proof of a leak; the structural test above is the
	 * acceptance check.
	 */
	@Test
	void aRevokedCallbackAndTableBecomeUnreachableWhileTheMessageIsQueued() throws InterruptedException {
		DeviceId a = device(1);
		DeviceId b = device(2);
		Snd sa = new Snd();
		bind(a, null, sa);
		bind(b, receiver(b, PING), null);
		tick();
		WeakReference<?>[] refs = sendWithHeavyCallback(sa.endpoint(), b, installer.installation(a).orElseThrow());
		assertEquals(1, engine.queuedMessages());
		HandlerInstaller.GuardedCallback wrapper = queuedWrappers().getFirst();
		installer.liveChanged(a);
		int attempts = 0;
		while (attempts < 20 && (refs[0].get() != null || refs[1].get() != null)) {
			System.gc();
			Thread.sleep(10);
			attempts++;
		}
		boolean collected = refs[0].get() == null && refs[1].get() == null;
		System.out.printf("[M5.2 GC reachability] callback cleared=%b, table cleared=%b after %d System.gc() attempts%n",
				refs[0].get() == null, refs[1].get() == null, attempts);
		assertEquals(1, engine.queuedMessages(), "the wrapper is still queued");
		assertTrue(queuedWrappers().contains(wrapper));
		assertTrue(deliver().size() == 1, "completing the revoked wrapper throws nothing");
		assertEquals(1L, installer.counters().get("suppressedCallbacks"));
		org.junit.jupiter.api.Assumptions.assumeTrue(collected, "no collection within 20 System.gc() attempts (JVM-dependent; not a leak verdict)");
	}

	private static WeakReference<?>[] sendWithHeavyCallback(NetworkEndpoint ep, DeviceId to, HandlerInstaller.Installation inst) {
		byte[] heavy = new byte[1 << 20];
		DeliveryCallback cb = (id, r) -> heavy[0]++;
		assertEquals(SendResult.ACCEPTED, ep.send(to, PING, HELLO, cb).result());
		return new WeakReference<?>[] {new WeakReference<>(cb), new WeakReference<>(inst.callbacks)};
	}

	/** The wrappers of queued messages, in queue order (read from M4's dispatcher by reflection; tests only). */
	List<HandlerInstaller.GuardedCallback> queuedWrappers() {
		try {
			Field messages = NetworkEngine.class.getDeclaredField("messages");
			messages.setAccessible(true);
			Object dispatcher = messages.get(engine);
			Field queue = MessageDispatcher.class.getDeclaredField("queue");
			queue.setAccessible(true);
			List<HandlerInstaller.GuardedCallback> out = new ArrayList<>();
			for (Object pending : (Iterable<?>) queue.get(dispatcher)) {
				java.lang.reflect.Method callback = pending.getClass().getDeclaredMethod("callback");
				callback.setAccessible(true);
				Object cb = callback.invoke(pending);
				if (cb instanceof HandlerInstaller.GuardedCallback g) {
					out.add(g);
				}
			}
			return out;
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	/** Two installed devices: a sender {@code a} (returned endpoint) and a receiver {@code b}. */
	DeviceId[] senderAndReceiver() {
		DeviceId a = device(1);
		DeviceId b = device(2);
		bind(a, null, new Snd());
		bind(b, receiver(b, PING), null);
		tick();
		return new DeviceId[] {a, b};
	}

	NetworkEndpoint endpointOf(DeviceId id) {
		NetworkSender s = live.get(id).capabilities().get(NexTechCapabilities.NETWORK_SENDER).orElseThrow();
		return ((Snd) s).endpoint();
	}

	/** Rev 6.1 test 2: no call after revoke or after close, completed while queued and after M4 delivers it. */
	@Test
	void callbacksAreNeverCalledAfterRevokeOrClose() {
		DeviceId[] ab = senderAndReceiver();
		DeviceId a = ab[0];
		DeviceId b = ab[1];
		List<String> calls = new ArrayList<>();
		// revoke, then complete while still queued, then let M4 deliver
		endpointOf(a).send(b, PING, HELLO, (id, r) -> calls.add("revoked-queued"));
		HandlerInstaller.GuardedCallback w = queuedWrappers().getLast();
		installer.liveChanged(a);
		w.completed(1, DeliveryResult.DELIVERED);
		assertEquals(List.of(), calls);
		deliver();
		assertEquals(List.of(), calls);
		// revoke, then only M4 delivers
		bind(a, null, new Snd());
		tick();
		endpointOf(a).send(b, PING, HELLO, (id, r) -> calls.add("revoked-delivered"));
		installer.liveChanged(a);
		deliver();
		assertEquals(List.of(), calls);
		// close (server stop): both orders
		bind(a, null, new Snd());
		tick();
		endpointOf(a).send(b, PING, HELLO, (id, r) -> calls.add("closed-queued"));
		endpointOf(a).send(b, PING, HELLO, (id, r) -> calls.add("closed-delivered"));
		HandlerInstaller.Installation inst = installer.installation(a).orElseThrow();
		HandlerInstaller.GuardedCallback first = queuedWrappers().get(0);
		installer.close();
		assertNull(inst.callbacks);
		assertNull(inst.free);
		first.completed(1, DeliveryResult.DELIVERED);
		deliver();
		assertEquals(List.of(), calls);
		assertEquals(4L, installer.counters().get("suppressedCallbacks"));
	}

	/** Rev 6.1 test 3a: an old wrapper cannot touch a later installation's table, even the same slot. */
	@Test
	void aStaleWrapperCannotTouchALaterInstallation() {
		DeviceId[] ab = senderAndReceiver();
		DeviceId a = ab[0];
		DeviceId b = ab[1];
		List<String> calls = new ArrayList<>();
		endpointOf(a).send(b, PING, HELLO, (id, r) -> calls.add("old"));
		HandlerInstaller.GuardedCallback old = queuedWrappers().getLast();
		assertEquals(0, old.slot);
		installer.liveChanged(a);
		bind(a, null, new Snd());
		tick();
		HandlerInstaller.Installation now = installer.installation(a).orElseThrow();
		DeliveryCallback fresh = (id, r) -> calls.add("new");
		endpointOf(a).send(b, PING, HELLO, fresh);
		HandlerInstaller.GuardedCallback neu = queuedWrappers().getLast();
		assertEquals(0, neu.slot, "the new installation's slot 0");
		assertTrue(old.inst != neu.inst);
		old.completed(1, DeliveryResult.DELIVERED);
		assertTrue(now.callbacks[0] == fresh, "slot 0 of the new table untouched");
		assertEquals(now.callbacks.length - 1, now.freeTop);
		while (engine.queuedMessages() > 0) {
			deliver();
		}
		assertEquals(List.of("new"), calls, "the new callback runs exactly once, the old one never");
		assertEquals(now.callbacks.length, now.freeTop);
	}

	/** Rev 6.1 test 3b: a completed wrapper cannot touch its slot once another wrapper reuses it. */
	@Test
	void aCompletedWrapperCannotTouchItsReusedSlot() {
		DeviceId[] ab = senderAndReceiver();
		DeviceId a = ab[0];
		DeviceId b = ab[1];
		HandlerInstaller.Installation inst = installer.installation(a).orElseThrow();
		List<String> calls = new ArrayList<>();
		endpointOf(a).send(b, PING, HELLO, (id, r) -> calls.add("A"));
		HandlerInstaller.GuardedCallback wa = queuedWrappers().getLast();
		wa.completed(1, DeliveryResult.DELIVERED);
		assertEquals(List.of("A"), calls);
		DeliveryCallback cbB = (id, r) -> calls.add("B");
		endpointOf(a).send(b, PING, HELLO, cbB);
		HandlerInstaller.GuardedCallback wb = queuedWrappers().getLast();
		assertEquals(wa.slot, wb.slot, "slot reused");
		wa.completed(1, DeliveryResult.DELIVERED);
		assertTrue(inst.callbacks[wb.slot] == cbB, "B intact");
		while (engine.queuedMessages() > 0) {
			deliver();
		}
		assertEquals(List.of("A", "B"), calls);
		assertEquals(0, slotsInUse(inst));
	}

	/** Rev 6.1 test 4: the free count goes 63 → 64 once; duplicates and refusals never double-free. */
	@Test
	void normalCompletionReleasesTheSlotExactlyOnce() {
		DeviceId[] ab = senderAndReceiver();
		DeviceId a = ab[0];
		DeviceId b = ab[1];
		HandlerInstaller.Installation inst = installer.installation(a).orElseThrow();
		int size = inst.callbacks.length;
		assertEquals(64, size, "maxOutbox slots");
		assertEquals(size, inst.freeTop);
		int[] calls = new int[1];
		endpointOf(a).send(b, PING, HELLO, (id, r) -> calls[0]++);
		assertEquals(size - 1, inst.freeTop);
		installer.verify();
		HandlerInstaller.GuardedCallback w = queuedWrappers().getLast();
		w.completed(1, DeliveryResult.DELIVERED);
		assertEquals(size, inst.freeTop);
		installer.verify();
		w.completed(1, DeliveryResult.DELIVERED);
		assertEquals(size, inst.freeTop, "a duplicate completion frees nothing");
		deliver(); // M4's own completion is one more duplicate
		assertEquals(size, inst.freeTop);
		assertEquals(1, calls[0]);
		assertEquals(SendResult.DESTINATION_NOT_FOUND, endpointOf(a).send(id(777), PING, HELLO, (id, r) -> calls[0]++).result());
		assertEquals(size, inst.freeTop, "a refused send gives its slot back at once");
		installer.verify();
	}

	/** Rev 6.1 test 5a: a callback that revokes its own installation; later completions are suppressed. */
	@Test
	void aCallbackThatRevokesItsOwnInstallation() {
		DeviceId[] ab = senderAndReceiver();
		DeviceId a = ab[0];
		DeviceId b = ab[1];
		HandlerInstaller.Installation inst = installer.installation(a).orElseThrow();
		List<String> calls = new ArrayList<>();
		endpointOf(a).send(b, PING, HELLO, (id, r) -> {
			calls.add("first, free " + inst.freeTop);
			installer.liveChanged(a);
			calls.add("table " + inst.callbacks);
		});
		endpointOf(a).send(b, PING, HELLO, (id, r) -> calls.add("second"));
		deliver();
		assertEquals(List.of("first, free 63", "table null"), calls, "its slot was released before it ran; the second is suppressed");
		assertEquals(1L, installer.counters().get("suppressedCallbacks"));
	}

	/** Rev 6.1 test 5b: a callback that sends again gets a fresh slot; its own was already free. */
	@Test
	void aCallbackThatSendsAgainGetsAFreshSlot() {
		DeviceId[] ab = senderAndReceiver();
		DeviceId a = ab[0];
		DeviceId b = ab[1];
		HandlerInstaller.Installation inst = installer.installation(a).orElseThrow();
		List<String> calls = new ArrayList<>();
		endpointOf(a).send(b, PING, HELLO, (id, r) -> {
			calls.add("first, free " + inst.freeTop);
			calls.add("resend " + endpointOf(a).send(b, PING, HELLO, (id2, r2) -> calls.add("second")).result());
			calls.add("in use " + slotsInUse(inst));
		});
		deliver();
		deliver();
		assertEquals(List.of("first, free 64", "resend ACCEPTED", "in use 1", "second"), calls);
		assertEquals(0, slotsInUse(inst));
	}

	/** Rev 6.1 test 5c: a callback that completes another wrapper, with the installation live or revoked. */
	@Test
	void aCallbackThatCompletesAnotherWrapper() {
		DeviceId[] ab = senderAndReceiver();
		DeviceId a = ab[0];
		DeviceId b = ab[1];
		HandlerInstaller.Installation inst = installer.installation(a).orElseThrow();
		List<String> calls = new ArrayList<>();
		List<HandlerInstaller.GuardedCallback> other = new ArrayList<>();
		endpointOf(a).send(b, PING, HELLO, (id, r) -> {
			calls.add("first");
			other.getFirst().completed(99, DeliveryResult.DELIVERED);
		});
		endpointOf(a).send(b, PING, HELLO, (id, r) -> calls.add("second " + id));
		other.add(queuedWrappers().getLast());
		deliver();
		assertEquals(List.of("first", "second 99"), calls, "runs once, from the nested completion; M4's call is a no-op");
		assertEquals(0, slotsInUse(inst));

		calls.clear();
		other.clear();
		endpointOf(a).send(b, PING, HELLO, (id, r) -> {
			calls.add("first");
			installer.offline(a); // revoked reentrantly
			other.getFirst().completed(99, DeliveryResult.DELIVERED);
		});
		endpointOf(a).send(b, PING, HELLO, (id, r) -> calls.add("second"));
		other.add(queuedWrappers().getLast());
		deliver();
		assertEquals(List.of("first"), calls, "suppressed once its installation is revoked");
	}

	/** Rev 6.1 test 5d: a throwing callback is an M4 CALLBACK fault and its slot was released first; an Error still propagates. */
	@Test
	void aThrowingCallbackHasAlreadyReleasedItsSlot() {
		DeviceId[] ab = senderAndReceiver();
		DeviceId a = ab[0];
		DeviceId b = ab[1];
		HandlerInstaller.Installation inst = installer.installation(a).orElseThrow();
		int[] freeSeen = new int[2];
		endpointOf(a).send(b, PING, HELLO, (id, r) -> {
			freeSeen[0] = inst.freeTop;
			throw new IllegalStateException("callback");
		});
		MessageTickReport report = engine.tick();
		assertEquals(64, freeSeen[0]);
		assertEquals(dev.nextech.api.network.MessageFault.Kind.CALLBACK, report.faults().getFirst().kind());
		endpointOf(a).send(b, PING, HELLO, (id, r) -> {
			freeSeen[1] = inst.freeTop;
			throw new AssertionError("an Error is not caught by M4 (unchanged)");
		});
		assertThrows(AssertionError.class, engine::tick);
		assertEquals(64, freeSeen[1]);
		assertEquals(0, slotsInUse(inst));
		assertTrue(endpointOf(a).isValid());
	}

	/** Rev 6.1 test 6: silent unbind (token cleared or replaced, no notification) suppresses and revokes as STALE. */
	@Test
	void aCallbackAfterASilentUnbindIsSuppressed() {
		DeviceId[] ab = senderAndReceiver();
		DeviceId a = ab[0];
		DeviceId b = ab[1];
		for (boolean replaced : new boolean[] {false, true}) {
			HandlerInstaller.Installation inst = installer.installation(a).orElseThrow();
			int[] calls = new int[1];
			endpointOf(a).send(b, PING, HELLO, (id, r) -> calls[0]++);
			HandlerInstaller.GuardedCallback w = queuedWrappers().getLast();
			BindingToken before = live.get(a);
			if (replaced) {
				live.put(a, token(null, new Snd()));
			} else {
				live.remove(a);
			}
			long suppressed = installer.counters().get("suppressedCallbacks");
			w.completed(1, DeliveryResult.DELIVERED);
			assertEquals(0, calls[0]);
			assertEquals(suppressed + 1, installer.counters().get("suppressedCallbacks"));
			assertEquals(HandlerInstaller.State.REVOKED, inst.state, "revoked as stale");
			assertNull(inst.callbacks);
			assertTrue(installer.installation(a).isEmpty());
			deliver();
			assertEquals(0, calls[0]);
			live.put(a, before);
			bind(a, null, new Snd());
			tick();
		}
	}

	// ------------------------------------------------------------------ lifecycle paths

	@Test
	void reconfigurationReinstallsWithoutRediscovery() {
		DeviceId[] ab = senderAndReceiver();
		DeviceId a = ab[0];
		DeviceId b = ab[1];
		NetworkEndpoint old = endpointOf(a);
		long claims = installer.counters().get("claims");
		installer.needsInstallation(a); // the admission hook after a transactional reconfiguration
		assertFalse(old.isValid(), "revoked at once");
		assertTrue(installer.gateOpen(), "the binding did not change: its claim stays, no discovery");
		tick();
		NetworkEndpoint now = endpointOf(a);
		assertTrue(now != old && now.isValid());
		assertEquals(claims, installer.counters().get("claims"));
		assertEquals(SendResult.ACCEPTED, now.send(b, PING, HELLO).result());
	}

	@Test
	void unloadAndReloadInstallAFreshEndpointAndHandlers() {
		DeviceId[] ab = senderAndReceiver();
		DeviceId a = ab[0];
		DeviceId b = ab[1];
		NetworkEndpoint old = endpointOf(a);
		HandlerInstaller.Installation oldB = installer.installation(b).orElseThrow();
		unload(a);
		unload(b);
		tick();
		assertEquals(0, installer.installedCount());
		assertEquals(0, engine.handlerCount(b));
		engine.setOnline(a, true); // reload: availability brings it back, then the host binds again
		engine.setOnline(b, true);
		bind(a, null, new Snd());
		bind(b, receiver(b, PING), null);
		tick();
		assertFalse(old.isValid());
		assertTrue(endpointOf(a).isValid());
		assertTrue(installer.installation(b).orElseThrow() != oldB);
		assertEquals(1, engine.handlerCount(b));
		endpointOf(a).send(b, PING, HELLO);
		deliver();
		assertEquals(1, inbox.get(b).size(), "only the new handler runs");
	}

	// ------------------------------------------------------------------ diagnostics

	@Test
	void statusDescribesEachState() {
		DeviceId a = device(1);
		assertEquals("awaiting installation (pending)", installer.status(a).describe());
		bind(a, receiver(a, PING), new Snd());
		tick();
		assertEquals("installed, 1 handler, endpoint usable", installer.status(a).describe());
		unload(a);
		assertEquals("offline", installer.status(a).describe());
		assertNotNull(installer.counters());
	}
}
