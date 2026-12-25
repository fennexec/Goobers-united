package dev.malady.client.herbs;

import dev.malady.herbs.Mortar;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

/**
 * Where the pestle is, in pixels of the mortar's block.
 *
 * @param tip in the bowl
 * @param way from there up to the other end, as a direction
 */
record Pestle(Vector3f tip, Vector3f way) {
	static final float LENGTH = 11;
	/** Leans against the rim. */
	static final Pestle REST = new Pestle(new Vector3f(6.2f, 2.6f, 8), new Vector3f(0.72f, 0.7f, 0).normalize());
	private static final float FLOOR = 2.3f;

	/**
	 * Pounds first and then goes around the bowl, as it is heard: see {@link Mortar}.
	 *
	 * @param weight against the rest, 0 to 1
	 */
	static Pestle at(float ticks, float weight) {
		float pounding = Mortar.BEAT * Mortar.BEATS;
		float beat = Math.min(ticks, pounding) / Mortar.BEAT;
		int k = (int) beat;
		float p = beat - k;
		float lift = p < 0.62f ? smooth(p / 0.62f) : 1 - Mth.square((p - 0.62f) / 0.38f); // slowly up, and down faster and faster
		Vector3f from = new Vector3f(Mth.cos(k * 2.4f), 0, Mth.sin(k * 2.4f)).lerp(new Vector3f(Mth.cos((k + 1) * 2.4f), 0, Mth.sin((k + 1) * 2.4f)), smooth(p / 0.62f));
		Vector3f tip = new Vector3f(8 + 1.3f * from.x, FLOOR + 3.6f * lift, 8 + 1.3f * from.z);
		Vector3f way = new Vector3f(-0.1f * from.x, 1, -0.1f * from.z);

		float turn = (ticks - pounding) / Mortar.ROUND * Mth.TWO_PI;
		Vector3f around = new Vector3f(8 + 2.3f * Mth.cos(turn), FLOOR, 8 + 2.3f * Mth.sin(turn));
		Vector3f leans = new Vector3f(-0.36f * Mth.cos(turn - 0.35f), 1, -0.36f * Mth.sin(turn - 0.35f)); // the hand comes after
		float grinds = smooth((ticks - pounding) / 5);
		tip.lerp(around, grinds);
		way.lerp(leans, grinds);
		return new Pestle(new Vector3f(REST.tip).lerp(tip, weight), new Vector3f(REST.way).lerp(way, weight).normalize());
	}

	/** A place along it, 1 is the upper end. */
	Vector3f along(float part) {
		return new Vector3f(way).mul(LENGTH * part).add(tip);
	}

	static float smooth(float t) {
		return (float) Mth.smoothstep(Mth.clamp(t, 0, 1));
	}
}
