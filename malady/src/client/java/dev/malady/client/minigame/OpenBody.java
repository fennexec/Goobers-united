package dev.malady.client.minigame;

import dev.malady.anatomy.Organ;
import dev.malady.injury.Injury;
import net.minecraft.util.Mth;

/** What is seen of an open body from near: the edges of the cut, held apart, and the hurt organ between them. All in blocky pixels of 3. */
final class OpenBody {
	private static final int HALF = 102;
	private static final int HIGH = 40;

	private OpenBody() {
	}

	/** How much an organ is moved by breath and heart at a time, in pixels: x and y. */
	static double[] sway(Injury injury, float ticks) {
		Organ organ = injury.type().organ();
		double breath = organ == Organ.LEFT_LUNG ? 7 : organ == Organ.HEART ? 3 : 4.5;
		double beat = organ == Organ.HEART ? 2.2 : 0.7;
		return new double[] {2 * Math.sin(ticks * 0.045 + 1), breath * Math.sin(ticks * 0.075) + beat * Math.sin(ticks * 0.33)};
	}

	/** @param open 0 to 1 */
	static void hole(Canvas graphics, float open, int until) {
		for (int px = -HALF; px < Math.min(HALF, until - Minigame.MIDDLE_X); px += 3) {
			float along = (px + 1.5f) / HALF;
			float ragged = 2 * Minigame.noise(px, 61);
			float high = HIGH * open * (float) Math.pow(1 - along * along, 0.4) + ragged;
			int x = Minigame.MIDDLE_X + px;
			band(graphics, x, high + 4, 0x90B0503E);
			band(graphics, x, high + 1, 0xFFC86A58);
			band(graphics, x, high - 2, Minigame.noise(px, 62) > 0.5f ? 0xFFE8C06A : 0xFFD8AA54); // fat
			band(graphics, x, high - 7, 0xFF8E1F1A);
			band(graphics, x, high - 11, Minigame.noise(px, 63) > 0.4f ? 0xFF35090A : 0xFF420D0D);
		}
	}

	private static void band(Canvas graphics, int x, float high, int colour) {
		int half = Math.round(high);
		if (half > 0) {
			graphics.fill(x, Minigame.MIDDLE_Y - half, x + 3, Minigame.MIDDLE_Y + half, colour);
		}
	}

	/** Steel hooks that keep it open. */
	static void hooks(Canvas graphics) {
		for (int side = -1; side <= 1; side += 2) {
			for (int at = -1; at <= 1; at += 2) {
				int x = Minigame.MIDDLE_X + at * 52;
				int edge = Minigame.MIDDLE_Y + side * (HIGH - 7);
				int out = Minigame.MIDDLE_Y + side * 72;
				graphics.fill(x - 5, Math.min(edge, out), x + 5, Math.max(edge, out), 0xFF7D8694);
				graphics.fill(x - 3, Math.min(edge, out), x + 2, Math.max(edge, out), 0xFFC2C8D2);
				graphics.fill(x - 9, edge - 2, x + 9, edge + 2, 0xFFD8DCE2);
			}
		}
	}

	/** The organ itself, moved by so much. */
	static void organ(Canvas graphics, Injury injury, float ticks) {
		double[] sway = sway(injury, ticks);
		int dx = (int) Math.round(sway[0]);
		int dy = (int) Math.round(sway[1]);
		Organ organ = injury.type().organ();
		float grown = organ == Organ.LEFT_LUNG ? 1 + 0.05f * Mth.sin(ticks * 0.075f) : organ == Organ.HEART ? 1 + 0.05f * Mth.sin(ticks * 0.33f) : 1;
		for (int px = -HALF - 3; px < HALF + 3; px += 3) {
			float along = Math.min(1, Math.abs(px + dx + 1.5f) / HALF);
			float seen = HIGH * (float) Math.pow(1 - along * along, 0.4) - 9; // the skin is over the rest
			for (int py = -30; py < 30; py += 3) {
				int colour = colour(organ, (px + 1.5f) / grown, (py + 1.5f) / grown, px, py);
				if (colour != 0) {
					int y = Minigame.MIDDLE_Y + py + dy;
					if (Math.abs(y + 1.5f - Minigame.MIDDLE_Y) < seen) {
						graphics.fill(Minigame.MIDDLE_X + px + dx, y, Minigame.MIDDLE_X + px + dx + 3, y + 3, colour);
					}
				}
			}
		}
	}

	private static int colour(Organ organ, float x, float y, int i, int j) {
		float grain = Minigame.noise(i, j + 200);
		return switch (organ) {
			case GUTS -> { // loops
				float wave = Mth.sin(x * 0.075f) * 5;
				float loop = Math.floorMod(Math.round(y + wave + 100), 17) / 17f;
				boolean inside = x * x / (84 * 84) + y * y / (30 * 30) < 1;
				yield !inside ? 0 : loop < 0.14f ? 0xFF7A3430 : shade(0xD88C7C, 0.78f + 0.35f * Mth.sin(loop * Mth.PI) + 0.06f * grain);
			}
			case ARTERY -> {
				float middle = 4 * Mth.sin(x * 0.03f);
				float off = Math.abs(y - middle) / 11;
				yield off < 1 ? shade(0xC23A32, 1.15f - 0.5f * off + 0.06f * grain) : Math.abs(y - middle - 19) < 5 ? shade(0x4A4470, 0.9f + 0.1f * grain) : 0; // a vein beside it
			}
			case HEART -> oval(x, y, 50, 29) ? Math.abs(y - x * 0.25f - 4 * Mth.sin(x * 0.12f)) < 2.5f ? 0xFFE0B878 : shade(0xA82C2A, light(x, y, 50) + 0.08f * grain) : 0;
			case LEFT_KIDNEY -> oval(x, y, 64, 29) && !oval(x, y - 32, 20, 15) ? shade(0x8A3230, light(x, y, 64) + 0.08f * grain) : 0;
			case STOMACH -> oval(x + 6, y - 0.12f * x, 68, 27) ? shade(0xD48A80, light(x, y, 68) + 0.05f * grain - (Math.floorMod(Math.round(y + 3 * Mth.sin(x * 0.06f)) + 90, 12) < 3 ? 0.12f : 0)) : 0;
			case LEFT_LUNG -> oval(x, y, 84, 32) ? Math.abs(y - x * 0.3f + 6) < 1.8f ? 0xFF9A4C50 : shade(0xE09A98, light(x, y, 84) + (grain > 0.8f ? -0.18f : 0.05f * grain)) : 0;
			default -> oval(x, y + 0.1f * x, 86, 31) ? Math.abs(x - 22 - y * 0.3f) < 1.8f ? 0xFF4A1410 : shade(0x84302A, light(x, y, 86) + 0.09f * grain) : 0;
		};
	}

	private static boolean oval(float x, float y, float wide, float high) {
		return x * x / (wide * wide) + y * y / (high * high) < 1;
	}

	/** From above, a little from the left; wet. */
	private static float light(float x, float y, float wide) {
		float shine = Math.abs(x + wide * 0.35f) < wide * 0.16f && y > -20 && y < -13 ? 0.35f : 0;
		return 1 - 0.012f * y - 0.15f * x / wide + shine;
	}

	private static int shade(int colour, float by) {
		int red = Math.min(255, Math.round((colour >> 16 & 255) * by));
		int green = Math.min(255, Math.round((colour >> 8 & 255) * by));
		int blue = Math.min(255, Math.round((colour & 255) * by));
		return 0xFF000000 | red << 16 | green << 8 | blue;
	}
}
