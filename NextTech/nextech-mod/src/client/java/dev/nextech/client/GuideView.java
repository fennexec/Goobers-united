package dev.nextech.client;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.gui.render.state.pip.PictureInPictureRenderState;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.jetbrains.annotations.Nullable;

import java.util.function.BiConsumer;

/** Draws a scene of blocks on a screen, turned and lit like items are. */
final class GuideView extends PictureInPictureRenderer<GuideView.State> {
	/**
	 * What to draw where.
	 *
	 * @param scissorArea what lies outside is cut off
	 * @param scale GUI pixels of a block
	 * @param yaw   degrees the scene is turned
	 * @param pitch degrees it is seen from above
	 * @param scene draws it, its middle at the origin, one unit a block
	 */
	record State(int x0, int y0, int x1, int y1, @Nullable ScreenRectangle scissorArea, float scale, float yaw, float pitch, BiConsumer<PoseStack, SubmitNodeCollector> scene) implements PictureInPictureRenderState {
		@Override
		public @Nullable ScreenRectangle bounds() {
			return PictureInPictureRenderState.getBounds(x0, y0, x1, y1, scissorArea);
		}
	}

	GuideView(MultiBufferSource.BufferSource buffers) {
		super(buffers);
	}

	static void show(GuiGraphics g, State state) {
		g.guiRenderState.submitPicturesInPictureState(state);
	}

	@Override
	public Class<State> getRenderStateClass() {
		return State.class;
	}

	@Override
	protected void renderToTexture(State state, PoseStack pose) {
		Minecraft.getInstance().gameRenderer.getLighting().setupFor(Lighting.Entry.ITEMS_3D);
		pose.mulPose(Axis.ZP.rotationDegrees(180)); // the screen's y goes down
		pose.mulPose(Axis.XP.rotationDegrees(-state.pitch));
		pose.mulPose(Axis.YP.rotationDegrees(state.yaw));
		FeatureRenderDispatcher features = Minecraft.getInstance().gameRenderer.getFeatureRenderDispatcher();
		state.scene.accept(pose, features.getSubmitNodeStorage());
		features.renderAllFeatures();
	}

	@Override
	protected float getTranslateY(int height, int scale) {
		return height / 2f;
	}

	@Override
	protected String getTextureLabel() {
		return "nextech build guide";
	}
}
