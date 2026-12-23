package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.core.device.OwnershipState;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlock;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.BatteryFaces;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.energy.EnergyWorld.GroupStatus;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * What battery cells show (docs/BATTERY_BANKS.md §5.2, §9, phase 7): members show their bank's level,
 * their faces to other members are joined, a comparator at any member reads the bank; cells of other keys
 * stay apart; an oversized group shows the fault light and each cell's own level; a partly loaded bank
 * shows its loaded cells. The client's pictures are {@link BatteryBankVisualClientTest}'s.
 */
public final class BatteryBankDisplayGameTests {
	private static EnergyWorld energy() {
		return NexTechRuntime.energy().orElseThrow();
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static List<BlockPos> row(GameTestHelper helper, int x0, int y, int z, int n) {
		List<BlockPos> out = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			out.add(new BlockPos(x0 + i, y, z));
			helper.setBlock(out.get(i), EnergyContent.BATTERY);
		}
		return out;
	}

	private static DeviceId id(GameTestHelper helper, BlockPos rel) {
		return helper.getBlockEntity(rel, DeviceHostBlockEntity.class).deviceId()
				.orElseThrow(() -> helper.assertionException(Component.literal("host at " + rel + " not bound yet")));
	}

	private static Runnable status(GameTestHelper helper, List<BlockPos> cells, GroupStatus expected) {
		return () -> cells.forEach(c -> check(helper, energy().groupStatus(id(helper, c)) == expected, c + " is " + energy().groupStatus(id(helper, c))));
	}

	private static void charge(GameTestHelper helper, BlockPos rel, long fe) {
		((SimpleEnergyStorage) energy().nodeAt(helper.getLevel(), helper.absolutePos(rel)).orElseThrow().endpoints().orElseThrow().storage()).restore(fe, 0);
	}

	/** The cell's block state shows exactly this. */
	private static void shows(GameTestHelper helper, BlockPos rel, int charge, boolean fault, Direction... joined) {
		BlockState s = helper.getBlockState(rel);
		Set<Direction> want = EnumSet.noneOf(Direction.class);
		want.addAll(List.of(joined));
		Set<Direction> have = EnumSet.noneOf(Direction.class);
		BatteryBlock.JOINED.forEach((d, p) -> {
			if (s.getValue(p)) {
				have.add(d);
			}
		});
		check(helper, s.getValue(BatteryBlock.CHARGE) == charge && s.getValue(BatteryBlock.FAULT) == fault && have.equals(want),
				rel + " shows " + s + ", expected charge " + charge + ", fault " + fault + ", joined " + want);
	}

	private static int reading(GameTestHelper helper, BlockPos comparator) {
		return helper.getBlockEntity(comparator, ComparatorBlockEntity.class).getOutputSignal();
	}

	/** One full cell of three: every cell and a comparator at an empty one show a third; after a split, each piece its own. */
	@GameTest(maxTicks = 120)
	public void aBankShowsOneLevelAndSplitsItsDisplay(GameTestHelper helper) {
		List<BlockPos> cells = row(helper, 1, 1, 2, 3);
		BlockPos comparator = new BlockPos(3, 1, 3); // south of the last cell, which stays empty
		helper.setBlock(comparator.below(), Blocks.STONE);
		helper.setBlock(comparator, Blocks.COMPARATOR.defaultBlockState().setValue(ComparatorBlock.FACING, Direction.NORTH));
		helper.startSequence()
				.thenWaitUntil(status(helper, cells, GroupStatus.COMPLETE))
				.thenExecute(() -> charge(helper, cells.get(0), BatteryBlockEntity.CAPACITY))
				.thenIdle(6)
				.thenExecute(() -> {
					// 100,000 / 300,000: 1 + 6 / 3 = step 3 of 8, comparator 1 + 14 / 3 = 5
					shows(helper, cells.get(0), 3, false, Direction.EAST);
					shows(helper, cells.get(1), 3, false, Direction.EAST, Direction.WEST);
					shows(helper, cells.get(2), 3, false, Direction.WEST);
					check(helper, reading(helper, comparator) == 5, "a comparator at an empty member reads the bank: " + reading(helper, comparator));
					helper.setBlock(cells.get(1), Blocks.AIR);
				})
				.thenWaitUntil(status(helper, List.of(cells.get(0), cells.get(2)), GroupStatus.SINGLE))
				.thenIdle(6)
				.thenExecute(() -> {
					shows(helper, cells.get(0), 8, false);
					shows(helper, cells.get(2), 0, false);
					check(helper, reading(helper, comparator) == 0, "after the split it reads its own empty cell: " + reading(helper, comparator));
					helper.setBlock(cells.get(1), EnergyContent.BATTERY);
				})
				.thenWaitUntil(status(helper, cells, GroupStatus.COMPLETE))
				.thenIdle(6)
				.thenExecute(() -> {
					shows(helper, cells.get(1), 3, false, Direction.EAST, Direction.WEST);
					check(helper, reading(helper, comparator) == 5, "merged again: " + reading(helper, comparator));
				})
				.thenSucceed();
	}

	/** Two owners and an unknown cell touch: no joined face between them, no fault, each bank its own level. */
	@GameTest(maxTicks = 80)
	public void otherOwnersAndUnknownCellsStayApart(GameTestHelper helper) {
		List<BlockPos> cells = row(helper, 0, 1, 1, 5); // A A B B ?
		UUID a = UUID.randomUUID();
		UUID b = UUID.randomUUID();
		helper.startSequence()
				.thenWaitUntil(status(helper, cells, GroupStatus.COMPLETE))
				.thenExecute(() -> {
					for (int i = 0; i < 5; i++) {
						NexTechRuntime.devices().orElseThrow().registry().setOwnership(id(helper, cells.get(i)),
								i == 4 ? OwnershipState.OWNERSHIP_UNKNOWN : OwnershipState.KNOWN_OWNER, i == 4 ? null : i < 2 ? a : b);
					}
				})
				.thenIdle(3)
				.thenWaitUntil(status(helper, cells.subList(0, 4), GroupStatus.COMPLETE))
				.thenExecute(() -> {
					charge(helper, cells.get(0), BatteryBlockEntity.CAPACITY);
					charge(helper, cells.get(1), BatteryBlockEntity.CAPACITY);
				})
				.thenIdle(2)
				.thenExecute(() -> {
					shows(helper, cells.get(0), 8, false, Direction.EAST);
					shows(helper, cells.get(1), 8, false, Direction.WEST);
					shows(helper, cells.get(2), 0, false, Direction.EAST);
					shows(helper, cells.get(3), 0, false, Direction.WEST);
					shows(helper, cells.get(4), 0, false);
				})
				.thenSucceed();
	}

	/** 65 cells: fault light, open faces, own levels. Without the 65th: a bank again, no fault, one level. */
	@GameTest(maxTicks = 120, environment = "nextech-gametest:isolated_bank_oversized")
	public void anOversizedGroupShowsTheFaultAndItsOwnLevels(GameTestHelper helper) {
		List<BlockPos> cells = new ArrayList<>();
		for (int y = 1; y <= 4; y++) {
			for (int z = 1; z <= 4; z++) {
				cells.addAll(row(helper, 1, y, z, 4));
			}
		}
		BlockPos corner = new BlockPos(1, 1, 1);
		BlockPos extra = new BlockPos(5, 1, 1);
		helper.setBlock(extra, EnergyContent.BATTERY);
		cells.add(extra);
		helper.startSequence()
				.thenWaitUntil(status(helper, cells, GroupStatus.OVERSIZED))
				.thenExecute(() -> charge(helper, corner, BatteryBlockEntity.CAPACITY))
				.thenIdle(2)
				.thenExecute(() -> {
					for (BlockPos c : cells) {
						shows(helper, c, c.equals(corner) ? 8 : 0, true);
					}
					helper.setBlock(extra, Blocks.AIR);
					cells.remove(extra);
				})
				.thenWaitUntil(status(helper, cells, GroupStatus.COMPLETE))
				.thenIdle(2)
				.thenExecute(() -> {
					shows(helper, corner, 2, false, Direction.EAST, Direction.UP, Direction.SOUTH); // 1/64 of the bank: the bottom layer only
					shows(helper, new BlockPos(2, 2, 2), 0, false, Direction.values());
					shows(helper, new BlockPos(4, 4, 4), 0, false, Direction.WEST, Direction.DOWN, Direction.NORTH);
				})
				.thenSucceed();
	}

	/** Half of a bank leaves as at a chunk unload: the rest shows the loaded cells' level, open towards the missing part. */
	@GameTest(maxTicks = 120, environment = "nextech-gametest:chunk_isolated_bank_partial")
	public void aPartlyLoadedBankShowsItsLoadedCells(GameTestHelper helper) {
		List<BlockPos> cells = row(helper, 1, 1, 1, 4);
		AtomicReference<List<DeviceHostBlockEntity>> gone = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(status(helper, cells, GroupStatus.COMPLETE))
				.thenExecute(() -> {
					charge(helper, cells.get(0), BatteryBlockEntity.CAPACITY);
					charge(helper, cells.get(1), BatteryBlockEntity.CAPACITY);
				})
				.thenIdle(2)
				.thenExecute(() -> {
					shows(helper, cells.get(1), 4, false, Direction.EAST, Direction.WEST); // 200,000 / 400,000
					gone.set(List.of(helper.getBlockEntity(cells.get(2), DeviceHostBlockEntity.class), helper.getBlockEntity(cells.get(3), DeviceHostBlockEntity.class)));
					gone.get().forEach(h -> NexTechRuntime.devices().orElseThrow().hostUnloaded(helper.getLevel(), h));
				})
				.thenWaitUntil(status(helper, cells.subList(0, 2), GroupStatus.PARTIAL))
				.thenIdle(2)
				.thenExecute(() -> {
					shows(helper, cells.get(0), 8, false, Direction.EAST);
					shows(helper, cells.get(1), 8, false, Direction.WEST);
					gone.get().forEach(NexTechRuntime::queueHost);
				})
				.thenWaitUntil(status(helper, cells, GroupStatus.COMPLETE))
				.thenIdle(2)
				.thenExecute(() -> shows(helper, cells.get(1), 4, false, Direction.EAST, Direction.WEST))
				.thenSucceed();
	}

	/** Three cells of a 2 x 2 wall, then all four: level energy over both layers, and how the surfaces continue. */
	@GameTest(maxTicks = 120)
	public void aWallHasOneGaugeAndOneFrame(GameTestHelper helper) {
		BlockPos low = new BlockPos(2, 1, 2);
		BlockPos lowEast = low.east();
		BlockPos high = low.above();
		BlockPos highEast = high.east();
		List<BlockPos> cells = new ArrayList<>(List.of(low, lowEast, high));
		cells.forEach(c -> helper.setBlock(c, EnergyContent.BATTERY));
		helper.startSequence()
				.thenWaitUntil(status(helper, cells, GroupStatus.COMPLETE))
				.thenExecute(() -> {
					charge(helper, low, BatteryBlockEntity.CAPACITY);
					charge(helper, high, BatteryBlockEntity.CAPACITY);
				})
				.thenIdle(2)
				.thenExecute(() -> {
					// 2/3 of 2 layers: 1 + 14 * 2 / 3 = step 10 of 16; seen from the south, east is right
					shows(helper, low, 8, false, Direction.EAST, Direction.UP);
					shows(helper, lowEast, 8, false, Direction.WEST);
					shows(helper, high, 2, false, Direction.DOWN);
					around(helper, low, Direction.SOUTH, BatteryFaces.UP | BatteryFaces.RIGHT);
					around(helper, low, Direction.NORTH, BatteryFaces.UP | BatteryFaces.LEFT);
					around(helper, lowEast, Direction.UP, 0); // the step's top ends at the upper cell
					helper.setBlock(highEast, EnergyContent.BATTERY);
					cells.add(highEast);
				})
				.thenWaitUntil(status(helper, cells, GroupStatus.COMPLETE))
				.thenIdle(2)
				.thenExecute(() -> {
					// half: 1 + 7 = step 8 of 16, exactly the lower layer
					shows(helper, low, 8, false, Direction.EAST, Direction.UP);
					shows(helper, highEast, 0, false, Direction.WEST, Direction.DOWN);
					around(helper, low, Direction.SOUTH, BatteryFaces.UP | BatteryFaces.RIGHT | BatteryFaces.UP_RIGHT);
					around(helper, highEast, Direction.SOUTH, BatteryFaces.DOWN | BatteryFaces.LEFT | BatteryFaces.DOWN_LEFT);
					around(helper, high, Direction.UP, BatteryFaces.RIGHT);
					around(helper, high, Direction.WEST, BatteryFaces.DOWN);
				})
				.thenSucceed();
	}

	private static void around(GameTestHelper helper, BlockPos rel, Direction face, int expected) {
		int have = BatteryFaces.around(helper.getLevel(), helper.absolutePos(rel), helper.getBlockState(rel), face);
		check(helper, have == expected, rel + " " + face + " continues " + Integer.toBinaryString(have) + ", expected " + Integer.toBinaryString(expected));
	}
}
