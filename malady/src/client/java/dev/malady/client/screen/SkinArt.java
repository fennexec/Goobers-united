package dev.malady.client.screen;

import dev.malady.injury.BodyPart;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelType;

/** Draws pieces of a player's skin, or of textures laid out like one. */
public final class SkinArt {
	/** The front of a body part in a skin of 64 x 64. */
	public record Region(int u, int v, int width, int height) {
	}

	private SkinArt() {
	}

	public static boolean slim(Player player) {
		return player instanceof AbstractClientPlayer client && client.getSkin().model() == PlayerModelType.SLIM;
	}

	public static ResourceLocation texture(Player player) {
		return ((AbstractClientPlayer) player).getSkin().body().texturePath();
	}

	public static Region front(BodyPart part, boolean slim) {
		int arm = slim ? 3 : 4;
		return switch (part) {
			case HEAD -> new Region(8, 8, 8, 8);
			case TORSO -> new Region(20, 20, 8, 12);
			case RIGHT_ARM -> new Region(44, 20, arm, 12);
			case LEFT_ARM -> new Region(36, 52, arm, 12);
			case RIGHT_LEG -> new Region(4, 20, 4, 12);
			case LEFT_LEG -> new Region(20, 52, 4, 12);
		};
	}

	/** The back of a head or a torso; limbs are turned over by the one who treats them. */
	static Region back(BodyPart part, boolean slim) {
		return switch (part) {
			case HEAD -> new Region(24, 8, 8, 8);
			case TORSO -> new Region(32, 20, 8, 12);
			default -> front(part, slim);
		};
	}

	/** The front of the clothes over it. */
	public static Region clothes(BodyPart part, boolean slim) {
		Region skin = front(part, slim);
		return switch (part) {
			case HEAD -> new Region(40, 8, 8, 8);
			case TORSO, RIGHT_ARM, RIGHT_LEG -> new Region(skin.u, skin.v + 16, skin.width, skin.height);
			case LEFT_ARM -> new Region(52, 52, skin.width, 12);
			case LEFT_LEG -> new Region(4, 52, 4, 12);
		};
	}

	/** As in a mirror. */
	static void drawMirrored(GuiGraphics graphics, ResourceLocation texture, int x, int y, int width, int height, Region region) {
		graphics.blit(texture, x, y, x + width, y + height, (region.u + region.width) / 64f, region.u / 64f, region.v / 64f, (region.v + region.height) / 64f);
	}

	public static void draw(GuiGraphics graphics, ResourceLocation texture, int x, int y, int width, int height, Region region) {
		graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, region.u, region.v, width, height, region.width, region.height, 64, 64);
	}
}
