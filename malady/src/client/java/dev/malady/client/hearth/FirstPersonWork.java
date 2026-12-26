package dev.malady.client.hearth;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.client.animation.FirstPersonArm;
import dev.malady.hearth.SplitLog;
import dev.malady.hearth.Work;
import net.minecraft.util.Mth;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.SlabBlock;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One's own two hands at work, and what they hold. In view space, in blocks from the eye: x to the side of the main hand, y up, -z ahead.
 * A tool is held where its handle ends; the other hand slides along the handle as one does with an axe.
 */
final class FirstPersonWork {
	/** An axis system of an item: where its handle points to, and its edge. */
	private record Shape(Vector3f along, Vector3f edge) {
		/** Drawn from the lower left to the upper right, with the edge to the upper left. */
		static final Shape TOOL = new Shape(new Vector3f(1, 1, 0).normalize(), new Vector3f(-1, 1, 0).normalize());
		static final Shape LOG = new Shape(new Vector3f(1, 0, 0), new Vector3f(0, 1, 0));
		static final Shape FLAT = new Shape(new Vector3f(0, 1, 0), new Vector3f(-1, 0, 0));

		private static Matrix3f axes(Vector3f along, Vector3f edge) {
			Vector3f u = new Vector3f(along).normalize();
			Vector3f e = new Vector3f(edge).sub(new Vector3f(u).mul(u.dot(edge))).normalize();
			return new Matrix3f(u, e, new Vector3f(u).cross(e));
		}

		/** The turn that brings it to these directions. */
		Quaternionf to(Vector3f toAlong, Vector3f toEdge) {
			return axes(toAlong, toEdge).mul(axes(along, edge).transpose()).getNormalizedRotation(new Quaternionf());
		}
	}

	/** One moment of a swing: the end of the handle, where the handle points, where the edge points, and how far up the main hand is, 0 to 1. */
	private record Key(float tick, Vector3f end, Vector3f along, Vector3f edge, float slide) {
		static Key of(float tick, float x, float y, float z, float ux, float uy, float uz, float ex, float ey, float ez, float slide) {
			return new Key(tick, new Vector3f(x, y, z), new Vector3f(ux, uy, uz).normalize(), new Vector3f(ex, ey, ez).normalize(), slide);
		}
	}

	/** Drawn back over the shoulder, across into the trunk with the whole weight, stuck for a moment, and torn out again. */
	private static final Key[] CHOP = {
			Key.of(0, 0.2f, -0.6f, -0.72f, 0.35f, 0.85f, -0.4f, -0.45f, 0, -0.9f, 0.4f),
			Key.of(6.2f, 0.26f, -0.36f, -0.66f, 0.8f, 0.6f, 0.12f, -0.25f, 0.3f, -0.95f, 0.62f),
			Key.of(9, 0.52f, -0.42f, -0.86f, -0.72f, 0.36f, -0.6f, -0.5f, -0.2f, -0.85f, 0.2f),
			Key.of(11.5f, 0.53f, -0.43f, -0.86f, -0.7f, 0.33f, -0.62f, -0.5f, -0.24f, -0.85f, 0.2f),
			Key.of(13.5f, 0.56f, -0.44f, -0.7f, -0.55f, 0.55f, -0.62f, -0.55f, -0.1f, -0.85f, 0.3f),
			Key.of(18, 0.2f, -0.6f, -0.72f, 0.35f, 0.85f, -0.4f, -0.45f, 0, -0.9f, 0.4f)};
	/** Up beside the head, so that one still sees the log, and straight down. */
	private static final Key[] SPLIT = {
			Key.of(0, 0.08f, -0.6f, -0.72f, 0.1f, 0.88f, -0.45f, 0, -0.4f, -0.9f, 0.4f),
			Key.of(8, 0.4f, -0.2f, -0.74f, 0.12f, 0.93f, 0.3f, -0.1f, 0.3f, -0.95f, 0.45f),
			Key.of(12, 0.04f, -0.5f, -0.82f, -0.02f, 0.38f, -0.92f, 0, -0.92f, -0.38f, 0.15f),
			Key.of(15, 0.04f, -0.52f, -0.82f, -0.02f, 0.35f, -0.93f, 0, -0.92f, -0.38f, 0.15f),
			Key.of(18, 0.06f, -0.5f, -0.74f, 0.04f, 0.65f, -0.72f, 0, -0.7f, -0.7f, 0.3f),
			Key.of(22, 0.08f, -0.6f, -0.72f, 0.1f, 0.88f, -0.45f, 0, -0.4f, -0.9f, 0.4f)};
	private static final float AXE = 0.9f;
	/** From the middle of a tool to the end of its handle, of its size. */
	private static final float HANDLE = 0.5f;

	/** A hand and where its arm comes from. */
	record Hand(Vector3f at, Quaternionf turn) {
	}

	/** The middle of the item, how it is turned, how large it is; null for nothing. */
	record Item(Vector3f at, Quaternionf turn, float size) {
	}

	record Scene(Hand main, Hand other, Item item) {
	}

	private FirstPersonWork() {
	}

	private static float smooth(float t) {
		return (float) Mth.smoothstep(Mth.clamp(t, 0, 1));
	}

	private static Vector3f mix(Vector3f a, Vector3f b, float t) {
		return new Vector3f(a).lerp(b, t);
	}

	private static Hand hand(float x, float y, float z, boolean main) {
		return hand(new Vector3f(x, y, z), main);
	}

	private static Hand hand(Vector3f at, boolean main) {
		return hand(at, main, 0.5f);
	}

	/** An arm reaches from its shoulder, below the view and so far to the side. */
	private static Hand hand(Vector3f at, boolean main, float shoulder) {
		Vector3f way = new Vector3f(at).sub(main ? shoulder : -shoulder, -1.05f, 0.1f);
		float side = main ? 1 : -1; // turned as if it was the main one, and mirrored when it is drawn
		return new Hand(at, FirstPersonArm.turn(side * way.x, way.y, way.z, 45));
	}

	static Scene scene(WorkClient.Pose pose, ItemStack stack) {
		Scene scene = switch (pose.kind()) {
			case CHOP -> swing(CHOP, pose.ticks());
			case SPLIT -> swing(SPLIT, pose.ticks());
			case LAY -> lay(pose.ticks(), pose.kind(), false);
			case TAKE -> lay(pose.ticks(), pose.kind(), true);
			case FIT -> fit(pose.ticks(), pose.kind(), stack);
			case DRILL -> drill(pose.ticks());
			case MASON -> mason(pose.ticks());
			case STRIKE -> strike(pose.ticks());
			case DRESS -> dress(pose.ticks());
			case TEND, CARE -> tend(pose.ticks());
			case PUT, GRIND, SCOOP -> throw new IllegalArgumentException("the hands are at a mortar"); // see MortarWork
		};
		return blend(scene, pose.weight(), stack);
	}

	// ------------------------------------------------------------------ the kinds of work

	private static Scene swing(Key[] keys, float tick) {
		int i = 0;
		while (i < keys.length - 2 && tick > keys[i + 1].tick) {
			i++;
		}
		Key a = keys[i];
		Key b = keys[i + 1];
		float t = Mth.clamp((tick - a.tick) / (b.tick - a.tick), 0, 1);
		t = i == 1 ? t * t * (1.6f - 0.6f * t) : smooth(t); // the blow gets faster until it hits
		Quaternionf turn = Shape.TOOL.to(a.along, a.edge).slerp(Shape.TOOL.to(b.along, b.edge), t);
		Vector3f along = turn.transform(new Vector3f(Shape.TOOL.along));
		Vector3f end = mix(a.end, b.end, t);
		if (i == 2) { // the handle shivers
			float shiver = 0.012f * Mth.sin((tick - a.tick) * 5) * (float) Math.exp(-(tick - a.tick) * 1.2);
			end.add(shiver, -shiver, 0);
		}
		float slide = Mth.lerp(t, a.slide, b.slide);
		Vector3f middle = new Vector3f(along).mul(HANDLE * AXE).add(end);
		return new Scene(hand(new Vector3f(along).mul(0.16f + 0.5f * slide).add(end), true, 0.75f), hand(new Vector3f(along).mul(0.05f).add(end), false, 0.1f), new Item(middle, turn, AXE));
	}

	/** Both hands under a log, down to its place; or with nothing there, and back with something. */
	private static Scene lay(float tick, Work.Kind kind, boolean takes) {
		float reach = smooth(tick < kind.effect ? tick / (kind.effect - 1) : 1 - (tick - kind.effect - 1) / (kind.ticks - kind.effect - 1));
		boolean holds = takes ? tick >= kind.effect + 1 : tick <= kind.effect;
		Vector3f at = mix(new Vector3f(0.02f, -0.46f, -0.72f), new Vector3f(0, -0.27f, -1.2f), reach);
		float apart = holds ? 0.25f : 0.25f + 0.07f * smooth(Math.abs(tick - kind.effect) / 3);
		float tilt = 0.12f * (1 - reach);
		Item item = holds ? new Item(at, Shape.LOG.to(new Vector3f(1, tilt, 0.15f * (1 - reach)), new Vector3f(0, 1, 0.35f)), 0.76f) : null;
		return new Scene(hand(at.x + apart, at.y - 0.06f + apart * tilt, at.z + 0.06f, true), hand(at.x - apart, at.y - 0.06f - apart * tilt, at.z + 0.06f, false), item);
	}

	private static Scene fit(float tick, Work.Kind kind, ItemStack stack) {
		float reach = smooth(tick < kind.effect ? tick / (kind.effect - 1) : 1 - (tick - kind.effect - 1) / (kind.ticks - kind.effect - 1));
		Vector3f at = mix(new Vector3f(0.02f, -0.42f, -0.7f), new Vector3f(0, -0.12f, -1.15f), reach);
		if (tick > kind.effect - 3 && tick < kind.effect) { // pressed home
			at.z += 0.05f * Mth.sin((tick - kind.effect + 3) / 3 * Mth.PI);
		}
		boolean slab = stack.getItem() instanceof BlockItem block && block.getBlock() instanceof SlabBlock;
		Item item = tick <= kind.effect ? new Item(at, Shape.FLAT.to(new Vector3f(0, 1, 0.25f * (1 - reach)), new Vector3f(-1, 0, 0.1f)), slab ? 0.45f : 0.6f) : null;
		float apart = tick <= kind.effect ? 0.25f : 0.3f;
		return new Scene(hand(at.x + apart, at.y - 0.08f, at.z + 0.05f, true), hand(at.x - apart, at.y - 0.08f, at.z + 0.05f, false), item);
	}

	/** The palms roll the stick, press it down on the way, and start again at its top. */
	private static Scene drill(float tick) {
		float roll = Mth.sin(tick * 1.5f);
		float round = tick / 20 % 1;
		float down = round < 0.85f ? round / 0.85f : 1 - smooth((round - 0.85f) / 0.15f);
		float press = 0.01f * Mth.sin(tick * 3);
		Vector3f foot = new Vector3f(0, -0.36f + press, -1.16f);
		Vector3f up = new Vector3f(0, 0.93f, 0.36f).normalize();
		Vector3f middle = new Vector3f(up).mul(0.38f).add(foot);
		Vector3f palms = new Vector3f(up).mul(0.6f - 0.3f * down).add(foot);
		Quaternionf turn = new Quaternionf().rotateAxis(roll * 1.7f, up).mul(Shape.TOOL.to(new Vector3f(up).negate(), new Vector3f(1, 0, 0)));
		return new Scene(hand(palms.x + 0.085f, palms.y, palms.z + 0.07f * roll, true), hand(palms.x - 0.085f, palms.y, palms.z - 0.07f * roll, false), new Item(middle, turn, 0.78f));
	}

	/** The point of the trowel into the joint, and a stroke to the side; the other hand holds against the stone. */
	private static Scene mason(float tick) {
		float beat = (tick + 4) % 9; // it hits at 9, as it is heard
		float hit = beat < 6 ? 0 : beat < 9 ? (beat - 6) / 3 : 0;
		float back = beat < 3 ? 1 - smooth(beat / 3) : 0;
		float in = Math.max(hit * hit, back);
		float stroke = Mth.sin(tick / 18 * Mth.TWO_PI);
		Vector3f end = new Vector3f(0.3f - 0.06f * in + 0.1f * stroke, -0.36f + 0.05f * Mth.cos(tick / 9 * Mth.TWO_PI) * (1 - in), -0.74f - 0.24f * in);
		Vector3f along = new Vector3f(-0.42f - 0.12f * stroke, 0.3f, -0.86f).normalize();
		Quaternionf turn = Shape.TOOL.to(along, new Vector3f(-0.9f, 0.1f + 0.35f * stroke, 0.35f));
		return new Scene(hand(new Vector3f(along).mul(0.12f).add(end), true), hand(-0.27f, -0.3f - 0.02f * in, -1.05f, false), new Item(new Vector3f(along).mul(HANDLE * 0.68f).add(end), turn, 0.68f));
	}

	/** Long cuts towards oneself, heard from 4 ticks into each, while the other hand holds the hide up. */
	private static Scene dress(float tick) {
		float beat = tick % 16;
		float cut = beat < 4 ? 0 : beat < 12 ? smooth((beat - 4) / 8) : 1 - smooth((beat - 12) / 4);
		float lifted = beat >= 12 ? Mth.sin((beat - 12) / 4 * Mth.PI) : 0;
		float aside = 0.09f * Mth.sin((int) (tick / 16) * 2.1f); // each a bit beside the last one
		Vector3f end = new Vector3f(0.3f + aside + 0.05f * cut, -0.27f - 0.04f * cut + 0.07f * lifted, -0.95f + 0.2f * cut);
		Vector3f along = new Vector3f(-0.72f, -0.06f + 0.3f * lifted, -0.55f).normalize();
		Quaternionf turn = Shape.TOOL.to(along, new Vector3f(0.05f, -0.95f, 0.3f));
		return new Scene(hand(new Vector3f(along).mul(0.1f).add(end), true), hand(-0.27f + 0.4f * aside, -0.27f + 0.05f * cut, -1.05f + 0.06f * cut, false),
				new Item(new Vector3f(along).mul(HANDLE * 0.62f).add(end), turn, 0.62f));
	}

	/** Something is pressed into the fur with small pushes, while the other hand holds the animal. */
	private static Scene tend(float tick) {
		float there = smooth(tick / 8);
		float push = 0.5f + 0.5f * Mth.sin(tick * 0.35f);
		float round = Mth.sin(tick * 0.11f);
		Vector3f at = mix(new Vector3f(0.2f, -0.45f, -0.7f), new Vector3f(0.06f + 0.06f * round, -0.24f - 0.03f * push, -0.98f - 0.05f * push), there);
		Quaternionf turn = Shape.TOOL.to(new Vector3f(-0.35f, 0.75f, -0.55f).normalize(), new Vector3f(-0.8f, 0, 0.5f));
		return new Scene(hand(at.x + 0.09f, at.y - 0.07f, at.z + 0.06f, true), hand(-0.27f, -0.27f + 0.01f * round, -1.02f, false), new Item(at, turn, 0.46f));
	}

	/** Three strikes past the other hand, down into the wood. */
	private static Scene strike(float tick) {
		float beat = (tick + 1) % 6; // hits at 5, 11 and 17
		float hit = tick > 18 ? 0 : beat < 4 ? 1 - smooth(beat / 4) : (beat - 4) / 2;
		Vector3f at = new Vector3f(0.12f - 0.1f * hit, -0.16f - 0.2f * hit, -0.92f - 0.14f * hit);
		Quaternionf turn = Shape.FLAT.to(new Vector3f(-0.25f - 0.3f * hit, 1, -0.2f - 0.5f * hit), new Vector3f(-1, -0.1f, 0.2f));
		return new Scene(hand(at.x + 0.08f, at.y - 0.1f, at.z + 0.04f, true), hand(-0.12f, -0.38f, -1.04f, false), new Item(at, turn, 0.42f));
	}

	// ------------------------------------------------------------------ into it and out again

	/** From where Minecraft holds the item, and the arms from below. */
	private static Scene blend(Scene scene, float weight, ItemStack stack) {
		if (weight >= 1) {
			return scene;
		}
		Hand main = stack.isEmpty() ? new Hand(mix(FirstPersonArm.HAND, scene.main.at, weight), new Quaternionf().slerp(scene.main.turn, weight)) : below(scene.main, weight);
		Item item = scene.item;
		if (item != null && !stack.isEmpty()) {
			boolean log = stack.getItem() instanceof SplitLog;
			boolean block = stack.getItem() instanceof BlockItem it && it.getBlock() instanceof SlabBlock;
			Vector3f at = new Vector3f(0.56f, -0.52f, -0.72f).add(log ? new Vector3f(1, 2.5f, 0).div(16) : block ? new Vector3f() : new Vector3f(1.13f, 3.2f, 1.13f).div(16));
			Quaternionf turn = log ? degrees(5, 60, 0) : block ? degrees(0, 45, 0) : degrees(0, -90, 25);
			item = new Item(mix(at, item.at, weight), turn.slerp(item.turn, weight), Mth.lerp(weight, log ? 0.62f : block ? 0.4f : 0.68f, item.size));
		}
		return new Scene(main, below(scene.other, weight), item);
	}

	private static Quaternionf degrees(float x, float y, float z) {
		return new Quaternionf().rotationXYZ(x * Mth.DEG_TO_RAD, y * Mth.DEG_TO_RAD, z * Mth.DEG_TO_RAD);
	}

	private static Hand below(Hand hand, float weight) {
		return new Hand(new Vector3f(hand.at).add(0, -0.7f * (1 - weight), 0.1f * (1 - weight)), hand.turn);
	}

	/** Places the arm that Minecraft is about to draw. */
	static void place(PoseStack poses, Hand hand, boolean main, boolean rightHanded) {
		float side = main ? 1 : -1;
		FirstPersonArm.place(poses, new Vector3f(side * hand.at.x, hand.at.y, hand.at.z), hand.turn, main == rightHanded);
	}

	/** Places the item, of which Minecraft draws the middle here. */
	static void place(PoseStack poses, Item item, boolean rightHanded, ItemStack stack) {
		Quaternionf turn = item.turn;
		if (!rightHanded) { // seen in a mirror, with an item that is not mirrored itself
			Shape shape = stack.getItem() instanceof SplitLog ? Shape.LOG : Shape.TOOL;
			Vector3f along = turn.transform(new Vector3f(shape.along)).mul(-1, 1, 1);
			Vector3f edge = turn.transform(new Vector3f(shape.edge)).mul(-1, 1, 1);
			turn = shape.to(along, edge);
		}
		poses.translate(rightHanded ? item.at.x : -item.at.x, item.at.y, item.at.z);
		poses.mulPose(turn);
		poses.scale(item.size, item.size, item.size);
	}
}
