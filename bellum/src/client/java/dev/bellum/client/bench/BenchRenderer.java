package dev.bellum.client.bench;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bellum.bench.Act;
import dev.bellum.bench.BenchEntity;
import dev.bellum.client.bench.Layout.Part;
import dev.bellum.client.bench.Layout.Place;
import dev.bellum.client.bench.Layout.Tool;
import dev.bellum.client.model.Geometry;
import dev.bellum.client.model.Models;
import dev.bellum.client.model.Movement;
import dev.bellum.gun.Dirt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Set;

/** The vice, the drill and all that lies on the bench. The parts are the same meshes as in the finished gun. */
final class BenchRenderer implements BlockEntityRenderer<BenchEntity, BenchRenderer.State> {
	private static final double FAR = 9;

	static final class State extends BlockEntityRenderState {
		BenchEntity bench;
		Act act;
		Motion motion;
		/** 0 when an act begins, 1 when all is at its new place. */
		float moved;
		boolean far;
		int light;
		boolean own;
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public int getViewDistance() {
		return 40;
	}

	@Override
	public void extractRenderState(BenchEntity bench, State state, float partialTick, Vec3 camera, @Nullable ModelFeatureRenderer.CrumblingOverlay crumbling) {
		BlockEntityRenderer.super.extractRenderState(bench, state, partialTick, camera, crumbling);
		BenchClient.seen(bench);
		state.bench = bench;
		state.act = bench.act();
		state.motion = BenchClient.motion(bench, partialTick);
		state.moved = (float) Mth.smoothstep(Mth.clamp((bench.ticks() + partialTick) / BenchClient.CHANGES, 0, 1));
		state.far = bench.getBlockPos().getCenter().distanceToSqr(camera) > FAR * FAR;
		state.light = LevelRenderer.getLightColor(bench.getLevel(), BenchClient.above(bench));
		state.own = Minecraft.getInstance().screen instanceof BenchScreen screen && screen.bench() == bench;
		Player worker = bench.worker();
		if (state.act != null && worker != null) {
			BenchClient.reaches(worker, bench, hand(state, true), hand(state, false));
		}
	}

	private static Vector3f hand(State state, boolean right) {
		Vector3f now = Layout.hand(state.act, state.motion, right);
		Act before = state.act.previous();
		return before == null || state.moved == 1 ? now : Layout.hand(before, Motion.of(before, 1), right).lerp(now, state.moved);
	}

	@Override
	public void submit(State state, PoseStack poses, SubmitNodeCollector collector, CameraRenderState camera) {
		poses.pushPose();
		BenchClient.enter(poses, state.bench);
		stands(state, poses, collector);
		tools(state, poses, collector);
		if (state.act != null && !state.far) {
			for (Part part : Part.values()) {
				if (part.seen(state.act) && (part != Part.MAGAZINE || !state.act.cleans() || state.bench.magazine())) {
					part(state, part, poses, collector);
				}
			}
			stock(state, poses, collector);
			var player = Minecraft.getInstance().player;
			if (state.own && player != null && !Minecraft.getInstance().gameRenderer.getMainCamera().isDetached()) {
				Vector3f eye = Layout.eye(state.act);
				Vector3f ahead = new Vector3f(Layout.focus(state.act)).sub(eye).normalize();
				Vector3f aside = new Vector3f(ahead).cross(0, 1, 0).normalize();
				Vector3f down = new Vector3f(ahead).cross(aside);
				for (boolean right : new boolean[] {true, false}) {
					Vector3f shoulder = new Vector3f(eye).add(new Vector3f(aside).mul(right ? 170 : -170)).add(new Vector3f(down).mul(430)).add(new Vector3f(ahead).mul(170));
					BenchArms.submit(poses, collector, player, right, hand(state, right), shoulder, state.light);
				}
			}
		}
		poses.popPose();
	}

	private static void stands(State state, PoseStack poses, SubmitNodeCollector collector) {
		Geometry model = Models.geometry(state.far ? "bench_far" : "bench");
		if (model == null) {
			return;
		}
		Movement.Pose pose = new Movement.Pose();
		float gap = 12;
		if (state.act != null) {
			Act before = state.act.previous();
			float from = before == null ? 12 : Layout.gap(before);
			float to = Layout.gap(state.act);
			// opens wide while something new comes, and closes on it
			gap = Mth.lerp(state.moved, from, to) + (from == to ? 0 : 16 * Mth.sin(state.moved * Mth.PI));
			if (state.act == Act.DRILL) {
				float turns = state.motion.angle() * 360;
				pose.at("crank").rotation().z = -turns;
				pose.at("bit").rotation().y = -3 * turns;
				pose.at("quill").position().y = 14 - 62 * state.motion.done();
			}
		}
		pose.at("jaw").position().z = gap - 12;
		pose.at("screw").rotation().z = -14 * gap;
		model.submit(poses, collector, pose, Set.of(), 0, state.light, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
	}

	private static void put(Geometry model, Place place, Movement.Pose pose, Set<String> shown, int dirt, State state, PoseStack poses, SubmitNodeCollector collector) {
		poses.pushPose();
		poses.translate(place.at().x, place.at().y, place.at().z);
		poses.mulPose(place.turn());
		model.submitOnly(poses, collector, pose, shown, dirt, state.light);
		poses.popPose();
	}

	private static void tools(State state, PoseStack poses, SubmitNodeCollector collector) {
		Geometry model = Models.geometry("bench_tools");
		if (model == null) {
			return;
		}
		Tool used = state.act == null ? null : Layout.tool(state.act);
		Act before = state.act == null ? null : state.act.previous();
		Tool last = before == null ? null : Layout.tool(before);
		for (Tool tool : Tool.values()) {
			if (state.far && tool != used) {
				continue;
			}
			Place now = tool == used ? Layout.held(state.act, state.motion) : Layout.rack(tool);
			Place then = tool == last ? Layout.held(before, Motion.of(before, 1)) : Layout.rack(tool);
			boolean moves = state.moved < 1 && (tool == used || tool == last);
			Place place = moves ? then.to(now, state.moved).moved(new Vector3f(0, 40 * Mth.sin(state.moved * Mth.PI), 0)) : now;
			Movement.Pose pose = new Movement.Pose();
			if (tool == Tool.WINDER) {
				if (tool == used) {
					pose.at("mandrel").rotation().x = -state.motion.angle() * 360;
				}
				put(model, place, pose, Set.of("winder", "mandrel"), 0, state, poses, collector);
				if (tool == used) {
					wire(state, place, poses, collector);
				}
			} else {
				put(model, place, pose, Set.of(tool.name().toLowerCase(java.util.Locale.ROOT)), 0, state, poses, collector);
			}
		}
	}

	/** What is wound already, and the wire from the hand to it. */
	private static void wire(State state, Place winder, PoseStack poses, SubmitNodeCollector collector) {
		Geometry pieces = Models.geometry("bench_pieces");
		if (pieces == null || state.moved < 1) {
			return;
		}
		int turns = Math.round(18 * state.motion.done());
		poses.pushPose();
		poses.translate(winder.at().x, winder.at().y, winder.at().z);
		poses.mulPose(new Quaternionf().rotationY(Mth.HALF_PI));
		coils(pieces, poses, collector, -44, 4.7f, turns, 0.9f, state.light);
		poses.popPose();
		Vector3f from = winder.of(-44 + 4.7f * turns, -5.5f, 3);
		Vector3f way = hand(state, false).sub(from);
		poses.pushPose();
		poses.translate(from.x, from.y, from.z);
		poses.mulPose(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), new Vector3f(way).normalize()));
		poses.scale(1, way.length() / 100, 1);
		pieces.submitOnly(poses, collector, new Movement.Pose(), Set.of("wire"), 0, state.light);
		poses.popPose();
	}

	/** Along z. */
	private static void coils(Geometry pieces, PoseStack poses, SubmitNodeCollector collector, float from, float apart, int many, float wide, int light) {
		for (int i = 0; i < many; i++) {
			poses.pushPose();
			poses.translate(0, 0, from + apart * i);
			poses.mulPose(new Quaternionf().rotationX(0.18f));
			poses.scale(wide, wide, 1);
			pieces.submitOnly(poses, collector, new Movement.Pose(), Set.of("coil"), 0, light);
			poses.popPose();
		}
	}

	private static void part(State state, Part part, PoseStack poses, SubmitNodeCollector collector) {
		Act act = state.act;
		boolean carried = Layout.carried(act).contains(part);
		Act before = act.previous();
		Place place = carried ? Layout.was(part, act) : Layout.place(part, act);
		if (carried) {
			place = place.moved(state.motion.carry());
		} else if (before != null && state.moved < 1) {
			Place was = Layout.place(part, before);
			if (!was.at().equals(place.at(), 0.1f)) {
				place = was.to(place, state.moved).moved(new Vector3f(0, 55 * Mth.sin(state.moved * Mth.PI), 0));
			}
		}
		float done = state.motion.done();
		if ((part == Part.FIRST_PIN || part == Part.SECOND_PIN)) {
			place = place.moved(new Vector3f(0, 16 * (1 - done) * state.moved, 0));
		}
		Geometry gun = Models.geometry("corvus");
		Geometry pieces = Models.geometry("bench_pieces");
		if (gun == null || pieces == null) {
			return;
		}
		Movement.Pose still = new Movement.Pose();
		int dirt = act.cleans() ? Dirt.grade(dirt(part, act, done, state.bench.dirt())) : 0;
		switch (part) {
			case BAR -> put(pieces, place, still, Set.of("bar"), 0, state, poses, collector);
			case BARREL -> put(gun, place, still, Set.of("barrel"), dirt, state, poses, collector);
			case SPRING -> {
				put(gun, place, still, Set.of("rod"), dirt, state, poses, collector);
				if (Layout.springSeen(act)) {
					poses.pushPose();
					poses.translate(place.at().x, place.at().y, place.at().z);
					poses.mulPose(place.turn());
					poses.translate(0, 14.5, 0);
					coils(pieces, poses, collector, -134, 4.7f, 18, 0.62f, state.light);
					poses.popPose();
				}
			}
			case SLIDE_BLOCK -> put(pieces, place, still, left("slide_block", 9, act == Act.FILE_SLIDE ? done : 0), 0, state, poses, collector);
			case OFFCUT -> put(pieces, place, still, Set.of("offcut"), 0, state, poses, collector);
			case SLIDE -> put(gun, place, still, Set.of("slide"), dirt, state, poses, collector);
			case FRAME_BLOCK -> put(pieces, place, still, left("frame_block", 9, done), 0, state, poses, collector);
			case FRAME -> put(gun, place, still, Set.of("frame", "safety"), dirt, state, poses, collector);
			case GRIP_BLOCK -> put(pieces, place, still, left("grip_block", 6, done), 0, state, poses, collector);
			case GRIPS -> {
				put(gun, place, still, Set.of("grips"), dirt, state, poses, collector);
				if (act == Act.FILE_GRIPS) {
					put(pieces, place, still, Set.of("grip_core"), 0, state, poses, collector);
				}
			}
			case TRIGGER -> put(gun, place, still, Set.of("trigger"), dirt, state, poses, collector);
			case HAMMER -> put(gun, place, still, Set.of("hammer"), dirt, state, poses, collector);
			case MAGAZINE -> put(gun, place, still, Set.of("magazine", "follower"), dirt, state, poses, collector);
			case FIRST_PIN, SECOND_PIN -> put(pieces, place, still, Set.of("pin"), 0, state, poses, collector);
		}
	}

	/** What is left on a part while the gun is cleaned. */
	private static int dirt(Part part, Act act, float done, int all) {
		Act brushed = switch (part) {
			case BARREL -> Act.BRUSH_BARREL;
			case SLIDE, SPRING -> Act.BRUSH_SLIDE;
			default -> Act.BRUSH_FRAME;
		};
		return act.compareTo(brushed) < 0 ? all : act == brushed ? Math.round(all * (1 - done)) : 0;
	}

	/** The slices of a rough block that are not filed off yet. */
	private static Set<String> left(String name, int many, float done) {
		Set<String> left = new HashSet<>();
		for (int i = Mth.floor(done * many + 0.01f); i < many; i++) {
			left.add(name + i);
		}
		return left;
	}

	private static void stock(State state, PoseStack poses, SubmitNodeCollector collector) {
		Geometry pieces = Models.geometry("bench_pieces");
		if (pieces == null) {
			return;
		}
		for (int i = 0; i < Layout.ingots(state.act); i++) {
			put(pieces, new Place(new Vector3f(470 + 54 * (i % 3), 12.2f * (i / 3), 60 + 2 * (i / 3)), new Quaternionf().rotationY(0.06f * (i % 4 - 1.5f))), new Movement.Pose(), Set.of("ingot"), 0, state, poses, collector);
		}
		for (int i = 0; i < Layout.planks(state.act); i++) {
			put(pieces, new Place(new Vector3f(617, 8.1f * i, 124 + 2 * i), new Quaternionf().rotationY(1.5f + 0.1f * i)), new Movement.Pose(), Set.of("plank"), 0, state, poses, collector);
		}
	}
}
