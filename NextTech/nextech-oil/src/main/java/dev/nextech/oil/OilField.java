package dev.nextech.oil;

import java.util.List;

/**
 * An oil field: an uneven round patch under the ground, rich in the middle and poor at its edge. It is worked out from the world's seed.
 *
 * @param regionX  which region it lies in
 * @param regionZ  which region it lies in
 * @param x        its middle
 * @param z        its middle
 * @param radius   its radius on average, blocks
 * @param size     how large it is among all fields, 0 to 1
 * @param bend     what bends its edge, radians
 * @param seeps    where oil comes to the surface; only large fields have any
 */
public record OilField(int regionX, int regionZ, int x, int z, int radius, float size, float bend, List<Seep> seeps) {
	/** What a field still gives when it has given all it holds: a tenth, for ever. */
	public static final double TRICKLE = 0.1;
	/** Droplets in a millibucket. */
	private static final long MB = 81;

	/**
	 * A puddle on the surface.
	 *
	 * @param x      its middle
	 * @param z      its middle
	 * @param radius its radius, blocks
	 */
	public record Seep(int x, int z, float radius) {
	}

	/** @return how much it holds before only the trickle is left, droplets */
	public long capacity() {
		return Math.round(4_000 + 36_000 * size) * 1000 * MB;
	}

	/** @return what a fresh field gives, all pumpjacks on it together, droplets per tick */
	public long flow() {
		return Math.round((20 + 40 * size) * MB);
	}

	/**
	 * What it gives after some of it was taken out.
	 *
	 * @param taken how much was taken, droplets
	 * @return droplets per tick, all pumpjacks together
	 */
	public long flow(long taken) {
		return Math.round(flow() * left(taken));
	}

	/**
	 * How strong it still is.
	 *
	 * @param taken how much was taken, droplets
	 * @return 1 for a fresh field, down to {@link #TRICKLE}
	 */
	public double left(long taken) {
		return Math.max(TRICKLE, 1 - (double) Math.max(0, taken) / capacity());
	}

	/**
	 * How good a place is: how much of its power a pumpjack can use there.
	 *
	 * @param atX the place
	 * @param atZ the place
	 * @return 0 outside the field; inside, 0.2 at the edge to 1 in the middle
	 */
	public double richness(double atX, double atZ) {
		double dx = atX - x;
		double dz = atZ - z;
		double angle = Math.atan2(dz, dx);
		double edge = radius * (1 + 0.18 * Math.sin(2 * angle + bend) + 0.1 * Math.sin(3 * angle - 2 * bend));
		double out = (dx * dx + dz * dz) / (edge * edge);
		return out >= 1 ? 0 : 0.2 + 0.8 * (1 - out);
	}
}
