package dev.nextech.gametest;

import dev.nextech.api.NexTechApi;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.event.EventBus;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkEvent;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.NetworkSnapshot;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.content.diagnostic.DiagnosticDeviceBlockEntity;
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
import java.util.concurrent.atomic.AtomicReference;

/**
 * M4.5 in-world checks: the server's network world follows the real M1 device lifecycle, posts
 * events on the NexTech bus, and saves its configuration through {@code nextech_network.dat}.
 * Diagnostic devices stand in for network devices: no block registers itself with the network
 * before M5, so the tests register the bound device ids the way M5 will.
 */
public final class NetworkGameTests {
	private static final BlockPos A = new BlockPos(1, 1, 1);
	private static final BlockPos B = new BlockPos(3, 1, 1);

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
			Optional<DeviceId> id = helper.getBlockEntity(relative, DiagnosticDeviceBlockEntity.class).deviceId();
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

	private static NetworkDeviceInfo info(DeviceId id) {
		return engine().info(id).orElseThrow(() -> new IllegalStateException(id + " is not a network device"));
	}

	@GameTest(maxTicks = 100)
	public void networkFollowsTheDeviceLifecycleAndPostsEvents(GameTestHelper helper) {
		AtomicReference<DeviceId> id = new AtomicReference<>();
		List<NetworkEvent> events = new CopyOnWriteArrayList<>();
		AtomicReference<EventBus.Subscription> subscription = new AtomicReference<>();
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, id))
				.thenExecute(() -> {
					subscription.set(NexTechApi.get().events().subscribe(NetworkEvent.class, events::add));
					check(helper, network().register(id.get(), NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired())) == NetworkConfigResult.OK,
							"register");
					check(helper, !info(id.get()).online(), "registration alone does not bring a device online");
				})
				.thenWaitUntil(() -> check(helper, info(id.get()).online(), "the NETWORK phase brings the live device online"))
				.thenExecute(() -> {
					check(helper, events.contains(new NetworkEvent.DeviceRegistered(id.get(), NetworkRole.ENDPOINT)), "registered event " + events);
					check(helper, events.contains(new NetworkEvent.AvailabilityChanged(id.get(), NetworkRole.ENDPOINT, true, true)),
							"availability event " + events);
					events.clear();
					helper.setBlock(A, Blocks.AIR); // M1 deletes the record: Removed
				})
				.thenWaitUntil(() -> check(helper, !engine().isRegistered(id.get()), "a deleted device leaves the network"))
				.thenExecute(() -> {
					check(helper, events.contains(new NetworkEvent.DeviceUnregistered(id.get(), NetworkRole.ENDPOINT)), "unregistered event " + events);
					subscription.get().close();
				})
				.thenSucceed();
	}

	// Isolated batch: the chunk handler makes every device in the chunk dormant.
	@GameTest(maxTicks = 120, environment = "nextech-gametest:chunk_isolated_network")
	public void dormantDevicesKeepTheirAddressAndComeBackWithIt(GameTestHelper helper) {
		AtomicReference<DeviceId> router = new AtomicReference<>();
		AtomicReference<DeviceId> host = new AtomicReference<>();
		AtomicReference<Ipv4Address> address = new AtomicReference<>();
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.setBlock(B, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, router))
				.thenWaitUntil(bound(helper, B, host))
				.thenExecute(() -> {
					check(helper, network().register(router.get(), NetworkRole.ROUTER, List.of(InterfaceSpec.wired())) == NetworkConfigResult.OK, "router");
					check(helper, network().register(host.get(), NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired())) == NetworkConfigResult.OK, "host");
					check(helper, engine().connect(new InterfaceRef(host.get(), 0), new InterfaceRef(router.get(), 0)) == NetworkConfigResult.OK, "cable");
				})
				.thenWaitUntil(() -> {
					check(helper, info(host.get()).address().isPresent(), "host addressed");
					address.set(info(host.get()).address().get());
				})
				.thenExecute(() -> {
					// Drives NexTech's chunk handler with the real chunks (a real unload: scripts/server-integration-test.sh).
					// A and B may lie in different chunks, depending on where the test is placed: unload both.
					chunks(helper).forEach(c -> manager().chunkUnloaded(helper.getLevel(), c));
				})
				.thenWaitUntil(() -> check(helper, !info(host.get()).online() && !info(router.get()).online(), "dormant devices go offline"))
				.thenExecute(() -> {
					check(helper, info(host.get()).address().equals(Optional.of(address.get())), "the reservation is kept while dormant");
					check(helper, engine().interfaceInfo(new InterfaceRef(host.get(), 0)).orElseThrow().links().size() == 1, "the cable is kept");
					chunks(helper).forEach(c -> manager().chunkLoaded(helper.getLevel(), c));
				})
				.thenWaitUntil(() -> check(helper, info(host.get()).online() && info(router.get()).online(), "back online after the reload"))
				.thenExecute(() -> check(helper, info(host.get()).address().equals(Optional.of(address.get())), "same address after the reload"))
				.thenSucceed();
	}

	@GameTest(maxTicks = 100)
	public void configurationIsSavedThroughTheWorldSaveFile(GameTestHelper helper) {
		AtomicReference<DeviceId> router = new AtomicReference<>();
		AtomicReference<DeviceId> host = new AtomicReference<>();
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.setBlock(B, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, router))
				.thenWaitUntil(bound(helper, B, host))
				.thenExecute(() -> {
					network().register(router.get(), NetworkRole.ROUTER, List.of(InterfaceSpec.wired()));
					network().register(host.get(), NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired()));
					engine().connect(new InterfaceRef(host.get(), 0), new InterfaceRef(router.get(), 0));
					Ipv4Address routerAddress = engine().lanGroup(new dev.nextech.api.network.LanGroupRef(router.get(), 0)).orElseThrow()
							.subnet().orElseThrow().firstHost();
					engine().setStatic(host.get(), new Ipv4Address(routerAddress.bits() + 9));
				})
				.thenIdle(2)
				.thenExecute(() -> {
					check(helper, network().data().isDirty(), "a configuration change marks the network file dirty");
					// What the server would write, read back into a fresh engine as on the next start.
					NetworkStateSavedData reloaded = NetworkStateSavedData.parse(network().data().write(), (reason, tag) -> {
						throw new IllegalStateException("unexpected backup " + reason);
					});
					NetworkEngine fresh = new NetworkEngine();
					check(helper, reloaded.attach(fresh).issues().isEmpty(), "clean restore");
					NetworkSnapshot live = engine().snapshot();
					check(helper, fresh.snapshot().equals(live), "the saved configuration equals the live one");
					check(helper, fresh.info(host.get()).map(i -> !i.online()).orElse(false), "restored devices start offline");
					check(helper, engine().queuedMessages() == 0 && fresh.queuedMessages() == 0, "no messages stored");
				})
				.thenSucceed();
	}
}
