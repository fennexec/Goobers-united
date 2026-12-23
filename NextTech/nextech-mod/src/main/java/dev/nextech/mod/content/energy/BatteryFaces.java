package dev.nextech.mod.content.energy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Which open faces of a bank's cells continue into each other, from the cells' mirrored block states
 * (docs/BATTERY_BANKS.md §9). The client's battery model draws one frame, one gauge window and one lid
 * around every such surface. Looks at the 8 blocks around a face only, so a change next door is enough
 * to redraw it.
 */
public final class BatteryFaces {
	/** Bits of {@link #around}: the neighbour towards that side of the face continues the surface. */
	public static final int UP = 1;
	public static final int RIGHT = 2;
	public static final int DOWN = 4;
	public static final int LEFT = 8;
	/** The diagonal neighbours, set only when both sides next to them are. */
	public static final int UP_RIGHT = 16;
	public static final int DOWN_RIGHT = 32;
	public static final int DOWN_LEFT = 64;
	public static final int UP_LEFT = 128;

	private BatteryFaces() {
	}

	/**
	 * @param face a block face
	 * @return the direction to the right for someone looking at the face
	 */
	public static Direction right(Direction face) {
		return face.getAxis() == Direction.Axis.Y ? Direction.EAST : face.getCounterClockWise();
	}

	/**
	 * @param face a block face
	 * @return the direction drawn upwards on the face
	 */
	public static Direction up(Direction face) {
		return face == Direction.UP ? Direction.NORTH : face == Direction.DOWN ? Direction.SOUTH : Direction.UP;
	}

	/**
	 * @param level the blocks
	 * @param pos   a battery with an open face
	 * @param state its state
	 * @param face  the open face
	 * @return the surface's continuation, as the bits above
	 */
	public static int around(BlockGetter level, BlockPos pos, BlockState state, Direction face) {
		Direction up = up(face);
		Direction right = right(face);
		int out = 0;
		Direction[] sides = {up, right, up.getOpposite(), right.getOpposite()};
		for (int i = 0; i < 4; i++) {
			if (continues(level, pos, state, face, sides[i])) {
				out |= 1 << i;
			}
		}
		for (int i = 0; i < 4; i++) {
			Direction a = sides[i];
			Direction b = sides[(i + 1) % 4];
			int both = 1 << i | 1 << (i + 1) % 4;
			if ((out & both) == both) {
				BlockPos pa = pos.relative(a);
				BlockPos pb = pos.relative(b);
				if (continues(level, pa, level.getBlockState(pa), face, b) && continues(level, pb, level.getBlockState(pb), face, a)) {
					out |= 16 << i;
				}
			}
		}
		return out;
	}

	private static boolean continues(BlockGetter level, BlockPos pos, BlockState state, Direction face, Direction side) {
		if (!state.getValue(BatteryBlock.JOINED.get(side))) {
			return false;
		}
		BlockState next = level.getBlockState(pos.relative(side));
		return next.getBlock() instanceof BatteryBlock && !next.getValue(BatteryBlock.JOINED.get(face));
	}
}
