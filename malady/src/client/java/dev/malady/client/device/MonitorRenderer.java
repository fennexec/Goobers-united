package dev.malady.client.device;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.body.Vitals;
import dev.malady.client.climate.Settings;
import dev.malady.device.DeviceBlock;
import dev.malady.device.PatientMonitor;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** The screen of a patient monitor: the heart's trace runs through it, with the numbers under it. */
final class MonitorRenderer implements BlockEntityRenderer<PatientMonitor, MonitorRenderer.State> {
	private static final int WIDE = 150;
	private static final int HIGH = 100;
	private static final float SECONDS = 2.6f;
	private static final int GREEN = 0x4BE07C;
	private static final int BLUE = 0x58B7E8;
	private static final int AMBER = 0xF2B33D;
	private static final int RED = 0xF2453D;
	private static final int FAINT = 0x7D8790;

	static final class State extends BlockEntityRenderState {
		boolean on;
		Vitals vitals;
		Component name;
		double beats;
		boolean blink;
	}

	MonitorRenderer(BlockEntityRendererProvider.Context context) {
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(PatientMonitor monitor, State state, float partialTick, Vec3 camera, ModelFeatureRenderer.CrumblingOverlay crumbling) {
		BlockEntityRenderer.super.extractRenderState(monitor, state, partialTick, camera, crumbling);
		state.on = monitor.getBlockState().getValue(DeviceBlock.LIT);
		Player patient = monitor.patient();
		state.vitals = patient == null ? null : Vitals.of(patient);
		state.name = patient == null ? null : patient.getName();
		state.beats = monitor.beats(partialTick);
		state.blink = monitor.getLevel() != null && monitor.getLevel().getGameTime() % 20 < 10;
	}

	/** Of one beat, from 0 to 1: a small wave, the sharp spike, and a wide wave. Up to 1 high. */
	private static float heart(double at) {
		float t = (float) (at - Math.floor(at));
		return hill(t, 0.17f, 0.035f, 0.14f) - hill(t, 0.27f, 0.012f, 0.14f) + hill(t, 0.3f, 0.014f, 1) - hill(t, 0.335f, 0.014f, 0.28f) + hill(t, 0.53f, 0.055f, 0.24f);
	}

	private static float hill(float t, float at, float wide, float high) {
		float d = (t - at) / wide;
		return high * (float) Math.exp(-d * d / 2);
	}

	@Override
	public void submit(State state, PoseStack poses, SubmitNodeCollector collector, CameraRenderState camera) {
		if (!state.on) {
			return;
		}
		Display display = new Display(poses, collector, state.blockState, 2, 13, 9.22f, 0.08f);
		if (state.vitals == null) {
			Component nobody = Component.translatable("malady.monitor.nobody");
			display.text(nobody, (WIDE - 1.5f * Display.width(nobody)) / 2, 56, 1.5f, FAINT);
			display.strip(new float[] {6, WIDE - 6}, new float[] {36, 36}, 1.4f, 0xFF2C6B43);
			display.close();
			return;
		}
		Vitals vitals = state.vitals;
		int alert = switch (vitals.state()) {
			case STABLE -> GREEN;
			case WEAK -> AMBER;
			case CRITICAL -> RED;
		};
		display.text(state.name, 5, 4, 1, 0xD8DEE2);
		Component word = Component.translatable("malady.monitor." + vitals.state().id());
		if (vitals.state() != Vitals.State.CRITICAL || state.blink) {
			display.text(word, WIDE - 5 - Display.width(word), 4, 1, alert);
		}
		for (int i = 1; i < 6; i++) { // a faint grid
			display.fill(i * 25, 15, i * 25 + 0.5f, 52, 0xFF17301F);
		}
		int points = 480; // or the spikes are missed
		float[] x = new float[points];
		float[] y = new float[points];
		double shown = SECONDS * vitals.pulse() / 60.0;
		float strength = Mth.clamp(0.45f + vitals.blood() / 180, 0.4f, 1); // weak without blood
		for (int i = 0; i < points; i++) {
			x[i] = 5 + (WIDE - 10) * i / (points - 1f);
			y[i] = 42 - 26 * strength * heart(state.beats - shown * (1 - i / (points - 1.0)));
		}
		display.strip(x, y, 1.5f, 0xFF000000 | GREEN);
		display.fill(0, 55, WIDE, 55.7f, 0xFF2A3138);
		display.text(String.valueOf(vitals.pulse()), 6, 62, 3.4f, GREEN);
		value(display, "oxygen", vitals.oxygen() + "%", 74, 60, vitals.oxygen() < 90 ? RED : BLUE);
		value(display, "temperature", Settings.temperature(vitals.temperature(), 1).replace(" ", ""), 104, 60,
				vitals.temperature() < 33 || vitals.temperature() > 40 ? RED : vitals.temperature() < 36 || vitals.temperature() > 38 ? AMBER : 0xD8DEE2);
		value(display, "blood", Math.round(vitals.blood()) + "%", 74, 80, vitals.blood() < 55 ? RED : vitals.blood() < 80 ? AMBER : 0xD8DEE2);
		value(display, "vitality", Math.round(vitals.vitality()) + "%", 104, 80, vitals.vitality() < 25 ? RED : vitals.vitality() < 60 ? AMBER : 0xD8DEE2);
		display.close();
	}

	private static void value(Display display, String what, String value, float x, float y, int colour) {
		display.text(Component.translatable("malady.monitor." + what), x, y, 0.65f, FAINT);
		display.text(value, x, y + 6, 1.1f, colour);
	}
}
