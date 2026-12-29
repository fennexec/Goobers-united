package dev.grimm.tides.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.ResourceLocation;

/** Drawing helpers: a whole texture, scaled and tinted. */
public final class Gui {

	private Gui() {}

	/** The whole of a {@code textureWidth} by {@code textureHeight} texture in a {@code width} by {@code height} box, tinted ARGB. */
	public static void image(GuiGraphics graphics, ResourceLocation texture, int x, int y, int width, int height,
			int textureWidth, int textureHeight, int argb) {
		graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0, 0, width, height, textureWidth, textureHeight, textureWidth,
				textureHeight, argb);
	}

	/** A texture drawn at its own size. */
	public static void image(GuiGraphics graphics, ResourceLocation texture, int x, int y, int width, int height, int argb) {
		image(graphics, texture, x, y, width, height, width, height, argb);
	}
}
