package dev.grimm.tides.client.block;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.grimm.tides.block.ShrineBlockEntity;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;

/** The Totem turning above the shrine that holds it. */
public class ShrineRenderer implements BlockEntityRenderer<ShrineBlockEntity, ShrineRenderer.State> {

	public static class State extends BlockEntityRenderState {
		final ItemStackRenderState totem = new ItemStackRenderState();
		float age;
	}

	private final ItemModelResolver items;

	public ShrineRenderer(BlockEntityRendererProvider.Context context) {
		this.items = context.itemModelResolver();
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(ShrineBlockEntity shrine, State state, float partialTick, Vec3 camera,
			ModelFeatureRenderer.CrumblingOverlay crumbling) {
		BlockEntityRenderer.super.extractRenderState(shrine, state, partialTick, camera, crumbling);
		items.updateForTopItem(state.totem, shrine.shown(), ItemDisplayContext.GROUND, shrine.getLevel(), null, 0);
		state.age = shrine.getLevel().getGameTime() % 24000 + partialTick;
	}

	@Override
	public void submit(State state, PoseStack poses, SubmitNodeCollector collector, CameraRenderState camera) {
		if (state.totem.isEmpty()) {
			return;
		}
		poses.pushPose();
		poses.translate(0.5F, 3.0F + Mth.sin(state.age * 0.08F) * 0.08F, 0.5F);
		poses.rotateDegrees(Axis.YP, state.age * 3 % 360);
		poses.scale(1.4F, 1.4F, 1.4F);
		state.totem.submit(poses, collector, LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
		poses.popPose();
	}
}
