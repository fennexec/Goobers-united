package dev.grimm.tides.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;

/**
 * Draws the equipped Totem item turning above a player's head. Purely visual: there is no entity.
 */
public class TotemManifestationLayer extends RenderLayer<AvatarRenderState, PlayerModel> {

	/** The equipped Totem, resolved while the render state is extracted. */
	public static final RenderStateDataKey<ItemStackRenderState> TOTEM = RenderStateDataKey.create(
			() -> "tides:totem");

	/** The rim drawn around the Totem of a player in the Avatar state; empty otherwise. */
	public static final RenderStateDataKey<Identifier> GLOW = RenderStateDataKey.create(
			() -> "tides:totem_glow");

	private static final float DEGREES_PER_TICK = 3;
	// Where the game puts a flat item held in GROUND display: half size, raised two pixels. The rim
	// texture has two pixels of margin, so it is that much larger.
	private static final float CENTRE = 0.125F;
	private static final float HALF = 0.25F * 20 / 16;

	public TotemManifestationLayer(RenderLayerParent<AvatarRenderState, PlayerModel> parent) {
		super(parent);
	}

	@Override
	public void submit(PoseStack poses, SubmitNodeCollector collector, int light, AvatarRenderState state,
			float yRot, float xRot) {
		ItemStackRenderState totem = state.getData(TOTEM);
		if (totem == null || state.isInvisible || state.isSpectator) {
			return;
		}
		poses.pushPose();
		// Model space points downwards, with the head between y = -0.5 and 0.
		poses.translate(0.0F, -1.2F + Mth.sin(state.ageInTicks * 0.08F) * 0.06F, 0.0F);
		poses.scale(-1.0F, -1.0F, 1.0F);
		poses.rotateDegrees(Axis.YP, state.ageInTicks * DEGREES_PER_TICK % 360);
		totem.submit(poses, collector, light, OverlayTexture.NO_OVERLAY, state.outlineColor);
		Identifier glow = state.getData(GLOW);
		if (glow != null) {
			drawGlow(poses, collector, glow, state.ageInTicks);
		}
		poses.popPose();
	}

	/**
	 * A soft, full-bright rim lying in the plane of the item. Unlike the Glowing effect it is
	 * ordinary geometry: walls hide it.
	 */
	private static void drawGlow(PoseStack poses, SubmitNodeCollector collector, Identifier texture, float age) {
		int alpha = (int) (215 + 40 * Mth.sin(age * 0.15F));
		int colour = ARGB.color(alpha, 255, 255, 255);
		collector.submitCustomGeometry(poses, RenderTypes.entityTranslucentEmissive(texture), (pose, buffer) -> {
			float[][] corners = {{-HALF, CENTRE + HALF, 0, 0}, {-HALF, CENTRE - HALF, 0, 1},
					{HALF, CENTRE - HALF, 1, 1}, {HALF, CENTRE + HALF, 1, 0}};
			for (float[] corner : corners) {
				buffer.addVertex(pose, corner[0], corner[1], 0).setColor(colour).setUv(corner[2], corner[3])
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT)
						.setNormal(pose, 0, 0, 1);
			}
		});
	}
}
