package dev.malady.client.minigame;

import dev.malady.injury.ForeignBody;
import dev.malady.injury.Injury;
import net.minecraft.util.Mth;

/** A bullet or a splinter: small and deep in the wound. One of them has to be gripped well and lifted out without touching the edges. */
final class PickGame extends Minigame {
	private static final int WAY = 46;

	private final boolean tweezers;
	private final boolean shard;
	private final int colour;
	private final int count;
	private final double fromX;
	private final double fromY;
	private final double dirX;
	private final double dirY;
	private final double grip;
	private final double tolerance;
	private double out;
	private double lastOut;
	private double grabbedAt;
	private double aside;
	private boolean grips;
	private float torn;

	PickGame(Injury injury, boolean tweezers) {
		super(injury);
		this.tweezers = tweezers;
		var stuck = injury.care().stuck();
		shard = stuck.body().shape() == ForeignBody.Shape.SHARD;
		colour = 0xFF000000 | stuck.body().colour();
		count = Math.max(1, stuck.count()); // one that was overlooked is alone
		int last = count - 1;
		fromX = placeX(last);
		fromY = placeY(last);
		double angle = Math.toRadians(-90 + (shard ? 100 : 50) * (noise(count, injury.part().ordinal() + 31) - 0.5));
		dirX = Math.cos(angle);
		dirY = Math.sin(angle);
		grip = tweezers ? 8 : 6;
		tolerance = tweezers ? 9 : 5;
	}

	private double placeX(int which) {
		return shard ? MIDDLE_X + (which - (count - 1) / 2.0) * Math.min(16, 1.2 * half / count) : MIDDLE_X;
	}

	private double placeY(int which) {
		return cut(placeX(which)) + (shard ? (which % 2 == 0 ? 2 : -3) : 0);
	}

	private double along(double x, double y) {
		return (x - fromX) * dirX + (y - fromY) * dirY;
	}

	private double aside(double x, double y) {
		return -(x - fromX) * dirY + (y - fromY) * dirX;
	}

	@Override
	public String hint() {
		return "pick";
	}

	@Override
	public void press() {
		super.press();
		if (done()) {
			return;
		}
		aside = aside(x, y);
		double off = along(x, y) - out;
		grips = Math.hypot(aside, off) < grip;
		grabbedAt = off;
		if (!grips && y > TOP && y < BOTTOM) { // poked into the wound
			torn += 0.08f;
			hurt();
		}
	}

	@Override
	public void release() {
		super.release();
		grips = false;
		aside = 0;
	}

	@Override
	public void move(double x, double y) {
		super.move(x, y);
		if (grips) {
			aside = aside(x, y);
			out = Mth.clamp(along(x, y) - grabbedAt, Math.max(0, out - 1), WAY);
		}
	}

	@Override
	public void tick() {
		super.tick();
		boolean fast = out - lastOut > 5;
		boolean crooked = grips && Math.abs(aside) > tolerance;
		if ((fast || crooked) && !done()) {
			torn += fast ? 0.12f : 0.06f;
			if (ticks % 4 == 0 || fast) {
				hurt();
			}
		}
		lastOut = out;
	}

	@Override
	public boolean done() {
		return out >= WAY;
	}

	@Override
	public float progress() {
		return (float) (out / WAY);
	}

	@Override
	public float well() {
		return Mth.clamp(1 - torn, 0, 1);
	}

	@Override
	public Aim aim() {
		double at = grips ? along(x, y) + 3 : out;
		double toX = fromX + dirX * at;
		double toY = fromY + dirY * at;
		return new Aim(toX, toY, grips || Math.hypot(x - toX, y - toY) < 2, grips ? 2.5 : 10);
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		drawBlood(graphics, 3 + injury.flow() + torn * 12, partialTick);
		drawWound(graphics, FRESH);
		for (int i = 0; i < count - 1; i++) {
			thing(graphics, placeX(i), placeY(i), i, 0);
		}
		double lean = grips ? Mth.clamp(aside, -10, 10) : 0;
		double atX = fromX + dirX * out - dirY * lean;
		double atY = fromY + dirY * out + dirX * lean;
		if (out > 0) {
			line(graphics, fromX, fromY, atX, atY, 0, 2, 0x907A1814);
		}
		thing(graphics, atX, atY, count - 1, (float) out / WAY);
		if (!grips && !done()) {
			int size = 7 + ticks / 5 % 2;
			outline(graphics, (int) atX - size, (int) atY - size, size * 2 + 1, size * 2 + 1, 0xFFFFF0A0);
		}
		if (tweezers) {
			int open = grips ? 3 : 8;
			line(graphics, x - open, y, x + 24, y + 30, 0, 2, 0xFFD8DCE2);
			line(graphics, x + open, y, x + 26, y + 28, 0, 2, 0xFF9AA2AE);
		}
	}

	private static int shade(int colour, float by) {
		int red = Math.min(255, Math.round((colour >> 16 & 255) * by));
		int green = Math.min(255, Math.round((colour >> 8 & 255) * by));
		int blue = Math.min(255, Math.round((colour & 255) * by));
		return 0xFF000000 | red << 16 | green << 8 | blue;
	}

	/** @param clear 0 in the wound, where blood covers part of it, to 1 */
	private void thing(Canvas graphics, double atX, double atY, int which, float clear) {
		int px = (int) Math.round(atX);
		int py = (int) Math.round(atY);
		if (shard) {
			graphics.turn(-50 + 100 * noise(which, 12), px, py);
			graphics.fill(px - 3, py - 7, px + 1, py + 6, shade(colour, 0.55f));
			graphics.fill(px - 2, py - 9, px + 1, py + 4, colour);
			graphics.fill(px + 1, py - 4, px + 3, py + 6, shade(colour, 0.75f));
			graphics.fill(px - 1, py - 7, px, py + 1, shade(colour, 1.5f));
			if (clear < 0.6f) {
				graphics.fill(px - 3, py + 1, px + 3, py + 7, 0xD06A1512);
			}
			graphics.turnBack();
		} else {
			graphics.fill(px - 5, py - 6, px + 5, py + 6, shade(colour, 0.55f));
			graphics.fill(px - 6, py - 4, px + 6, py + 4, shade(colour, 0.55f));
			graphics.fill(px - 4, py - 5, px + 4, py + 4, colour);
			graphics.fill(px - 3, py - 4, px, py - 1, shade(colour, 1.5f));
			if (clear < 0.6f) {
				graphics.fill(px - 6, py + 2, px + 6, py + 6, 0xC05A1210);
			}
		}
	}
}
