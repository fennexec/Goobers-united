package dev.grimm.tides.client.ability;

/** A short widening of the field of view after a Thunderstep. */
public final class ViewKick {

	private static final int TICKS = 8;
	private static final float STRENGTH = 0.14F;

	private static int left;

	private ViewKick() {}

	static void start() {
		left = TICKS;
	}

	static void tick() {
		if (left > 0) {
			left--;
		}
	}

	public static float factor(float partialTick) {
		return left == 0 ? 1 : 1 + STRENGTH * Math.max(0, left - partialTick) / TICKS;
	}
}
