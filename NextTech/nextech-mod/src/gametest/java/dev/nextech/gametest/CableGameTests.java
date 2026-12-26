package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CableChunkData;
import dev.nextech.core.network.cable.CableLayer;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableAttachment;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.cable.CableTestAccess;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.List;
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

	// ------------------------------------------------------------------ typed layers (H1)

	private static LevelChunk chunkOf(GameTestHelper helper, BlockPos relative) {
		return helper.getLevel().getChunkAt(helper.absolutePos(relative));
	}

	private static int keyOf(GameTestHelper helper, BlockPos relative) {
		BlockPos p = helper.absolutePos(relative);
		return CableChunkData.localKey(p.getX() & 15, p.getZ() & 15, p.getY() - helper.getLevel().getMinY());
	}

	private static List<String> describe(GameTestHelper helper, BlockPos relative) {
		List<String> lines = new ArrayList<>();
		cables(helper).describe(cell(helper, relative), (label, value) -> lines.add(label + ": " + value));
		return lines;
	}

	/**
	 * Energy cells (written with the new encoder; nothing places them in H1) share a chunk and a
	 * position with live network cables: the chunk becomes format version 2, the network cables keep
	 * working and can still be edited, and removing the energy cells makes it version 1 again.
	 */
	@GameTest(maxTicks = 300)
	public void typedCellsLiveBesideNetworkCables(GameTestHelper helper) {
		AtomicReference<DeviceId> a = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		BlockPos shared = new BlockPos(3, 1, 1);
		BlockPos above = new BlockPos(3, 2, 1);
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.setBlock(B, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.setBlock(shared, Blocks.STONE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, a))
				.thenWaitUntil(bound(helper, B, b))
				.thenWaitUntil(() -> check(helper, online(a.get()) && online(b.get()), "both online"))
				.thenExecute(() -> lay(helper))
				.thenWaitUntil(() -> check(helper, linkOf(a.get()).equals(Optional.of(new InterfaceRef(b.get(), 0))), "linked by the cable"))
				.thenExecute(() -> {
					LevelChunk chunk = chunkOf(helper, shared);
					CableTestAccess.write(chunk, CableTestAccess.read(chunk).withCell(keyOf(helper, shared), CableLayer.ENERGY_COPPER, 0)
							.withCell(keyOf(helper, above), CableLayer.ENERGY_REINFORCED, 0));
					check(helper, CableTestAccess.raw(chunk).version() == CableChunkData.V2, "the chunk is now format version 2");
					check(helper, describe(helper, shared).stream().anyMatch(l -> l.startsWith("chunk layers: format v2,")
							&& l.contains("energy copper 1") && l.contains("energy reinforced 1")), "the analyzer line names the layers: " + describe(helper, shared));
					check(helper, describe(helper, shared).contains("cable: linked west, east"), "the network cell at the shared position is unchanged: "
							+ describe(helper, shared));
				})
				.thenIdle(10)
				.thenExecute(() -> check(helper, linkOf(a.get()).equals(Optional.of(new InterfaceRef(b.get(), 0))), "still linked beside the energy cells"))
				.thenExecute(() -> check(helper, cables(helper).remove(cell(helper, shared)).done(), "the network cell is removed"))
				.thenWaitUntil(() -> check(helper, linkOf(a.get()).isEmpty(), "unlinked"))
				.thenExecute(() -> {
					CableChunkData data = CableTestAccess.read(chunkOf(helper, shared));
					check(helper, data.lookup(keyOf(helper, shared)) == CableChunkData.NO_CELL, "no network cell there");
					check(helper, data.lookup(keyOf(helper, shared), CableLayer.ENERGY_COPPER) == 0, "the energy cell at the same position stays");
					check(helper, CableTestAccess.raw(chunkOf(helper, shared)).version() == CableChunkData.V2, "still version 2");
					CableService.Result again = cables(helper).place(cell(helper, shared), null);
					check(helper, again.done(), "a network cable can be placed again in a version 2 chunk: " + again.message());
				})
				.thenWaitUntil(() -> check(helper, linkOf(a.get()).equals(Optional.of(new InterfaceRef(b.get(), 0))), "linked again"))
				.thenExecute(() -> {
					LevelChunk chunk = chunkOf(helper, shared);
					CableTestAccess.write(chunk, CableTestAccess.read(chunk).withoutCell(keyOf(helper, shared), CableLayer.ENERGY_COPPER)
							.withoutCell(keyOf(helper, above), CableLayer.ENERGY_REINFORCED));
					check(helper, CableTestAccess.raw(chunk).version() == CableChunkData.V1, "network only again: format version 1");
					for (int x = A.getX() + 1; x < B.getX(); x++) {
						cables(helper).remove(cell(helper, new BlockPos(x, 1, 1)));
					}
				})
				.thenSucceed();
	}

	/**
	 * The storage cap: a chunk over it (written directly, as an older or damaged world could hold)
	 * keeps every cell and says so; a new cell is refused before anything is written; removal still
	 * works. Cells of other layers that another test left in the chunk are kept as they are.
	 */
	@GameTest(maxTicks = 60, environment = "nextech-gametest:isolated_cable_cap")
	public void theStorageCapRefusesNewCellsAndKeepsExistingOnes(GameTestHelper helper) {
		BlockPos first = new BlockPos(2, 1, 1);
		BlockPos refused = new BlockPos(2, 2, 1);
		helper.startSequence()
				.thenExecute(() -> {
					check(helper, cables(helper).place(cell(helper, first), null).done(), "a first cell lists the chunk");
					LevelChunk chunk = chunkOf(helper, first);
					CableChunkData.Fields before = CableTestAccess.raw(chunk);
					CableChunkData data = CableTestAccess.read(chunk);
					List<Integer> cells = new ArrayList<>();
					for (int c : before.cells()) {
						cells.add(c);
					}
					int top = helper.getLevel().getHeight() - 1;
					int full = before.cells().length - data.cellCount() + CableChunkData.CAP; // the cap counts network cells only
					for (int y = top; cells.size() <= full; y--) {
						for (int i = 0; i < 256 && cells.size() <= full; i++) {
							int key = CableChunkData.localKey(i & 15, i >> 4, y);
							if (data.lookup(key) == CableChunkData.NO_CELL) {
								cells.add(key);
							}
						}
					}
					int[] stored = cells.stream().mapToInt(Integer::intValue).sorted().toArray();
					CableTestAccess.writeRaw(chunk, new CableChunkData.Fields(before.version(), before.gen(), before.logIdMsb(), before.logIdLsb(), before.logSeq(),
							storedCrc(before, stored), stored, before.damaged(), List.of()));
					CableChunkData over = CableTestAccess.read(chunk);
					check(helper, !over.hasDamage() && over.cellCount() == CableChunkData.CAP + 1, "read whole: " + over.cellCount());
					check(helper, describe(helper, first).stream().anyMatch(l -> l.contains("network " + (CableChunkData.CAP + 1) + " (over the cap of 4096")),
							"the analyzer line says it is over the cap: " + describe(helper, first));
					CableService.Result result = cables(helper).place(cell(helper, refused), null);
					check(helper, !result.done() && result.message().contains("the most a chunk can take"), "a new cell is refused: " + result.message());
					check(helper, CableTestAccess.read(chunk).cellCount() == CableChunkData.CAP + 1, "nothing was written or cut");
					check(helper, cables(helper).remove(cell(helper, first)).done(), "removal is still allowed");
					check(helper, CableTestAccess.read(chunk).cellCount() == CableChunkData.CAP, "one fewer");
					CableTestAccess.writeRaw(chunk, before); // restore, then remove the first cell the normal way
					cables(helper).remove(cell(helper, first));
				})
				.thenSucceed();
	}

	/** The CRC of its version (docs/NETWORK_SYSTEM.md §17.12), for hand-made test data. */
	private static int storedCrc(CableChunkData.Fields f, int[] cells) {
		java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(4 + 32 + 4 + 4 * cells.length);
		b.putInt(f.version()).putLong(f.gen()).putLong(f.logIdMsb()).putLong(f.logIdLsb()).putLong(f.logSeq()).putInt(cells.length);
		for (int c : cells) {
			b.putInt(c);
		}
		java.util.zip.CRC32 crc = new java.util.zip.CRC32();
		crc.update(b.array());
		return (int) crc.getValue();
	}
}
