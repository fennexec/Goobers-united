package dev.nextech.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import org.joml.Vector2d;

import java.util.List;
import java.util.stream.IntStream;

/** Three pipes or wires: lead each end to the port with the same mark. A pipe is then screwed on with one turn. */
final class PlugGame extends FastenGame {
	private static final int[] PIPE = {0xFFC87C50, 0xFFB84434, 0xFF8E96A3};
	private static final int[] WIRE = {0xFFE0483C, 0xFFE8B730, 0xFF3FA7E0};
	private static final int LEFT = 14;
	private static final int REST = 62;
	private static final int PORT = WIDE - 44;
	private static final int REACH = 16;
	private static final float TIGHT = Mth.TWO_PI;

	private static final class Line {
		private final int number;
		private final int fromY;
		private final int portY;
		private double x = REST;
		private double y;
		private boolean in;
		private float turned;
		private int flash;

		private Line(int number, int fromY, int portY) {
			this.number = number;
			this.fromY = fromY;
			this.portY = portY;
			y = fromY;
		}
	}

	private final boolean pipes;
	private final List<Line> lines;
	private Line held;
	private double x;
	private double y;

	PlugGame(boolean pipes, long seed) {
		this.pipes = pipes;
		int shift = 1 + Math.floorMod(seed, 2); // never straight across
		lines = IntStream.range(0, 3).mapToObj(i -> new Line(i, row(i), row((i + shift) % 3))).toList();
	}

	private static int row(int i) {
		return 32 + i * 38;
	}

	private float in(Line line) {
		return !line.in ? 0 : pipes ? 0.3f + 0.7f * line.turned / TIGHT : 1;
	}

	@Override
	String hint() {
		return !pipes ? "Lead each wire to the port with the same marks" : lines.stream().anyMatch(l -> l.in && l.turned < TIGHT) ? "Turn the nut clockwise to screw the pipe on"
				: "Lead each pipe to the port with the same marks";
	}

	@Override
	void press(double x, double y) {
		this.x = x;
		this.y = y;
		held = lines.stream().filter(l -> in(l) < 1 && Math.hypot(l.x - x, l.y - y) < (l.in ? 30 : 20)).min(java.util.Comparator.comparingDouble(l -> Math.hypot(l.x - x, l.y - y))).orElse(null);
	}

	@Override
	void drag(double toX, double toY) {
		if (held == null) {
			return;
		}
		if (held.in) {
			float before = held.turned;
			held.turned = (float) Math.clamp(before + around(held.x, held.y, x, y, toX, toY), 0, TIGHT);
			if (held.turned >= TIGHT) {
				sound(SoundEvents.ANVIL_LAND, 1.9f, 0.2f);
				held.flash = FLASH;
				held = null;
			} else if ((int) (held.turned * 6 / TIGHT) != (int) (before * 6 / TIGHT)) {
				sound(SoundEvents.CHAIN_STEP, 1.6f, 0.5f);
			}
		} else {
			held.x = Math.clamp(toX, 24, WIDE - 24);
			held.y = Math.clamp(toY, 12, HIGH - 8);
		}
		x = toX;
		y = toY;
	}

	@Override
	void release() {
		Line line = held;
		held = null;
		if (line == null || line.in) {
			return;
		}
		if (Math.hypot(line.x - PORT, line.y - line.portY) < REACH) {
			line.in = true;
			line.x = PORT;
			line.y = line.portY;
			line.flash = pipes ? 0 : FLASH;
			sound(pipes ? SoundEvents.COPPER_PLACE : SoundEvents.LEVER_CLICK, pipes ? 1.2f : 1.8f, 0.6f);
		} else if (lines.stream().anyMatch(l -> l != line && Math.hypot(line.x - PORT, line.y - l.portY) < REACH)) {
			sound(SoundEvents.VILLAGER_NO, 1.6f, 0.2f); // the wrong port
			line.x = REST;
			line.y = line.fromY;
		}
	}

	@Override
	float progress() {
		return lines.stream().allMatch(l -> in(l) >= 1) ? 1 : (float) lines.stream().mapToDouble(this::in).sum() / 3.01f;
	}

	@Override
	List<Vector2d> next() {
		Line line = lines.stream().filter(l -> in(l) < 1).findFirst().orElse(null);
		return line == null ? List.of() : line.in ? circle(line.x, line.y, 18, 1.2)
				: List.of(new Vector2d(line.x, line.y), new Vector2d((line.x + PORT) / 2, (line.y + line.portY) / 2), new Vector2d(PORT - 2, line.portY + 1));
	}

	@Override
	void render(GuiGraphics g, double mouseX, double mouseY, float partial) {
		int[] colours = pipes ? PIPE : WIRE;
		for (Line line : lines) { // ports
			int py = line.portY;
			g.fill(PORT - 13, py - 13, PORT + 34, py + 13, 0xFF22252A);
			g.fill(PORT - 12, py - 12, PORT + 33, py + 12, 0xFF50555E);
			g.fill(PORT - 12, py - 12, PORT + 33, py - 11, 0xFF747A85);
			g.fill(PORT - 7, py - 7, PORT + 7, py + 7, 0xFF141518);
			marks(g, PORT + 16, py, line.number, colours[line.number]);
		}
		for (Line line : lines) {
			int colour = colours[line.number];
			g.fill(4, line.fromY - 8, LEFT, line.fromY + 8, 0xFF22252A);
			g.fill(5, line.fromY - 7, LEFT, line.fromY + 7, 0xFF747A85);
			line(g, line, pipes ? 4 : 2, colour);
			plug(g, line, colour);
		}
	}

	/** One to three bars: colours alone are not enough for everybody. */
	private static void marks(GuiGraphics g, int x, int y, int number, int colour) {
		for (int i = 0; i <= number; i++) {
			g.fill(x + i * 5, y - 6, x + i * 5 + 3, y + 6, colour);
		}
	}

	private void plug(GuiGraphics g, Line line, int colour) {
		int px = (int) Math.round(line.x);
		int py = (int) Math.round(line.y);
		if (pipes) {
			hexagon(g, line.x, line.y, line.turned, 10, 0xFF22252A);
			hexagon(g, line.x, line.y, line.turned, 9, line.flash > 0 ? 0xFFF4FFF0 : 0xFFB9924E);
			hexagon(g, line.x, line.y, line.turned, 6, 0xFFE0BE7A);
			g.fill(px - 3, py - 3, px + 3, py + 3, colour);
			if (line.in) {
				ring(g, line.x, line.y, 16, line.turned / TIGHT);
			}
		} else {
			g.fill(px - 9, py - 6, px + 6, py + 6, 0xFF22252A);
			g.fill(px - 8, py - 5, px + 5, py + 5, line.flash > 0 ? 0xFFF4FFF0 : colour);
			g.fill(px - 8, py - 5, px + 5, py - 3, 0x60FFFFFF);
			g.fill(px + 6, py - 3, px + 10, py - 1, 0xFFE8D28A);
			g.fill(px + 6, py + 1, px + 10, py + 3, 0xFFE8D28A);
		}
		if (!line.in) {
			marks(g, px - 8, py - 17 + (pipes ? 0 : 3), line.number, colour);
		}
	}

	/** From the machine to the plug, hanging a little. */
	private static void line(GuiGraphics g, Line line, int half, int colour) {
		double length = Math.hypot(line.x - LEFT, line.y - line.fromY);
		int steps = (int) Math.max(8, length / 2);
		double sag = Math.max(0, 26 - length * 0.12);
		for (int pass = 0; pass < 3; pass++) {
			for (int i = 0; i <= steps; i++) {
				double t = i / (double) steps;
				double s = t * t * (3 - 2 * t);
				int px = (int) Math.round(Mth.lerp(t, LEFT, line.x));
				int py = (int) Math.round(Mth.lerp(s, line.fromY, line.y) + sag * 4 * t * (1 - t) * 0.5);
				switch (pass) {
					case 0 -> g.fill(px - half - 1, py - half - 1, px + half + 1, py + half + 1, 0xFF22252A);
					case 1 -> g.fill(px - half, py - half, px + half, py + half, colour);
					default -> g.fill(px - half, py - half, px + half, py - half + 1, 0x50FFFFFF);
				}
			}
		}
	}

	@Override
	void tick() {
		lines.forEach(l -> l.flash = Math.max(0, l.flash - 1));
	}
}
