package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLifecycleEvent;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.device.OrphanReason;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.AddressMode;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.NetworkDevice;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkEvent;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.core.device.DeviceRegistry;
import dev.nextech.core.device.HostReport;
import dev.nextech.core.device.HostResolution;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static dev.nextech.api.network.NetworkConfigResult.OK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M5.1: {@link NetworkAdmission} with the real M1 {@link DeviceRegistry}, in the order the server's
 * network phase uses: removals, admission, availability (docs/NETWORK_SYSTEM.md §17). Hosts are
 * modelled by location, each with the capability it exposes (or a failure). Placing, unloading,
 * reloading, moving, copying and breaking go through the registry exactly as the device manager
 * does, and the live-host notification it sends is simulated by {@link #notifyLive}.
 */
class NetworkAdmissionTest {
	static final NamespacedId TYPE = NamespacedId.of("test", "device");
	static final NamespacedId OVERWORLD = NamespacedId.of("minecraft", "overworld");
	static final NamespacedId CHANNEL = NamespacedId.of("test", "chan");
	static final NetworkDevice ENDPOINT = device(NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired()));
	static final NetworkDevice ROUTER = device(NetworkRole.ROUTER, NetworkFixture.wiredPorts(8, 0));

	final NetworkEngine engine = new NetworkEngine();
	final NetworkLifecycle lifecycle = new NetworkLifecycle(engine);
	/** The host at each location: what its capability lookup returns (null: no capability). */
	final Map<DeviceLocation, Supplier<NetworkDevice>> hosts = new HashMap<>();
	final List<List<QuarantinedSetting>> stored = new ArrayList<>();
	int cancelled;
	boolean quarantineFull;
	boolean commitThrows;
	long nextUuid = 1000;
	NetworkAdmission admission;
	final DeviceRegistry registry = new DeviceRegistry(() -> new UUID(0xADL, nextUuid++), () -> 0, this::onEvent);
	final List<NetworkEvent> events = new ArrayList<>();
	NetworkAdmission.Report last;
	/** Devices the M5.2 hook reported, in order. */
	final List<DeviceId> hooked = new ArrayList<>();
	boolean hookThrows;

	NetworkAdmissionTest() {
		admission = new NetworkAdmission(engine, lifecycle, new NetworkAdmission.Hosts() {
			@Override
			public boolean isLive(DeviceId id) {
				return registry.get(id).map(r -> r.status() == DeviceStatus.ACTIVE).orElse(false);
			}

			@Override
			public Optional<NetworkDevice> capability(DeviceId id) {
				Supplier<NetworkDevice> host = hosts.get(registry.get(id).orElseThrow().location());
				return host == null ? Optional.empty() : Optional.ofNullable(host.get());
			}
		}, plan -> {
			if (quarantineFull) {
				return Optional.empty();
			}
			return Optional.of(new NetworkAdmission.Reservation() {
				@Override
				public void commit() {
					if (commitThrows) {
						throw new IllegalStateException("store failed");
					}
					stored.add(plan.quarantine());
				}

				@Override
				public void cancel() {
					cancelled++;
				}
			});
		}, id -> {
			hooked.add(id);
			if (hookThrows) {
				throw new IllegalStateException("hook failed");
			}
		});
	}

	/** Mirrors NetworkWorld's subscription to M1 events. */
	void onEvent(DeviceLifecycleEvent event) {
		lifecycle.accept(event);
		switch (event) {
			case DeviceLifecycleEvent.Removed r -> admission.forget(r.device().id());
			case DeviceLifecycleEvent.Registered r -> admission.enqueue(r.device().id());
			case DeviceLifecycleEvent.Activated a -> admission.enqueue(a.device().id());
			default -> {
			}
		}
	}

	/** Mirrors NetworkWorld's live-host listener. */
	void notifyLive(DeviceId id) {
		lifecycle.liveChanged(id);
		admission.enqueue(id);
	}

	static NetworkDevice device(NetworkRole role, List<InterfaceSpec> interfaces) {
		return new NetworkDevice() {
			@Override
			public NetworkRole role() {
				return role;
			}

			@Override
			public List<InterfaceSpec> interfaces() {
				return interfaces;
			}
		};
	}

	static DeviceLocation at(int x) {
		return new DeviceLocation(OVERWORLD, x, 64, 0);
	}

	boolean live(DeviceId id) {
		return registry.get(id).map(r -> r.status() == DeviceStatus.ACTIVE).orElse(false);
	}

	/** One network phase, as NetworkWorld.tick runs it. */
	void tick(int budget) {
		lifecycle.applyRemovals();
		last = admission.run(budget);
		lifecycle.apply(id -> admission.isAdmitted(id) && live(id), engine::unlistenAll);
		events.addAll(engine.drainEvents());
	}

	void tick() {
		tick(NetworkAdmission.DEFAULT_BUDGET);
	}

	/** A host appears at a location and is bound (M1), exposing the given capability. */
	DeviceId place(int x, NetworkDevice capability) {
		hosts.put(at(x), capability == null ? null : () -> capability);
		HostResolution resolution = registry.reconcileHost(new HostReport(null, TYPE, at(x), null));
		notifyLive(resolution.record().id());
		return resolution.record().id();
	}

	/** A host holding {@code id} in its block entity data is bound at a location (a copy, or a returning host). */
	HostResolution claim(DeviceId id, int x, NetworkDevice capability) {
		hosts.put(at(x), capability == null ? null : () -> capability);
		HostResolution resolution = registry.reconcileHost(new HostReport(id, TYPE, at(x), null));
		notifyLive(resolution.record().id());
		return resolution;
	}

	void unload(DeviceId id) {
		assertTrue(registry.markDormant(id, registry.get(id).orElseThrow().location()));
		notifyLive(id);
	}

	void reload(DeviceId id) {
		DeviceLocation location = registry.get(id).orElseThrow().location();
		registry.reconcileHost(new HostReport(id, TYPE, location, null));
		notifyLive(id);
	}

	void breakBlock(DeviceId id) {
		DeviceLocation location = registry.get(id).orElseThrow().location();
		assertTrue(registry.remove(id, location));
		hosts.remove(location);
		notifyLive(id);
	}

	NetworkDeviceInfo info(DeviceId id) {
		return engine.info(id).orElseThrow();
	}

	long registrations(DeviceId id) {
		return events.stream().filter(e -> e.equals(new NetworkEvent.DeviceRegistered(id, info(id).role()))).count();
	}

	@AfterEach
	void invariantsHold() {
		engine.verify();
	}

	// ------------------------------------------------------------------ admission basics

	@Test
	void aCapableDeviceRegistersOnceAndComesOnline() {
		DeviceId id = place(0, ENDPOINT);
		assertFalse(engine.isRegistered(id), "nothing happens before the network phase");
		tick();
		assertTrue(engine.isRegistered(id));
		assertTrue(info(id).online());
		assertEquals(1, last.count(NetworkAdmission.Outcome.REGISTERED));
		for (int i = 0; i < 5; i++) {
			notifyLive(id);
		}
		assertEquals(1, admission.pending(), "deduplicated");
		tick();
		tick();
		assertEquals(1, registrations(id), "registered exactly once: " + events);
		assertTrue(info(id).online());
	}

	@Test
	void aDeviceWithoutTheCapabilityIsNeverRegistered() {
		DeviceId id = place(0, null);
		tick();
		notifyLive(id);
		tick();
		assertFalse(engine.isRegistered(id));
		assertEquals(1, last.count(NetworkAdmission.Outcome.NO_CAPABILITY));
		assertTrue(events.isEmpty());
	}

	@Test
	void aLiveHostThatLostTheCapabilityStaysOfflineAndKeepsItsRecord() {
		DeviceId id = place(0, ENDPOINT);
		tick();
		assertEquals(OK, engine.setStatic(id, Ipv4Address.parse("10.0.0.5")));
		NetworkSnapshot before = engine.snapshot();
		hosts.put(at(0), () -> null); // bound again without the capability (for example after an update)
		notifyLive(id);
		tick();
		assertEquals(1, last.count(NetworkAdmission.Outcome.NETWORK_ORPHAN));
		assertTrue(engine.isRegistered(id), "retained (M5-Q11)");
		assertFalse(info(id).online(), "never online without the capability");
		assertEquals(before, engine.snapshot(), "configuration unchanged");
	}

	@Test
	void lookupFailuresFailClosed() {
		List<Supplier<NetworkDevice>> failures = List.of(
				() -> {
					throw new IllegalStateException("lookup exploded");
				},
				() -> device(null, List.of(InterfaceSpec.wired())),
				() -> device(NetworkRole.ENDPOINT, null),
				() -> device(NetworkRole.ENDPOINT, java.util.Arrays.asList(InterfaceSpec.wired(), null)),
				() -> new NetworkDevice() {
					@Override
					public NetworkRole role() {
						throw new UnsupportedOperationException("role exploded");
					}

					@Override
					public List<InterfaceSpec> interfaces() {
						return List.of(InterfaceSpec.wired());
					}
				});
		int x = 0;
		for (Supplier<NetworkDevice> failure : failures) {
			hosts.put(at(x), failure);
			DeviceId fresh = registry.reconcileHost(new HostReport(null, TYPE, at(x), null)).record().id();
			notifyLive(fresh);
			tick();
			assertFalse(engine.isRegistered(fresh), "case " + x);
			assertEquals(1, last.count(NetworkAdmission.Outcome.LOOKUP_FAILED), "case " + x + " " + last);
			x++;
		}
		// A registered device whose lookup starts failing: offline, record unchanged.
		DeviceId id = place(100, ENDPOINT);
		tick();
		NetworkSnapshot before = engine.snapshot();
		hosts.put(at(100), failures.getFirst());
		notifyLive(id);
		tick();
		assertFalse(info(id).online());
		assertEquals(before, engine.snapshot());
	}

	@Test
	void anInvalidDeclarationFailsClosed() {
		DeviceId bad = place(0, device(NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(1))));
		tick();
		assertFalse(engine.isRegistered(bad));
		assertEquals(1, last.count(NetworkAdmission.Outcome.INVALID_DECLARATION));
		DeviceId id = place(1, ENDPOINT);
		tick();
		NetworkSnapshot before = engine.snapshot();
		hosts.put(at(1), () -> device(NetworkRole.ENDPOINT, List.of()));
		notifyLive(id);
		tick();
		assertEquals(1, last.count(NetworkAdmission.Outcome.INVALID_DECLARATION));
		assertFalse(info(id).online());
		assertEquals(before, engine.snapshot(), "the stored record is unchanged");
	}

	@Test
	void noDeviceIsOnlineBeforeItIsAdmitted() {
		DeviceId a = place(0, ENDPOINT);
		DeviceId b = place(1, ENDPOINT);
		DeviceId c = place(2, ENDPOINT);
		tick(1);
		List<DeviceId> sorted = new ArrayList<>(List.of(a, b, c));
		sorted.sort(null);
		assertTrue(info(sorted.get(0)).online());
		assertFalse(engine.isRegistered(sorted.get(1)), "waits for its turn");
		assertFalse(engine.isRegistered(sorted.get(2)));
		tick(1);
		tick(1);
		assertTrue(sorted.stream().allMatch(id -> info(id).online()));
	}

	// ------------------------------------------------------------------ dormancy, removal, relocation

	DeviceId[] wiredPair() {
		DeviceId router = place(0, ROUTER);
		DeviceId host = place(1, ENDPOINT);
		tick();
		assertEquals(OK, engine.connect(new InterfaceRef(host, 0), new InterfaceRef(router, 0)));
		assertTrue(info(host).address().isPresent());
		return new DeviceId[] {router, host};
	}

	@Test
	void dormancyKeepsConfigurationAndReactivationRestoresIt() {
		DeviceId[] pair = wiredPair();
		DeviceId host = pair[1];
		Optional<Ipv4Address> address = info(host).address();
		unload(host);
		tick();
		assertFalse(info(host).online());
		assertEquals(address, info(host).address(), "reservation kept");
		assertEquals(1, info(host).interfaces().getFirst().links().size(), "cable kept");
		reload(host);
		tick();
		assertTrue(info(host).online());
		assertEquals(address, info(host).address());
		assertEquals(1, registrations(host), "no second registration");
	}

	@Test
	void removalUnregistersAndPeersKeepTheirConfiguration() {
		DeviceId[] pair = wiredPair();
		DeviceId router = pair[0];
		DeviceId host = pair[1];
		NetworkDeviceInfo routerBefore = info(router);
		breakBlock(host);
		tick();
		assertFalse(engine.isRegistered(host));
		assertTrue(events.contains(new NetworkEvent.DeviceUnregistered(host, NetworkRole.ENDPOINT)));
		assertEquals(routerBefore.lanGroups().getFirst().subnet(), info(router).lanGroups().getFirst().subnet());
		assertTrue(info(router).interfaces().getFirst().links().isEmpty(), "its cable is gone with it");
	}

	@Test
	void breakingAndPastingInTheSameTickStartsFromDefaults() {
		DeviceId[] pair = wiredPair();
		DeviceId host = pair[1];
		assertEquals(OK, engine.setStatic(host, Ipv4Address.parse("192.168.1.77")));
		breakBlock(host);
		HostResolution paste = claim(host, 5, ENDPOINT); // the copy carries the old id; the record is gone
		assertEquals(HostResolution.Outcome.REPAIRED, paste.outcome());
		assertEquals(host, paste.record().id());
		tick();
		NetworkDeviceInfo now = info(host);
		assertEquals(AddressMode.AUTOMATIC, now.mode(), "the deleted device's static address is not inherited");
		assertTrue(now.interfaces().getFirst().links().isEmpty(), "nor its cable");
	}

	@Test
	void relocationKeepsIdentityAndConfiguration() {
		DeviceId[] pair = wiredPair();
		DeviceId host = pair[1];
		Optional<Ipv4Address> address = info(host).address();
		hosts.put(at(50), () -> ENDPOINT);
		assertTrue(registry.relocate(host, at(50)));
		notifyLive(host);
		tick();
		assertTrue(info(host).online());
		assertEquals(address, info(host).address());
		assertEquals(1, registrations(host));
	}

	// ------------------------------------------------------------------ copies and the orphan limitation

	@Test
	void aCopyOfALiveDeviceGetsANewIdentityAndDefaults() {
		DeviceId[] pair = wiredPair();
		DeviceId host = pair[1];
		assertEquals(OK, engine.setStatic(host, Ipv4Address.parse("192.168.1.80")));
		NetworkDeviceInfo original = info(host);
		HostResolution copy = claim(host, 9, ENDPOINT);
		assertEquals(HostResolution.Outcome.DUPLICATE_REASSIGNED, copy.outcome());
		DeviceId copyId = copy.record().id();
		assertNotEquals(host, copyId);
		tick();
		assertEquals(AddressMode.AUTOMATIC, info(copyId).mode());
		assertTrue(info(copyId).interfaces().getFirst().links().isEmpty());
		assertEquals(original, info(host), "the original is untouched");
	}

	@Test
	void aCopyOfADormantDeviceGetsANewIdentityWithoutLoadingTheOriginal() {
		DeviceId[] pair = wiredPair();
		DeviceId host = pair[1];
		Optional<Ipv4Address> address = info(host).address();
		unload(host);
		tick();
		HostResolution copy = claim(host, 1000, ENDPOINT);
		assertEquals(HostResolution.Outcome.DUPLICATE_REASSIGNED, copy.outcome());
		tick();
		assertTrue(info(copy.record().id()).interfaces().getFirst().links().isEmpty(), "defaults");
		assertEquals(address, info(host).address(), "the dormant original keeps its reservation");
		reload(host);
		tick();
		assertTrue(info(host).online());
		assertEquals(address, info(host).address());
	}

	/**
	 * The documented M1 limitation (docs/NETWORK_SYSTEM.md §17.7): a host claiming an orphaned id
	 * elsewhere takes over the identity, so the network configuration follows it. M1 cannot tell a
	 * moved block from a copy at that point. At most one host holds the id at any time.
	 */
	@Test
	void anOrphanReclaimedElsewhereKeepsItsIdentityAndConfiguration() {
		DeviceId[] pair = wiredPair();
		DeviceId host = pair[1];
		assertEquals(OK, engine.setStatic(host, Ipv4Address.parse("192.168.1.90")));
		registry.markOrphaned(host, OrphanReason.HOST_MISSING);
		hosts.remove(at(1));
		notifyLive(host);
		tick();
		assertFalse(info(host).online(), "orphaned: offline, record kept");
		HostResolution reclaim = claim(host, 70, ENDPOINT);
		assertEquals(HostResolution.Outcome.RECLAIMED_ORPHAN, reclaim.outcome());
		tick();
		assertEquals(Optional.of(Ipv4Address.parse("192.168.1.90")), info(host).staticAddress(), "configuration follows the identity");
		assertEquals(1, registrations(host), "not registered again");
		// The original host coming back gets a new identity: two hosts never share one.
		HostResolution returning = claim(host, 1, ENDPOINT);
		assertEquals(HostResolution.Outcome.DUPLICATE_REASSIGNED, returning.outcome());
		tick();
		assertEquals(AddressMode.AUTOMATIC, info(returning.record().id()).mode(), "defaults for the returning host");
		assertEquals(Optional.of(Ipv4Address.parse("192.168.1.90")), info(host).staticAddress());
	}

	// ------------------------------------------------------------------ queue and budget

	@Test
	void theBudgetIsClamped() {
		assertEquals(1, NetworkAdmission.clampBudget(0));
		assertEquals(1, NetworkAdmission.clampBudget(-1));
		assertEquals(1, NetworkAdmission.clampBudget(Long.MIN_VALUE));
		assertEquals(4096, NetworkAdmission.clampBudget(4097));
		assertEquals(4096, NetworkAdmission.clampBudget(Integer.MAX_VALUE));
		assertEquals(4096, NetworkAdmission.clampBudget(Long.MAX_VALUE));
		assertEquals(256, NetworkAdmission.clampBudget(256));
		for (int i = 0; i < 5000; i++) {
			place(i, ENDPOINT);
		}
		tick(Integer.MAX_VALUE);
		int reserve = NetworkAdmission.SWEEP_PER_TICK; // min(16, 4096 / 8)
		assertEquals(4096 - reserve, last.processed(), "the queue leaves the sweep its reserve");
		assertTrue(last.budgetUsed() <= 4096, "never more than the hard maximum per tick: " + last.budgetUsed());
		assertEquals(5000 - (4096 - reserve), last.remaining());
		assertTrue(admission.lastSweepVisitsForTest() <= NetworkAdmission.SWEEP_PER_TICK * NetworkAdmission.CHEAP_PER_UNIT,
				"the sweep looks at no more than 128 ids, although 4080 watched ids were just processed: " + admission.lastSweepVisitsForTest());
		tick(0);
		assertEquals(1, last.budgetUsed(), "at least one (no reserve below a budget of 8)");
	}

	@Test
	void waitingDevicesCarryOverInOrderAndNewArrivalsWaitTheirRound() {
		List<DeviceId> ids = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			ids.add(place(i, ENDPOINT));
		}
		ids.sort(null);
		tick(2);
		assertTrue(engine.isRegistered(ids.get(0)) && engine.isRegistered(ids.get(1)));
		assertFalse(engine.isRegistered(ids.get(2)));
		// A new device with the lowest id arrives: the round in progress is finished first.
		nextUuid = 1;
		DeviceId newcomer = place(100, ENDPOINT);
		assertTrue(newcomer.compareTo(ids.get(0)) < 0);
		tick(2);
		assertTrue(engine.isRegistered(ids.get(2)) && engine.isRegistered(ids.get(3)));
		assertFalse(engine.isRegistered(newcomer), "waits for the next round");
		tick(2);
		tick(2);
		assertTrue(engine.isRegistered(newcomer));
		assertEquals(0, admission.pending());
	}

	@Test
	void cheapChecksAreBoundedAndTheQueueIsDeduplicated() {
		for (int i = 0; i < 100; i++) {
			DeviceId id = place(i, null);
			for (int j = 0; j < 10; j++) {
				notifyLive(id);
			}
		}
		assertEquals(100, admission.pending(), "each id is held once");
		tick(1);
		assertEquals(NetworkAdmission.CHEAP_PER_UNIT, last.processed(), "cheap checks are limited too");
		assertEquals(0, last.budgetUsed());
		assertEquals(100 - NetworkAdmission.CHEAP_PER_UNIT, admission.pending());
	}

	// ------------------------------------------------------------------ handlers

	@Test
	void everyOfflinePathRemovesHandlersWithoutDuplicateEvents() {
		DeviceId[] pair = wiredPair();
		DeviceId host = pair[1];
		events.clear();
		// Dormant.
		assertEquals(OK, engine.listen(host, CHANNEL, m -> {
		}));
		unload(host);
		tick();
		assertEquals(0, engine.handlerCount(host));
		for (int i = 0; i < 3; i++) {
			notifyLive(host);
			tick();
		}
		assertEquals(1, events.stream().filter(e -> e.equals(new NetworkEvent.AvailabilityChanged(host, NetworkRole.ENDPOINT, false, true))).count(),
				"one offline event: " + events);
		reload(host);
		tick();
		assertTrue(info(host).online());
		// Bound again while staying live (fresh capability objects): handlers go, the device stays online.
		assertEquals(OK, engine.listen(host, CHANNEL, m -> {
		}));
		events.clear();
		notifyLive(host);
		tick();
		assertEquals(0, engine.handlerCount(host));
		assertTrue(info(host).online());
		assertTrue(events.stream().noneMatch(e -> e instanceof NetworkEvent.AvailabilityChanged), "no flicker is published: " + events);
		// Orphaned.
		assertEquals(OK, engine.listen(host, CHANNEL, m -> {
		}));
		registry.markOrphaned(host, OrphanReason.HOST_LOST);
		notifyLive(host);
		tick();
		assertEquals(0, engine.handlerCount(host));
		assertFalse(info(host).online());
		// Admission failure while live.
		reload(host);
		tick();
		assertEquals(OK, engine.listen(host, CHANNEL, m -> {
		}));
		hosts.put(registry.get(host).orElseThrow().location(), () -> {
			throw new IllegalStateException("broken");
		});
		notifyLive(host);
		tick();
		assertEquals(0, engine.handlerCount(host));
		assertFalse(info(host).online());
	}

	@Test
	void theOfflineCallbackRunsForEveryRegisteredDeviceFoundNotLive() {
		List<DeviceId> told = new ArrayList<>();
		DeviceId a = place(0, ENDPOINT);
		DeviceId b = place(1, ENDPOINT);
		tick();
		lifecycle.liveChanged(a);
		lifecycle.liveChanged(b);
		lifecycle.apply(id -> id.equals(a), told::add);
		assertEquals(List.of(b), told);
		lifecycle.liveChanged(b);
		lifecycle.apply(id -> id.equals(a), told::add);
		assertEquals(List.of(b, b), told, "again, although it was already offline");
		lifecycle.liveChanged(place(2, null));
		lifecycle.apply(id -> false, told::add);
		assertEquals(List.of(b, b), told, "unregistered devices are not reported");
	}

	@Test
	void applyRemovalsOnlyUnregisters() {
		DeviceId a = place(0, ENDPOINT);
		DeviceId b = place(1, ENDPOINT);
		tick();
		breakBlock(a);
		unload(b);
		assertEquals(1, lifecycle.applyRemovals());
		assertFalse(engine.isRegistered(a));
		assertTrue(info(b).online(), "availability waits for apply");
		assertEquals(0, lifecycle.applyRemovals());
	}

	// ------------------------------------------------------------------ reconfiguration through admission

	@Test
	void aChangedDeclarationIsReconfiguredOnceAndItsLeftoversStoredOnce() {
		DeviceId router = place(0, ROUTER);
		DeviceId host = place(1, device(NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wired())));
		tick();
		assertEquals(OK, engine.connect(new InterfaceRef(host, 1), new InterfaceRef(router, 0)));
		hosts.put(at(1), () -> ENDPOINT);
		notifyLive(host);
		tick();
		assertEquals(1, last.count(NetworkAdmission.Outcome.RECONFIGURED));
		assertEquals(1, stored.size());
		assertEquals(QuarantinedSetting.Scope.WIRED, stored.getFirst().getFirst().scope());
		assertTrue(info(host).online());
		notifyLive(host);
		tick();
		assertEquals(1, last.count(NetworkAdmission.Outcome.ADMITTED));
		assertEquals(1, stored.size(), "nothing stored twice");
	}

	@Test
	void noRoomInTheQuarantineMeansNoChange() {
		DeviceId router = place(0, ROUTER);
		DeviceId host = place(1, device(NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wired())));
		tick();
		assertEquals(OK, engine.connect(new InterfaceRef(host, 1), new InterfaceRef(router, 0)));
		NetworkSnapshot before = engine.snapshot();
		quarantineFull = true;
		hosts.put(at(1), () -> ENDPOINT);
		notifyLive(host);
		tick();
		assertEquals(1, last.count(NetworkAdmission.Outcome.QUARANTINE_FULL));
		assertEquals(before, engine.snapshot());
		assertFalse(info(host).online(), "held offline");
		assertTrue(stored.isEmpty());
	}

	@Test
	void aFailedReconfigurationCancelsTheReservationAndChangesNothing() {
		DeviceId router = place(0, ROUTER);
		DeviceId host = place(1, device(NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wired())));
		tick();
		assertEquals(OK, engine.connect(new InterfaceRef(host, 1), new InterfaceRef(router, 0)));
		engine.drainEvents();
		NetworkSnapshot before = engine.snapshot();
		events.clear();
		engine.setReconfigureFaultsForTest(step -> {
			if (step == NetworkEngine.STEP_INTERFACES) {
				throw new IllegalStateException("injected");
			}
		});
		hosts.put(at(1), () -> ENDPOINT);
		notifyLive(host);
		tick();
		assertEquals(1, last.count(NetworkAdmission.Outcome.RECONFIGURE_FAILED));
		assertEquals(1, cancelled);
		assertTrue(stored.isEmpty());
		assertEquals(before, engine.snapshot());
		assertFalse(info(host).online());
		// Going offline is published (the cable goes DOWN); the attempt's removal of the cable and role change are not.
		assertTrue(events.stream().noneMatch(e -> e instanceof NetworkEvent.ConnectionChanged c && c.current() == dev.nextech.api.network.ConnectionState.NONE),
				"the attempt is never published: " + events);
		assertTrue(events.stream().noneMatch(e -> e instanceof NetworkEvent.DeviceRegistered || e instanceof NetworkEvent.DeviceUnregistered), events.toString());
		assertEquals(1, info(host).interfaces().get(1).links().size(), "the cable is still there");
	}

	// ------------------------------------------------------------------ M5.1 review fixes

	/** Ticks until the condition holds, at most {@code max} ticks; returns the ticks used. */
	int tickUntil(int max, java.util.function.BooleanSupplier condition) {
		for (int i = 1; i <= max; i++) {
			tick();
			if (condition.getAsBoolean()) {
				return i;
			}
		}
		throw new AssertionError("condition not reached in " + max + " ticks");
	}

	@Test
	void aDeclarationThatStartsFailingWithoutARebindTakesTheDeviceOfflineAndRecovers() {
		DeviceId[] pair = wiredPair();
		DeviceId host = pair[1];
		NetworkSnapshot before = engine.snapshot();
		hosts.put(at(1), () -> device(NetworkRole.ENDPOINT, null)); // no rebind, no notification
		tickUntil(5, () -> !info(host).online());
		assertFalse(admission.isAdmitted(host));
		assertEquals(before, engine.snapshot(), "the record is unchanged");
		hosts.put(at(1), () -> ENDPOINT);
		tickUntil(5, () -> info(host).online());
		assertTrue(admission.isAdmitted(host), "admitted again without a rebind");
		assertEquals(before, engine.snapshot());
	}

	@Test
	void aCapabilityThatDisappearsWithoutARebindTakesTheDeviceOffline() {
		DeviceId[] pair = wiredPair();
		DeviceId host = pair[1];
		hosts.put(at(1), () -> null);
		tickUntil(5, () -> !info(host).online());
		assertTrue(engine.isRegistered(host), "retained (M5-Q11)");
		assertTrue(last.problems().stream().anyMatch(p -> p.device().equals(host) && p.outcome() == NetworkAdmission.Outcome.NETWORK_ORPHAN)
				|| events.contains(new NetworkEvent.AvailabilityChanged(host, NetworkRole.ENDPOINT, false, true)));
	}

	@Test
	void aChangedDeclarationWithoutARebindIsReconfiguredByTheSweep() {
		DeviceId router = place(0, ROUTER);
		DeviceId host = place(1, device(NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wired())));
		tick();
		assertEquals(OK, engine.connect(new InterfaceRef(host, 1), new InterfaceRef(router, 0)));
		hosts.put(at(1), () -> ENDPOINT);
		tickUntil(5, () -> info(host).interfaces().size() == 1);
		assertTrue(info(host).online(), "stays online: reconfigured successfully");
		assertEquals(1, stored.size(), "the cable was set aside once");
		for (int i = 0; i < 10; i++) {
			tick();
		}
		assertEquals(1, stored.size(), "and never again");
	}

	@Test
	void theSweepReachesEveryDeviceWithinItsBoundAndLeavesUnchangedOnesAlone() {
		List<DeviceId> ids = new ArrayList<>();
		for (int i = 0; i < 100; i++) {
			ids.add(place(i, ENDPOINT));
		}
		tick();
		for (DeviceId id : ids) {
			assertEquals(OK, engine.listen(id, CHANNEL, m -> {
			}));
		}
		events.clear();
		int ticks = (100 + NetworkAdmission.SWEEP_PER_TICK - 1) / NetworkAdmission.SWEEP_PER_TICK;
		for (int i = 0; i < ticks; i++) {
			tick();
			assertTrue(last.rechecked() <= NetworkAdmission.SWEEP_PER_TICK);
		}
		assertTrue(ids.stream().allMatch(id -> engine.handlerCount(id) == 1), "an unchanged device keeps its handlers");
		assertTrue(events.isEmpty(), "unchanged devices: nothing published " + events);
		// Every device's declaration changes at once, without rebinds: all are reconfigured within the bound.
		for (int i = 0; i < 100; i++) {
			hosts.put(at(i), () -> device(NetworkRole.BRIDGE, List.of(InterfaceSpec.wired())));
		}
		int used = tickUntil(ticks + 1, () -> ids.stream().allMatch(id -> info(id).role() == NetworkRole.BRIDGE));
		assertTrue(used <= ticks + 1, "ticks: " + used);
		assertTrue(ids.stream().allMatch(id -> info(id).online()));
	}

	@Test
	void queueAndSweepTogetherNeverExceedTheHardBound() {
		java.util.Random random = new java.util.Random(7);
		List<DeviceId> ids = new ArrayList<>();
		for (int i = 0; i < 300; i++) {
			ids.add(place(i, i % 3 == 0 ? null : ENDPOINT));
		}
		for (int round = 0; round < 200; round++) {
			for (int j = 0; j < 20; j++) {
				DeviceId id = ids.get(random.nextInt(ids.size()));
				switch (random.nextInt(3)) {
					case 0 -> notifyLive(id);
					case 1 -> hosts.put(registry.get(id).orElseThrow().location(), random.nextBoolean() ? () -> ENDPOINT : () -> null);
					default -> hosts.put(registry.get(id).orElseThrow().location(), () -> {
						throw new IllegalStateException("flaky");
					});
				}
			}
			int budget = 1 + random.nextInt(40);
			tick(budget);
			assertTrue(last.budgetUsed() <= budget, "units " + last.budgetUsed() + " > " + budget);
			assertTrue(last.cheapUsed() <= budget * NetworkAdmission.CHEAP_PER_UNIT, "checks " + last.cheapUsed());
			assertTrue(last.processed() + last.rechecked() <= budget * NetworkAdmission.CHEAP_PER_UNIT);
			for (DeviceId id : ids) {
				if (engine.isRegistered(id) && info(id).online()) {
					assertTrue(admission.isAdmitted(id) && live(id), "online only while admitted and live: " + id);
				}
			}
		}
	}

	@Test
	void aStoreThatFailsInsideTheTransactionRollsTheChangeBack() {
		DeviceId router = place(0, ROUTER);
		DeviceId host = place(1, device(NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wired())));
		tick();
		assertEquals(OK, engine.connect(new InterfaceRef(host, 1), new InterfaceRef(router, 0)));
		engine.drainEvents();
		NetworkSnapshot before = engine.snapshot();
		long changes = engine.changeCount();
		commitThrows = true;
		hosts.put(at(1), () -> ENDPOINT);
		notifyLive(host);
		tick();
		assertEquals(1, last.count(NetworkAdmission.Outcome.RECONFIGURE_FAILED));
		assertTrue(last.problems().getFirst().detail().contains("store failed"), last.problems().toString());
		assertEquals(1, cancelled, "the reservation is released");
		assertTrue(stored.isEmpty());
		assertEquals(before, engine.snapshot(), "the engine change was rolled back");
		assertFalse(info(host).online());
		assertTrue(engine.changeCount() > changes, "going offline is a (runtime) change; the configuration is not");
	}

	@Test
	void aFailedReadmissionPublishesExactlyAnOfflineTransition() {
		DeviceId router = place(0, ROUTER);
		DeviceId host = place(1, device(NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wired())));
		tick();
		assertEquals(OK, engine.connect(new InterfaceRef(host, 1), new InterfaceRef(router, 0)));
		tick();
		events.clear();
		engine.setReconfigureFaultsForTest(step -> {
			if (step == NetworkEngine.STEP_GROUPS) {
				throw new IllegalStateException("injected");
			}
		});
		hosts.put(at(1), () -> ENDPOINT);
		notifyLive(host);
		tick();
		assertEquals(1, last.count(NetworkAdmission.Outcome.RECONFIGURE_FAILED));
		List<NetworkEvent> failed = List.copyOf(events);
		// The same engine state taken offline directly publishes the same events.
		NetworkEngine control = new NetworkEngine();
		control.restore(engine.snapshot());
		control.setOnline(router, true);
		assertEquals(OK, control.setOnline(host, true));
		control.drainEvents();
		control.setOnline(host, false);
		assertEquals(control.drainEvents(), failed, "nothing from the attempt; exactly the offline transition");
		assertEquals(0, engine.handlerCount(host), "offline: no handlers (S4)");
	}

	@Test
	void serverStopRemovesEveryHandler() {
		DeviceId a = place(0, ENDPOINT);
		DeviceId b = place(1, ENDPOINT);
		tick();
		assertEquals(OK, engine.listen(a, CHANNEL, m -> {
		}));
		assertEquals(OK, engine.listen(b, CHANNEL, m -> {
		}));
		assertEquals(OK, engine.listen(b, NamespacedId.of("test", "other"), m -> {
		}));
		assertEquals(3, engine.unlistenAllDevices());
		assertEquals(0, engine.unlistenAllDevices(), "idempotent");
		assertEquals(0, engine.handlerCount(a) + engine.handlerCount(b));
	}

	// ------------------------------------------------------------------ M5.2 installation hook

	@Test
	void theHookReportsEachFreshlyAdmittedBindingOnce() {
		DeviceId a = place(0, ENDPOINT);
		tick();
		assertEquals(List.of(a), hooked, "registered");
		hooked.clear();
		for (int i = 0; i < 40; i++) {
			tick(); // the sweep re-checks an unchanged device: no hook
		}
		assertTrue(hooked.isEmpty());
		unload(a);
		tick();
		assertTrue(hooked.isEmpty(), "not admitted while dormant");
		reload(a);
		tick();
		assertEquals(List.of(a), hooked, "a fresh binding");
		hooked.clear();
		notifyLive(a);
		tick();
		assertEquals(List.of(a), hooked, "the same host bound again");
	}

	@Test
	void theHookReportsReconfigurationAndReadmissionByTheSweep() {
		DeviceId router = place(0, ROUTER);
		DeviceId host = place(1, device(NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wired())));
		tick();
		assertEquals(OK, engine.connect(new InterfaceRef(host, 1), new InterfaceRef(router, 0)));
		hooked.clear();
		hosts.put(at(1), () -> ENDPOINT); // the declaration changes without a notification
		for (int i = 0; i < 40 && hooked.isEmpty(); i++) {
			tick();
		}
		assertEquals(List.of(host), hooked, "reconfigured by the sweep");
		hooked.clear();
		hosts.put(at(1), () -> null); // capability gone: no longer admitted
		for (int i = 0; i < 40 && admission.isAdmitted(host); i++) {
			tick();
		}
		assertFalse(admission.isAdmitted(host));
		assertTrue(hooked.isEmpty());
		hosts.put(at(1), () -> ENDPOINT);
		for (int i = 0; i < 40 && hooked.isEmpty(); i++) {
			tick();
		}
		assertEquals(List.of(host), hooked, "admitted again by the sweep");
	}

	@Test
	void aThrowingHookIsCountedAndChangesNothing() {
		hookThrows = true;
		DeviceId a = place(0, ENDPOINT);
		DeviceId b = place(1, ENDPOINT);
		tick();
		assertEquals(2, admission.listenerFailures());
		assertTrue(info(a).online());
		assertTrue(info(b).online());
		assertEquals(2, last.count(NetworkAdmission.Outcome.REGISTERED));
	}

	@Test
	void theHookDoesNotChangeAdmission() {
		// The same scenario without a hook gives the same reports and the same engine state.
		NetworkAdmissionTest plain = new NetworkAdmissionTest();
		NetworkAdmission noHook = new NetworkAdmission(plain.engine, plain.lifecycle, new NetworkAdmission.Hosts() {
			@Override
			public boolean isLive(DeviceId id) {
				return plain.live(id);
			}

			@Override
			public Optional<NetworkDevice> capability(DeviceId id) {
				Supplier<NetworkDevice> host = plain.hosts.get(plain.registry.get(id).orElseThrow().location());
				return host == null ? Optional.empty() : Optional.ofNullable(host.get());
			}
		}, plan -> Optional.empty());
		plain.admission = noHook;
		List<NetworkAdmission.Report> withHook = new ArrayList<>();
		List<NetworkAdmission.Report> without = new ArrayList<>();
		for (NetworkAdmissionTest t : List.of(this, plain)) {
			t.place(0, ROUTER);
			DeviceId e = t.place(1, ENDPOINT);
			t.place(2, null);
			t.tick();
			(t == this ? withHook : without).add(t.last);
			t.unload(e);
			t.tick();
			(t == this ? withHook : without).add(t.last);
			t.reload(e);
			t.tick();
			(t == this ? withHook : without).add(t.last);
		}
		assertEquals(without, withHook);
		assertEquals(plain.engine.snapshot(), engine.snapshot());
		plain.engine.verify();
	}
}
