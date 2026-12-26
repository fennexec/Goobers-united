package dev.malady.client.minigame;

import dev.malady.injury.Injury;
import net.minecraft.util.Mth;

/** A hollow needle between two ribs: in until the air hisses out, and held there. */
class NeedleGame extends Minigame {
	private static final int APART = 23;
	/** Half the height of a rib. */
	private static final int RIB = 7;
	private static final double AIR = 0.55;
	private static final double LUNG = 0.85;
	private static final int NEEDED = 40;

	private double depth;
	private int let;
	private int slips;
	private boolean in;
	private double atX;
	private double atY;

	NeedleGame(Injury injury) {
		super(injury);
	}

	/** Above or below the nearest rib, in pixels. */
	private static double fromRib(double y) {
		double off = Math.floorMod((int) Math.round(y - MIDDLE_Y + APART / 2.0), APART) - APART / 2.0;
		return Math.abs(off);
	}

	private boolean deepEnough() {
		return depth >= AIR && depth <= LUNG;
	}

	@Override
	public String hint() {
		return in ? "needle_hold" : "needle";
	}

	@Override
	public void press() {
		super.press();
		if (in || y < TOP + 6 || y > BOTTOM - 6) {
			return;
		}
		if (fromRib(y) <= RIB) {
			slips++;
			hurt();
		} else {
			in = true;
			atX = x;
			atY = y;
		}
	}

	@Override
	public void tick() {
		super.tick();
		if (!in || done()) {
			return;
		}
		depth = Mth.clamp(depth + (held ? 0.022 : -0.012), 0.1, 1);
		if (deepEnough()) {
			let++;
		} else if (depth > LUNG && ticks % 8 == 0) {
			slips++;
			hurt();
		}
	}

	@Override
	public boolean done() {
		return let >= NEEDED;
	}

	@Override
	public float well() {
		return Mth.clamp(1 - 0.15f * slips, 0.1f, 1);
	}

	@Override
	public float progress() {
		return in ? (float) (0.3 * Math.min(1, depth / AIR) + 0.7 * let / NEEDED) : 0;
	}

	@Override
	public Aim aim() {
		double gap = MIDDLE_Y + APART / 2.0;
		return in ? new Aim(atX, atY, depth < (AIR + LUNG) / 2, 2) : new Aim(MIDDLE_X, gap, Math.abs(y - gap) < 1.5 && Math.abs(x - MIDDLE_X) < 3, 10);
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		for (int rib = -2; rib <= 2; rib++) {
			int py = MIDDLE_Y + rib * APART;
			if (py - RIB < TOP || py + RIB > BOTTOM) {
				continue;
			}
			// Only felt through the skin: clearer near the finger
			for (int px = 14; px < WIDTH - 14; px += 6) {
				float near = in ? 0.5f : (float) Mth.clamp(1 - Math.hypot(px - x, py - y) / 70, 0.12, 1);
				int bow = Math.round(3 * Mth.sin((px - 14) / 212f * Mth.PI));
				graphics.fill(px, py - RIB + 3 - bow, px + 6, py + RIB - bow + 1, Math.round(120 * near) << 24 | 0xF2ECD6);
				graphics.fill(px, py + RIB - bow, px + 6, py + RIB + 2 - bow, Math.round(110 * near) << 24);
			}
		}
		double tipX = in ? atX : x;
		double tipY = in ? atY : y;
		int out = (int) Math.round(46 * (1 - 0.8 * (in ? depth : 0)));
		if (in) {
			graphics.fill((int) tipX - 3, (int) tipY - 2, (int) tipX + 3, (int) tipY + 2, 0xFF641412);
		}
		line(graphics, tipX, tipY, tipX + out * 0.5, tipY - out, 0, 2, 0xFFD8DCE2);
		int hubX = (int) (tipX + out * 0.5);
		int hubY = (int) (tipY - out);
		graphics.fill(hubX - 4, hubY - 10, hubX + 6, hubY, 0xFFE07830);
		graphics.fill(hubX - 2, hubY - 14, hubX + 4, hubY - 10, 0xFFB85A20);
		if (in && deepEnough()) { // the air
			for (int i = 0; i < 6; i++) {
				float away = ((ticks + partialTick) * 1.7f + i * 7) % 30;
				int px = hubX + Math.round(away * 0.5f + 4 * Mth.sin(away * 0.4f + i));
				int py = hubY - 14 - Math.round(away);
				graphics.fill(px, py, px + 3, py + 3, Math.round(170 * (1 - away / 30)) << 24 | 0xE8F4F8);
			}
		}
		TourniquetGame.gauge(graphics, in ? depth : 0, AIR, LUNG);
	}
}
