package dev.malady.client.minigame;

import net.minecraft.client.gui.GuiGraphics;

/** What a minigame draws on. For the other hand all is mirrored; the games need not know. */
public record Canvas(GuiGraphics graphics, boolean mirrored) {
	public void fill(int x1, int y1, int x2, int y2, int colour) {
		if (mirrored) {
			graphics.fill(Minigame.WIDTH - x2, y1, Minigame.WIDTH - x1, y2, colour);
		} else {
			graphics.fill(x1, y1, x2, y2, colour);
		}
	}

	/** Turns what is drawn next around a place, until {@link #turnBack()}. */
	void turn(float degrees, float x, float y) {
		graphics.pose().pushMatrix();
		graphics.pose().rotateAbout((float) Math.toRadians(mirrored ? -degrees : degrees), mirrored ? Minigame.WIDTH - x : x, y);
	}

	void turnBack() {
		graphics.pose().popMatrix();
	}
}
