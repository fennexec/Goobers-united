package dev.nextech.mod.content.energy;

import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;
import org.jetbrains.annotations.Nullable;

/**
 * How a solar panel lies: flat, or slanted on stairs, named after the side it rises to. Stored in the
 * block state; absent in older worlds, which read {@link #FLAT}.
 */
public enum SolarSlope implements StringRepresentable {
	/** On its feet. */
	FLAT("flat", null),
	/** Rises to the north. */
	NORTH("north", Direction.NORTH),
	/** Rises to the east. */
	EAST("east", Direction.EAST),
	/** Rises to the south. */
	SOUTH("south", Direction.SOUTH),
	/** Rises to the west. */
	WEST("west", Direction.WEST);

	/** The block state property. */
	public static final EnumProperty<SolarSlope> PROPERTY = EnumProperty.create("slope", SolarSlope.class);

	private final String name;
	private final @Nullable Direction rise;

	SolarSlope(String name, @Nullable Direction rise) {
		this.name = name;
		this.rise = rise;
	}

	@Override
	public String getSerializedName() {
		return name;
	}

	/** @return the side it rises to, or {@code null} if it is flat */
	public @Nullable Direction rise() {
		return rise;
	}

	/**
	 * The slope that rises to a side.
	 *
	 * @param rise a horizontal direction
	 * @return the slope
	 */
	public static SolarSlope to(Direction rise) {
		return switch (rise) {
			case NORTH -> NORTH;
			case EAST -> EAST;
			case SOUTH -> SOUTH;
			case WEST -> WEST;
			default -> FLAT;
		};
	}

	/**
	 * How a panel lies on a block: slanted on straight, upright stairs of any kind, flat on anything else
	 * (corner stairs have no single slope).
	 *
	 * @param below the block below the panel
	 * @return the slope
	 */
	public static SolarSlope on(BlockState below) {
		return below.getBlock() instanceof StairBlock && below.getValue(StairBlock.HALF) == Half.BOTTOM
				&& below.getValue(StairBlock.SHAPE) == StairsShape.STRAIGHT ? to(below.getValue(StairBlock.FACING)) : FLAT;
	}
}
