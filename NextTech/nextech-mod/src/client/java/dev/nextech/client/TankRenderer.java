package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nextech.mod.content.fluid.TankBlockEntity;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** The fluid in a tank, without walls towards tanks that hold the same. */
final class TankRenderer implements BlockEntityRenderer<TankBlockEntity, TankRenderer.State> {
	private static final float EDGE = 0.3f / 16;

	/** What to draw. */
	static final class State extends BlockEntityRenderState {
		private @Nullable FluidShape look;
		private float[] box = new float[6];
		private int sides;
	}

	TankRenderer(BlockEntityRendererProvider.Context context) {
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(TankBlockEntity tank, State state, float partial, Vec3 camera, ModelFeatureRenderer.@Nullable CrumblingOverlay breaking) {
		BlockEntityRenderer.super.extractRenderState(tank, state, partial, camera, breaking);
		float full = tank.shown(0.01f);
		state.look = tank.amount() > 0 && tank.getLevel() instanceof ClientLevel level ? FluidShape.of(tank.fluid(), level, tank.getBlockPos()) : null;
		if (state.look == null) {
			return;
		}
		state.sides = FluidShape.ALL;
		float[] box = {EDGE, EDGE, EDGE, 1 - EDGE, 0, 1 - EDGE};
		boolean more = false;
		for (Direction side : Direction.values()) {
			if (tank.getLevel().getBlockEntity(tank.getBlockPos().relative(side)) instanceof TankBlockEntity beside && beside.amount() > 0 && beside.fluid().equals(tank.fluid())) {
				boolean up = side.getAxisDirection() == Direction.AxisDirection.POSITIVE;
				if (side == Direction.UP) {
					more = full > 0.99f;
				} else {
					box[side.getAxis().ordinal() + (up ? 3 : 0)] = up ? 1 : 0;
				}
				if (side != Direction.UP || more) {
					state.sides &= ~FluidShape.bit(side);
				}
			}
		}
		box[4] = more ? 1 : box[1] + (1 - EDGE - box[1]) * full;
		state.box = box;
	}

	@Override
	public void submit(State state, PoseStack pose, SubmitNodeCollector out, CameraRenderState camera) {
		FluidShape look = state.look;
		if (look != null) {
			float[] box = state.box;
			int sides = state.sides;
			out.submitCustomGeometry(pose, FluidShape.layer(), (at, buffer) -> look.box(at, buffer, box, sides));
		}
	}
}
