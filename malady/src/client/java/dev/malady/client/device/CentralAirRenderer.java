package dev.malady.client.device;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.malady.device.CentralAir;
import dev.malady.device.DeviceBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

/** The display of a central unit, and its fan, which turns while it works. */
final class CentralAirRenderer implements BlockEntityRenderer<CentralAir, CentralAirRenderer.State> {
	static final class State extends BlockEntityRenderState {
		boolean on;
		int work;
		int vents;
		float turn;
		String air = "";
		String target = "";
	}

	CentralAirRenderer(BlockEntityRendererProvider.Context context) {
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(CentralAir unit, State state, float partialTick, Vec3 camera, ModelFeatureRenderer.CrumblingOverlay crumbling) {
		BlockEntityRenderer.super.extractRenderState(unit, state, partialTick, camera, crumbling);
		state.on = unit.isEnabled();
		state.work = unit.working();
		state.vents = unit.vents();
		state.air = ThermostatRenderer.degrees(unit.air());
		state.target = ThermostatRenderer.degrees(unit.target());
		state.turn = unit.getBlockState().getValue(DeviceBlock.LIT) && unit.getLevel() != null ? (unit.getLevel().getGameTime() % 360 + partialTick) * 23 : 0;
	}

	@Override
	public void submit(State state, PoseStack poses, SubmitNodeCollector collector, CameraRenderState camera) {
		BlockStateModel fan = Minecraft.getInstance().getModelManager().getModel(DeviceClient.CENTRAL_FAN);
		if (fan != null) {
			poses.pushPose();
			poses.translate(0.5f, 0, 0.5f);
			poses.mulPose(Axis.YP.rotationDegrees(-state.blockState.getValue(DeviceBlock.FACING).toYRot()));
			poses.translate(0, 6 / 16f, 0);
			poses.mulPose(Axis.ZP.rotationDegrees(-state.turn));
			poses.translate(-0.5f, -6 / 16f, -0.5f);
			collector.submitBlockModel(poses, Sheets.cutoutBlockSheet(), fan, 1, 1, 1, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
			poses.popPose();
		}
		if (!state.on) {
			return;
		}
		Display display = new Display(poses, collector, state.blockState, 5, 15, 16.11f, 0.11f);
		int colour = state.work > 0 ? 0xFFB066 : state.work < 0 ? 0x8FD8FF : 0xD8DEE2;
		display.text(state.air, 3, 4, 1.2f, colour);
		display.text(state.target, 28, 5.5f, 0.8f, 0x8A9098);
		Component vents = Component.literal(state.vents + "x");
		display.text(vents, 89 - 0.8f * Display.width(vents), 5.5f, 0.8f, state.vents == 0 ? 0xF2B33D : 0x8A9098);
		String word = state.work > 0 ? "malady.central.heating" : state.work < 0 ? "malady.central.cooling" : "malady.central.idle";
		display.text(Component.translatable(word), 47, 5.5f, 0.8f, colour);
		display.close();
	}
}
