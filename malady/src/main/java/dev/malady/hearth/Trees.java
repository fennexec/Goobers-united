package dev.malady.hearth;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** What belongs to a tree: the logs above a cut, and the leaves that hang on them. */
final class Trees {
	private static final int MOST_LOGS = 700;
	private static final int MOST_LEAVES = 1600;
	private static final int WIDE = 14;

	/** @param logs from the cut upwards */
	record Tree(List<BlockPos> logs, List<BlockPos> leaves) {
	}

	private Trees() {
	}

	/** The log at a place, also if it has holes already, or null. */
	@Nullable
	static BlockState log(Level level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (state.is(Hearths.NOTCHED_LOG)) {
			return level.getBlockEntity(pos) instanceof NotchedLog.Entity notched ? notched.log() : null;
		}
		return state.is(BlockTags.LOGS) ? state : null;
	}

	private static boolean grown(BlockState state) {
		return state.getBlock() instanceof LeavesBlock && !state.getValue(LeavesBlock.PERSISTENT);
	}

	private static List<BlockPos> logs(Level level, BlockPos cut, boolean onlyLook) {
		List<BlockPos> logs = new ArrayList<>();
		LongSet seen = new LongOpenHashSet();
		ArrayDeque<BlockPos> next = new ArrayDeque<>();
		next.add(cut.immutable());
		seen.add(cut.asLong());
		while (!next.isEmpty() && logs.size() < MOST_LOGS) {
			BlockPos pos = next.poll();
			logs.add(pos);
			if (onlyLook) {
				for (Direction side : Direction.values()) {
					if (grown(level.getBlockState(pos.relative(side)))) {
						return logs;
					}
				}
			}
			for (BlockPos beside : BlockPos.betweenClosed(pos.offset(-1, 0, -1), pos.offset(1, 1, 1))) {
				if (Math.abs(beside.getX() - cut.getX()) <= WIDE && Math.abs(beside.getZ() - cut.getZ()) <= WIDE && !seen.contains(beside.asLong()) && level.isLoaded(beside)
						&& log(level, beside) != null) {
					seen.add(beside.asLong());
					next.add(beside.immutable());
				}
			}
			// Branches hang down as well, but not to the ground beside the cut
			for (Direction side : Direction.Plane.HORIZONTAL) {
				BlockPos below = pos.relative(side).below();
				if (below.getY() > cut.getY() + 1 && !seen.contains(below.asLong()) && log(level, below) != null) {
					seen.add(below.asLong());
					next.add(below);
				}
			}
		}
		return onlyLook ? List.of() : logs;
	}

	/** Whether a log carries leaves that have grown there. */
	static boolean grows(Level level, BlockPos pos) {
		return log(level, pos) != null && !logs(level, pos, true).isEmpty();
	}

	static Tree find(Level level, BlockPos cut) {
		List<BlockPos> logs = logs(level, cut, false);
		List<BlockPos> leaves = new ArrayList<>();
		LongSet seen = new LongOpenHashSet();
		List<BlockPos> ring = logs;
		for (int distance = 1; distance <= LeavesBlock.DECAY_DISTANCE && !ring.isEmpty(); distance++) {
			List<BlockPos> next = new ArrayList<>();
			for (BlockPos pos : ring) {
				for (Direction side : Direction.values()) {
					BlockPos beside = pos.relative(side);
					if (seen.contains(beside.asLong()) || !level.isLoaded(beside)) {
						continue;
					}
					BlockState state = level.getBlockState(beside);
					// Nearer to another log than to ours: of the tree beside it
					if (grown(state) && state.getValue(LeavesBlock.DISTANCE) >= distance && leaves.size() < MOST_LEAVES) {
						seen.add(beside.asLong());
						leaves.add(beside);
						next.add(beside);
					}
				}
			}
			ring = next;
		}
		return new Tree(logs, leaves);
	}

	/** The logs beside each other at the height of a cut: one, or four of a thick trunk. */
	static List<BlockPos> section(Level level, BlockPos cut) {
		List<BlockPos> section = new ArrayList<>(List.of(cut.immutable()));
		for (int i = 0; i < section.size() && section.size() < 9; i++) {
			for (Direction side : Direction.Plane.HORIZONTAL) {
				BlockPos beside = section.get(i).relative(side);
				BlockState log = log(level, beside);
				if (!section.contains(beside) && log != null && (!log.hasProperty(RotatedPillarBlock.AXIS) || log.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y)) {
					section.add(beside);
				}
			}
		}
		return section;
	}

	/** Whether a log stands by itself on something, so that it can be split. */
	static boolean stands(Level level, BlockPos pos) {
		BlockState log = log(level, pos);
		if (log == null || !log.is(BlockTags.LOGS_THAT_BURN) || !log.hasProperty(RotatedPillarBlock.AXIS) || log.getValue(RotatedPillarBlock.AXIS) != Direction.Axis.Y || log(level, pos.below()) != null
				|| !level.getBlockState(pos.above()).canBeReplaced()) {
			return false;
		}
		return Direction.Plane.HORIZONTAL.stream().allMatch(side -> log(level, pos.relative(side)) == null);
	}
}
