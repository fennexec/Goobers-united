package dev.nextech.core.network.cable;

/**
 * Link-mask helpers. A cable cell is plain world infrastructure: a position plus a 6-bit mask of
 * the faces it links through (docs/NETWORK_SYSTEM.md §17.9). It has no device id and no registry
 * entry. A link between two neighbouring cells exists only when both masks have the shared face's
 * bit; placement keeps every clean mask at two bits or fewer, so a clean run never branches.
 */
public final class CableCell {
	/** All six face bits. */
	public static final int ALL = 0b11_1111;

	private CableCell() {
	}

	/**
	 * Tells whether a mask has a face's bit.
	 *
	 * @param mask the mask
	 * @param face the face
	 * @return whether the bit is set
	 */
	public static boolean has(int mask, CableFace face) {
		return (mask & face.bit()) != 0;
	}

	/**
	 * Counts the set face bits.
	 *
	 * @param mask the mask
	 * @return 0 to 6
	 */
	public static int links(int mask) {
		return Integer.bitCount(mask & ALL);
	}

	/**
	 * Tells whether a value is a well-formed mask (only the six face bits).
	 *
	 * @param mask the value
	 * @return whether it is a mask
	 */
	public static boolean isMask(int mask) {
		return (mask & ~ALL) == 0;
	}
}
