package dev.nextech.mod.content.fluid;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * The source blocks a pump can reach: those joined to its intake through the same fluid, within {@link #RANGE} blocks. The
 * farthest go first, so a lake shrinks from its edge towards the pump and never cuts itself off. Loads no chunk.
 */
final class SourceFinder {
	/** How far, blocks, in each direction. */
	static final int RANGE = 24;
	private static final int MOST = 4096;
	/** Ticks between two searches when nothing is left. */
	private static final int PAUSE = 40;

	private final List<BlockPos> sources = new ArrayList<>();
	private Fluid of = net.minecraft.world.level.material.Fluids.EMPTY;
	private long nextSearch;

	/**
	 * The fluid at a pump's intake.
	 *
	 * @param level the level
	 * @param pos   the block before the intake
	 * @return the fluid (as a source), or blank
	 */
	static FluidVariant fluid(ServerLevel level, BlockPos pos) {
		BlockState state = state(level, pos);
		Fluid fluid = state == null ? net.minecraft.world.level.material.Fluids.EMPTY : source(state.getFluidState());
		return FluidVariant.of(fluid);
	}

	private static Fluid source(FluidState state) {
		return state.getType() instanceof FlowingFluid flowing ? flowing.getSource() : state.getType();
	}

	private static @Nullable BlockState state(ServerLevel level, BlockPos pos) {
		LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
		return chunk == null ? null : chunk.getBlockState(pos);
	}

	private static boolean usable(ServerLevel level, BlockPos pos, Fluid fluid) {
		BlockState state = state(level, pos);
		return state != null && state.getBlock() instanceof LiquidBlock && state.getFluidState().isSource() && source(state.getFluidState()) == fluid;
	}

	/**
	 * Whether there is a source to take.
	 *
	 * @param level the level
	 * @param start the block before the intake
	 * @param fluid the fluid there
	 * @return whether {@link #take} will find one
	 */
	boolean any(ServerLevel level, BlockPos start, Fluid fluid) {
		if (fluid != of) {
			sources.clear();
			of = fluid;
			nextSearch = 0;
		}
		while (!sources.isEmpty() && !usable(level, sources.getLast(), fluid)) {
			sources.removeLast();
		}
		if (sources.isEmpty() && level.getGameTime() >= nextSearch) {
			search(level, start, fluid);
			nextSearch = level.getGameTime() + PAUSE;
			return !sources.isEmpty();
		}
		return !sources.isEmpty();
	}

	/**
	 * Takes the farthest source block out of the world.
	 *
	 * @param level the level
	 * @param start the block before the intake
	 * @param fluid the fluid there
	 * @return whether one was taken
	 */
	boolean take(ServerLevel level, BlockPos start, Fluid fluid) {
		return any(level, start, fluid) && level.setBlock(sources.removeLast(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
	}

	private void search(ServerLevel level, BlockPos start, Fluid fluid) {
		LongOpenHashSet seen = new LongOpenHashSet();
		ArrayDeque<BlockPos> next = new ArrayDeque<>();
		next.add(start);
		seen.add(start.asLong());
		while (!next.isEmpty()) {
			BlockPos at = next.poll();
			BlockState state = state(level, at);
			if (state == null || source(state.getFluidState()) != fluid) {
				continue;
			}
			if (usable(level, at, fluid)) {
				sources.add(at);
			}
			for (Direction side : Direction.values()) {
				BlockPos beside = at.relative(side);
				if (seen.size() < MOST && Math.abs(beside.getX() - start.getX()) <= RANGE && Math.abs(beside.getY() - start.getY()) <= RANGE
						&& Math.abs(beside.getZ() - start.getZ()) <= RANGE && !level.isOutsideBuildHeight(beside) && seen.add(beside.asLong())) {
					next.add(beside);
				}
			}
		}
	}
}
