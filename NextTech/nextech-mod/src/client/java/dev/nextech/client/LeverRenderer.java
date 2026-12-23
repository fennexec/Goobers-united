package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nextech.mod.content.energy.PowerSwitchBlock;
import dev.nextech.mod.device.MovingPartHost;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** The lever of a power switch or circuit breaker, swinging when its state changes. */
final class LeverRenderer<T extends BlockEntity & MovingPartHost> implements BlockEntityRenderer<T, LeverRenderer.State> {
	/** What to draw. */
	static final class State extends BlockEntityRenderState {
		private float position;
	}

	LeverRenderer(BlockEntityRendererProvider.Context context) {
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public int getViewDistance() {
		return MovingParts.VIEW_DISTANCE;
	}

	@Override
	public void extractRenderState(T device, State state, float partial, Vec3 camera, ModelFeatureRenderer.@Nullable CrumblingOverlay breaking) {
		BlockEntityRenderer.super.extractRenderState(device, state, partial, camera, breaking);
		state.position = Reach.advance(device, device.swing(), partial);
	}

	@Override
	public void submit(State state, PoseStack pose, SubmitNodeCollector out, CameraRenderState camera) {
		pose.pushPose();
		MovingParts.turn(pose, state.blockState, state.position);
		MovingParts.draw(state.blockState.getBlock() instanceof PowerSwitchBlock ? MovingParts.SWITCH_LEVER : MovingParts.BREAKER_LEVER,
				pose, out, state.lightCoords);
		pose.popPose();
	}
}
