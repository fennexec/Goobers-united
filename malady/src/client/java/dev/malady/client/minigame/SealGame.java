package dev.malady.client.minigame;

import dev.malady.injury.Injury;
import net.minecraft.util.Mth;

/** A patch is stuck over a hole in the chest at the moment when all air is out, then its edges are pressed down. */
class SealGame extends Minigame {
	private static final float PERIOD = 64;
	private static final int WIDE = 34;
	private static final int HIGH = 26;
	private static final int REACH = 13;

	private boolean stuck;
	private double atX;
	private double atY;
	private float air;
	private final int[] pressed = new int[4];

	SealGame(Injury injury) {
		super(injury);
	}

	/** 0 when all is breathed out, 1 with a full chest. */
	private float breath(float time) {
		return 0.5f - 0.5f * Mth.cos(time / PERIOD * Mth.TWO_PI + 2);
	}

	private double cornerX(int corner) {
		return atX + (corner % 2 == 0 ? -WIDE : WIDE) * 0.8;
	}

	private double cornerY(int corner) {
		return atY + (corner < 2 ? -HIGH : HIGH) * 0.8;
	}

	@Override
	public String hint() {
		return stuck ? "seal_edges" : "seal";
	}

	@Override
	public void press() {
		super.press();
		if (!stuck && Math.hypot(x - MIDDLE_X, y - MIDDLE_Y) < HIGH) {
			stuck = true;
			atX = x;
			atY = y;
			air = Math.max(0, breath(ticks) - 0.2f);
			if (air > 0.25f) {
				hurt();
			}
		}
	}

	@Override
	public void tick() {
		super.tick();
		for (int corner = 0; stuck && held && corner < 4; corner++) {
			if (Math.hypot(x - cornerX(corner), y - cornerY(corner)) < REACH) {
				pressed[corner]++;
			}
		}
	}

	private int fast() {
		int count = 0;
		for (int each : pressed) {
			count += each >= 8 ? 1 : 0;
		}
		return count;
	}

	@Override
	public boolean done() {
		return fast() == 4;
	}

	@Override
	public float well() {
		double beside = Math.max(0, Math.hypot(atX - MIDDLE_X, atY - MIDDLE_Y) - 5) / HIGH;
		return (float) Mth.clamp(1 - 0.9 * air - 0.5 * beside, 0.1, 1);
	}

	@Override
	public float progress() {
		return stuck ? 0.4f + 0.15f * fast() : 0;
	}

	@Override
	public Aim aim() {
		if (!stuck) {
			boolean there = Math.hypot(x - MIDDLE_X, y - MIDDLE_Y) < 3;
			return new Aim(MIDDLE_X, MIDDLE_Y, there && breath(ticks + 1) < 0.08f, 12);
		}
		for (int corner = 0; corner < 4; corner++) {
			if (pressed[corner] < 8) {
				return new Aim(cornerX(corner), cornerY(corner), true, 9);
			}
		}
		return new Aim(x, y, false, 0);
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		float full = breath(ticks + partialTick);
		int rise = Math.round(7 * full);
		for (int rib = -2; rib <= 2; rib++) { // the ribs move apart
			int py = MIDDLE_Y + rib * (15 + rise / 3);
			graphics.fill(20, py + 6, WIDTH - 20, py + 8, 0x30000000);
			graphics.fill(20, py - 1, WIDTH - 20, py + 1, 0x28FFFFFF);
		}
		drawWound(graphics, place -> stuck ? 0.5f : 0.7f + 0.3f * full);
		if (!stuck) {
			for (int i = 0; i < 5; i++) { // froth
				int size = 2 + (ticks / 5 + i) % 4;
				int px = MIDDLE_X + Math.round((noise(i, 5) - 0.5f) * 30);
				int py = MIDDLE_Y + Math.round((noise(i, 6) - 0.5f) * 18);
				outline(graphics, px - size, py - size, 2 * size, 2 * size, 0xC0F0A0A0);
			}
			patch(graphics, (int) x, (int) y, 0xB0);
		} else {
			patch(graphics, (int) atX, (int) atY, 0xD8);
			for (int corner = 0; corner < 4; corner++) {
				boolean ready = pressed[corner] >= 8;
				int px = (int) cornerX(corner);
				int py = (int) cornerY(corner);
				int size = ready ? 2 : 3 + ticks / 6 % 2;
				graphics.fill(px - size, py - size, px + size, py + size, ready ? 0xFF70B068 : 0xFFFFF0A0);
			}
		}
		graphics.fill(8, TOP + 3, 16, BOTTOM - 3, 0xFF101010); // the breath beside it
		int low = BOTTOM - 4;
		graphics.fill(9, low - 16, 15, low, 0xFF4F9048);
		int at = low - Math.round((BOTTOM - TOP - 8) * full);
		graphics.fill(6, at - 1, 18, at + 2, 0xFFFFFFFF);
	}

	private void patch(Canvas graphics, int px, int py, int alpha) {
		graphics.fill(px - WIDE, py - HIGH, px + WIDE, py + HIGH, alpha << 24 | 0xBFD4DC);
		outline(graphics, px - WIDE, py - HIGH, 2 * WIDE, 2 * HIGH, alpha << 24 | 0xF0F8FA);
		graphics.fill(px - WIDE + 4, py - HIGH + 4, px - WIDE + 18, py - HIGH + 6, 0x80FFFFFF);
		graphics.fill(px - 4, py - 1, px + 4, py + 1, 0xFF4090A0); // where the air gets out
		graphics.fill(px - 1, py - 4, px + 1, py + 4, 0xFF4090A0);
	}
}
