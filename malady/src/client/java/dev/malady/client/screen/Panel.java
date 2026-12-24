package dev.malady.client.screen;

import net.minecraft.client.gui.GuiGraphics;

/** How Malady's screens look. */
final class Panel {
	static final int TEXT = 0xFFECE7DC;
	static final int FAINT = 0xFFA39C90;

	private Panel() {
	}

	static void draw(GuiGraphics graphics, int x, int y, int width, int height) {
		graphics.fill(x + 3, y + 3, x + width + 3, y + height + 3, 0x60000000);
		graphics.fill(x - 1, y - 1, x + width + 1, y + height + 1, 0xFF0B0B0C);
		graphics.fill(x, y, x + width, y + height, 0xFF5A544B);
		graphics.fill(x + 1, y + 1, x + width, y + height, 0xFF1A1816);
		graphics.fillGradient(x + 1, y + 1, x + width - 1, y + height - 1, 0xFF33302C, 0xFF24221F);
		graphics.fill(x + 1, y + 1, x + width - 1, y + 19, 0xFF3F3A34);
		graphics.fill(x + 1, y + 19, x + width - 1, y + 20, 0xFF1A1816);
	}

	/** A field sunk into the panel. */
	static void inset(GuiGraphics graphics, int x, int y, int width, int height, int colour) {
		graphics.fill(x - 1, y - 1, x + width, y + height, 0xFF141210);
		graphics.fill(x, y, x + width + 1, y + height + 1, 0xFF4A453E);
		graphics.fill(x, y, x + width, y + height, colour);
	}
}
