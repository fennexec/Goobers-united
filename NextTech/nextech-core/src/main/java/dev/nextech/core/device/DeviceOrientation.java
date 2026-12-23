package dev.nextech.core.device;

import dev.nextech.core.network.cable.CableFace;

/**
 * How a mounted device sits in the world (H3, docs/NETWORK_SYSTEM.md §17.14): its mount and the
 * direction its front faces. Ports and other per-face behaviour are defined in the device's own
 * frame, in which the front is {@link CableFace#NORTH} and the top {@link CableFace#UP}; this maps
 * between that frame and the world.
 *
 * <ul>
 *   <li>{@link Mount#FLOOR}: standing on its base; the front faces {@code facing}.</li>
 *   <li>{@link Mount#WALL}: upright with its back against the wall; the front faces {@code facing},
 *       away from the wall. The same rotation as the floor: only the support differs.</li>
 *   <li>{@link Mount#CEILING}: hanging upside down from its base (turned half around the front-back
 *       axis); the front still faces {@code facing}, top and bottom and left and right swap.</li>
 * </ul>
 *
 * FLOOR facing NORTH is the identity, which is how every device behaved before mounting existed
 * (and the default for blocks saved without these states).
 *
 * @param mount  the mount
 * @param facing the direction the front faces; horizontal
 */
public record DeviceOrientation(Mount mount, CableFace facing) {
	/** Where a device is held. */
	public enum Mount {
		/** On the block below. */
		FLOOR,
		/** On a block beside it. */
		WALL,
		/** On the block above. */
		CEILING
	}

	/** Floor, facing north: the identity. */
	public static final DeviceOrientation DEFAULT = new DeviceOrientation(Mount.FLOOR, CableFace.NORTH);

	private static final CableFace[] CLOCKWISE = {CableFace.NORTH, CableFace.EAST, CableFace.SOUTH, CableFace.WEST};

	/**
	 * @throws IllegalArgumentException if {@code facing} is up or down
	 */
	public DeviceOrientation {
		if (mount == null || facing == null || facing == CableFace.UP || facing == CableFace.DOWN) {
			throw new IllegalArgumentException("a device faces a horizontal direction: " + mount + " " + facing);
		}
	}

	/**
	 * Maps a face of the device's own frame to the world.
	 *
	 * @param local a face in the device's frame
	 * @return the world face
	 */
	public CableFace toWorld(CableFace local) {
		CableFace f = mount == Mount.CEILING ? flip(local) : local;
		return turn(f, steps(facing));
	}

	/**
	 * Maps a world face to the device's own frame (the inverse of {@link #toWorld}).
	 *
	 * @param world a world face
	 * @return the face in the device's frame
	 */
	public CableFace toLocal(CableFace world) {
		CableFace f = turn(world, (4 - steps(facing)) % 4);
		return mount == Mount.CEILING ? flip(f) : f;
	}

	/** Half a turn around the front-back axis: up and down, east and west swap. */
	private static CableFace flip(CableFace f) {
		return switch (f) {
			case UP -> CableFace.DOWN;
			case DOWN -> CableFace.UP;
			case EAST -> CableFace.WEST;
			case WEST -> CableFace.EAST;
			default -> f;
		};
	}

	/** Quarter turns clockwise seen from above; up and down stay. */
	private static CableFace turn(CableFace f, int quarters) {
		int i = index(f);
		return i < 0 ? f : CLOCKWISE[(i + quarters) % 4];
	}

	private static int steps(CableFace horizontal) {
		return index(horizontal);
	}

	private static int index(CableFace f) {
		for (int i = 0; i < 4; i++) {
			if (CLOCKWISE[i] == f) {
				return i;
			}
		}
		return -1;
	}
}
