package dev.malady.client.hearth;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.hearth.Fireplace;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** The glass doors of a fireplace, because they slide. */
final class DoorRenderer implements BlockEntityRenderer<Fireplace.Entity, DoorRenderer.State> {
	static final class State extends BlockEntityRenderState {
		Fireplace.Look look;
		float open;
		boolean right;
	}

	DoorRenderer(BlockEntityRendererProvider.Context context) {
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(Fireplace.Entity fireplace, State state, float partialTick, Vec3 camera, ModelFeatureRenderer.CrumblingOverlay crumbling) {
		BlockEntityRenderer.super.extractRenderState(fireplace, state, partialTick, camera, crumbling);
		state.look = fireplace.front() == Fireplace.Front.DOORS ? (Fireplace.Look) fireplace.getRenderData() : null;
		state.open = fireplace.openness(partialTick);
		state.right = fireplace.rightDoor();
	}

	@Override
	public void submit(State state, PoseStack poses, SubmitNodeCollector collector, CameraRenderState camera) {
		if (state.look == null) {
			return;
		}
		List<Boxes.Quad> quads = new ArrayList<>();
		Drawings.doors(new Boxes(quads, Boxes.facing(state.blockState.getValue(Fireplace.FACING))), state.look, state.blockState.getValue(Fireplace.PART), state.open, state.right);
		Boxes.submit(quads, poses, collector, state.lightCoords);
	}

	/** As far as the fireplace itself is seen. */
	@Override
	public int getViewDistance() {
		return 256;
	}
}
