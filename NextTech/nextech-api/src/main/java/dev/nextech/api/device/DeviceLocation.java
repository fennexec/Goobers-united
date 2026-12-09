package dev.nextech.api.device;

import dev.nextech.api.id.NamespacedId;

import java.util.Objects;

/**
 * Where a device's host block is: a dimension plus block coordinates.
 *
 * @param dimension the dimension id, for example {@code minecraft:overworld}
 * @param x         block x
 * @param y         block y
 * @param z         block z
 */
public record DeviceLocation(NamespacedId dimension, int x, int y, int z) {

	/**
	 * Validates the dimension.
	 *
	 * @throws NullPointerException if {@code dimension} is null
	 */
	public DeviceLocation {
		Objects.requireNonNull(dimension, "dimension");
	}

	/**
	 * Returns the chunk x coordinate that contains this block.
	 *
	 * @return chunk x
	 */
	public int chunkX() {
		return x >> 4;
	}

	/**
	 * Returns the chunk z coordinate that contains this block.
	 *
	 * @return chunk z
	 */
	public int chunkZ() {
		return z >> 4;
	}

	@Override
	public String toString() {
		return dimension + "@" + x + "," + y + "," + z;
	}
}
