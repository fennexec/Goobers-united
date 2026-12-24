package dev.malady.client.minigame;

import dev.malady.injury.Injury;
import net.minecraft.util.Mth;

/** First the bone is set: the lower end turned until it is straight, and held. Then two slats are tied on. */
final class SplintGame extends WrapGame {
	private static final int STILL = 16;
	private static final float STRAIGHT = 2.5f;
	private static final int REST = 8;

	private float angle;
	private float before;
	private double grabbed;
	private int still;
	private int setAt = -1;
	private int jerks;

	SplintGame(Injury injury) {
		super(injury, false);
		angle = (10 + injury.severity() * 0.14f) * (injury.part().ordinal() % 2 == 0 ? 1 : -1);
		before = angle;
	}

	private boolean set() {
		return setAt >= 0;
	}

	private float pointing(double x, double y) {
		return (float) Math.toDegrees(Math.atan2(y - MIDDLE_Y, Math.max(20, x - MIDDLE_X)));
	}

	@Override
	protected double[] places() {
		return new double[] {MIDDLE_X - 62, MIDDLE_X + 62};
	}

	@Override
	public String hint() {
		return set() ? "straps" : "align";
	}

	@Override
	public void press() {
		if (set()) {
			super.press();
		} else if (x > MIDDLE_X + 20) {
			held = true;
			grabbed = angle - pointing(x, y);
		}
	}

	@Override
	public void move(double x, double y) {
		if (set()) {
			super.move(x, y);
			return;
		}
		this.x = x;
		this.y = y;
		if (held) {
			angle = (float) Mth.clamp(pointing(x, y) + grabbed, -30, 30);
		}
	}

	@Override
	public void tick() {
		super.tick();
		if (set()) {
			return;
		}
		if (Math.abs(angle - before) > 7) { // torn about
			jerks++;
			hurt();
		}
		before = angle;
		still = held && Math.abs(angle) < STRAIGHT ? still + 1 : 0;
		if (still >= STILL) {
			setAt = ticks;
			held = false;
		}
	}

	@Override
	public float bend(float partialTick) {
		return set() ? 0 : angle;
	}

	@Override
	public boolean done() {
		return set() && super.done();
	}

	@Override
	public float progress() {
		return set() ? 0.5f + 0.5f * super.progress() : 0.5f * still / STILL;
	}

	@Override
	public float well() {
		float slow = Math.max(0, setAt - 140) / 400f;
		return Mth.clamp(super.well() - 0.12f * jerks - slow, 0.1f, 1);
	}

	@Override
	public Aim aim() {
		if (set()) {
			return super.aim();
		}
		if (!held) { // take hold of the end where it is
			double radians = Math.toRadians(angle);
			double handX = MIDDLE_X + 80 * Math.cos(radians);
			double handY = MIDDLE_Y + 80 * Math.sin(radians);
			return new Aim(handX, handY, Math.hypot(x - handX, y - handY) < 3, 10);
		}
		return new Aim(MIDDLE_X + 80, MIDDLE_Y, true, 3);
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		drawWound(graphics, FRESH);
		bone(graphics, false);
		graphics.turn(bend(partialTick), MIDDLE_X, MIDDLE_Y);
		bone(graphics, true);
		graphics.turnBack();
		if (!set()) {
			for (int px = MIDDLE_X + 8; px < WIDTH - 24; px += 8) { // where it should lie
				graphics.fill(px, MIDDLE_Y, px + 4, MIDDLE_Y + 1, Math.abs(angle) < STRAIGHT ? 0xFF90E080 : 0xFFFFF0A0);
			}
			return;
		}
		int in = Math.round(20 * (1 - Mth.clamp((ticks + partialTick - setAt) / REST, 0, 1)));
		for (int slat = -1; slat <= 1; slat += 2) { // slide in from both sides
			int middle = MIDDLE_Y + slat * (32 + in);
			graphics.fill(26, middle - 8, WIDTH - 26, middle + 8, 0xFF4A331C);
			graphics.fill(27, middle - 7, WIDTH - 27, middle + 7, 0xFFA87A48);
			for (int px = 30; px < WIDTH - 40; px += 9) {
				int grain = middle - 6 + (int) (noise(px, slat) * 11);
				graphics.fill(px, grain, px + 14, grain + 1, 0xFF7C5630);
			}
		}
		drawStrips(graphics);
	}

	/** The bone shows through, so that one sees what one does. */
	private static void bone(Canvas graphics, boolean lower) {
		int from = lower ? MIDDLE_X + 2 : 34;
		int to = lower ? WIDTH - 34 : MIDDLE_X - 2;
		graphics.fill(from, MIDDLE_Y - 6, to, MIDDLE_Y + 6, 0x70F4EEDC);
		graphics.fill(from, MIDDLE_Y - 3, to, MIDDLE_Y, 0x60FFFFFF);
		int knob = lower ? to : from;
		graphics.fill(knob - 5, MIDDLE_Y - 10, knob + 5, MIDDLE_Y + 10, 0x70F4EEDC);
		for (int i = 0; i < 4; i++) { // splintered at the break
			int length = 2 + (int) (noise(i, lower ? 1 : 2) * 6);
			int at = lower ? from - length : to;
			graphics.fill(at, MIDDLE_Y - 6 + i * 3, at + length, MIDDLE_Y - 4 + i * 3, 0x70F4EEDC);
		}
	}
}
