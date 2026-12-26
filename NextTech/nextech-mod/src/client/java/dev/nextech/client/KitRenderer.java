package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Draws what is not part of the world of a machine: turning parts, parts sliding in, and the outline of the next part. */
final class KitRenderer implements BlockEntityRenderer<MachineKitBlockEntity, KitRenderer.State> {
	/** How near a player must be to see where the next piece goes. */
	private static final double HINT = 10;

	/** From where on small things are left out, blocks. */
	private static final double FAR = 20;

	/** What is remembered of a machine from one picture to the next. */
	private static final class Memory {
		private double time = Double.NaN;
		private double turned;
		private float speed;
	}

	private record Turning(BuildPlan.Moving part, Vec3 away, double seconds) {
	}

	private record Sliding(BuildPlan.Model part, Vec3 away) {
	}

	/** What to draw. */
	static final class State extends BlockEntityRenderState {
		private Direction facing = Direction.NORTH;
		private final List<Turning> turning = new ArrayList<>();
		private final List<Sliding> sliding = new ArrayList<>();
		private BuildPlan.@Nullable Part hint;
		private boolean ready;
		private float glow;
		private double time;
		private final List<SpotRenderer.View> spots = new ArrayList<>();
		private boolean far;
	}

	KitRenderer(BlockEntityRendererProvider.Context context) {
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	/** Also when the control block itself is out of sight: the rest of the machine may not be. */
	@Override
	public boolean shouldRenderOffScreen() {
		return true;
	}

	@Override
	public int getViewDistance() {
		return MovingParts.VIEW_DISTANCE;
	}

	@Override
	public void extractRenderState(MachineKitBlockEntity machine, State state, float partial, Vec3 camera, ModelFeatureRenderer.@Nullable CrumblingOverlay breaking) {
		BlockEntityRenderer.super.extractRenderState(machine, state, partial, camera, breaking);
		state.turning.clear();
		state.sliding.clear();
		state.hint = null;
		state.spots.clear();
		if (machine.getLevel() == null) {
			return;
		}
		state.facing = machine.facing();
		state.far = camera.distanceToSqr(Vec3.atCenterOf(machine.getBlockPos())) > FAR * FAR;
		double time = machine.getLevel().getGameTime() + (double) partial;
		Memory memory = machine.drawn instanceof Memory m ? m : new Memory();
		machine.drawn = memory;
		float ticks = Double.isNaN(memory.time) ? 0 : (float) Math.clamp(time - memory.time, 0, 5);
		memory.time = time;
		float speed = machine.shownSpeed() / 100f;
		memory.speed += (speed - memory.speed) * Math.min(1, ticks * 0.06f); // it runs up and runs down
		if (speed == 0 && memory.speed < 0.01f) {
			memory.speed = 0;
		}
		memory.turned += memory.speed * ticks / 20;
		machine.plan().moving().forEach(m -> state.turning.add(new Turning(m, Vec3.ZERO, memory.turned)));
		for (BuildPlan.Step step : machine.plan().steps()) {
			BuildPlan.Part part = machine.part(step.id()).orElse(null);
			if (part == null) {
				continue;
			}
			Long since = machine.arriving().get(step.id());
			float way = since == null ? 0 : (float) Math.clamp(1 - (time - since) / MachineKitBlockEntity.SLIDE_TICKS, 0, 1);
			Vec3 away = way == 0 ? Vec3.ZERO : step.from().scale(way * way * (3 - 2 * way));
			for (BuildPlan.Moving moving : part.moving()) {
				state.turning.add(new Turning(moving, away, machine.movement(step.id(), memory.turned, partial)));
			}
			if (since != null) {
				part.models().forEach(m -> state.sliding.add(new Sliding(m, away)));
			}
		}
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null || machine.finished() || player.distanceToSqr(machine.middle()) > HINT * HINT) {
			return;
		}
		state.time = time;
		BuildPlan.Step loose = machine.loose().orElse(null);
		if (loose != null) {
			if (HandWork.arrived(machine, loose.id())) {
				state.spots.addAll(SpotRenderer.extract(machine, loose, partial));
			}
			return;
		}
		boolean aimed = BuildHud.machine() == machine && BuildHud.part() != null;
		state.hint = aimed ? BuildHud.part() : machine.nextStep().map(s -> s.parts().getFirst()).orElse(null);
		state.ready = aimed && BuildHud.ready();
		state.glow = (aimed ? 0.45f : 0.25f) + 0.15f * (float) Math.sin(time * 0.2);
	}

	@Override
	public void submit(State state, PoseStack pose, SubmitNodeCollector out, CameraRenderState camera) {
		if (state.turning.isEmpty() && state.sliding.isEmpty() && state.hint == null && state.spots.isEmpty()) {
			return;
		}
		pose.pushPose();
		ScreenCanvas.face(pose, state.facing);
		for (Turning part : state.turning) {
			pose.pushPose();
			KitModels.move(pose, part.away());
			KitModels.turn(pose, part.part(), part.seconds());
			KitModels.move(pose, part.part().at());
			KitModels.draw(part.part().model(), state.far, pose, out, state.lightCoords);
			pose.popPose();
		}
		for (Sliding part : state.sliding) {
			pose.pushPose();
			KitModels.move(pose, part.part().at().add(part.away()));
			KitModels.draw(part.part().model(), pose, out, state.lightCoords);
			pose.popPose();
		}
		if (state.hint != null) {
			state.hint.models().forEach(m -> hint(m.model(), m.at(), state, pose, out));
			state.hint.moving().forEach(m -> hint(m.model(), m.at(), state, pose, out)); // it stands still
		}
		state.spots.forEach(s -> SpotRenderer.draw(s, state.time, pose, out, state.lightCoords));
		pose.popPose();
	}

	/** The outline of the next piece: blue if the player carries all it takes, else pale orange. */
	private static void hint(net.minecraft.resources.ResourceLocation model, Vec3 at, State state, PoseStack pose, SubmitNodeCollector out) {
		pose.pushPose();
		KitModels.move(pose, at);
		KitModels.ghost(model, pose, out, state.ready ? 0.55f : 1, state.ready ? 0.95f : 0.75f, state.ready ? 1 : 0.5f, state.glow);
		pose.popPose();
	}

	/** A moving part, at rest. */
	static void ghost(BuildPlan.Moving part, float glow, PoseStack pose, SubmitNodeCollector out) {
		pose.pushPose();
		KitModels.turn(pose, part, 0);
		ghost(part.model(), part.at(), glow, pose, out);
		pose.popPose();
	}

	static void ghost(net.minecraft.resources.ResourceLocation model, Vec3 at, float glow, PoseStack pose, SubmitNodeCollector out) {
		pose.pushPose();
		KitModels.move(pose, at);
		KitModels.ghost(model, pose, out, 0.55f, 0.95f, 1, glow);
		pose.popPose();
	}
}
