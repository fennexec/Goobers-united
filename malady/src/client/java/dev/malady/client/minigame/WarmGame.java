package dev.malady.client.minigame;

import dev.malady.injury.Injury;
import net.minecraft.util.Mth;

/** Frozen skin thaws under the hands. They must move over all of it, but slowly: rubbing tears it. */
final class WarmGame extends Minigame {
	private static final int CELL = 10;
	private static final int COLUMNS = 20;
	private static final int ROWS = 7;
	private static final int REACH = 24;
	private static final float PER_TICK = 0.045f;
	/** Faster than this a tick is rubbing. */
	private static final double GENTLE = 6;

	/** The frost left in each cell, 0 to 1; below 0 it was never any. */
	private final float[] frost = new float[COLUMNS * ROWS];
	private final int cells;
	private double lastX;
	private double lastY;
	private float torn;
	private int calmAt;

	WarmGame(Injury injury) {
		super(injury);
		int count = 0;
		for (int i = 0; i < frost.length; i++) {
			double dx = (cellX(i) - MIDDLE_X) / (half + 8.0);
			double dy = (cellY(i) - MIDDLE_Y) / 34.0;
			boolean here = dx * dx + dy * dy < 1;
			frost[i] = here ? 1 : -1;
			count += here ? 1 : 0;
		}
		cells = Math.max(1, count);
		lastX = x;
		lastY = y;
	}

	private static double cellX(int i) {
		return MIDDLE_X + (i % COLUMNS - COLUMNS / 2.0 + 0.5) * CELL;
	}

	private static double cellY(int i) {
		return MIDDLE_Y + (i / COLUMNS - ROWS / 2.0 + 0.5) * CELL;
	}

	@Override
	public String hint() {
		return "warm";
	}

	@Override
	public void press() {
		super.press();
		lastX = x;
		lastY = y;
	}

	@Override
	public void tick() {
		super.tick();
		double speed = Math.hypot(x - lastX, y - lastY);
		lastX = x;
		lastY = y;
		if (!held || done()) {
			return;
		}
		if (speed > GENTLE) {
			if (ticks >= calmAt && touches()) {
				torn = Math.min(1, torn + 0.12f);
				calmAt = ticks + 10;
				hurt();
			}
			return;
		}
		for (int i = 0; i < frost.length; i++) {
			double distance = Math.hypot(cellX(i) - x, cellY(i) - y);
			if (frost[i] > 0 && distance < REACH) {
				frost[i] = Math.max(0, frost[i] - PER_TICK * (float) (1.3 - distance / REACH));
			}
		}
	}

	private boolean touches() {
		return Math.abs(x - MIDDLE_X) < half + 12 && Math.abs(y - MIDDLE_Y) < 40;
	}

	@Override
	public boolean done() {
		return progress() >= 0.995f;
	}

	@Override
	public float progress() {
		float rest = 0;
		for (float cell : frost) {
			rest += Math.max(0, cell);
		}
		return 1 - rest / cells;
	}

	@Override
	public float well() {
		return Mth.clamp(progress() - torn, 0, 1);
	}

	@Override
	public Aim aim() {
		int nearest = -1;
		double best = Double.MAX_VALUE;
		for (int i = 0; i < frost.length; i++) {
			double distance = Math.hypot(cellX(i) - x, cellY(i) - y) + (frost[i] < 0.3f ? 12 : 0);
			if (frost[i] > 0 && distance < best) {
				best = distance;
				nearest = i;
			}
		}
		return nearest < 0 ? new Aim(x, y, false, 0) : new Aim(cellX(nearest), cellY(nearest), best < 40, held ? 3 : 9);
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		for (int i = 0; i < frost.length; i++) {
			if (frost[i] < 0) {
				continue;
			}
			int px = (int) cellX(i) - CELL / 2;
			int py = (int) cellY(i) - CELL / 2;
			for (int part = 0; part < 4; part++) {
				int qx = px + part % 2 * CELL / 2;
				int qy = py + part / 2 * CELL / 2;
				double dx = (qx + 2.5 - MIDDLE_X) / (half + 8.0);
				double dy = (qy + 2.5 - MIDDLE_Y) / 34.0;
				double out = Math.sqrt(dx * dx + dy * dy) + 0.35 * noise(i, part);
				int cold = out < 0.45 && injury.severity() >= 30 ? 0x35354E : out < 0.75 ? 0x7D8FC0 : 0xC4D4EC;
				int red = Math.round(150 * (1 - frost[i]));
				graphics.fill(qx, qy, qx + CELL / 2, qy + CELL / 2, red << 24 | 0xC8584E);
				graphics.fill(qx, qy, qx + CELL / 2, qy + CELL / 2, Math.round((out < 0.75 ? 230 : 150) * frost[i]) << 24 | cold);
				if (frost[i] > 0.5f && noise(i + 31, part) > 0.8f) { // ice crystals
					graphics.fill(qx + 1, qy + 2, qx + 4, qy + 3, 0xD0FFFFFF);
					graphics.fill(qx + 2, qy + 1, qx + 3, qy + 4, 0xD0FFFFFF);
				}
			}
		}
		if (held && !done()) { // warmth rises around the hand
			for (int k = 0; k < 6; k++) {
				float life = ((ticks + partialTick) / 26 + k / 6f) % 1;
				int px = (int) (x + (noise(k, 3) - 0.5f) * 44 + 3 * Mth.sin(life * 9 + k));
				int py = (int) (y + 8 - 34 * life);
				int alpha = Math.round(150 * Mth.sin(life * Mth.PI));
				graphics.fill(px, py, px + 2, py + 5, alpha << 24 | 0xF2B45C);
			}
		}
	}
}
