package dev.nextech.mod.api.machine;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.List;

/**
 * The space a machine takes, in blocks. Its cells are counted in the machine's own directions, for a machine that faces
 * north: x to the east, y up, z to the south, away from its front. Cell (0, 0, 0) is the control block: the lower front
 * one, on the right as seen from the front.
 *
 * @param width  blocks along its front, 1 to 5
 * @param height blocks up, 1 to 5
 * @param depth  blocks from front to back, 1 to 5
 */
public record MachineSize(int width, int height, int depth) {
	/** Most blocks in each direction. */
	public static final int MAX = 5;
	/** A machine of one block. */
	public static final MachineSize ONE = new MachineSize(1, 1, 1);

	/** Checks the size. */
	public MachineSize {
		if (width < 1 || height < 1 || depth < 1 || width > MAX || height > MAX || depth > MAX) {
			throw new IllegalArgumentException("a machine is 1 to " + MAX + " blocks in each direction, not " + width + " x " + height + " x " + depth);
		}
	}

	/** @return how many blocks it takes */
	public int blocks() {
		return width * height * depth;
	}

	/** @return all its cells, the control block first */
	public List<BlockPos> cells() {
		List<BlockPos> out = new ArrayList<>(blocks());
		for (int y = 0; y < height; y++) {
			for (int z = 0; z < depth; z++) {
				for (int x = 0; x < width; x++) {
					out.add(new BlockPos(x, y, z));
				}
			}
		}
		return out;
	}

	/**
	 * Whether a cell is one of the machine's.
	 *
	 * @param cell the cell
	 * @return whether it is
	 */
	public boolean contains(BlockPos cell) {
		return cell.getX() >= 0 && cell.getX() < width && cell.getY() >= 0 && cell.getY() < height && cell.getZ() >= 0 && cell.getZ() < depth;
	}

	/**
	 * Where a cell is in the world.
	 *
	 * @param control the control block
	 * @param facing  where the machine's front faces
	 * @param cell    the cell
	 * @return its position
	 */
	public static BlockPos place(BlockPos control, Direction facing, BlockPos cell) {
		int x = cell.getX();
		int z = cell.getZ();
		return switch (facing) {
			case EAST -> control.offset(-z, cell.getY(), x);
			case SOUTH -> control.offset(-x, cell.getY(), -z);
			case WEST -> control.offset(z, cell.getY(), -x);
			default -> control.offset(x, cell.getY(), z);
		};
	}
}
