package dev.nextech.mod.content.energy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.state.properties.EnumProperty;

import java.util.ArrayList;
import java.util.List;

/**
 * Which part of a bigger generator a generator block is, seen from its front. Stored in the block state,
 * so a built generator stays what it is across a reload; absent in older worlds, which read
 * {@link #SINGLE}. {@link dev.nextech.mod.energy.EnergyWorld} is the only one that changes it.
 */
public enum GeneratorPart implements StringRepresentable {
	/** An ordinary generator. */
	SINGLE("single", 1, 0, 0),
	/** The left half of a twin generator. */
	LEFT("left", 2, 0, 0),
	/** The right half of a twin generator. */
	RIGHT("right", 2, 1, 0),
	/** A quarter of a quad generator. */
	BOTTOM_LEFT("bottom_left", 4, 0, 0),
	/** A quarter of a quad generator. */
	BOTTOM_RIGHT("bottom_right", 4, 1, 0),
	/** A quarter of a quad generator. */
	TOP_LEFT("top_left", 4, 0, 1),
	/** A quarter of a quad generator. */
	TOP_RIGHT("top_right", 4, 1, 1);

	/** The block state property. */
	public static final EnumProperty<GeneratorPart> PROPERTY = EnumProperty.create("part", GeneratorPart.class);
	/** The parts of a twin generator. */
	public static final List<GeneratorPart> TWIN = List.of(LEFT, RIGHT);
	/** The parts of a quad generator. */
	public static final List<GeneratorPart> QUAD = List.of(BOTTOM_LEFT, BOTTOM_RIGHT, TOP_LEFT, TOP_RIGHT);

	private final String name;
	private final int size;
	private final int column;
	private final int row;

	GeneratorPart(String name, int size, int column, int row) {
		this.name = name;
		this.size = size;
		this.column = column;
		this.row = row;
	}

	@Override
	public String getSerializedName() {
		return name;
	}

	/** @return how many blocks the whole generator has: 1, 2 or 4 */
	public int size() {
		return size;
	}

	/** @return the parts of the whole generator, this one included */
	public List<GeneratorPart> whole() {
		return size == 4 ? QUAD : size == 2 ? TWIN : List.of(SINGLE);
	}

	/**
	 * The direction from a left part to its right one, for someone looking at the front.
	 *
	 * @param facing where the front points
	 * @return the direction
	 */
	public static Direction rightOf(Direction facing) {
		return facing.getCounterClockWise();
	}

	/**
	 * Where every part of the whole generator is, in the order of {@link #whole()}.
	 *
	 * @param pos    where this part is
	 * @param facing where the front points
	 * @return the positions
	 */
	public List<BlockPos> positions(BlockPos pos, Direction facing) {
		Direction right = rightOf(facing);
		BlockPos origin = pos.relative(right, -column).below(row);
		List<BlockPos> out = new ArrayList<>(size);
		for (GeneratorPart p : whole()) {
			out.add(origin.relative(right, p.column).above(p.row));
		}
		return out;
	}
}
