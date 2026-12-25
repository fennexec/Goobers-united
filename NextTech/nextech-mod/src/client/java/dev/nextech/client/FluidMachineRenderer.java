package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.nextech.mod.content.fluid.FluidMachineBlock.Kind;
import dev.nextech.mod.content.fluid.FluidMachineBlockEntity;
import dev.nextech.mod.content.machine.MachineBlock;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * What goes on in the chamber of the fluid machines, all from the recipe at work, so that every recipe of a data pack or an
 * addon has its animation. Mixer: two colours are stirred into each other and turn into that of the result. Bottler: the
 * fluid runs onto the tray and becomes the item. Melter: the item sinks into the pot and becomes the fluid.
 */
final class FluidMachineRenderer implements BlockEntityRenderer<FluidMachineBlockEntity, FluidMachineRenderer.State> {
	private static final float PX = 1 / 16f;
	private static final long MB = 81;
	/** The bottler's progress at which the last of the fluid leaves the nozzle, and at which the item is whole. */
	private static final float POURED = 0.6f;
	private static final float WHOLE = 0.95f;
	/** How an item lies on the tray: tilted, to be seen from the front and from above. */
	private static final float LEANING = 50;

	/** What is remembered of a machine from one picture to the next. */
	private static final class Memory {
		private double time = Double.NaN;
		private float level;
		private float mix;
		private float angle;
		private int first;
		private int second;
		private int made;
	}

	/** What to draw. */
	static final class State extends BlockEntityRenderState {
		private Kind kind = Kind.MELTER;
		private @Nullable FluidShape look;
		private float progress;
		private float level;
		private float mix;
		private float angle;
		private float spin;
		private int first;
		private int second;
		private int made;
		private boolean making;
		private final ItemStackRenderState item = new ItemStackRenderState();
		private final ItemStackRenderState result = new ItemStackRenderState();
	}

	private final ItemModelResolver items;

	FluidMachineRenderer(BlockEntityRendererProvider.Context context) {
		this.items = context.itemModelResolver();
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(FluidMachineBlockEntity machine, State state, float partial, Vec3 camera, ModelFeatureRenderer.@Nullable CrumblingOverlay breaking) {
		BlockEntityRenderer.super.extractRenderState(machine, state, partial, camera, breaking);
		state.look = null;
		if (!(machine.getLevel() instanceof ClientLevel level)) {
			return;
		}
		double time = level.getGameTime() + (double) partial;
		FluidMachineBlockEntity.View view = machine.view();
		Memory memory = machine.drawn instanceof Memory m ? m : new Memory();
		boolean fresh = Double.isNaN(memory.time);
		float ticks = fresh ? 0 : (float) Math.clamp(time - memory.time, 0, 5);
		machine.drawn = memory;
		memory.time = time;
		state.kind = machine.kind();
		state.progress = machine.shownProgress(time);
		state.making = view.permille() > 0 || view.speed() > 0;

		// colours stay when a tank runs empty: its fluid is still in the mixture
		FluidVariant in = machine.tank(0).variant;
		FluidVariant other = machine.tank(1).variant;
		FluidVariant out = machine.tank(FluidMachineBlockEntity.OUT).variant;
		FluidVariant made = view.made().isBlank() ? out : view.made();
		memory.made = made.isBlank() ? memory.made : FluidShape.plain(made);
		memory.first = !in.isBlank() ? FluidShape.plain(in) : memory.first == 0 ? memory.made : memory.first;
		memory.second = !other.isBlank() ? FluidShape.plain(other) : memory.second == 0 ? memory.first : memory.second;

		long inside = machine.tank(0).amount + machine.tank(1).amount;
		long ready = machine.tank(FluidMachineBlockEntity.OUT).amount;
		long all = FluidMachineBlockEntity.TANK_MB * MB;
		float level01 = switch (state.kind) {
			case MIXER -> inside + ready == 0 ? 0 : 0.35f + 0.6f * Math.min(1, (inside + ready) / (1.5f * all));
			case MELTER -> Math.min(1, (float) ready / all + (state.making ? state.progress * 0.05f : 0));
			case BOTTLER -> machine.tank(0).amount == 0 ? 0 : 0.08f + 0.92f * machine.tank(0).amount / all;
		};
		float mix = inside == 0 || state.making && state.progress >= WHOLE ? 1 : state.making ? smooth(state.progress / WHOLE) : 0;
		memory.level = fresh ? level01 : memory.level + (level01 - memory.level) * Math.min(1, ticks * 0.15f);
		memory.mix = fresh ? mix : memory.mix + Math.clamp(mix - memory.mix, -0.07f * ticks, 0.07f * ticks);
		memory.angle = (memory.angle + (view.speed() > 0 ? 9 : 0) * ticks) % 360;
		state.level = memory.level;
		state.mix = memory.mix;
		state.angle = memory.angle;
		state.spin = (float) (time * 2 % 360);
		state.first = memory.first;
		state.second = memory.second;
		state.made = memory.made;

		FluidVariant shown = state.kind == Kind.BOTTLER ? in : state.kind == Kind.MELTER ? made : !made.isBlank() ? made : in.isBlank() ? other : in;
		if (shown.isBlank() && state.making && memory.first != 0) {
			shown = FluidVariant.of(net.minecraft.world.level.material.Fluids.WATER); // only its light is used
		}
		state.look = FluidShape.stirred(shown, level, machine.getBlockPos());
		items.updateForTopItem(state.item, view.item(), ItemDisplayContext.FIXED, level, null, 0);
		items.updateForTopItem(state.result, state.kind == Kind.BOTTLER ? view.result() : ItemStack.EMPTY, ItemDisplayContext.FIXED, level, null, 0);
	}

	private static float smooth(float x) {
		float t = Math.clamp(x, 0, 1);
		return t * t * (3 - 2 * t);
	}

	@Override
	public void submit(State state, PoseStack pose, SubmitNodeCollector out, CameraRenderState camera) {
		pose.pushPose();
		ScreenCanvas.face(pose, state.blockState.getValue(MachineBlock.FACING));
		switch (state.kind) {
			case MIXER -> mixer(state, pose, out);
			case MELTER -> melter(state, pose, out);
			case BOTTLER -> bottler(state, pose, out);
		}
		pose.popPose();
	}

	// ------------------------------------------------------------------ mixer

	private static void mixer(State state, PoseStack pose, SubmitNodeCollector out) {
		pose.pushPose();
		pose.translate(0.5f, 0, 0.5f);
		pose.mulPose(Axis.YP.rotationDegrees(-state.angle));
		pose.translate(-0.5f, 0, -0.5f);
		MovingParts.draw(MovingParts.PADDLE, pose, out, state.lightCoords);
		pose.popPose();
		FluidShape look = state.look;
		if (look == null || state.level < 0.01f) {
			return;
		}
		float turn = (float) Math.toRadians(state.angle);
		float mix = state.mix;
		int first = state.first;
		int second = state.second;
		int made = state.made;
		float top = (2 + 11 * state.level) * PX;
		out.submitCustomGeometry(pose, FluidShape.layer(), (at, buffer) -> look.grid(at, buffer, 2.05f * PX, 2.05f * PX, 1.2f * PX, 13.95f * PX, top, 13.95f * PX,
				(x, y, z) -> stirred(x - 0.5f, y, z - 0.5f, turn, mix, first, second, made)));
	}

	/** The colour at a place in the mixture: at first two halves, drawn out into arms as the paddle turns, then ever more alike. */
	private static int stirred(float x, float y, float z, float turn, float mix, int first, int second, int made) {
		float radius = (float) Math.sqrt(x * x + z * z);
		float side = (float) Math.sin(Math.atan2(z, x) + turn - radius * 9 * (0.3f + mix) + y * 5 * mix);
		float edge = 6 - 5.4f * mix; // a sharp border turns soft
		return FluidShape.blend(FluidShape.blend(first, second, Math.clamp(0.5f + side * edge, 0, 1)), made, smooth(mix));
	}

	// ------------------------------------------------------------------ melter

	private static void melter(State state, PoseStack pose, SubmitNodeCollector out) {
		FluidShape look = state.look;
		float top = (4.6f + 4.2f * state.level) * PX;
		if (look != null && state.level > 0.004f) {
			FluidShape tinted = look.tinted(state.made);
			out.submitCustomGeometry(pose, FluidShape.layer(), (at, buffer) -> tinted.box(at, buffer,
					new float[] {4.3f * PX, 4.6f * PX, 4.3f * PX, 11.7f * PX, top, 11.7f * PX}, FluidShape.ALL));
		}
		if (!state.item.isEmpty()) {
			float melted = state.making ? smooth(state.progress) : 0;
			float size = 0.42f * (1 - 0.85f * melted);
			item(state.item, state, pose, out, 11f * PX + (top + 0.4f * PX - 11f * PX) * melted, size, state.spin, 0);
		}
	}

	// ------------------------------------------------------------------ bottler

	private static void bottler(State state, PoseStack pose, SubmitNodeCollector out) {
		FluidShape look = state.look;
		float p = state.making ? state.progress : 0;
		if (look != null) {
			FluidShape tinted = look.tinted(state.first);
			float tray = 2.95f * PX;
			float nozzle = 8.4f * PX;
			// the stream: its head falls first, its tail last
			float head = nozzle - (nozzle - tray) * Math.min(1, p / 0.08f);
			float tail = nozzle - (nozzle - tray) * Math.clamp((p - POURED) / 0.08f, 0, 1);
			// the pool grows while it runs, then draws together into the item
			float grown = smooth(p / (POURED + 0.08f));
			float drawn = smooth((p - POURED - 0.08f) / (WHOLE - POURED - 0.08f));
			float pool = grown * (1 - drawn);
			float high = tray + (0.35f + 0.5f * grown + 1.5f * drawn) * PX;
			float level = state.level;
			out.submitCustomGeometry(pose, FluidShape.layer(), (at, buffer) -> {
				if (level > 0.01f) {
					tinted.box(at, buffer, new float[] {3.05f * PX, 10.6f * PX, 3.05f * PX, 12.95f * PX, (10.6f + 3.3f * level) * PX, 12.95f * PX}, FluidShape.ALL);
				}
				if (p > 0 && tail - head > 0.001f) {
					float thin = 0.55f * PX;
					tinted.box(at, buffer, new float[] {0.5f - thin, head, 0.5f - thin, 0.5f + thin, tail, 0.5f + thin}, FluidShape.ALL);
				}
				if (p > 0 && pool > 0.02f) {
					// three boxes across each other: nearly round
					for (float[] r : new float[][] {{4.3f, 2.6f}, {3.6f, 3.6f}, {2.6f, 4.3f}}) {
						float rx = r[0] * pool * PX;
						float rz = r[1] * pool * PX;
						tinted.box(at, buffer, new float[] {0.5f - rx, tray, 0.5f - rz, 0.5f + rx, high - r[0] * 0.002f * PX, 0.5f + rz}, FluidShape.ALL);
					}
				}
			});
			if (p > POURED && !state.result.isEmpty() && drawn > 0.02f) {
				item(state.result, state, pose, out, (3.4f + 1.6f * drawn) * PX, 0.46f * drawn, 0, LEANING);
				return;
			}
		}
		if (p == 0 && !state.item.isEmpty()) {
			item(state.item, state, pose, out, 5 * PX, 0.46f, 0, LEANING);
		}
	}

	private static void item(ItemStackRenderState item, State state, PoseStack pose, SubmitNodeCollector out, float y, float size, float turn, float tilt) {
		pose.pushPose();
		pose.translate(0.5f, y, 0.5f);
		pose.mulPose(Axis.YP.rotationDegrees(turn));
		pose.mulPose(Axis.XP.rotationDegrees(tilt));
		pose.scale(size, size, size);
		item.submit(pose, out, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
		pose.popPose();
	}
}
