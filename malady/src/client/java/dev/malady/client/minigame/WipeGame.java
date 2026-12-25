package dev.malady.client.minigame;

import dev.malady.injury.Injury;
import dev.malady.treatment.Treatment;
import net.minecraft.util.Mth;

/** Dirt is washed out of a wound, or salve spread over a burn, before the bottle is empty. */
final class WipeGame extends Minigame {
	private static final int CELL = 10;
	private static final int COLUMNS = 20;
	private static final int ROWS = 7;
	private static final int REACH = 15;
	private static final float PER_TICK = 0.3f;

	private final Treatment treatment;
	/** What is left to do in each cell, 0 to 1; below 0 it was never any. */
	private final float[] left = new float[COLUMNS * ROWS];
	private final int cells;
	private final float needed;
	private float used;

	WipeGame(Injury injury, Treatment treatment) {
		super(injury);
		this.treatment = treatment;
		int count = 0;
		for (int i = 0; i < left.length; i++) {
			double dx = (cellX(i) - MIDDLE_X) / (half + 8.0);
			double dy = (cellY(i) - MIDDLE_Y) / 32.0;
			boolean inside = dx * dx + dy * dy < 1;
			boolean here = inside && (spreads(treatment) || noise(i, 21) > 0.35f);
			left[i] = here ? 1 : -1;
			count += here ? 1 : 0;
		}
		cells = Math.max(1, count);
		needed = 70 + cells * 1.6f;
	}

	private static double cellX(int i) {
		return MIDDLE_X + (i % COLUMNS - COLUMNS / 2.0 + 0.5) * CELL;
	}

	private static double cellY(int i) {
		return MIDDLE_Y + (i / COLUMNS - ROWS / 2.0 + 0.5) * CELL;
	}

	@Override
	public String hint() {
		return treatment == Treatment.POULTICE ? "poultice" : spreads(treatment) ? "salve" : "clean";
	}

	/** Whether it stays on the wound. */
	private static boolean spreads(Treatment treatment) {
		return treatment == Treatment.SALVE || treatment == Treatment.POULTICE || treatment == Treatment.HERB_SALVE;
	}

	@Override
	public void tick() {
		super.tick();
		if (!held || done()) {
			return;
		}
		used++;
		for (int i = 0; i < left.length; i++) {
			if (left[i] > 0 && Math.hypot(cellX(i) - x, cellY(i) - y) < REACH) {
				left[i] = Math.max(0, left[i] - PER_TICK);
			}
		}
	}

	@Override
	public boolean done() {
		return progress() >= 1 || used >= needed;
	}

	@Override
	public float progress() {
		float rest = 0;
		for (float cell : left) {
			rest += Math.max(0, cell);
		}
		return 1 - rest / cells;
	}

	@Override
	public float well() {
		return Mth.clamp(progress() * (0.85f + 0.4f * (1 - used / needed)), 0, 1);
	}

	@Override
	public Aim aim() {
		int nearest = -1;
		double best = Double.MAX_VALUE;
		for (int i = 0; i < left.length; i++) {
			double distance = Math.hypot(cellX(i) - x, (cellY(i) - y) * 1.5);
			if (left[i] > 0 && distance < best) {
				best = distance;
				nearest = i;
			}
		}
		return nearest < 0 ? new Aim(x, y, false, 0) : new Aim(cellX(nearest), cellY(nearest), best < 30, 9);
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		boolean salve = spreads(treatment);
		int light = treatment == Treatment.POULTICE ? 0xAEC48F : treatment == Treatment.HERB_SALVE ? 0xF2B458 : 0xF6D88A;
		int dark = treatment == Treatment.POULTICE ? 0x7F9A62 : treatment == Treatment.HERB_SALVE ? 0xDB8A28 : 0xE8C468;
		drawBlood(graphics, injury.bleeding(), partialTick);
		drawWound(graphics, FRESH);
		for (int i = 0; i < left.length; i++) {
			if (left[i] < 0) {
				continue;
			}
			int px = (int) cellX(i) - CELL / 2;
			int py = (int) cellY(i) - CELL / 2;
			if (salve) {
				int alpha = Math.round(190 * (1 - left[i]));
				if (alpha > 0) {
					graphics.fill(px, py, px + CELL, py + CELL, alpha << 24 | (noise(i, 4) > 0.6f ? light : dark));
				}
				continue;
			}
			for (int speck = 0; speck < 4; speck++) {
				if (speck < left[i] * 4) {
					int sx = px + (int) (noise(i, speck) * 7);
					int sy = py + (int) (noise(speck, i + 50) * 7);
					graphics.fill(sx, sy, sx + 3, sy + 3, noise(i, speck + 9) > 0.5f ? 0xFF3E3A22 : 0xFF5C5230);
				}
			}
			if (left[i] == 0 && noise(i, ticks / 6) > 0.72f) { // wet, and with disinfectant it foams
				graphics.fill(px + 3, py + 3, px + 6, py + 6, treatment == Treatment.DISINFECT ? 0xD0FFFFFF : 0x80BFE6FF);
			}
		}
		int colour = salve ? 0xFF000000 | dark : treatment == Treatment.DISINFECT ? 0xFF8FCFDC : 0xFF6FAEE8;
		if (held && !done()) {
			for (int drop = 0; drop < 5; drop++) {
				float fall = (ticks + partialTick + drop * 2.3f) % 6 / 6;
				int px = (int) (x + (noise(drop, ticks / 6) - 0.5f) * 16);
				int py = (int) (y - 8 + 14 * fall);
				graphics.fill(px, py, px + 3, py + 3, colour);
			}
		}
		cloth(graphics, (int) x, (int) y, colour);
		// What is left in the bottle
		int full = Math.round(80 * (1 - Math.min(1, used / needed)));
		graphics.fill(6, 29, 14, 111, 0xFF101010);
		graphics.fill(7, 110 - full, 13, 110, colour);
	}

	/** A folded pad. */
	private static void cloth(Canvas graphics, int px, int py, int colour) {
		graphics.fill(px - 11, py - 9, px + 11, py + 9, 0xFF3A352E);
		graphics.fill(px - 10, py - 8, px + 10, py + 8, 0xFFF4F0E6);
		graphics.fill(px - 10, py + 2, px + 10, py + 8, colour & 0xFFFFFF | 0x70000000);
		graphics.fill(px - 10, py - 1, px + 10, py, 0xFFD2CAB8);
	}
}
