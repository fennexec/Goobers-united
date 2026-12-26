package dev.nextech.gametest;

import dev.nextech.api.ApiVersion;
import dev.nextech.api.NexTechApi;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.event.EventBus;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.DeliveryResult;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkEndpoint;
import dev.nextech.api.network.NetworkService;
import dev.nextech.api.network.SendResult;
import dev.nextech.api.network.NetworkEvent;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.core.network.HandlerInstaller;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.NetworkSnapshot;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.network.NetworkStateSavedData;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * In-world checks of the network world through the real Fabric lifecycle: M4.5 (lifecycle, events,
 * persistence), M5.1 (admission) and M5.2 (handler installation, endpoints). Devices join the network only through their
 * {@code nextech:network_device} capability: the diagnostic device is an endpoint, and the test-only
 * {@code nextech-gametest:test_router} ({@link TestNetworkContent}) is a router. No test registers a
 * device by hand.
 */
public final class NetworkGameTests {
	private static final BlockPos A = new BlockPos(1, 1, 1);
	private static final BlockPos B = new BlockPos(3, 1, 1);
	private static final NamespacedId CHANNEL = NamespacedId.of("nextech-gametest", "probe");

	private static NetworkWorld network() {
		return NexTechRuntime.network().orElseThrow(() -> new IllegalStateException("network world not running"));
	}

	private static NetworkEngine engine() {
		return network().engine();
	}

	private static DeviceManager manager() {
		return NexTechRuntime.devices().orElseThrow();
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static Runnable bound(GameTestHelper helper, BlockPos relative, AtomicReference<DeviceId> out) {
		return () -> {
			Optional<DeviceId> id = helper.getBlockEntity(relative, DeviceHostBlockEntity.class).deviceId();
			check(helper, id.isPresent(), "host at " + relative + " not bound yet");
			out.set(id.get());
		};
	}

	/** The distinct chunks holding A and B. */
	private static List<LevelChunk> chunks(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		LevelChunk a = level.getChunkAt(helper.absolutePos(A));
		LevelChunk b = level.getChunkAt(helper.absolutePos(B));
		return a == b ? List.of(a) : List.of(a, b);
	}

	private static void unloadChunks(GameTestHelper helper) {
		chunks(helper).forEach(c -> manager().chunkUnloaded(helper.getLevel(), c));
	}

	private static void loadChunks(GameTestHelper helper) {
		chunks(helper).forEach(c -> manager().chunkLoaded(helper.getLevel(), c));
	}

	private static NetworkDeviceInfo info(DeviceId id) {
		return engine().info(id).orElseThrow(() -> new IllegalStateException(id + " is not a network device"));
	}

	private static boolean online(DeviceId id) {
		return engine().info(id).map(NetworkDeviceInfo::online).orElse(false);
	}

	@GameTest(maxTicks = 100)
	public void networkFollowsTheDeviceLifecycleAndPostsEvents(GameTestHelper helper) {
		AtomicReference<DeviceId> id = new AtomicReference<>();
		List<NetworkEvent> events = new CopyOnWriteArrayList<>();
		EventBus.Subscription subscription = NexTechApi.get().events().subscribe(NetworkEvent.class, events::add);
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, id))
				.thenWaitUntil(() -> check(helper, online(id.get()), "the capability admits the live device and the NETWORK phase brings it online"))
				.thenExecute(() -> {
					check(helper, info(id.get()).role() == NetworkRole.ENDPOINT, "declared role");
					check(helper, info(id.get()).interfaces().size() == 1, "one wired interface (D2)");
					check(helper, network().admission().isAdmitted(id.get()), "admitted");
					check(helper, events.stream().filter(e -> e.equals(new NetworkEvent.DeviceRegistered(id.get(), NetworkRole.ENDPOINT))).count() == 1,
							"registered once " + events);
					check(helper, events.contains(new NetworkEvent.AvailabilityChanged(id.get(), NetworkRole.ENDPOINT, true, true)),
							"availability event " + events);
					events.clear();
					helper.setBlock(A, Blocks.AIR); // M1 deletes the record: Removed
				})
				.thenWaitUntil(() -> check(helper, !engine().isRegistered(id.get()), "a deleted device leaves the network"))
				.thenExecute(() -> {
					check(helper, events.contains(new NetworkEvent.DeviceUnregistered(id.get(), NetworkRole.ENDPOINT)), "unregistered event " + events);
					check(helper, !network().admission().isAdmitted(id.get()), "forgotten");
					subscription.close();
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 60)
	public void devicesWithoutTheNetworkCapabilityAreNeverRegistered(GameTestHelper helper) {
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.setBlock(A, EnergyContent.BATTERY);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, id))
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, !engine().isRegistered(id.get()), "an energy device is not a network device");
					check(helper, !network().admission().isAdmitted(id.get()), "not admitted");
				})
				.thenSucceed();
	}

	// Isolated batch: the chunk handler makes every device in the chunk dormant.
	@GameTest(maxTicks = 160, environment = "nextech-gametest:chunk_isolated_network")
	public void dormantDevicesKeepTheirAddressAndComeBackWithIt(GameTestHelper helper) {
		AtomicReference<DeviceId> router = new AtomicReference<>();
		AtomicReference<DeviceId> host = new AtomicReference<>();
		AtomicReference<Ipv4Address> address = new AtomicReference<>();
		helper.setBlock(A, TestNetworkContent.TEST_ROUTER);
		helper.setBlock(B, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, router))
				.thenWaitUntil(bound(helper, B, host))
				.thenWaitUntil(() -> check(helper, online(router.get()) && online(host.get()), "both admitted and online"))
				.thenExecute(() -> {
					check(helper, info(router.get()).role() == NetworkRole.ROUTER, "the test router declares ROUTER");
					check(helper, engine().connect(new InterfaceRef(host.get(), 0), new InterfaceRef(router.get(), 0)) == NetworkConfigResult.OK, "cable");
				})
				.thenWaitUntil(() -> {
					check(helper, info(host.get()).address().isPresent(), "host addressed");
					address.set(info(host.get()).address().get());
				})
				.thenExecute(() -> {
					check(helper, engine().listen(host.get(), CHANNEL, message -> {
					}) == NetworkConfigResult.OK, "listen");
					check(helper, engine().handlerCount(host.get()) == 1, "one handler");
					// Drives NexTech's chunk handler with the real chunks (a real unload: scripts/server-integration-test.sh).
					unloadChunks(helper);
				})
				.thenWaitUntil(() -> check(helper, !online(host.get()) && !online(router.get()), "dormant devices go offline"))
				.thenExecute(() -> {
					check(helper, engine().handlerCount(host.get()) == 0, "handlers are removed when the device goes offline");
					check(helper, !network().admission().isAdmitted(host.get()), "admission is revoked with the binding");
					check(helper, info(host.get()).address().equals(Optional.of(address.get())), "the reservation is kept while dormant");
					check(helper, engine().interfaceInfo(new InterfaceRef(host.get(), 0)).orElseThrow().links().size() == 1, "the cable is kept");
					loadChunks(helper);
				})
				.thenWaitUntil(() -> check(helper, online(host.get()) && online(router.get()), "back online after the reload"))
				.thenExecute(() -> check(helper, info(host.get()).address().equals(Optional.of(address.get())), "same address after the reload"))
				.thenSucceed();
	}

	// Isolated batch: changes the test router's declaration and rebinds hosts through the chunk handler.
	@GameTest(maxTicks = 240, environment = "nextech-gametest:chunk_isolated_reconfigure")
	public void aChangedDeclarationReconfiguresThroughTheLifecycle(GameTestHelper helper) {
		TestNetworkContent.reset(helper.absolutePos(A));
		AtomicReference<DeviceId> router = new AtomicReference<>();
		AtomicReference<DeviceId> host = new AtomicReference<>();
		AtomicReference<Ipv4Address> address = new AtomicReference<>();
		AtomicInteger stored = new AtomicInteger();
		List<NetworkEvent> events = new CopyOnWriteArrayList<>();
		AtomicReference<EventBus.Subscription> subscription = new AtomicReference<>();
		helper.setBlock(A, TestNetworkContent.TEST_ROUTER);
		helper.setBlock(B, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, router))
				.thenWaitUntil(bound(helper, B, host))
				.thenWaitUntil(() -> check(helper, online(router.get()) && online(host.get()), "both online"))
				.thenExecute(() -> check(helper, engine().connect(new InterfaceRef(host.get(), 0), new InterfaceRef(router.get(), 0)) == NetworkConfigResult.OK,
						"cable"))
				.thenWaitUntil(() -> {
					check(helper, info(host.get()).address().isPresent(), "host addressed");
					address.set(info(host.get()).address().get());
					stored.set(network().data().settings().size());
				})
				.thenExecute(() -> {
					// Compatible change: a second port in a new LAN group. Nothing is set aside.
					TestNetworkContent.setInterfaces(helper.absolutePos(A), List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(1)));
					subscription.set(NexTechApi.get().events().subscribe(NetworkEvent.class, events::add));
					unloadChunks(helper);
					loadChunks(helper);
				})
				.thenWaitUntil(() -> check(helper, online(router.get()) && info(router.get()).interfaces().size() == 2, "reconfigured and back online"))
				.thenWaitUntil(() -> check(helper, online(host.get()), "host back online"))
				.thenExecute(() -> {
					check(helper, info(host.get()).address().equals(Optional.of(address.get())), "the kept port and group keep the host's address");
					check(helper, engine().lanGroup(new LanGroupRef(router.get(), 1)).isPresent(), "the new LAN group exists");
					check(helper, network().data().settings().size() == stored.get(), "nothing set aside");
					check(helper, events.stream().noneMatch(e -> e instanceof NetworkEvent.DeviceUnregistered), "same identity: " + events);
					// Incompatible change: port 0 moves to LAN group 1, so its cable is set aside.
					TestNetworkContent.setInterfaces(helper.absolutePos(A), List.of(InterfaceSpec.wired(1)));
					unloadChunks(helper);
					loadChunks(helper);
				})
				.thenWaitUntil(() -> check(helper, online(router.get()) && info(router.get()).interfaces().getFirst().lanGroup() == 1, "reconfigured again"))
				.thenExecute(() -> {
					check(helper, engine().interfaceInfo(new InterfaceRef(host.get(), 0)).orElseThrow().links().isEmpty(), "the cable was removed");
					check(helper, network().data().settings().size() == stored.get() + 1, "and kept in the network file: "
							+ network().data().settings().size());
					check(helper, network().data().isDirty(), "the file is marked dirty");
					TestNetworkContent.reset(helper.absolutePos(A));
					subscription.get().close();
				})
				.thenSucceed();
	}

	private static Optional<NetworkSnapshot.DeviceEntry> entry(DeviceId id) {
		return engine().snapshot().devices().stream().filter(d -> d.id().equals(id)).findFirst();
	}

	// Isolated batch: the router's declaration starts failing without any rebind (the re-check sweep).
	@GameTest(maxTicks = 200, environment = "nextech-gametest:chunk_isolated_declaration_failure")
	public void aDeclarationThatStartsFailingTakesTheDeviceOfflineWithoutARebind(GameTestHelper helper) {
		TestNetworkContent.reset(helper.absolutePos(A));
		AtomicReference<DeviceId> router = new AtomicReference<>();
		AtomicReference<NetworkSnapshot.DeviceEntry> before = new AtomicReference<>();
		helper.setBlock(A, TestNetworkContent.TEST_ROUTER);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, router))
				.thenWaitUntil(() -> check(helper, online(router.get()), "admitted and online"))
				.thenExecute(() -> {
					before.set(entry(router.get()).orElseThrow());
					check(helper, engine().listen(router.get(), CHANNEL, m -> {
					}) != NetworkConfigResult.OK, "routers take no handlers (M4)");
					TestNetworkContent.setThrowing(helper.absolutePos(A), true);
				})
				.thenWaitUntil(() -> check(helper, !online(router.get()), "the failing declaration takes it offline (no rebind)"))
				.thenExecute(() -> {
					check(helper, !network().admission().isAdmitted(router.get()), "admission revoked");
					check(helper, engine().isRegistered(router.get()), "record retained");
					check(helper, entry(router.get()).orElseThrow().equals(before.get()), "record unchanged");
					TestNetworkContent.setThrowing(helper.absolutePos(A), false);
				})
				.thenWaitUntil(() -> check(helper, online(router.get()), "admitted again once the declaration works (no rebind)"))
				.thenExecute(() -> {
					check(helper, entry(router.get()).orElseThrow().equals(before.get()), "record still unchanged");
					TestNetworkContent.reset(helper.absolutePos(A));
				})
				.thenSucceed();
	}

	// Isolated batch: the router is rebound without the capability, then with it again.
	@GameTest(maxTicks = 200, environment = "nextech-gametest:chunk_isolated_capability_loss")
	public void aHostReboundWithoutTheCapabilityStaysOfflineAndKeepsItsRecord(GameTestHelper helper) {
		TestNetworkContent.reset(helper.absolutePos(A));
		AtomicReference<DeviceId> router = new AtomicReference<>();
		AtomicReference<DeviceId> host = new AtomicReference<>();
		AtomicReference<NetworkSnapshot.DeviceEntry> before = new AtomicReference<>();
		helper.setBlock(A, TestNetworkContent.TEST_ROUTER);
		helper.setBlock(B, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, router))
				.thenWaitUntil(bound(helper, B, host))
				.thenWaitUntil(() -> check(helper, online(router.get()) && online(host.get()), "both online"))
				.thenExecute(() -> check(helper, engine().connect(new InterfaceRef(host.get(), 0), new InterfaceRef(router.get(), 0)) == NetworkConfigResult.OK,
						"cable"))
				.thenWaitUntil(() -> check(helper, info(host.get()).address().isPresent(), "host addressed"))
				.thenExecute(() -> {
					before.set(entry(router.get()).orElseThrow());
					TestNetworkContent.setWithoutCapability(helper.absolutePos(A), true);
					unloadChunks(helper);
					loadChunks(helper);
				})
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(A, DeviceHostBlockEntity.class).deviceId().isPresent()
						&& manager().liveHost(router.get()).isPresent(), "router host bound again"))
				.thenIdle(3)
				.thenExecute(() -> {
					check(helper, !online(router.get()), "a live host without the capability is never online");
					check(helper, !network().admission().isAdmitted(router.get()), "not admitted");
					check(helper, engine().isRegistered(router.get()), "record retained (M5-Q11)");
					check(helper, entry(router.get()).orElseThrow().equals(before.get()), "record unchanged");
					check(helper, info(host.get()).address().isEmpty(), "its LAN has no gateway while it is offline");
					TestNetworkContent.setWithoutCapability(helper.absolutePos(A), false);
					unloadChunks(helper);
					loadChunks(helper);
				})
				.thenWaitUntil(() -> check(helper, online(router.get()) && online(host.get()), "back online once rebound with the capability"))
				.thenWaitUntil(() -> check(helper, info(host.get()).address().isPresent(), "host addressed again"))
				.thenExecute(() -> TestNetworkContent.reset(helper.absolutePos(A)))
				.thenSucceed();
	}

	@GameTest(maxTicks = 100)
	public void configurationIsSavedThroughTheWorldSaveFile(GameTestHelper helper) {
		AtomicReference<DeviceId> router = new AtomicReference<>();
		AtomicReference<DeviceId> host = new AtomicReference<>();
		helper.setBlock(A, TestNetworkContent.TEST_ROUTER);
		helper.setBlock(B, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, router))
				.thenWaitUntil(bound(helper, B, host))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(router.get()) && engine().isRegistered(host.get()), "both admitted"))
				.thenExecute(() -> {
					engine().connect(new InterfaceRef(host.get(), 0), new InterfaceRef(router.get(), 0));
					Ipv4Address routerAddress = engine().lanGroup(new LanGroupRef(router.get(), 0)).orElseThrow()
							.subnet().orElseThrow().firstHost();
					engine().setStatic(host.get(), new Ipv4Address(routerAddress.bits() + 9));
				})
				.thenIdle(2)
				.thenExecute(() -> {
					network().markDirtyIfChanged(); // what BEFORE_SAVE does before every save
					check(helper, network().data().isDirty(), "a configuration change marks the network file dirty before the save");
					// What the server would write, read back into a fresh engine as on the next start.
					NetworkStateSavedData reloaded = NetworkStateSavedData.parse(network().data().write(), (reason, tag) -> {
						throw new IllegalStateException("unexpected backup " + reason);
					});
					check(helper, network().data().write().getIntOr("schema_version", -1) == NetworkStateSavedData.SCHEMA_VERSION, "schema 2");
					NetworkEngine fresh = new NetworkEngine();
					check(helper, reloaded.attach(fresh).issues().isEmpty(), "clean restore");
					NetworkSnapshot live = engine().snapshot();
					check(helper, fresh.snapshot().equals(live), "the saved configuration equals the live one");
					check(helper, fresh.info(host.get()).map(i -> !i.online()).orElse(false), "restored devices start offline");
					check(helper, engine().queuedMessages() == 0 && fresh.queuedMessages() == 0, "no messages stored");
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ M5.2: handlers and endpoints

	private static final BlockPos R = new BlockPos(5, 1, 1);

	private static HandlerInstaller.Status status(DeviceId id) {
		return network().installer().status(id);
	}

	private static boolean installed(DeviceId id, int handlers) {
		HandlerInstaller.Status s = status(id);
		return handlers == 0 ? s.state() == HandlerInstaller.InstallState.INSTALLED_NO_HANDLERS
				: s.state() == HandlerInstaller.InstallState.INSTALLED && s.handlers() == handlers;
	}

	@GameTest(maxTicks = 200)
	public void messagesFlowThroughInstalledHandlersAndEndpoints(GameTestHelper helper) {
		BlockPos absA = helper.absolutePos(A);
		BlockPos absB = helper.absolutePos(B);
		BlockPos absR = helper.absolutePos(R);
		TestNetworkContent.resetEndpoint(absA);
		TestNetworkContent.resetEndpoint(absB);
		TestNetworkContent.setInterfaces(absR, List.of(InterfaceSpec.wired(), InterfaceSpec.wired()));
		AtomicReference<DeviceId> a = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> r = new AtomicReference<>();
		List<DeliveryResult> results = new CopyOnWriteArrayList<>();
		helper.setBlock(R, TestNetworkContent.TEST_ROUTER);
		helper.setBlock(A, TestNetworkContent.TEST_ENDPOINT);
		helper.setBlock(B, TestNetworkContent.TEST_ENDPOINT);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, a))
				.thenWaitUntil(bound(helper, B, b))
				.thenWaitUntil(bound(helper, R, r))
				.thenWaitUntil(() -> check(helper, online(a.get()) && online(b.get()) && online(r.get()), "all online"))
				.thenExecute(() -> {
					check(helper, engine().connect(new InterfaceRef(a.get(), 0), new InterfaceRef(r.get(), 0)) == NetworkConfigResult.OK, "cable a");
					check(helper, engine().connect(new InterfaceRef(b.get(), 0), new InterfaceRef(r.get(), 1)) == NetworkConfigResult.OK, "cable b");
				})
				.thenWaitUntil(() -> check(helper, info(a.get()).address().isPresent() && info(b.get()).address().isPresent(), "addressed"))
				.thenWaitUntil(() -> check(helper, installed(a.get(), 1) && installed(b.get(), 1), "installed: " + status(a.get()).describe()))
				.thenExecute(() -> {
					check(helper, status(a.get()).endpoint() == HandlerInstaller.EndpointState.USABLE, "endpoint usable");
					check(helper, TestNetworkContent.endpoints(absA).size() == 1, "attached once");
					check(helper, status(r.get()).state() == HandlerInstaller.InstallState.INSTALLED_NO_HANDLERS, "a router without message capabilities");
					NetworkEndpoint endpoint = TestNetworkContent.endpoints(absA).getLast();
					check(helper, endpoint.device().equals(a.get()), "bound to its own device");
					check(helper, endpoint.send(b.get(), TestNetworkContent.PROBE, MessagePayload.ofUtf8("hi"), (id, result) -> results.add(result))
							.result() == SendResult.ACCEPTED, "accepted");
				})
				.thenWaitUntil(() -> check(helper, TestNetworkContent.received(absB).size() == 1 && results.equals(List.of(DeliveryResult.DELIVERED)),
						"delivered " + results))
				.thenExecute(() -> {
					check(helper, TestNetworkContent.received(absB).getFirst().source().equals(a.get()), "sent as a");
					check(helper, ApiVersion.string().equals("1.2"), "API 1.2");
					NetworkService service = NexTechApi.get().network().orElseThrow();
					check(helper, service.isOnline(a.get()), "service reads the engine");
					check(helper, service.route(a.get(), b.get()).equals(engine().route(a.get(), b.get())), "same route");
					AtomicReference<Throwable> serviceOff = new AtomicReference<>();
					AtomicReference<Throwable> endpointOff = new AtomicReference<>();
					Thread other = new Thread(() -> {
						try {
							service.isOnline(a.get());
						} catch (Throwable t) {
							serviceOff.set(t);
						}
						try {
							TestNetworkContent.endpoints(absA).getLast().isValid();
						} catch (Throwable t) {
							endpointOff.set(t);
						}
					});
					other.start();
					try {
						other.join();
					} catch (InterruptedException e) {
						throw new IllegalStateException(e);
					}
					check(helper, serviceOff.get() instanceof IllegalStateException, "service refuses other threads: " + serviceOff.get());
					check(helper, endpointOff.get() instanceof IllegalStateException, "endpoint refuses other threads: " + endpointOff.get());
					TestNetworkContent.reset(absR);
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 120)
	public void breakingTheBlockEndsItsEndpointAndHandlers(GameTestHelper helper) {
		BlockPos absA = helper.absolutePos(A);
		TestNetworkContent.resetEndpoint(absA);
		AtomicReference<DeviceId> a = new AtomicReference<>();
		AtomicReference<DeviceId> diag = new AtomicReference<>();
		helper.setBlock(A, TestNetworkContent.TEST_ENDPOINT);
		helper.setBlock(B, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, a))
				.thenWaitUntil(bound(helper, B, diag))
				.thenWaitUntil(() -> check(helper, installed(a.get(), 1), "installed"))
				.thenWaitUntil(() -> check(helper, installed(diag.get(), 0), "the diagnostic device installs without handlers"))
				.thenExecute(() -> {
					NetworkEndpoint endpoint = TestNetworkContent.endpoints(absA).getLast();
					check(helper, endpoint.isValid(), "valid");
					helper.setBlock(A, Blocks.AIR);
					check(helper, !endpoint.isValid(), "ended at once with the binding");
					check(helper, endpoint.send(diag.get(), TestNetworkContent.PROBE, MessagePayload.ofUtf8("x")).result() == SendResult.SOURCE_UNAVAILABLE,
							"refused");
					check(helper, engine().handlerCount(a.get()) == 0, "handlers removed at once");
				})
				.thenWaitUntil(() -> check(helper, !engine().isRegistered(a.get()), "removed"))
				.thenExecute(() -> check(helper, status(a.get()).state() == HandlerInstaller.InstallState.OFFLINE, "offline"))
				.thenSucceed();
	}

	@GameTest(maxTicks = 160)
	public void devicesSharingASenderObjectAreRefusedUntilOneRemains(GameTestHelper helper) {
		BlockPos absA = helper.absolutePos(A);
		BlockPos absB = helper.absolutePos(B);
		String group = "shared@" + absA.toShortString();
		TestNetworkContent.resetEndpoint(absA);
		TestNetworkContent.resetEndpoint(absB);
		TestNetworkContent.setSharedSender(absA, group);
		TestNetworkContent.setSharedSender(absB, group);
		AtomicReference<DeviceId> a = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		helper.setBlock(A, TestNetworkContent.TEST_ENDPOINT);
		helper.setBlock(B, TestNetworkContent.TEST_ENDPOINT);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, a))
				.thenWaitUntil(bound(helper, B, b))
				.thenWaitUntil(() -> check(helper, online(a.get()) && online(b.get()), "online"))
				.thenWaitUntil(() -> check(helper, status(a.get()).state() == HandlerInstaller.InstallState.SHARED_SENDER_CONFLICT
						&& status(b.get()).state() == HandlerInstaller.InstallState.SHARED_SENDER_CONFLICT, "both refused: " + status(a.get()).describe()))
				.thenIdle(10)
				.thenExecute(() -> {
					check(helper, engine().handlerCount(a.get()) == 0 && engine().handlerCount(b.get()) == 0, "no handlers either");
					check(helper, status(a.get()).state() == HandlerInstaller.InstallState.SHARED_SENDER_CONFLICT, "still refused");
					helper.setBlock(B, Blocks.AIR);
				})
				.thenWaitUntil(() -> check(helper, installed(a.get(), 1) && status(a.get()).endpoint() == HandlerInstaller.EndpointState.USABLE,
						"installed once the conflict ends: " + status(a.get()).describe()))
				.thenExecute(() -> {
					TestNetworkContent.setSharedSender(absA, null);
					TestNetworkContent.setSharedSender(absB, null);
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 100)
	public void anInvalidDeclarationInstallsNothingAndKeepsTheDeviceOnline(GameTestHelper helper) {
		BlockPos absA = helper.absolutePos(A);
		TestNetworkContent.resetEndpoint(absA);
		TestNetworkContent.setInvalidHandlers(absA, true);
		AtomicReference<DeviceId> a = new AtomicReference<>();
		helper.setBlock(A, TestNetworkContent.TEST_ENDPOINT);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, a))
				.thenWaitUntil(() -> check(helper, status(a.get()).state() == HandlerInstaller.InstallState.FAILED, "failed: " + status(a.get()).describe()))
				.thenExecute(() -> {
					check(helper, online(a.get()), "still online");
					check(helper, engine().handlerCount(a.get()) == 0, "no handlers");
					check(helper, TestNetworkContent.endpoints(absA).isEmpty(), "no endpoint");
					TestNetworkContent.setInvalidHandlers(absA, false);
				})
				.thenSucceed();
	}

	// Isolated batch: the chunk handler makes every device in the chunk dormant.
	@GameTest(maxTicks = 200, environment = "nextech-gametest:chunk_isolated_messaging")
	public void unloadingEndsTheInstallationAndReloadingGivesANewOne(GameTestHelper helper) {
		BlockPos absA = helper.absolutePos(A);
		BlockPos absB = helper.absolutePos(B);
		TestNetworkContent.resetEndpoint(absA);
		TestNetworkContent.resetEndpoint(absB);
		AtomicReference<DeviceId> a = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<NetworkEndpoint> first = new AtomicReference<>();
		helper.setBlock(A, TestNetworkContent.TEST_ENDPOINT);
		helper.setBlock(B, TestNetworkContent.TEST_ENDPOINT);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, a))
				.thenWaitUntil(bound(helper, B, b))
				.thenWaitUntil(() -> check(helper, installed(a.get(), 1) && installed(b.get(), 1), "installed"))
				.thenExecute(() -> {
					first.set(TestNetworkContent.endpoints(absA).getLast());
					check(helper, first.get().isValid(), "valid");
					unloadChunks(helper);
					check(helper, !first.get().isValid(), "the endpoint ends with the unload, before any tick");
					check(helper, engine().handlerCount(a.get()) == 0 && engine().handlerCount(b.get()) == 0, "handlers removed at once");
				})
				.thenWaitUntil(() -> check(helper, !online(a.get()) && status(a.get()).state() == HandlerInstaller.InstallState.OFFLINE, "offline"))
				.thenExecute(() -> loadChunks(helper))
				.thenWaitUntil(() -> check(helper, installed(a.get(), 1) && installed(b.get(), 1), "installed again: " + status(a.get()).describe()))
				.thenExecute(() -> {
					List<NetworkEndpoint> all = TestNetworkContent.endpoints(absA);
					check(helper, all.size() == 2, "a new endpoint for the new binding: " + all.size());
					check(helper, all.getLast() != first.get() && all.getLast().isValid(), "the new endpoint works");
					check(helper, !first.get().isValid(), "the old one never comes back");
					check(helper, first.get().send(b.get(), TestNetworkContent.PROBE, MessagePayload.ofUtf8("x")).result() == SendResult.SOURCE_UNAVAILABLE,
							"old endpoint refused");
				})
				.thenSucceed();
	}
}
