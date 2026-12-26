package dev.malady.client.minigame;

import dev.malady.injury.Injury;
import net.minecraft.util.Mth;

/** A stick in a loop around the limb is turned until the blood stops, and no further. Let go, it stays. */
class TourniquetGame extends Minigame {
	/** Tension a full turn gives. */
	private static final double PER_TURN = 0.24;
	private static final double ENOUGH = 0.72;
	private static final double TOO_MUCH = 0.88;
	private static final int HOLDS = 16;

	private double tension = 0.1;
	private double angle = Double.NaN;
	private double stick;
	private double pinched;
	private int still;

	TourniquetGame(Injury injury) {
		super(injury);
	}

	@Override
	public String hint() {
		return "tourniquet";
	}

	@Override
	public void press() {
		super.press();
		angle = Double.NaN;
	}

	@Override
	public void move(double x, double y) {
		super.move(x, y);
		if (!held || done() || Math.hypot(x - MIDDLE_X, y - MIDDLE_Y) < 8) {
			return;
		}
		double now = Math.atan2(y - MIDDLE_Y, x - MIDDLE_X);
		if (!Double.isNaN(angle)) {
			double turned = Mth.wrapDegrees(Math.toDegrees(now - angle)) / 360;
			if (Math.abs(turned) < 0.35) { // not across the middle
				tension = Mth.clamp(tension + turned * PER_TURN, 0, 1);
				stick += Math.toRadians(turned * 360);
			}
		}
		angle = now;
	}

	@Override
	public void tick() {
		super.tick();
		if (done()) {
			return;
		}
		if (tension > TOO_MUCH) {
			if (pinched == 0 || ticks % 12 == 0) {
				hurt();
			}
			pinched += 0.012;
		}
		if (held) {
			still = 0;
		} else if (tension >= ENOUGH) {
			still++;
		} else {
			tension = Math.max(0.1, tension - 0.006); // it winds back
			still = 0;
		}
	}

	@Override
	public boolean done() {
		return still >= HOLDS;
	}

	@Override
	public float well() {
		double off = Math.abs(tension - (ENOUGH + TOO_MUCH) / 2) / ((TOO_MUCH - ENOUGH) / 2);
		return (float) Mth.clamp(1 - 0.25 * Math.max(0, off - 0.6) - pinched, 0.15, 1);
	}

	@Override
	public float progress() {
		return (float) Math.min(1, 0.85 * Math.min(1, tension / ENOUGH) + 0.15 * still / HOLDS);
	}

	@Override
	public Aim aim() {
		if (tension >= ENOUGH + 0.06) {
			return new Aim(x, y, false, 0);
		}
		double from = Math.atan2(y - MIDDLE_Y, x - MIDDLE_X);
		double next = held ? from + 0.5 : from;
		return new Aim(MIDDLE_X + 30 * Math.cos(next), MIDDLE_Y + 30 * Math.sin(next), Math.hypot(x - MIDDLE_X, y - MIDDLE_Y) < 36, 16);
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		float flows = (float) Math.max(0, 1 - tension / ENOUGH);
		int spurt = Math.round(flows * (10 + 6 * Mth.sin((ticks + partialTick) * 0.5f)));
		graphics.fill(MIDDLE_X + 66, MIDDLE_Y - 5, MIDDLE_X + 78, MIDDLE_Y + 5, 0xFF641412);
		if (spurt > 1) { // below the band
			graphics.fill(MIDDLE_X + 70, MIDDLE_Y - spurt - 4, MIDDLE_X + 74, MIDDLE_Y, 0xFFC01818);
			graphics.fill(MIDDLE_X + 67, MIDDLE_Y - spurt - 7, MIDDLE_X + 77, MIDDLE_Y - spurt - 3, 0xE0D02020);
			graphics.fill(MIDDLE_X + 69, MIDDLE_Y, MIDDLE_X + 75, BOTTOM, 0xD08E1F1A);
		}
		int narrow = (int) Math.round(7 * tension); // the limb below it
		graphics.fill(MIDDLE_X - 15, TOP - 2, MIDDLE_X + 15, TOP + narrow, 0xFF2F3A3C);
		graphics.fill(MIDDLE_X - 15, BOTTOM - narrow, MIDDLE_X + 15, BOTTOM + 2, 0xFF2F3A3C);
		for (int py = TOP + narrow; py < BOTTOM - narrow; py += 3) {
			int fold = noise(py, 2) > 0.5 ? 2 : 0;
			graphics.fill(MIDDLE_X - 13 + fold, py, MIDDLE_X + 13 - fold, py + 3, py / 3 % 2 == 0 ? 0xFF2E3440 : 0xFF3A4250);
		}
		double dx = Math.cos(stick) * 34;
		double dy = Math.sin(stick) * 34;
		line(graphics, MIDDLE_X - dx - 3, MIDDLE_Y - dy - 3, MIDDLE_X + dx - 3, MIDDLE_Y + dy - 3, 0, 7, 0xFF5A3C20);
		line(graphics, MIDDLE_X - dx - 2, MIDDLE_Y - dy - 3, MIDDLE_X + dx - 2, MIDDLE_Y + dy - 3, 0, 4, 0xFFB08250);
		graphics.fill(MIDDLE_X - 6, MIDDLE_Y - 6, MIDDLE_X + 6, MIDDLE_Y + 6, 0xFF20242C);
		gauge(graphics, tension, ENOUGH, TOO_MUCH);
	}

	/** A scale at the left with the good part in green. */
	static void gauge(Canvas graphics, double value, double from, double to) {
		int low = BOTTOM - 4;
		int length = BOTTOM - TOP - 8;
		graphics.fill(8, low - length - 1, 16, low + 1, 0xFF101010);
		graphics.fill(9, low - length, 15, low, 0xFF5A2A26);
		graphics.fill(9, (int) (low - length * to), 15, (int) (low - length * from), 0xFF4F9048);
		int at = (int) (low - length * Mth.clamp(value, 0, 1));
		graphics.fill(6, at - 1, 18, at + 2, 0xFFFFFFFF);
	}
}
