package dev.nextech.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import org.joml.Vector2d;

import java.util.List;

/** Four bolts: hold the button on one and lead the wrench around it, clockwise, until it sits. */
final class BoltGame extends FastenGame {
	/** From loose to tight. */
	private static final float TIGHT = 1.5f * Mth.TWO_PI;
	private static final int REACH = 34;

	private static final class Bolt {
		private final int x;
		private final int y;
		private float turned;
		private int flash;

		private Bolt(int x, int y) {
			this.x = x;
			this.y = y;
		}
	}

	private final List<Bolt> bolts = List.of(new Bolt(38, 36), new Bolt(WIDE - 38, HIGH - 36), new Bolt(WIDE - 38, 36), new Bolt(38, HIGH - 36));
	private Bolt held;
	private double x;
	private double y;

	@Override
	String hint() {
		return "Hold a bolt and turn it clockwise";
	}

	@Override
	void press(double x, double y) {
		this.x = x;
		this.y = y;
		held = bolts.stream().filter(b -> b.turned < TIGHT && Math.hypot(b.x - x, b.y - y) < REACH).min(java.util.Comparator.comparingDouble(b -> Math.hypot(b.x - x, b.y - y))).orElse(null);
	}

	@Override
	void drag(double toX, double toY) {
		if (held == null) {
			return;
		}
		float before = held.turned;
		held.turned = (float) Math.clamp(before + around(held.x, held.y, x, y, toX, toY), 0, TIGHT);
		x = toX;
		y = toY;
		int click = (int) (held.turned / (Mth.TWO_PI / 6));
		if (held.turned >= TIGHT) {
			sound(SoundEvents.ANVIL_LAND, 1.8f, 0.25f);
			held.flash = FLASH;
			held = null;
		} else if (click != (int) (before / (Mth.TWO_PI / 6))) {
			sound(SoundEvents.LEVER_CLICK, 1.4f + 0.5f * held.turned / TIGHT, 0.35f);
		}
	}

	@Override
	void release() {
		held = null;
	}

	@Override
	float progress() {
		return bolts.stream().allMatch(b -> b.turned >= TIGHT) ? 1 : (float) bolts.stream().mapToDouble(b -> b.turned / TIGHT).sum() / (bolts.size() + 0.01f);
	}

	@Override
	List<Vector2d> next() {
		return bolts.stream().filter(b -> b.turned < TIGHT).findFirst().map(b -> circle(b.x, b.y, 22, (TIGHT - b.turned) / Mth.TWO_PI + 0.2)).orElse(List.of());
	}

	@Override
	void render(GuiGraphics g, double mouseX, double mouseY, float partial) {
		for (Bolt bolt : bolts) {
			float in = bolt.turned / TIGHT;
			float high = 4 * (1 - in); // it stands out until it is tight
			g.fill(bolt.x - 14, bolt.y - 14, bolt.x + 14, bolt.y + 14, 0xFF50555E);
			g.fill(bolt.x - 13, bolt.y - 13, bolt.x + 14, bolt.y + 14, 0xFF747A85);
			hexagon(g, bolt.x + high, bolt.y + high, bolt.turned, 10, 0x90101114);
			hexagon(g, bolt.x, bolt.y, bolt.turned, 10, 0xFF3A3E46);
			hexagon(g, bolt.x, bolt.y, bolt.turned, 9, bolt.flash > 0 ? 0xFFF4FFF0 : 0xFFA9B0BB);
			hexagon(g, bolt.x, bolt.y, bolt.turned, 6, 0xFFC6CCD5);
			g.pose().pushMatrix();
			g.pose().translate(bolt.x, bolt.y);
			g.pose().rotate(bolt.turned);
			g.fill(-1, -6, 1, -2, 0xFF5B616B); // a mark, to see it turn
			g.pose().popMatrix();
			ring(g, bolt.x, bolt.y, 19, in);
		}
		if (!done()) {
			boolean on = held != null;
			wrench(g, on ? held.x : mouseX, on ? held.y : mouseY, on ? (float) Math.atan2(mouseY - held.y, mouseX - held.x) : 0.8f);
		}
	}

	/** A spanner, its jaw at a point. */
	static void wrench(GuiGraphics g, double x, double y, float angle) {
		g.pose().pushMatrix();
		g.pose().translate((float) x, (float) y);
		g.pose().rotate(angle);
		for (int[] r : new int[][] {{13, -4, 62, 4}, {-8, -15, 16, -9}, {-8, 9, 16, 15}, {9, -15, 18, 15}, {58, -7, 72, 7}}) {
			g.fill(r[0] - 1, r[1] - 1, r[2] + 1, r[3] + 1, 0xFF22252A);
		}
		for (int[] r : new int[][] {{13, -4, 62, 4}, {-8, -15, 16, -9}, {-8, 9, 16, 15}, {9, -15, 18, 15}, {58, -7, 72, 7}}) {
			g.fill(r[0], r[1], r[2], r[3], 0xFF9BA2AE);
			g.fill(r[0], r[1], r[2], r[1] + 2, 0xFFCDD3DB);
		}
		g.fill(20, -1, 56, 1, 0xFF6F7682);
		g.fill(63, -2, 67, 2, 0xFF22252A);
		g.pose().popMatrix();
	}

	@Override
	void tick() {
		bolts.forEach(b -> b.flash = Math.max(0, b.flash - 1));
	}
}
