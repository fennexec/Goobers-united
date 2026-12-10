package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableAttachment;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Hidden network cables in the world (M5.3): laid with the same service the cable item uses, inside
 * blocks, and turned into M4 links by the reconciler.
 */
public final class CableGameTests {
	private static final BlockPos A = new BlockPos(1, 1, 1);
	private static final BlockPos B = new BlockPos(5, 1, 1);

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

	private static boolean online(DeviceId id) {
		return engine().info(id).map(NetworkDeviceInfo::online).orElse(false);
	}

	private static CablePos cell(GameTestHelper helper, BlockPos relative) {
		BlockPos p = helper.absolutePos(relative);
		return new CablePos(p.getX(), p.getY(), p.getZ());
	}

	private static Optional<InterfaceRef> linkOf(DeviceId id) {
		return engine().interfaceInfo(new InterfaceRef(id, 0)).flatMap(i -> i.links().stream().findFirst());
	}

	/** Lays cells from just after A to just before B along +x, as a player would, one after another. */
	private static void lay(GameTestHelper helper) {
		CablePos last = null;
		for (int x = A.getX() + 1; x < B.getX(); x++) {
			CablePos at = cell(helper, new BlockPos(x, 1, 1));
			CableService.Result result = cables(helper).place(at, last);
			check(helper, result.done(), "placing at " + x + ": " + result.message());
			last = at;
		}
	}

	@GameTest(maxTicks = 200)
	public void cableInsideBlocksConnectsTwoDevicesAndRemovingItDisconnects(GameTestHelper helper) {
		AtomicReference<DeviceId> a = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.setBlock(B, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.setBlock(new BlockPos(3, 1, 1), Blocks.STONE); // a cable runs inside this block
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, a))
				.thenWaitUntil(bound(helper, B, b))
				.thenWaitUntil(() -> check(helper, online(a.get()) && online(b.get()), "both online"))
				.thenExecute(() -> lay(helper))
				.thenWaitUntil(() -> check(helper, linkOf(a.get()).equals(Optional.of(new InterfaceRef(b.get(), 0))), "linked by the cable"))
				.thenExecute(() -> {
					check(helper, helper.getBlockState(new BlockPos(3, 1, 1)).is(Blocks.STONE), "the block is unchanged");
					check(helper, helper.getLevel().getChunkAt(helper.absolutePos(new BlockPos(3, 1, 1))).hasAttached(CableAttachment.TYPE),
							"the cable is chunk data");
					check(helper, cables(helper).index().contains(helper.absolutePos(A).getX() >> 4, helper.absolutePos(A).getZ() >> 4)
							|| cables(helper).index().anchoredCount() > 0, "the chunk is listed");
					check(helper, cables(helper).remove(cell(helper, new BlockPos(3, 1, 1))).done(), "removed");
				})
				.thenWaitUntil(() -> check(helper, linkOf(a.get()).isEmpty() && linkOf(b.get()).isEmpty(), "unlinked after removal"))
				.thenExecute(() -> {
					// cleanup: the cells stay chunk data otherwise
					cables(helper).remove(cell(helper, new BlockPos(2, 1, 1)));
					cables(helper).remove(cell(helper, new BlockPos(4, 1, 1)));
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 200)
	public void breakingADeviceAndReplacingItRelinks(GameTestHelper helper) {
		AtomicReference<DeviceId> a = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> b2 = new AtomicReference<>();
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.setBlock(B, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, a))
				.thenWaitUntil(bound(helper, B, b))
				.thenWaitUntil(() -> check(helper, online(a.get()) && online(b.get()), "both online"))
				.thenExecute(() -> lay(helper))
				.thenWaitUntil(() -> check(helper, linkOf(a.get()).isPresent(), "linked"))
				.thenExecute(() -> helper.setBlock(B, Blocks.AIR))
				.thenWaitUntil(() -> check(helper, linkOf(a.get()).isEmpty(), "the device's removal ends the link"))
				.thenExecute(() -> helper.setBlock(B, NexTechContent.DIAGNOSTIC_DEVICE))
				.thenWaitUntil(bound(helper, B, b2))
				.thenWaitUntil(() -> check(helper, linkOf(a.get()).equals(Optional.of(new InterfaceRef(b2.get(), 0))),
						"the new device is linked through the same cable"))
				.thenExecute(() -> {
					for (int x = 2; x < 5; x++) {
						cables(helper).remove(cell(helper, new BlockPos(x, 1, 1)));
					}
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 60)
	public void placementIntoADeviceIsRefusedAndALoopIsNeverClosed(GameTestHelper helper) {
		AtomicReference<DeviceId> a = new AtomicReference<>();
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, a))
				.thenExecute(() -> {
					check(helper, !cables(helper).place(cell(helper, A), null).done(), "not inside a device");
					// a 2x2 square: the fourth cell may link only one way
					BlockPos[] square = {new BlockPos(1, 3, 1), new BlockPos(2, 3, 1), new BlockPos(2, 3, 2), new BlockPos(1, 3, 2)};
					CablePos last = null;
					for (BlockPos p : square) {
						check(helper, cables(helper).place(cell(helper, p), last).done(), "placed " + p);
						last = cell(helper, p);
					}
					String info = cables(helper).world().cellAt(cell(helper, square[3])) + "";
					check(helper, Integer.bitCount(cables(helper).world().cellAt(cell(helper, square[3]))) == 1, "no loop: " + info);
					for (BlockPos p : square) {
						cables(helper).remove(cell(helper, p));
					}
				})
				.thenSucceed();
	}
}
