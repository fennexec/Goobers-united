package dev.malady.client.minigame;

import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.treatment.Treatment;
import net.minecraft.util.Mth;

/**
 * Treating a wound by hand. It is seen from near: the part of the body lies across a canvas of {@link #WIDTH} x {@link #HEIGHT},
 * its edges at {@link #TOP} and {@link #BOTTOM}, the wound in the middle.
 */
public abstract class Minigame {
	public static final int WIDTH = 240;
	public static final int HEIGHT = 140;
	public static final int TOP = 24;
	public static final int BOTTOM = 116;
	protected static final int MIDDLE_X = WIDTH / 2;
	protected static final int MIDDLE_Y = (TOP + BOTTOM) / 2;

	/**
	 * What a steady hand would do next.
	 *
	 * @param hold  whether the mouse button is held on the way there
	 * @param speed how fast it moves at most, a tick
	 */
	public record Aim(double x, double y, boolean hold, double speed) {
	}

	protected final Injury injury;
	/** Half the length of the wound. */
	protected final int half;
	protected int ticks;
	protected double x = MIDDLE_X;
	protected double y = HEIGHT - 10;
	protected boolean held;
	/** Rises when something hurts; the screen flashes and forgets it. */
	private boolean ouch;

	protected Minigame(Injury injury) {
		this.injury = injury;
		half = 28 + Math.round(injury.severity() * 0.42f);
	}

	public static Minigame of(Treatment treatment, Injury injury) {
		return switch (treatment) {
			case STITCH -> new StitchGame(injury);
			case BANDAGE, RAG -> new WrapGame(injury, treatment == Treatment.RAG);
			case SPLINT -> new SplintGame(injury);
			case RINSE, DISINFECT, SALVE, POULTICE, HERB_SALVE -> new WipeGame(injury, treatment);
			case EXTRACT, PULL_OUT -> injury.care().stuck().body().shape().small() ? new PickGame(injury, treatment == Treatment.EXTRACT)
					: new PullGame(injury, treatment == Treatment.EXTRACT);
			case WARM -> new WarmGame(injury);
			case UNDRESS, LOOSEN -> new PeelGame(injury);
			case LISTEN, PRESS -> new SearchGame(injury, treatment == Treatment.LISTEN);
			case TOURNIQUET -> new TourniquetGame(injury);
			case PACK -> new PackGame(injury);
			case SEAL -> new SealGame(injury);
			case RELIEVE -> new NeedleGame(injury);
			case OPEN -> new CutGame(injury);
			case CLAMP -> new ClampGame(injury);
			case SEW -> new SewGame(injury);
			case CLOSE -> new StitchGame(injury);
			case PULSE -> throw new IllegalArgumentException("is of a patient, not of a wound"); // see PulseGame
		};
	}

	/** The key of the line that explains it. */
	public abstract String hint();

	/** Whether it is over. */
	public abstract boolean done();

	/** How well it went, 0 to 1. */
	public abstract float well();

	/** 0 to 1. */
	public abstract float progress();

	/** Drawn over the skin, under the hand. */
	public abstract void render(Canvas graphics, float partialTick);

	public abstract Aim aim();

	/** The hand moved. May come more or less often than ticks. */
	public void move(double x, double y) {
		this.x = x;
		this.y = y;
	}

	public void press() {
		held = true;
	}

	public void release() {
		held = false;
	}

	public void tick() {
		ticks++;
	}

	/** By how much the lower end of the limb is turned, in degrees; only a broken bone is. */
	public float bend(float partialTick) {
		return 0;
	}

	public final boolean held() {
		return held;
	}

	protected final void hurt() {
		ouch = true;
	}

	public final boolean takeOuch() {
		boolean was = ouch;
		ouch = false;
		return was;
	}

	/** The same random number, 0 to 1, for the same place each time. */
	protected static float noise(int a, int b) {
		int hash = a * 374761393 + b * 668265263;
		hash = (hash ^ hash >>> 13) * 1274126177;
		return ((hash ^ hash >>> 16) & 1023) / 1023f;
	}

	/** Where the middle of a cut runs at some x. */
	protected static float cut(double x) {
		return MIDDLE_Y + 4 * Mth.sin((float) x * 0.09f) + 2 * Mth.sin((float) x * 0.31f);
	}

	protected interface Openness {
		/** 1 as fresh, 0 closed. */
		float at(int x);
	}

	protected static final Openness FRESH = x -> 1;

	/** The wound itself, in blocky pixels of 3. */
	protected final void drawWound(Canvas graphics, Openness open) {
		switch (injury.type().look()) {
			case BURN -> blotch(graphics, 0xFF7A2A1C, 0xFFB5482E, 0xFFD98A5A);
			case FROSTBITE -> blotch(graphics, 0xFF46466A, 0xFF7D8FC0, 0xFFC4D4EC);
			case BRUISE -> blotch(graphics, 0x90503058, 0x80603A5C, 0x606E5A48);
			case BITE -> {
				for (int row = -1; row <= 1; row += 2) {
					for (int i = -3; i <= 3; i++) {
						int px = MIDDLE_X + i * (half / 5 + 3);
						int py = MIDDLE_Y + row * (20 - Math.abs(i) * 3);
						float size = open.at(px);
						hole(graphics, px, py, 2 + Math.round(size * (Math.abs(i) == 2 ? 3 : 2)));
					}
				}
				gash(graphics, x -> 0.5f * open.at(x));
			}
			case SCRATCHES -> {
				for (int line = -1; line <= 1; line++) {
					for (int px = MIDDLE_X - half; px < MIDDLE_X + half; px += 3) {
						if (noise(px, line) > 0.15f) {
							int py = Math.round(cut(px)) + line * 13 + (px - MIDDLE_X) / 6;
							graphics.fill(px, py, px + 3, py + 3, noise(px, line + 9) > 0.5f ? 0xFFA8332A : 0xFFC4584A);
						}
					}
				}
			}
			case HOLE -> {
				blotch(graphics, 0x90602830, 0x60703A40, 0x30804A44);
				round(graphics, open);
			}
			case CUT, DEEP_CUT -> gash(graphics, open);
		}
	}

	private void gash(Canvas graphics, Openness open) {
		boolean deep = injury.type().look() == InjuryType.Look.DEEP_CUT;
		int reach = deep ? half * 2 / 3 : half;
		for (int px = MIDDLE_X - reach; px < MIDDLE_X + reach; px += 3) {
			float along = (px - MIDDLE_X) / (float) reach;
			float height = (deep ? 15 : 10) * (1 - along * along) * open.at(px) + noise(px, 3) * 2;
			int middle = Math.round(cut(px));
			int rim = Math.round(height) + 3;
			graphics.fill(px, middle - rim, px + 3, middle + rim, 0x90B0503E);
			int red = Math.max(1, Math.round(height));
			graphics.fill(px, middle - red, px + 3, middle + red, 0xFF8E1F1A);
			int dark = Math.round(height * 0.55f);
			if (dark > 0) {
				graphics.fill(px, middle - dark, px + 3, middle + dark, noise(px, 5) > 0.4f ? 0xFF4E0D0C : 0xFF641412);
			}
		}
	}

	/** One hole; stitches draw it shut from both ends. */
	private void round(Canvas graphics, Openness open) {
		int reach = 12 + half / 6;
		int middle = Math.round(cut(MIDDLE_X));
		for (int px = MIDDLE_X - reach - 3; px < MIDDLE_X + reach + 3; px += 3) {
			float along = Math.min(1, Math.abs(px + 1.5f - MIDDLE_X) / reach);
			float height = reach * Mth.sqrt(1 - along * along) * open.at(px) + noise(px, 3) * 2;
			int red = Math.max(1, Math.round(height));
			graphics.fill(px, middle - red - 3, px + 3, middle + red + 3, 0x90B0503E);
			graphics.fill(px, middle - red, px + 3, middle + red, 0xFF8E1F1A);
			int dark = Math.round(height * 0.7f);
			if (dark > 1 && along < 0.75f) {
				graphics.fill(px, middle - dark, px + 3, middle + dark, noise(px, 5) > 0.5f ? 0xFF2E0807 : 0xFF3C0B0A);
			}
		}
	}

	private static void hole(Canvas graphics, int px, int py, int size) {
		graphics.fill(px - size - 1, py - size - 1, px + size + 1, py + size + 1, 0x90B0503E);
		graphics.fill(px - size, py - size, px + size, py + size, 0xFF8E1F1A);
		graphics.fill(px - size / 2, py - size / 2, px + size / 2, py + size / 2, 0xFF4E0D0C);
	}

	private void blotch(Canvas graphics, int inner, int middle, int outer) {
		for (int px = MIDDLE_X - half; px < MIDDLE_X + half; px += 6) {
			for (int py = MIDDLE_Y - 36; py < MIDDLE_Y + 36; py += 6) {
				float dx = (px + 3 - MIDDLE_X) / (float) half;
				float dy = (py + 3 - MIDDLE_Y) / 36f;
				float distance = Mth.sqrt(dx * dx + dy * dy) + 0.3f * noise(px, py);
				if (distance < 1.1f) {
					graphics.fill(px, py, px + 6, py + 6, distance < 0.5f ? inner : distance < 0.85f ? middle : outer);
				}
			}
		}
	}

	/** Blood that runs down from the wound; ends as the flow does. */
	protected final void drawBlood(Canvas graphics, float flow, float partialTick) {
		int drops = Math.min(6, Math.round(flow / 2.5f + 0.3f));
		for (int i = 0; i < drops; i++) {
			int px = MIDDLE_X + Math.round((noise(i, 77) - 0.5f) * 1.3f * half);
			float run = (ticks + partialTick) * (0.25f + 0.2f * noise(i, 78));
			int from = Math.round(cut(px));
			int to = Math.min(BOTTOM, from + Math.round(run));
			graphics.fill(px, from, px + 3, to, 0xD08E1F1A);
			graphics.fill(px - 1, to - 4, px + 4, to, 0xFF7A1814);
		}
	}

	/** GuiGraphics draws its outlines without regard to the pose. */
	protected static void outline(Canvas graphics, int x, int y, int width, int height, int colour) {
		graphics.fill(x, y, x + width, y + 1, colour);
		graphics.fill(x, y + height - 1, x + width, y + height, colour);
		graphics.fill(x, y + 1, x + 1, y + height - 1, colour);
		graphics.fill(x + width - 1, y + 1, x + width, y + height - 1, colour);
	}

	/** A line of small squares: thread, cord. */
	protected static void line(Canvas graphics, double x1, double y1, double x2, double y2, double sag, int size, int colour) {
		int steps = Math.max(1, (int) (Math.hypot(x2 - x1, y2 - y1) / 2));
		for (int i = 0; i <= steps; i++) {
			double t = i / (double) steps;
			int px = (int) Math.round(Mth.lerp(t, x1, x2));
			int py = (int) Math.round(Mth.lerp(t, y1, y2) + sag * 4 * t * (1 - t));
			graphics.fill(px, py, px + size, py + size, colour);
		}
	}
}
