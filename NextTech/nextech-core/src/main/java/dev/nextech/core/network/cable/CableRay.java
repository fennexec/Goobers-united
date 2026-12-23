package dev.nextech.core.network.cable;

import java.util.ArrayList;
import java.util.List;

/**
 * The block positions a ray passes through, in order (a voxel walk: Amanatides and Woo). Used by
 * the cable tool to find a hidden cable the player looks at in air (docs/NETWORK_SYSTEM.md §17.13).
 */
public final class CableRay {
	private CableRay() {
	}

	/**
	 * Lists the block positions a ray enters within a distance, starting with the one that holds
	 * the origin. A position is listed if the ray enters it at a distance up to {@code reach}.
	 *
	 * @param ox    origin x
	 * @param oy    origin y
	 * @param oz    origin z
	 * @param dx    direction x
	 * @param dy    direction y
	 * @param dz    direction z (the direction need not be normalised; a zero direction lists the origin only)
	 * @param reach the distance, in blocks, along the normalised direction
	 * @return the positions, nearest first
	 */
	public static List<CablePos> walk(double ox, double oy, double oz, double dx, double dy, double dz, double reach) {
		List<CablePos> out = new ArrayList<>();
		int x = floor(ox);
		int y = floor(oy);
		int z = floor(oz);
		out.add(new CablePos(x, y, z));
		double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (!(length > 0) || !(reach > 0) || !Double.isFinite(length)) {
			return out;
		}
		dx /= length;
		dy /= length;
		dz /= length;
		int sx = (int) Math.signum(dx);
		int sy = (int) Math.signum(dy);
		int sz = (int) Math.signum(dz);
		double tx = next(ox, x, dx);
		double ty = next(oy, y, dy);
		double tz = next(oz, z, dz);
		double ddx = sx == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dx);
		double ddy = sy == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dy);
		double ddz = sz == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dz);
		while (true) {
			double t = Math.min(tx, Math.min(ty, tz));
			if (t > reach) {
				return out;
			}
			if (tx == t) {
				x += sx;
				tx += ddx;
			} else if (ty == t) {
				y += sy;
				ty += ddy;
			} else {
				z += sz;
				tz += ddz;
			}
			out.add(new CablePos(x, y, z));
		}
	}

	/** Distance along the ray to the next boundary on one axis. */
	private static double next(double o, int cell, double d) {
		if (d > 0) {
			return (cell + 1 - o) / d;
		}
		if (d < 0) {
			return (cell - o) / d;
		}
		return Double.POSITIVE_INFINITY;
	}

	private static int floor(double v) {
		return (int) Math.floor(v);
	}
}
