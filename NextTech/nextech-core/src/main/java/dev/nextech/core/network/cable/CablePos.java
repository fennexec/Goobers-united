package dev.nextech.core.network.cable;

/**
 * A block position within one dimension (the cable code never crosses dimensions, M5-Q13).
 *
 * @param x block x
 * @param y block y
 * @param z block z
 */
public record CablePos(int x, int y, int z) {
	/**
	 * Returns the neighbouring position through a face.
	 *
	 * @param face the face
	 * @return the neighbour
	 */
	public CablePos offset(CableFace face) {
		return new CablePos(x + face.dx(), y + face.dy(), z + face.dz());
	}

	/** @return the chunk x */
	public int chunkX() {
		return x >> 4;
	}

	/** @return the chunk z */
	public int chunkZ() {
		return z >> 4;
	}

	/** @return a packed key for this position (26 bits x, 26 bits z, 12 bits y) */
	public long key() {
		return ((long) (x & 0x3FF_FFFF) << 38) | ((long) (z & 0x3FF_FFFF) << 12) | (y & 0xFFF);
	}

	/** @return the packed key of this position's chunk */
	public long chunkKey() {
		return chunkKey(chunkX(), chunkZ());
	}

	/**
	 * Packs chunk coordinates.
	 *
	 * @param chunkX chunk x
	 * @param chunkZ chunk z
	 * @return the key
	 */
	public static long chunkKey(int chunkX, int chunkZ) {
		return ((long) chunkX << 32) | (chunkZ & 0xFFFF_FFFFL);
	}

	/**
	 * Unpacks a chunk key's x.
	 *
	 * @param chunkKey the key
	 * @return chunk x
	 */
	public static int chunkX(long chunkKey) {
		return (int) (chunkKey >> 32);
	}

	/**
	 * Unpacks a chunk key's z.
	 *
	 * @param chunkKey the key
	 * @return chunk z
	 */
	public static int chunkZ(long chunkKey) {
		return (int) chunkKey;
	}
}
