package dev.malady.client.minigame;

import dev.malady.injury.Injury;
import net.minecraft.util.Mth;

/** Something is stuck in the wound: it has to come out slowly, and along the way it went in. */
final class PullGame extends Minigame {
	private static final int SHAFT = 46;
	private static final int WAY = 58;

	private final boolean tweezers;
	private final double dirX;
	private final double dirY;
	private final double tolerance;
	private double out;
	private double lastOut;
	private double grabbedAt;
	private double aside;
	private boolean grips;
	private float torn;

	PullGame(Injury injury, boolean tweezers) {
		super(injury);
		this.tweezers = tweezers;
		double angle = Math.toRadians(-50 - 25 * noise(Math.round(injury.severity()), injury.part().ordinal()));
		dirX = Math.cos(angle);
		dirY = Math.sin(angle);
		tolerance = tweezers ? 11 : 7;
	}

	private double along(double x, double y) {
		return (x - MIDDLE_X) * dirX + (y - MIDDLE_Y) * dirY;
	}

	@Override
	public String hint() {
		return "pull";
	}

	@Override
	public void press() {
		super.press();
		double along = along(x, y);
		aside = -(x - MIDDLE_X) * dirY + (y - MIDDLE_Y) * dirX;
		grips = Math.abs(aside) < 12 && along > 4 && along < SHAFT + out + 14;
		grabbedAt = along - out;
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
			aside = -(x - MIDDLE_X) * dirY + (y - MIDDLE_Y) * dirX;
			out = Mth.clamp(along(x, y) - grabbedAt, Math.max(0, out - 1), WAY); // it hardly goes back in
		}
	}

	@Override
	public void tick() {
		super.tick();
		boolean fast = out - lastOut > 6;
		boolean crooked = grips && Math.abs(aside) > tolerance;
		if ((fast || crooked) && !done()) {
			torn += fast ? 0.12f : 0.05f;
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
		double at = grips ? along(x, y) + 3 : SHAFT + out - 6;
		return new Aim(MIDDLE_X + dirX * at, MIDDLE_Y + dirY * at, grips || Math.hypot(x - MIDDLE_X - dirX * at, y - MIDDLE_Y - dirY * at) < 3, grips ? 3 : 10);
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		drawBlood(graphics, 3 + injury.flow() + torn * 12, partialTick);
		drawWound(graphics, FRESH);
		double lean = grips ? Mth.clamp(aside, -16, 16) : 0;
		// Only what is out of the wound is seen
		double length = SHAFT + out;
		double endX = MIDDLE_X + dirX * length - dirY * lean;
		double endY = MIDDLE_Y + dirY * length + dirX * lean;
		line(graphics, MIDDLE_X, MIDDLE_Y, endX, endY, 0, 5, 0xFF3C2A18);
		line(graphics, MIDDLE_X + 1, MIDDLE_Y + 1, endX + 1, endY + 1, 0, 3, 0xFF8A6236);
		line(graphics, MIDDLE_X + 1, MIDDLE_Y + 1, MIDDLE_X + dirX * out + 1, MIDDLE_Y + dirY * out + 1, 0, 3, 0xFF7A1814); // was inside
		for (int i = 0; i < 5; i++) { // feathers
			double at = length - 3 - i * 3;
			int px = (int) (MIDDLE_X + dirX * at - dirY * lean * at / length);
			int py = (int) (MIDDLE_Y + dirY * at + dirX * lean * at / length);
			graphics.fill(px - 6, py, px - 1, py + 3, 0xFFE4E0D8);
			graphics.fill(px + 5, py, px + 10, py + 3, 0xFFC8C2B6);
		}
		if (!grips && !done()) {
			int size = 5 + ticks / 5 % 2;
			outline(graphics, (int) (MIDDLE_X + dirX * (length - 6)) - size + 2, (int) (MIDDLE_Y + dirY * (length - 6)) - size + 2, size * 2 + 1, size * 2 + 1, 0xFFFFF0A0);
		}
		if (tweezers) {
			int open = grips ? 1 : 6;
			line(graphics, x - open, y, x + 24, y + 30, 0, 2, 0xFFD8DCE2);
			line(graphics, x + open, y, x + 26, y + 28, 0, 2, 0xFF9AA2AE);
		}
	}
}
