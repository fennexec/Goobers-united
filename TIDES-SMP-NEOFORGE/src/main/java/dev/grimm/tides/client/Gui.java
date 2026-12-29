package dev.grimm.tides.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Drawing helpers the 1.21.1 GUI lacks: a whole texture, scaled and tinted. */
public final class Gui {

	private Gui() {}

	/** The whole of a {@code textureWidth} by {@code textureHeight} texture in a {@code width} by {@code height} box, tinted ARGB. */
	public static void image(GuiGraphics graphics, ResourceLocation texture, int x, int y, int width, int height,
			int textureWidth, int textureHeight, int argb) {
		RenderSystem.enableBlend();
		RenderSystem.defaultBlendFunc();
		RenderSystem.setShaderColor((argb >> 16 & 255) / 255F, (argb >> 8 & 255) / 255F, (argb & 255) / 255F,
				(argb >>> 24) / 255F);
		graphics.blit(texture, x, y, width, height, 0, 0, textureWidth, textureHeight, textureWidth, textureHeight);
		RenderSystem.setShaderColor(1, 1, 1, 1);
		RenderSystem.disableBlend();
	}

	/** A texture drawn at its own size. */
	public static void image(GuiGraphics graphics, ResourceLocation texture, int x, int y, int width, int height, int argb) {
		image(graphics, texture, x, y, width, height, width, height, argb);
	}
}
