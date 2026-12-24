package dev.malady.client.minigame;

import dev.malady.injury.Injury;
import net.minecraft.util.Mth;

/** The needle goes in below and out above the wound, again and again, and each stitch draws it together. */
final class StitchGame extends Minigame {
	private static final int AWAY = 17;
	private static final int REACH = 13;
	private static final int CLOSING = 8;

	private final int stitches;
	private final double[] atX;
	private final double[] atY;
	private final int[] madeAt;
	private int next;
	private float exact;
	private int misses;

	StitchGame(Injury injury) {
		super(injury);
		stitches = 3 + Math.round(injury.severity() / 25);
		atX = new double[stitches * 2];
		atY = new double[stitches * 2];
		madeAt = new int[stitches * 2];
	}

	private double markX(int point) {
		int from = half * 2 / 3;
		return MIDDLE_X - from + 2.0 * from * (point / 2) / (stitches - 1);
	}

	private double markY(int point) {
		return cut(markX(point)) + (point % 2 == 0 ? AWAY : -AWAY);
	}

	@Override
	public String hint() {
		return "stitch";
	}

	@Override
	public void press() {
		super.press();
		if (next >= atX.length) {
			return;
		}
		double off = Math.hypot(x - markX(next), y - markY(next));
		if (off > REACH) {
			if (y > TOP && y < BOTTOM) { // pricked somewhere else
				misses++;
				hurt();
			}
			return;
		}
		exact += (float) (1 - Math.max(0, off - 2) / REACH);
		atX[next] = x;
		atY[next] = y;
		madeAt[next] = ticks;
		next++;
	}

	@Override
	public boolean done() {
		return next == atX.length && ticks - madeAt[next - 1] > CLOSING + 4;
	}

	@Override
	public float well() {
		return Mth.clamp(exact / atX.length - 0.1f * misses, 0, 1);
	}

	@Override
	public float progress() {
		return next / (float) atX.length;
	}

	@Override
	public Aim aim() {
		return next == atX.length ? new Aim(x, y, false, 0) : new Aim(markX(next), markY(next), true, 14);
	}

	/** How far a stitch is drawn tight, 0 to 1. */
	private float tight(int stitch, float partialTick) {
		int upper = stitch * 2 + 1;
		return next <= upper ? 0 : Mth.clamp((ticks + partialTick - madeAt[upper]) / CLOSING, 0, 1);
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		float spacing = 2f * (half * 2 / 3) / (stitches - 1);
		drawBlood(graphics, injury.bleeding() * (1 - progress()), partialTick);
		drawWound(graphics, px -> {
			float open = 1;
			for (int stitch = 0; stitch < stitches; stitch++) {
				float near = Math.max(0, 1 - (float) Math.abs(px - markX(stitch * 2)) / (spacing * 1.1f));
				open -= tight(stitch, partialTick) * near;
			}
			return Math.max(0.05f, open);
		});
		for (int point = 0; point < next; point++) {
			// The skin comes along as the stitch is drawn tight
			double pulled = tight(point / 2, partialTick) * 7 * (point % 2 == 0 ? -1 : 1);
			graphics.fill((int) atX[point] - 1, (int) (atY[point] + pulled) - 1, (int) atX[point] + 2, (int) (atY[point] + pulled) + 2, 0xFF5A1512);
			if (point % 2 == 1) {
				line(graphics, atX[point - 1], atY[point - 1] - pulled, atX[point], atY[point] + pulled, 0, 2, 0xFF26262E);
			} else if (point > 0) {
				double before = tight(point / 2 - 1, partialTick) * 7;
				line(graphics, atX[point - 1], atY[point - 1] + before, atX[point], atY[point] + pulled, 0, 1, 0x7026262E); // under the skin
			}
		}
		if (next < atX.length) {
			for (int point = next; point < atX.length; point++) {
				int px = (int) markX(point);
				int py = (int) markY(point);
				int size = point == next ? 3 + (ticks / 5 % 2) : 1;
				outline(graphics, px - size, py - size, size * 2 + 1, size * 2 + 1, point == next ? 0xFFFFF0A0 : 0x80FFFFFF);
			}
		}
		double fromX = next > 0 ? atX[next - 1] : x + 34;
		double fromY = next > 0 ? atY[next - 1] : HEIGHT + 6;
		line(graphics, fromX, fromY, x + 11, y + 9, 12, 1, 0xFF26262E);
		for (int i = 0; i < 9; i++) { // a curved needle, its point at the hand's aim
			int px = (int) (x + i * 1.4);
			int py = (int) (y + i * 1.7 - 3 * Mth.sin(i / 8f * Mth.PI));
			graphics.fill(px, py, px + 2, py + 2, i < 2 ? 0xFFFFFFFF : 0xFFC2C8D2);
		}
	}
}
