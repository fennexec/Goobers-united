package dev.malady.client.minigame;

import dev.malady.injury.Injury;
import net.minecraft.util.Mth;

/** Gauze is pressed into a wound: held, the pressure rises, let go, it falls. It has to stay between too little, when blood wells up, and too much. */
class PackGame extends Minigame {
	private static final double WIDE = 0.24;
	private static final int REACH = 26;
	private static final int NEEDED = 90;

	private double pressure;
	private int packed;
	private int off;

	PackGame(Injury injury) {
		super(injury);
	}

	/** Where the good pressure begins: it wanders, as the patient breathes. */
	private double low() {
		return 0.42 + 0.16 * Math.sin(ticks * 0.035);
	}

	private boolean over() {
		return Math.hypot(x - MIDDLE_X, y - MIDDLE_Y) < REACH;
	}

	private boolean good() {
		return pressure >= low() && pressure <= low() + WIDE;
	}

	@Override
	public String hint() {
		return "pack";
	}

	@Override
	public void tick() {
		super.tick();
		if (done()) {
			return;
		}
		pressure = Mth.clamp(pressure + (held && over() ? 0.028 : -0.03), 0, 1);
		if (good()) {
			packed++;
		} else if (packed > 0) {
			off++;
			if (pressure > low() + WIDE && off % 10 == 1) {
				hurt();
			}
		}
	}

	@Override
	public boolean done() {
		return packed >= NEEDED;
	}

	@Override
	public float well() {
		return Mth.clamp(1.05f - 0.7f * off / NEEDED, 0.15f, 1);
	}

	@Override
	public float progress() {
		return Math.min(1, packed / (float) NEEDED);
	}

	@Override
	public Aim aim() {
		return new Aim(MIDDLE_X, MIDDLE_Y, over() && pressure < low() + WIDE / 2, 14);
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		float welling = (float) Mth.clamp((low() - pressure) / 0.3, 0, 1) * (1 - 0.6f * progress());
		drawBlood(graphics, 14 * welling, partialTick);
		int pool = 12 + Math.round(16 * welling);
		for (int px = -36; px < 36; px += 3) {
			float along = px / 36f;
			int high = Math.round(pool * Mth.sqrt(1 - along * along) * 0.8f + 3 * noise(px, 21));
			graphics.fill(MIDDLE_X + px, MIDDLE_Y - high, MIDDLE_X + px + 3, MIDDLE_Y + high, 0xFF8E1F1A);
			graphics.fill(MIDDLE_X + px, MIDDLE_Y - high / 2, MIDDLE_X + px + 3, MIDDLE_Y + high / 2, 0xFF5A1210);
		}
		int layers = Math.round(progress() * 9);
		for (int i = 0; i < layers; i++) { // what is in already, in folds
			int px = MIDDLE_X - 24 + (i * 17) % 45;
			int py = MIDDLE_Y - 7 + (i * 11) % 13;
			gauze(graphics, px, py, 11, 5, i);
		}
		int push = (int) Math.round(6 * pressure);
		if (!done()) {
			gauze(graphics, (int) x, (int) y, 17 - push / 2, 12 - push / 2, 30);
		}
		TourniquetGame.gauge(graphics, pressure, low(), low() + WIDE);
	}

	private void gauze(Canvas graphics, int px, int py, int wide, int high, int seed) {
		graphics.fill(px - wide, py - high, px + wide, py + high, 0xFFD2CAB8);
		for (int gx = -wide + 1; gx < wide - 1; gx += 3) {
			for (int gy = -high + 1; gy < high - 1; gy += 3) {
				float weave = noise(gx + seed * 7, gy + seed * 13);
				graphics.fill(px + gx, py + gy, px + gx + 2, py + gy + 2, weave < 0.35f ? 0xFFC8685C : 0xFFF4F0E6);
			}
		}
	}
}
