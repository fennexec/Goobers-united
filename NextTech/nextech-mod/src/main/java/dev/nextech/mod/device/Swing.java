package dev.nextech.mod.device;

/**
 * Where a device's moving part (a lid, a lever) is on its way between two ends. Client display only:
 * the block state says which end is right, this makes the way there visible. No Minecraft types, so
 * it is unit tested on its own.
 */
public final class Swing {
	/** A part not looked at for this long is simply where it belongs. */
	private static final double UNSEEN = 5;

	private boolean target;
	private double position;
	private double wait;
	private double last = Double.NaN;

	/**
	 * Moves the part on; called once per frame it is drawn in.
	 *
	 * @param on     the end it belongs to now
	 * @param now    the time, ticks
	 * @param delay  ticks a change that starts now waits first (a hand on its way there)
	 * @param length ticks for the whole way
	 * @return the position: 0 off, 1 on
	 */
	public float update(boolean on, double now, double delay, double length) {
		double passed = now - last;
		last = now;
		if (Double.isNaN(passed) || passed < 0 || passed > UNSEEN) {
			target = on;
			wait = 0;
			position = on ? 1 : 0;
			return (float) position;
		}
		if (on != target) {
			target = on;
			wait = delay;
		}
		double waited = Math.min(wait, passed);
		wait -= waited;
		double step = (passed - waited) / length;
		position = target ? Math.min(1, position + step) : Math.max(0, position - step);
		return (float) position;
	}

	/** @return the position last drawn */
	public float position() {
		return (float) position;
	}

	/**
	 * @param p a position
	 * @return it with a soft start and end
	 */
	public static float ease(float p) {
		return p * p * (3 - 2 * p);
	}
}
