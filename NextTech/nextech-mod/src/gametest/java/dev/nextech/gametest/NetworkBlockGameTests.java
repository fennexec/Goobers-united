package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.TerminalBlock;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The player network blocks in the world: terminals cabled to a router get addresses and pass
 * redstone signals; a terminal with no cable joins a nearby access point.
 */
public final class NetworkBlockGameTests {
	private static final BlockPos T1 = new BlockPos(1, 1, 1);
	private static final BlockPos ROUTER = new BlockPos(3, 1, 1);
	private static final BlockPos T2 = new BlockPos(5, 1, 1);

	private static NetworkEngine engine() {
		return NexTechRuntime.network().orElseThrow().engine();
	}

	private static CableService cables(GameTestHelper helper) {
		return NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(helper.getLevel());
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

	private static boolean addressed(DeviceId id) {
		return engine().info(id).map(NetworkDeviceInfo::online).orElse(false) && engine().info(id).flatMap(NetworkDeviceInfo::address).isPresent();
	}

	private static void cell(GameTestHelper helper, BlockPos relative) {
		BlockPos p = helper.absolutePos(relative);
		CableService.Result result = cables(helper).place(new CablePos(p.getX(), p.getY(), p.getZ()), null);
		check(helper, result.done(), "cable at " + relative + ": " + result.message());
	}

	private static void uncell(GameTestHelper helper, BlockPos relative) {
		BlockPos p = helper.absolutePos(relative);
		cables(helper).remove(new CablePos(p.getX(), p.getY(), p.getZ()));
	}

	private static boolean lit(GameTestHelper helper, BlockPos relative) {
		return helper.getBlockState(relative).getValue(TerminalBlock.LIT);
	}

	@GameTest(maxTicks = 200)
	public void terminalsCabledToARouterAreAddressedAndPassRedstone(GameTestHelper helper) {
		AtomicReference<DeviceId> t1 = new AtomicReference<>();
		AtomicReference<DeviceId> t2 = new AtomicReference<>();
		AtomicReference<DeviceId> router = new AtomicReference<>();
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1));
		TestPower.powered(helper, T1, NetworkContent.TERMINAL, T1.below());
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		TestPower.powered(helper, T2, NetworkContent.TERMINAL, T2.below());
		helper.startSequence()
				.thenWaitUntil(bound(helper, T1, t1))
				.thenWaitUntil(bound(helper, T2, t2))
				.thenWaitUntil(bound(helper, ROUTER, router))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(router.get()) && engine().isRegistered(t1.get())
						&& engine().isRegistered(t2.get()), "admitted"))
				.thenExecute(() -> cells.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, addressed(t1.get()) && addressed(t2.get()), "both terminals addressed through the router: " + engine().info(t1.get()) + " ROUTER " + engine().info(router.get())))
				.thenExecute(() -> {
					// west face is LAN group 4, east face group 5: two subnets, routed by the router
					check(helper, engine().interfaceInfo(new InterfaceRef(router.get(), 4)).orElseThrow().links().size() == 1, "west face cabled");
					check(helper, engine().interfaceInfo(new InterfaceRef(router.get(), 5)).orElseThrow().links().size() == 1, "east face cabled");
					check(helper, !engine().info(t1.get()).orElseThrow().address().equals(engine().info(t2.get()).orElseThrow().address()), "distinct");
					helper.setBlock(new BlockPos(0, 1, 1), Blocks.REDSTONE_BLOCK);
				})
				.thenWaitUntil(() -> check(helper, lit(helper, T2), "a redstone pulse into one terminal pulses the other"))
				.thenWaitUntil(() -> check(helper, !lit(helper, T2), "the pulse ends"))
				.thenExecute(() -> cells.forEach(c -> uncell(helper, c)))
				.thenSucceed();
	}

	// Own batch: access points of other tests running at the same time would be in range.
	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_wireless_join")
	public void aTerminalWithoutCableJoinsANearbyAccessPoint(GameTestHelper helper) {
		AtomicReference<DeviceId> t1 = new AtomicReference<>();
		AtomicReference<DeviceId> ap = new AtomicReference<>();
		AtomicReference<DeviceId> wireless = new AtomicReference<>();
		BlockPos apPos = new BlockPos(3, 3, 1);
		BlockPos remote = new BlockPos(6, 1, 6);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(3, 2, 1));
		TestPower.powered(helper, T1, NetworkContent.TERMINAL, T1.below());
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		TestPower.powered(helper, apPos, NetworkContent.ACCESS_POINT, apPos.above());
		TestPower.powered(helper, remote, NetworkContent.TERMINAL, remote.below());
		helper.startSequence()
				.thenWaitUntil(bound(helper, T1, t1))
				.thenWaitUntil(bound(helper, apPos, ap))
				.thenWaitUntil(bound(helper, remote, wireless))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(ap.get()) && engine().isRegistered(t1.get())
						&& engine().isRegistered(wireless.get()), "admitted"))
				.thenExecute(() -> cells.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, engine().interfaceInfo(new InterfaceRef(ap.get(), 1)).orElseThrow().wireless().isPresent(),
						"the access point names its network"))
				.thenWaitUntil(() -> check(helper, !engine().interfaceInfo(new InterfaceRef(wireless.get(), 1)).orElseThrow().activeLinks().isEmpty(),
						"the remote terminal joined"))
				.thenWaitUntil(() -> check(helper, addressed(wireless.get()) && addressed(t1.get()), "both addressed"))
				.thenExecute(() -> helper.setBlock(new BlockPos(0, 1, 1), Blocks.REDSTONE_BLOCK))
				.thenWaitUntil(() -> check(helper, lit(helper, remote), "the signal reaches the wireless terminal"))
				.thenExecute(() -> cells.forEach(c -> uncell(helper, c)))
				.thenSucceed();
	}

	@GameTest(maxTicks = 200)
	public void terminalsBehindTwoCabledRoutersReachEachOther(GameTestHelper helper) {
		AtomicReference<DeviceId> t1 = new AtomicReference<>();
		AtomicReference<DeviceId> t2 = new AtomicReference<>();
		AtomicReference<DeviceId> r1 = new AtomicReference<>();
		AtomicReference<DeviceId> r2 = new AtomicReference<>();
		BlockPos router2 = new BlockPos(6, 1, 1);
		BlockPos t2Pos = new BlockPos(8, 1, 1);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1), new BlockPos(5, 1, 1), new BlockPos(7, 1, 1));
		TestPower.powered(helper, T1, NetworkContent.TERMINAL, T1.below());
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		TestPower.powered(helper, router2, NetworkContent.ROUTER, router2.below());
		TestPower.powered(helper, t2Pos, NetworkContent.TERMINAL, t2Pos.below());
		helper.startSequence()
				.thenWaitUntil(bound(helper, T1, t1))
				.thenWaitUntil(bound(helper, t2Pos, t2))
				.thenWaitUntil(bound(helper, ROUTER, r1))
				.thenWaitUntil(bound(helper, router2, r2))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(r1.get()) && engine().isRegistered(r2.get()), "admitted"))
				.thenExecute(() -> cells.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, addressed(t1.get()) && addressed(t2.get()), "both terminals addressed: " + engine().info(t1.get())
						+ " / " + engine().info(t2.get()) + " R1 " + engine().info(r1.get()).map(NetworkDeviceInfo::lanGroups)
						+ " R2 " + engine().info(r2.get()).map(NetworkDeviceInfo::lanGroups)))
				.thenExecute(() -> helper.setBlock(new BlockPos(0, 1, 1), Blocks.REDSTONE_BLOCK))
				.thenWaitUntil(() -> check(helper, lit(helper, t2Pos), "the signal crosses both routers"))
				.thenExecute(() -> cells.forEach(c -> uncell(helper, c)))
				.thenSucceed();
	}

	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_wireless_owner")
	@SuppressWarnings("removal") // vanilla's mock player helper is the only way to get a ServerPlayer here
	public void onlyTheOwnerSecuresAnAccessPointAndAKeyedTerminalJoinsIt(GameTestHelper helper) {
		AtomicReference<DeviceId> ap = new AtomicReference<>();
		AtomicReference<DeviceId> terminal = new AtomicReference<>();
		BlockPos apPos = new BlockPos(3, 3, 1);
		BlockPos remote = new BlockPos(6, 1, 6);
		List<BlockPos> cells = List.of(new BlockPos(3, 2, 1));
		net.minecraft.server.level.ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		net.minecraft.server.level.ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		TestPower.powered(helper, apPos, NetworkContent.ACCESS_POINT, apPos.above());
		helper.getBlockEntity(apPos, DeviceHostBlockEntity.class).setPendingOwner(owner.getUUID());
		TestPower.powered(helper, remote, NetworkContent.TERMINAL, remote.below());
		helper.getBlockEntity(remote, DeviceHostBlockEntity.class).setPendingOwner(owner.getUUID());
		helper.startSequence()
				.thenWaitUntil(bound(helper, apPos, ap))
				.thenWaitUntil(bound(helper, remote, terminal))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(ap.get()) && engine().isRegistered(terminal.get()), "admitted"))
				.thenExecute(() -> cells.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, engine().interfaceInfo(new InterfaceRef(ap.get(), 1)).orElseThrow().wireless().isPresent(), "named"))
				.thenExecute(() -> {
					dev.nextech.mod.content.network.NetworkBlockEntity apHost = helper.getBlockEntity(apPos,
							dev.nextech.mod.content.network.NetworkBlockEntity.class);
					check(helper, apHost.configure(stranger, false, "secret").startsWith("Only the owner"), "a stranger is refused");
					check(helper, engine().interfaceInfo(new InterfaceRef(ap.get(), 1)).orElseThrow().wireless().orElseThrow().key().isEmpty(),
							"still open");
					String result = apHost.configure(owner, false, "secret");
					check(helper, result.contains("secured"), "the owner secures it: " + result);
					// the terminal joined while the network was open; leave it so it must use the key
					check(helper, engine().disassociate(new InterfaceRef(terminal.get(), 1)) == dev.nextech.api.network.NetworkConfigResult.OK,
							"disassociated");
				})
				.thenIdle(45)
				// Access points left by earlier batches may be in range with open networks: check this one only.
				.thenExecute(() -> check(helper, !engine().interfaceInfo(new InterfaceRef(terminal.get(), 1)).orElseThrow().activeLinks()
						.contains(new InterfaceRef(ap.get(), 1)), "without the key the terminal does not join: " + engine().interfaceInfo(new InterfaceRef(terminal.get(), 1))
						+ " AP " + engine().interfaceInfo(new InterfaceRef(ap.get(), 1))))
				.thenExecute(() -> {
					String result = helper.getBlockEntity(remote, dev.nextech.mod.content.network.NetworkBlockEntity.class)
							.configure(owner, false, "secret");
					check(helper, result.contains("key set"), "terminal key: " + result);
					engine().disassociate(new InterfaceRef(terminal.get(), 1)); // in case it sits on another (open) network
				})
				.thenWaitUntil(() -> check(helper, engine().interfaceInfo(new InterfaceRef(terminal.get(), 1)).orElseThrow().activeLinks()
						.contains(new InterfaceRef(ap.get(), 1)), "with the key it joins"))
				.thenExecute(() -> cells.forEach(c -> uncell(helper, c)))
				.thenSucceed();
	}
}
