package dev.malady.client.device;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.client.climate.Settings;
import dev.malady.device.ClimateDevice;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/** The small display of heaters and air conditioners: what the air has, and what it is to have. */
final class ThermostatRenderer implements BlockEntityRenderer<ClimateDevice, ThermostatRenderer.State> {
	static final class State extends BlockEntityRenderState {
		boolean on;
		boolean cools;
		/** Shown instead of the temperatures, or null. */
		String trouble;
		String air = "";
		String target = "";
	}

	ThermostatRenderer(BlockEntityRendererProvider.Context context) {
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(ClimateDevice device, State state, float partialTick, Vec3 camera, ModelFeatureRenderer.CrumblingOverlay crumbling) {
		BlockEntityRenderer.super.extractRenderState(device, state, partialTick, camera, crumbling);
		state.on = device.isEnabled();
		state.cools = device.cools();
		state.trouble = device.supply() == ClimateDevice.Supply.ON ? null : "malady.conditioner.display." + device.supply().name().toLowerCase(Locale.ROOT);
		state.air = degrees(device.air());
		state.target = degrees(device.target());
	}

	static String degrees(float celsius) {
		String text = Settings.temperature(celsius, 0);
		return text.substring(0, text.indexOf(' ')) + "°";
	}

	@Override
	public void submit(State state, PoseStack poses, SubmitNodeCollector collector, CameraRenderState camera) {
		if (!state.on) {
			return;
		}
		Display display = state.cools ? new Display(poses, collector, state.blockState, 9.2f, 13.2f, 6.16f, 0.11f)
				: new Display(poses, collector, state.blockState, 8.4f, 13.4f, 12.21f, 0.11f);
		float wide = 51;
		float high = state.cools ? 20 : 16.4f;
		if (state.trouble != null) {
			Component trouble = Component.translatable(state.trouble);
			float size = Math.min(1, (wide - 6) / Display.width(trouble));
			display.text(trouble, (wide - size * Display.width(trouble)) / 2, (high - 7 * size) / 2, size, 0xF2B33D);
			display.close();
			return;
		}
		display.text(state.air, 3, (high - 11) / 2, 1.5f, state.cools ? 0x8FD8FF : 0xFFB066);
		display.text(state.target, wide - 2 - 0.8f * Display.width(net.minecraft.network.chat.Component.literal(state.target)), (high - 5) / 2, 0.8f, 0x8A9098);
		display.close();
	}
}
