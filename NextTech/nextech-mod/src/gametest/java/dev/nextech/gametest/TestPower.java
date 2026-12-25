package dev.nextech.gametest;

import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;

/**
 * Power for GameTests: generators burn fuel, and routers, switches and access points work only
 * while fully powered, so tests that are not about power give them a full generator.
 */
final class TestPower {
	private TestPower() {
	}

	/**
	 * Places a generator with a full fuel store (added when it binds).
	 *
	 * @param helper the test
	 * @param pos    where
	 */
	static void generator(GameTestHelper helper, BlockPos pos) {
		helper.setBlock(pos, EnergyContent.GENERATOR);
		helper.getBlockEntity(pos, GeneratorBlockEntity.class).addFuel(GeneratorBlockEntity.MAX_FUEL);
	}

	/**
	 * As {@link #generator}, but turned so that neighbours placed this way never face alike: they stay single
	 * generators instead of becoming a twin or quad one.
	 *
	 * @param helper the test
	 * @param pos    where
	 */
	static void single(GameTestHelper helper, BlockPos pos) {
		boolean even = (pos.getX() + pos.getY() + pos.getZ()) % 2 == 0;
		helper.setBlock(pos, EnergyContent.GENERATOR.defaultBlockState().setValue(dev.nextech.mod.content.energy.GeneratorBlock.FACING,
				even ? net.minecraft.core.Direction.NORTH : net.minecraft.core.Direction.SOUTH));
		helper.getBlockEntity(pos, GeneratorBlockEntity.class).addFuel(GeneratorBlockEntity.MAX_FUEL);
	}

	/**
	 * Places a block that needs power with a full generator touching it.
	 *
	 * @param helper    the test
	 * @param pos       where the device goes
	 * @param block     the device
	 * @param generator where its generator goes (next to it)
	 */
	static void powered(GameTestHelper helper, BlockPos pos, Block block, BlockPos generator) {
		generator(helper, generator);
		helper.setBlock(pos, block);
	}
}
