package dev.nextech.core.network.cable;

/**
 * The six faces of a block position, in the same order as Minecraft's {@code Direction} (down, up,
 * north, south, west, east), so that "lowest face first" means the same thing in core and in the
 * mod. A cable cell's link mask uses bit {@code 1 << ordinal()} for each face.
 */
public enum CableFace {
	/** Negative y. */
	DOWN(0, -1, 0),
	/** Positive y. */
	UP(0, 1, 0),
	/** Negative z. */
	NORTH(0, 0, -1),
	/** Positive z. */
	SOUTH(0, 0, 1),
	/** Negative x. */
	WEST(-1, 0, 0),
	/** Positive x. */
	EAST(1, 0, 0);

	private static final CableFace[] VALUES = values();

	private final int dx;
	private final int dy;
	private final int dz;

	CableFace(int dx, int dy, int dz) {
		this.dx = dx;
		this.dy = dy;
		this.dz = dz;
	}

	/**
	 * The face of one position that touches a neighbouring one.
	 *
	 * @param from the position
	 * @param to   its neighbour
	 * @return the face of {@code from} toward {@code to}
	 * @throws IllegalArgumentException if they do not touch
	 */
	public static CableFace between(CablePos from, CablePos to) {
		for (CableFace face : VALUES) {
			if (from.offset(face).equals(to)) {
				return face;
			}
		}
		throw new IllegalArgumentException(from + " and " + to + " do not touch");
	}

	/** @return the x offset */
	public int dx() {
		return dx;
	}

	/** @return the y offset */
	public int dy() {
		return dy;
	}

	/** @return the z offset */
	public int dz() {
		return dz;
	}

	/** @return this face's bit in a link mask */
	public int bit() {
		return 1 << ordinal();
	}

	/** @return the face pointing the other way */
	public CableFace opposite() {
		return VALUES[ordinal() ^ 1];
	}

	/**
	 * Returns a face by ordinal.
	 *
	 * @param ordinal 0 to 5
	 * @return the face
	 */
	public static CableFace of(int ordinal) {
		return VALUES[ordinal];
	}

	/**
	 * Returns the lowest face whose bit is set.
	 *
	 * @param mask a non-zero link mask
	 * @return the face
	 */
	public static CableFace lowest(int mask) {
		if ((mask & CableCell.ALL) == 0) {
			throw new IllegalArgumentException("empty mask");
		}
		return VALUES[Integer.numberOfTrailingZeros(mask & CableCell.ALL)];
	}

	/** @return the six faces in order (a shared array: do not modify) */
	static CableFace[] all() {
		return VALUES;
	}
}
