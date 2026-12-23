package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.nextech.mod.content.machine.CrusherBlockEntity;
import dev.nextech.mod.content.machine.MachineBlock;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** The crusher's two rollers, turning against each other while it works. */
final class CrusherRenderer implements BlockEntityRenderer<CrusherBlockEntity, CrusherRenderer.State> {
	/** What to draw. */
	static final class State extends BlockEntityRenderState {
		private float angle;
	}

	CrusherRenderer(BlockEntityRendererProvider.Context context) {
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
	public void extractRenderState(CrusherBlockEntity crusher, State state, float partial, Vec3 camera, ModelFeatureRenderer.@Nullable CrumblingOverlay breaking) {
		BlockEntityRenderer.super.extractRenderState(crusher, state, partial, camera, breaking);
		state.angle = crusher.turn(crusher.getLevel() == null ? 0 : crusher.getLevel().getGameTime() + (double) partial);
	}

	@Override
	public void submit(State state, PoseStack pose, SubmitNodeCollector out, CameraRenderState camera) {
		pose.pushPose();
		ScreenCanvas.face(pose, state.blockState.getValue(MachineBlock.FACING));
		roller(pose, out, state, 10.3f, state.angle);
		roller(pose, out, state, 5.7f, 22.5f - state.angle);
		pose.popPose();
	}

	private static void roller(PoseStack pose, SubmitNodeCollector out, State state, float y, float degrees) {
		pose.pushPose();
		pose.translate(0.5f, y / 16, 4 / 16f);
		pose.mulPose(Axis.XP.rotationDegrees(degrees));
		pose.translate(-0.5f, -0.5f, -0.5f);
		MovingParts.draw(MovingParts.ROLLER, pose, out, state.lightCoords);
		pose.popPose();
	}
}
