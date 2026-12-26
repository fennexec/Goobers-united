package dev.malady.client.minigame;

import dev.malady.injury.Injury;
import net.minecraft.util.Mth;

/** One cut along a line, with a steady hand: beside it or in haste it goes too deep. */
final class CutGame extends Minigame {
	private static final int FROM = MIDDLE_X - 84;
	private static final int TO = MIDDLE_X + 84;
	/** This far from the line it still counts. */
	private static final int REACH = 11;
	private static final double HASTY = 4.5;

	/** How far off the line it went, for each pixel. */
	private final float[] made = new float[TO - FROM + 1];
	private double at = FROM;
	private double lastAt = FROM;
	private float off;
	private float torn;

	CutGame(Injury injury) {
		super(injury);
	}

	@Override
	public String hint() {
		return "open";
	}

	@Override
	public void tick() {
		super.tick();
		if (done() || !held) {
			lastAt = at;
			return;
		}
		double aside = y - cut(x);
		boolean follows = x > at - 8 && x < at + 14 && Math.abs(aside) < REACH;
		if (follows && x > at) {
			for (int px = (int) at; px <= Math.min(TO, (int) x); px++) {
				made[px - FROM] = (float) aside;
				off += (float) Math.max(0, Math.abs(aside) - 1.5) / REACH;
			}
			at = Math.min(TO, x);
			if (at - lastAt > HASTY) {
				torn += 0.05f;
				if (ticks % 4 == 0) {
					hurt();
				}
			}
		} else if (!follows && y > TOP && y < BOTTOM) { // cuts where nobody wanted it
			torn += 0.03f;
			if (ticks % 6 == 0) {
				hurt();
			}
		}
		lastAt = at;
	}

	@Override
	public boolean done() {
		return at >= TO;
	}

	@Override
	public float progress() {
		return (float) ((at - FROM) / (TO - FROM));
	}

	@Override
	public float well() {
		return Mth.clamp(1.05f - 2.2f * off / made.length - torn, 0.1f, 1);
	}

	@Override
	public Aim aim() {
		double x = held ? Math.min(TO + 1, at + 3) : at + 1;
		return new Aim(x, cut(x), held || Math.hypot(this.x - x, y - cut(x)) < 1, held ? 3 : 12);
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		for (int px = (int) at; px < TO; px += 3) { // drawn on the skin
			if (px / 3 % 3 != 0) {
				graphics.fill(px, Math.round(cut(px)), px + 3, Math.round(cut(px)) + 2, 0xD0403A78);
			}
		}
		for (int px = FROM; px < at; px += 3) {
			float ends = Math.min(1, Math.min(px - FROM + 3, TO - px) / 26f);
			float open = 9 * ends * Mth.clamp((float) (at - px) / 60, 0.12f, 1);
			int middle = Math.round(cut(px) + made[px - FROM]);
			int high = Math.round(open + noise(px, 3) * 1.5f);
			graphics.fill(px, middle - high - 3, px + 3, middle + high + 3, 0x90B0503E);
			graphics.fill(px, middle - high - 1, px + 3, middle + high + 1, 0xFFE0B45C);
			graphics.fill(px, middle - high, px + 3, middle + Math.max(1, high), 0xFF8E1F1A);
			if (high > 3) {
				graphics.fill(px, middle - high + 3, px + 3, middle + high - 2, 0xFF4E0D0C);
			}
		}
		int px = (int) x;
		int py = (int) y;
		for (int i = 0; i < 5; i++) { // the blade, its point at the hand's aim
			graphics.fill(px + 2 * i, py + 2 * i - (i > 1 ? 3 : 0), px + 2 * i + 3, py + 2 * i + 3, i < 2 ? 0xFFFFFFFF : 0xFFD0D8E2);
		}
		line(graphics, px + 9, py + 9, px + 32, py + 38, 0, 5, 0xFF6C7482);
		line(graphics, px + 10, py + 9, px + 33, py + 38, 0, 3, 0xFFB4BCC8);
	}
}
