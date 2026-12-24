package dev.malady.hearth;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * How a tree falls: around the edge of the cut, slowly at first. The same on the server and on every client.
 *
 * @param foot   the place it turns around
 * @param way    where to, in radians: the angle of (x, z)
 * @param end    how far it turns until it lies on something, in radians
 * @param height in blocks
 */
public record TreeFall(Vec3 foot, float way, float end, int height) {
	private static final float START = 0.03f;

	/** How far it has turned after some ticks, at most {@link #end}. */
	public float angle(int ticks) {
		float pull = 0.0085f * Mth.sqrt(6f / Mth.clamp(height, 4, 30));
		float angle = START;
		float speed = 0;
		for (int i = 0; i < ticks && angle < end; i++) {
			speed += pull * Mth.sin(angle);
			angle += speed;
		}
		return Math.min(angle, end) - START * Math.max(0, 1 - ticks / 5f);
	}

	/** Ticks until it lies. */
	public int ticks() {
		int ticks = 0;
		while (ticks < 200 && angle(ticks) < end) {
			ticks++;
		}
		return ticks;
	}

	/** Where a place in the standing tree is once it has turned. */
	public Vec3 turned(Vec3 place, float angle) {
		double wayX = Mth.cos(way);
		double wayZ = Mth.sin(way);
		Vec3 from = place.subtract(foot);
		double ahead = from.x * wayX + from.z * wayZ;
		double now = ahead * Mth.cos(angle) + from.y * Mth.sin(angle);
		return foot.add(from.x + (now - ahead) * wayX, from.y * Mth.cos(angle) - ahead * Mth.sin(angle), from.z + (now - ahead) * wayZ);
	}
}
