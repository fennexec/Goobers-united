package dev.nextech.oil;

import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.Optional;

/** What a surveyor has to say. */
public interface Survey {
	/** How far it looks to each side, blocks. */
	int RANGE = 132;
	/** Length of a square on its map, blocks. */
	int CELL = 8;
	/** Squares on each side of the map; the surveyor stands in the middle one. */
	int CELLS = 2 * RANGE / CELL;

	/**
	 * A field it found.
	 *
	 * @param best     the richest place it saw
	 * @param richness how good that place is, 0 to 1
	 * @param field    the field
	 * @param left     how strong the field still is, 0 to 1
	 */
	record Find(BlockPos best, double richness, OilField field, double left) {
	}

	/** @return how far the survey is, 0 to 100 */
	int percent();

	/** @return whether it has power, or needs none any more */
	boolean powered();

	/** @return where it stands */
	BlockPos place();

	/** @return how good each square is, 0 to 1, row by row from the north-west; empty before it is done */
	List<Float> map();

	/** @return the fields it found, the nearest first; empty before it is done */
	List<Find> finds();

	/** @return the nearest one */
	default Optional<Find> nearest() {
		return finds().stream().findFirst();
	}

	/**
	 * In which direction a place is.
	 *
	 * @param from from where
	 * @param to   the place
	 * @return such as {@code "120 blocks north-east"}
	 */
	static String way(BlockPos from, BlockPos to) {
		int dx = to.getX() - from.getX();
		int dz = to.getZ() - from.getZ();
		int far = (int) Math.round(Math.sqrt((double) dx * dx + (double) dz * dz));
		if (far < CELL) {
			return "Oil right here";
		}
		String[] names = {"east", "south-east", "south", "south-west", "west", "north-west", "north", "north-east"};
		return far + " blocks " + names[Math.floorMod((int) Math.round(Math.atan2(dz, dx) / (Math.PI / 4)), 8)];
	}
}
