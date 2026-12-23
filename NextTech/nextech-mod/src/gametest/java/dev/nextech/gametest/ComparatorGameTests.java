package dev.nextech.gametest;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Comparators read a battery's charge and a generator's fuel, and follow them as they change. */
public final class ComparatorGameTests {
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

	/** A comparator reading from the west (the device) and powering a redstone lamp to its east. */
	private static void comparatorEastOf(GameTestHelper helper, BlockPos device) {
		helper.setBlock(device.east().below(), Blocks.STONE); // a comparator needs a block under it
		helper.setBlock(device.east(), Blocks.COMPARATOR.defaultBlockState().setValue(ComparatorBlock.FACING, Direction.WEST));
		helper.setBlock(device.east(2), Blocks.REDSTONE_LAMP);
	}

	private static int reading(GameTestHelper helper, BlockPos comparator) {
		return helper.getBlockEntity(comparator, ComparatorBlockEntity.class).getOutputSignal();
	}

	private static boolean lampLit(GameTestHelper helper, BlockPos lamp) {
		return helper.getBlockState(lamp).getValue(RedstoneLampBlock.LIT);
	}

	private static void charge(GameTestHelper helper, BlockPos battery, long fe) {
		((SimpleEnergyStorage) helper.getBlockEntity(battery, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE)
				.orElseThrow()).restore(fe, 0);
	}

	@GameTest(maxTicks = 400)
	public void aComparatorReadsABatteryAsItChargesAndDrains(GameTestHelper helper) {
		BlockPos bat = new BlockPos(1, 1, 3);
		BlockPos comparator = bat.east();
		BlockPos lamp = bat.east(2);
		BlockPos gen = new BlockPos(1, 1, 1);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicInteger seen = new AtomicInteger();
		helper.setBlock(bat, EnergyContent.BATTERY);
		comparatorEastOf(helper, bat);
		helper.startSequence()
				.thenWaitUntil(bound(helper, bat, b))
				.thenIdle(5)
				.thenExecute(() -> check(helper, reading(helper, comparator) == 0 && !lampLit(helper, lamp), "empty: 0, the lamp is off"))
				.thenExecute(() -> charge(helper, bat, 50_000))
				.thenWaitUntil(() -> check(helper, reading(helper, comparator) == 8 && lampLit(helper, lamp), "half: 8, the lamp lights: " + reading(helper, comparator)))
				.thenExecute(() -> charge(helper, bat, BatteryBlockEntity.CAPACITY))
				.thenWaitUntil(() -> check(helper, reading(helper, comparator) == 15, "full: 15"))
				.thenExecute(() -> charge(helper, bat, 0))
				.thenWaitUntil(() -> check(helper, reading(helper, comparator) == 0 && !lampLit(helper, lamp), "drained: 0, the lamp is off"))
				// charged by a real generator through the grid: the reading rises by itself
				.thenExecute(() -> {
					charge(helper, bat, 6_000);
					TestPower.generator(helper, gen);
					helper.setBlock(new BlockPos(1, 1, 2), EnergyContent.COPPER_CABLE);
				})
				.thenWaitUntil(() -> check(helper, reading(helper, comparator) == 1, "a little charge: 1"))
				.thenExecute(() -> seen.set(reading(helper, comparator)))
				.thenWaitUntil(() -> check(helper, reading(helper, comparator) > seen.get(), "charging from the generator raises it: " + reading(helper, comparator)))
				.thenSucceed();
	}

	@GameTest(maxTicks = 300)
	public void aComparatorReadsAGeneratorsFuel(GameTestHelper helper) {
		BlockPos gen = new BlockPos(1, 1, 2);
		BlockPos comparator = gen.east();
		BlockPos lamp = gen.east(2);
		AtomicReference<DeviceId> g = new AtomicReference<>();
		helper.setBlock(gen, EnergyContent.GENERATOR);
		comparatorEastOf(helper, gen);
		helper.startSequence()
				.thenWaitUntil(bound(helper, gen, g))
				.thenIdle(5)
				.thenExecute(() -> check(helper, reading(helper, comparator) == 0 && !lampLit(helper, lamp), "no fuel: 0"))
				.thenExecute(() -> helper.getBlockEntity(gen, GeneratorBlockEntity.class).addFuel(GeneratorBlockEntity.MAX_FUEL / 2))
				.thenWaitUntil(() -> check(helper, reading(helper, comparator) == 8 && lampLit(helper, lamp), "half full: 8: " + reading(helper, comparator)))
				.thenExecute(() -> helper.getBlockEntity(gen, GeneratorBlockEntity.class).addFuel(GeneratorBlockEntity.MAX_FUEL))
				.thenWaitUntil(() -> check(helper, reading(helper, comparator) == 15, "full: 15"))
				.thenSucceed();
	}
}
