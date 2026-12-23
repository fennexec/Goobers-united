package dev.nextech.mod.content.energy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

/**
 * Tells comparators when a device's reading changes (once per change, from the device's SYNC-phase
 * mirror). Never loads a chunk. Memory only: after a load the first mirror updates them once.
 */
public final class ComparatorOutput {
	private int last = -1;

	/**
	 * Updates the neighbours' comparators if the reading changed.
	 *
	 * @param host   the device's block entity
	 * @param signal the reading now, 0 to 15
	 */
	public void update(BlockEntity host, int signal) {
		if (signal == last || host.getLevel() == null || host.getLevel().isClientSide()) {
			return;
		}
		last = signal;
		if (host.getLevel() instanceof ServerLevel level) {
			notifyComparators(level, host.getBlockPos(), host.getBlockState().getBlock());
		}
	}

	/**
	 * {@code Level.updateNeighbourForOutputSignal} without its chunk load: vanilla looks at the block
	 * behind a solid neighbour (a comparator reads through it) even in an unloaded chunk.
	 */
	private static void notifyComparators(ServerLevel level, BlockPos pos, Block block) {
		for (Direction d : Direction.Plane.HORIZONTAL) {
			BlockPos p = pos.relative(d);
			BlockState state = loadedState(level, p);
			if (state != null && !state.is(Blocks.COMPARATOR) && state.isRedstoneConductor(level, p)) {
				p = p.relative(d);
				state = loadedState(level, p);
			}
			if (state != null && state.is(Blocks.COMPARATOR)) {
				level.neighborChanged(state, p, block, null, false);
			}
		}
	}

	private static @Nullable BlockState loadedState(ServerLevel level, BlockPos pos) {
		LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
		return chunk == null ? null : chunk.getBlockState(pos);
	}
}
