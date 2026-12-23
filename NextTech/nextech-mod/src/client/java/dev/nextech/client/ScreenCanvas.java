package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.data.AtlasIds;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Draws on a device's screen in the world, in GUI pixels (x to the right, y down), always at full
 * brightness. Everything has a layer: higher ones lie a hair in front of lower ones.
 */
final class ScreenCanvas {
	/** How far devices' screens are drawn, blocks; past it the block model's own screen shows. */
	static final int VIEW_DISTANCE = 32;
	private static final int LIGHT = 0xF000F0;
	/** Blocks between layers: enough for the depth buffer at {@link #VIEW_DISTANCE}. */
	private static final float LAYER = 0.0012f;

	private final PoseStack pose;
	private final SubmitNodeCollector out;
	private final Font font = Minecraft.getInstance().font;

	private ScreenCanvas(PoseStack pose, SubmitNodeCollector out) {
		this.pose = pose;
		this.out = out;
	}

	/** Turns the pose from the block's to that of a model facing north, as the block state's y rotation does. */
	static void face(PoseStack pose, Direction facing) {
		pose.translate(0.5f, 0, 0.5f);
		pose.mulPose(Axis.YP.rotationDegrees(180 - facing.toYRot()));
		pose.translate(-0.5f, 0, -0.5f);
	}

	/**
	 * A canvas on a north face of the model.
	 *
	 * @param x1     the face's west edge, model pixels (the right edge as seen)
	 * @param x2     its east edge
	 * @param y1     its lower edge
	 * @param y2     its upper edge
	 * @param z      its depth
	 * @param width  the canvas's width in GUI pixels
	 * @param height its height
	 */
	static ScreenCanvas on(PoseStack pose, SubmitNodeCollector out, float x1, float x2, float y1, float y2, float z, int width, int height) {
		pose.translate(x2 / 16, y2 / 16, z / 16);
		pose.mulPose(Axis.YP.rotationDegrees(180));
		pose.scale((x2 - x1) / 16 / width, -(y2 - y1) / 16 / height, 1);
		return new ScreenCanvas(pose, out);
	}

	Font font() {
		return font;
	}

	void fill(float x0, float y0, float x1, float y1, int layer, int color) {
		gradient(x0, y0, x1, y1, layer, color, color);
	}

	void gradient(float x0, float y0, float x1, float y1, int layer, int top, int bottom) {
		float z = layer * LAYER;
		out.submitCustomGeometry(pose, RenderType.textBackground(), (p, v) -> {
			v.addVertex(p, x0, y0, z).setColor(top).setLight(LIGHT);
			v.addVertex(p, x0, y1, z).setColor(bottom).setLight(LIGHT);
			v.addVertex(p, x1, y1, z).setColor(bottom).setLight(LIGHT);
			v.addVertex(p, x1, y0, z).setColor(top).setLight(LIGHT);
		});
	}

	void text(String text, float x, float y, int layer, int color) {
		pose.pushPose();
		pose.translate(0, 0, layer * LAYER);
		out.submitText(pose, x, y, Component.literal(text).getVisualOrderText(), false, Font.DisplayMode.NORMAL, LIGHT, color, 0, 0);
		pose.popPose();
	}

	void image(ResourceLocation texture, float x0, float y0, float x1, float y1, int layer, float u0, float v0, float u1, float v1) {
		float z = layer * LAYER;
		out.submitCustomGeometry(pose, RenderType.text(texture), (p, v) -> {
			v.addVertex(p, x0, y0, z).setColor(-1).setUv(u0, v0).setLight(LIGHT);
			v.addVertex(p, x0, y1, z).setColor(-1).setUv(u0, v1).setLight(LIGHT);
			v.addVertex(p, x1, y1, z).setColor(-1).setUv(u1, v1).setLight(LIGHT);
			v.addVertex(p, x1, y0, z).setColor(-1).setUv(u1, v0).setLight(LIGHT);
		});
	}

	/** An application's icon; one that is no GUI sprite (another mod's item) is a plain tile. */
	void icon(DesktopEntry entry, float x, float y, float size, int layer) {
		TextureAtlas atlas = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.GUI);
		TextureAtlasSprite sprite = entry.sprite() == null ? atlas.missingSprite() : atlas.getSprite(entry.sprite());
		if (sprite == atlas.missingSprite()) {
			fill(x + 1, y + 1, x + size - 1, y + size - 1, layer, 0xFF2F6F8F);
		} else {
			image(sprite.atlasLocation(), x, y, x + size, y + size, layer, sprite.getU0(), sprite.getV0(), sprite.getU1(), sprite.getV1());
		}
	}
}
