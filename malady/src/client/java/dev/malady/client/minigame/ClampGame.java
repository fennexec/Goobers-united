package dev.malady.client.minigame;

import dev.malady.injury.Injury;
import net.minecraft.util.Mth;

/** Blood wells up in an open body. Wiped away, it shows where it comes from, and there a clamp has to go: exactly, and before it is covered again. */
final class ClampGame extends Minigame {
	private static final int CELL = 6;
	private static final int LEFT = MIDDLE_X - 84;
	private static final int UPPER = MIDDLE_Y - 27;
	private static final int COLUMNS = 28;
	private static final int ROWS = 9;
	private static final int REACH = 9;
	private static final int WIPES = 17;
	/** Ticks after which too much blood is gone. */
	private static final int SOON = 260;

	/** How deep the blood stands, 0 to 1. */
	private final float[] blood = new float[COLUMNS * ROWS];
	private final int[] sources;
	private final boolean[] closed;
	private float exact;
	private int misses;
	private int doneAt = -1;
	private boolean wipes;

	ClampGame(Injury injury) {
		super(injury);
		int count = injury.severity() < 40 ? 1 : injury.severity() < 75 ? 2 : 3;
		sources = new int[count];
		closed = new boolean[count];
		int seed = Float.floatToIntBits(injury.bleeding()) >>> 5;
		for (int i = 0; i < count; i++) { // each in a part of its own
			int wide = (COLUMNS - 8) / count;
			sources[i] = 4 + i * wide + (int) (noise(seed, i) * (wide - 1)) + COLUMNS * (2 + (int) (noise(seed, i + 40) * 4.9f));
		}
		java.util.Arrays.fill(blood, 0.9f);
	}

	private static double cellX(int cell) {
		return LEFT + cell % COLUMNS * CELL + CELL / 2.0;
	}

	private static double cellY(int cell) {
		return UPPER + cell / COLUMNS * CELL + CELL / 2.0;
	}

	private int next() {
		for (int i = 0; i < sources.length; i++) {
			if (!closed[i]) {
				return i;
			}
		}
		return -1;
	}

	private boolean seen(int source) {
		return blood[sources[source]] < 0.45f;
	}

	@Override
	public String hint() {
		for (int i = 0; i < sources.length; i++) {
			if (!closed[i] && seen(i)) {
				return "clamp";
			}
		}
		return "swab";
	}

	@Override
	public void press() {
		super.press();
		wipes = true;
		for (int i = 0; i < sources.length; i++) {
			double off = Math.hypot(x - cellX(sources[i]), y - cellY(sources[i]));
			if (!closed[i] && seen(i) && off < REACH * 2.2) {
				wipes = false;
				if (off < REACH) {
					closed[i] = true;
					exact += (float) (1 - 0.5 * Math.max(0, off - 2) / REACH);
					if (next() < 0) {
						doneAt = ticks;
					}
				} else { // caught something else
					misses++;
					hurt();
				}
				return;
			}
		}
	}

	@Override
	public void tick() {
		super.tick();
		float[] before = blood.clone();
		for (int cell = 0; cell < blood.length; cell++) {
			float around = 0;
			int column = cell % COLUMNS;
			around = Math.max(around, column > 0 ? before[cell - 1] : 0);
			around = Math.max(around, column < COLUMNS - 1 ? before[cell + 1] : 0);
			around = Math.max(around, cell >= COLUMNS ? before[cell - COLUMNS] : 0);
			around = Math.max(around, cell < blood.length - COLUMNS ? before[cell + COLUMNS] : 0);
			float runs = doneAt >= 0 ? -0.05f : around > before[cell] + 0.2f ? 0.006f : 0;
			blood[cell] = Mth.clamp(before[cell] + runs, 0, 1);
		}
		for (int i = 0; i < sources.length; i++) {
			if (!closed[i]) {
				blood[sources[i]] = Math.min(1, blood[sources[i]] + 0.014f);
			}
		}
		if (held && wipes) {
			for (int cell = 0; cell < blood.length; cell++) {
				double off = Math.hypot(x - cellX(cell), y - cellY(cell));
				if (off < WIPES) {
					blood[cell] = Math.max(0, blood[cell] - 0.16f * (float) (1.2 - off / WIPES));
				}
			}
		}
	}

	@Override
	public boolean done() {
		return doneAt >= 0 && ticks - doneAt > 16;
	}

	@Override
	public float progress() {
		int count = 0;
		for (boolean each : closed) {
			count += each ? 1 : 0;
		}
		return count / (float) closed.length;
	}

	@Override
	public float well() {
		int took = (doneAt >= 0 ? doneAt : ticks) - SOON * sources.length;
		return Mth.clamp(exact / sources.length - 0.12f * misses - Math.max(0, took) / 400f, 0.1f, 1);
	}

	@Override
	public Aim aim() {
		int next = next();
		if (next < 0) {
			return new Aim(x, y, false, 0);
		}
		double toX = cellX(sources[next]);
		double toY = cellY(sources[next]);
		boolean there = Math.hypot(x - toX, y - toY) < 2;
		return new Aim(toX, toY, there && (held ? wipes && blood[sources[next]] > 0.15f : true), 9);
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		float time = ticks + partialTick;
		OpenBody.hole(graphics, 1, WIDTH);
		OpenBody.organ(graphics, injury, time);
		for (int i = 0; i < sources.length; i++) {
			int px = (int) cellX(sources[i]);
			int py = (int) cellY(sources[i]);
			graphics.fill(px - 5, py - 3, px + 5, py + 3, 0xFF4E0D0C);
			graphics.fill(px - 3, py - 1, px + 4, py + 2, 0xFF1E0404);
		}
		for (int cell = 0; cell < blood.length; cell++) {
			if (blood[cell] > 0.12f) {
				int px = LEFT + cell % COLUMNS * CELL;
				int py = UPPER + cell / COLUMNS * CELL;
				int alpha = Math.round(235 * Math.min(1, blood[cell] * 1.15f));
				float shine = noise(cell + (int) (time / 9), 8);
				graphics.fill(px, py, px + CELL, py + CELL, alpha << 24 | (shine > 0.93f ? 0xC84038 : shine > 0.4f ? 0x8A1512 : 0x7A100F));
			}
		}
		for (int i = 0; i < sources.length; i++) {
			int px = (int) cellX(sources[i]);
			int py = (int) cellY(sources[i]);
			if (closed[i]) {
				tool(graphics, px, py, true);
			} else if (seen(i)) { // it comes in beats
				float beat = Math.max(0, Mth.sin(time * 0.5f));
				int high = Math.round(9 * beat);
				graphics.fill(px - 2, py - high, px + 2, py + 1, 0xFFD02820);
				graphics.fill(px + 2, py - high / 2, px + 5, py + 2, 0xFFB01C18);
				int size = 8 + ticks / 5 % 2;
				outline(graphics, px - size, py - size, 2 * size + 1, 2 * size + 1, 0xFFFFF0A0);
			}
		}
		OpenBody.hooks(graphics);
		if (doneAt < 0 && held && wipes) { // gauze under the fingers
			int px = (int) x;
			int py = (int) y;
			graphics.fill(px - 12, py - 8, px + 12, py + 8, 0xFFD2CAB8);
			graphics.fill(px - 10, py - 6, px + 10, py + 6, 0xFFC8685C);
			graphics.fill(px - 7, py - 4, px + 5, py + 3, 0xFF9A2C26);
		} else if (doneAt < 0) {
			tool(graphics, (int) x, (int) y, false);
		}
	}

	private static void tool(Canvas graphics, int px, int py, boolean shut) {
		int open = shut ? 0 : 4;
		line(graphics, px - open, py - 1, px + 14, py + 17, 0, 3, 0xFFD8DCE2);
		line(graphics, px + open, py + 1, px + 16, py + 15, 0, 3, 0xFF9AA2AE);
		line(graphics, px + 14, py + 17, px + 24, py + 32 + open, 0, 2, 0xFFD8DCE2);
		line(graphics, px + 16, py + 15, px + 30 + open, py + 28, 0, 2, 0xFF9AA2AE);
	}
}
