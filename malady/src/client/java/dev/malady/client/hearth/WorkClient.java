package dev.malady.client.hearth;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.client.animation.Reaching;
import dev.malady.client.herbs.MortarWork;
import dev.malady.hearth.ChopPayload;
import dev.malady.hearth.Felling;
import dev.malady.hearth.Work;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Work with the hands on the client: the axe, and how everyone who works moves. */
public final class WorkClient {
	private static final float BLEND_PER_TICK = 0.2f;

	/**
	 * How a player works.
	 *
	 * @param ticks  into the work
	 * @param weight against the normal pose, 0 to 1
	 * @param at     the block
	 * @param down   how far below the shoulders the place is that is worked at, in blocks
	 */
	public record Pose(Work.Kind kind, float ticks, float weight, float down, boolean right, BlockPos at, Vector3f hand, Vector3f other) {
		/** With the places of the hands in the model, for work at a mortar. */
		public Pose withHands(Vector3f hand, Vector3f other) {
			return new Pose(kind, ticks, weight, down, right, at, hand, other);
		}

		/** 0 to 1 when the hands are at the place, and back. */
		public float reach() {
			float at = kind.effect;
			return (float) Mth.smoothstep(Mth.clamp(ticks < at ? (ticks - 1) / (at - 2) : 1 - (ticks - at - 1) / (kind.ticks - at), 0, 1));
		}
	}

	public static final RenderStateDataKey<Pose> KEY = RenderStateDataKey.create(() -> "malady work");

	private static final class Blend {
		Work.Doing doing;
		float before;
		float now;
	}

	private static final Map<Player, Blend> BLENDS = new WeakHashMap<>();
	private static long askedAt;

	private WorkClient() {
	}

	static void register() {
		AttackBlockCallback.EVENT.register((player, level, hand, pos, side) -> {
			if (!level.isClientSide() || !Felling.chops(player, pos, side)) {
				return InteractionResult.PASS;
			}
			long now = level.getGameTime();
			if (Work.of(player) == null && now - askedAt > 3 && Minecraft.getInstance().hitResult instanceof BlockHitResult hit && hit.getBlockPos().equals(pos)) {
				askedAt = now;
				ClientPlayNetworking.send(new ChopPayload(pos, side, hit.getLocation().subtract(Vec3.atLowerCornerOf(pos))));
			}
			return InteractionResult.FAIL; // the block is not broken as others are
		});
	}

	static void tick(Minecraft client) {
		if (client.level == null) {
			return;
		}
		for (Player player : client.level.players()) {
			Work.Doing doing = Work.of(player);
			Blend blend = BLENDS.get(player);
			if (blend == null) {
				if (doing == null) {
					continue;
				}
				BLENDS.put(player, blend = new Blend());
			}
			if (doing != null) {
				blend.doing = doing;
			}
			blend.before = blend.now;
			blend.now = Mth.clamp(blend.now + (doing != null ? BLEND_PER_TICK : -BLEND_PER_TICK), 0, 1);
			if (doing == null && blend.before == 0) {
				BLENDS.remove(player);
			}
		}
	}

	/** A player's pose, or null for the normal one. */
	public static Pose pose(Player player, float partialTick) {
		Blend blend = BLENDS.get(player);
		if (blend == null) {
			return null;
		}
		float ticks = Mth.clamp(player.level().getGameTime() - blend.doing.since() + partialTick, 0, blend.doing.kind().ticks);
		float down = (float) (player.getY() + 1.4 - Vec3.atCenterOf(blend.doing.at()).y);
		return new Pose(blend.doing.kind(), ticks, (float) Mth.smoothstep(Mth.lerp(partialTick, blend.before, blend.now)), down, player.getMainArm() == HumanoidArm.RIGHT, blend.doing.at(), null, null);
	}

	/** Whether one kneels for it: not at something higher. */
	public static boolean kneels(Pose pose) {
		return pose.kind.kneels && pose.down > 0.3f;
	}

	/** How far the eyes go down, in blocks. */
	public static float eyes(Pose pose) {
		if (MortarWork.at(pose)) { // not so far that one no longer sees into the bowl
			return pose.weight * (kneels(pose) ? 0.38f : 0);
		}
		return pose.weight * (kneels(pose) ? 0.55f + 0.06f * pose.reach() : pose.kind == Work.Kind.SPLIT ? 0.22f * pose.reach() : 0.05f * pose.reach());
	}

	// ------------------------------------------------------------------ as others see it

	/** A moment of a swing: where the main arm points and where the handle, to the side of the main hand, up and ahead; how far the body is turned and bent. */
	private record Key(float tick, Vector3f arm, Vector3f handle, float turn, float bend) {
	}

	private static Key key(float tick, float x, float y, float z, float hx, float hy, float hz, float turn, float bend) {
		return new Key(tick, new Vector3f(x, y, z).normalize(), new Vector3f(hx, hy, hz).normalize(), turn, bend);
	}

	private static final Key[] CHOP = {
			key(0, -0.1f, -0.6f, 0.8f, 0.3f, 0.8f, 0.55f, 0.1f, 0.05f), key(6.2f, 0.6f, 0.05f, 0.6f, 0.45f, 0.8f, -0.55f, 0.75f, -0.05f),
			key(9, -0.35f, -0.35f, 0.9f, -0.9f, 0.2f, 0.1f, -0.45f, 0.22f), key(11.5f, -0.33f, -0.38f, 0.9f, -0.9f, 0.15f, 0.1f, -0.42f, 0.22f),
			key(18, -0.1f, -0.6f, 0.8f, 0.3f, 0.8f, 0.55f, 0.1f, 0.05f)};
	private static final Key[] SPLIT = {
			key(0, -0.25f, -0.6f, 0.8f, 0, 0.8f, 0.6f, 0, 0.05f), key(8, -0.25f, 0.95f, 0.2f, 0, 0.15f, -1, 0, -0.12f), key(12, -0.3f, -0.6f, 0.75f, 0, 0.3f, 0.95f, 0, 0.8f),
			key(15, -0.3f, -0.63f, 0.72f, 0, 0.25f, 0.95f, 0, 0.8f), key(22, -0.25f, -0.6f, 0.8f, 0, 0.8f, 0.6f, 0, 0.05f)};

	private static void swing(HumanoidModel<?> model, Pose pose, Key[] keys) {
		int i = 0;
		while (i < keys.length - 2 && pose.ticks > keys[i + 1].tick) {
			i++;
		}
		Key a = keys[i];
		Key b = keys[i + 1];
		float t = Mth.clamp((pose.ticks - a.tick) / (b.tick - a.tick), 0, 1);
		t = i == 1 ? t * t * (1.6f - 0.6f * t) : (float) Mth.smoothstep(t);
		int side = pose.right ? -1 : 1;
		float weight = pose.weight;
		ModelPart tool = pose.right ? model.rightArm : model.leftArm;
		ModelPart other = pose.right ? model.leftArm : model.rightArm;

		// The whole body swings: shoulders first, one foot ahead
		float turn = -side * Mth.lerp(t, a.turn, b.turn) * weight;
		float bend = Mth.lerp(t, a.bend, b.bend) * weight;
		model.body.yRot = turn;
		model.body.xRot = 0.5f * bend;
		for (ModelPart arm : new ModelPart[] {model.rightArm, model.leftArm}) {
			float out = arm == model.rightArm ? -1 : 1;
			arm.x = Mth.lerp(weight, arm.x, out * 5 * Mth.cos(turn));
			arm.z = Mth.lerp(weight, arm.z, -out * 5 * Mth.sin(turn));
			arm.y += 3.2f * bend;
		}
		model.body.y += 3.2f * bend;
		model.head.y += 4.2f * bend;
		model.rightLeg.z += 4 * bend;
		model.leftLeg.z += 4 * bend;
		tool.xRot *= 1 - weight;
		(pose.right ? model.rightLeg : model.leftLeg).xRot += 0.32f * weight;
		(pose.right ? model.leftLeg : model.rightLeg).xRot -= 0.32f * weight;

		// Slowly over in between, so that arm and handle go around together
		Vector3f way = new Vector3f(a.arm).lerp(b.arm, t).normalize();
		Vector3f handle = new Vector3f(a.handle).lerp(b.handle, t).normalize();
		way.set(side * way.x, -way.y, -way.z);
		handle.set(side * handle.x, -handle.y, -handle.z);
		Reaching.swing(tool, way, handle, weight);
		Vector3f grip = new Vector3f(way).mul(10).add(tool.x, tool.y, tool.z).add(new Vector3f(handle).mul(2.5f));
		Reaching.aim(other, grip, weight);
	}

	/** Moves the arms; for kneeling, the legs are bent already. Places are in pixels: +y down, -z ahead, the right arm at -x. */
	public static void apply(HumanoidModel<?> model, Pose pose) {
		int side = pose.right ? -1 : 1;
		var tool = pose.right ? model.rightArm : model.leftArm;
		var other = pose.right ? model.leftArm : model.rightArm;
		if (pose.hand != null) {
			model.head.xRot = Mth.lerp(0.7f * pose.weight, model.head.xRot, 0.6f); // looks into the mortar
			Reaching.aim(tool, pose.hand, pose.weight);
			Reaching.aim(other, pose.other, pose.weight);
			return;
		}
		Vector3f to;
		Vector3f and;
		if (pose.kind == Work.Kind.CHOP || pose.kind == Work.Kind.SPLIT) {
			swing(model, pose, pose.kind == Work.Kind.CHOP ? CHOP : SPLIT);
			return;
		}
		float reach = pose.reach();
		float low = kneels(pose) ? 19.5f : Mth.clamp(2 + 16 * pose.down, -4, 12);
		to = new Vector3f(side * 3, kneels(pose) ? 14 : 6, -8).lerp(new Vector3f(side * 2, low, -13), reach);
		and = new Vector3f(-side * 3, kneels(pose) ? 15 : 7, -8).lerp(new Vector3f(-side * 3, low, -12), reach);
		if (pose.kind == Work.Kind.DRILL) { // rolls the stick between the palms
			float roll = 1.6f * Mth.sin(pose.ticks * 1.5f);
			float lower = 2 * (pose.ticks / 20 % 1);
			to.set(side * 0.8f, low - 3 + lower, -11.5f + roll);
			and.set(-side * 0.8f, low - 3 + lower, -11.5f - roll);
			Vector3f way = new Vector3f(to).sub(tool.x, tool.y, tool.z);
			Reaching.swing(tool, way, new Vector3f(0, 1, -0.1f), pose.weight); // the stick points down
			Reaching.aim(other, and, pose.weight);
			return;
		} else if (pose.kind == Work.Kind.MASON) {
			float tap = Math.max(0, Mth.sin((pose.ticks - 3) / 9 * Mth.TWO_PI));
			to.set(side * (2 + 1.5f * Mth.sin(pose.ticks / 18 * Mth.TWO_PI)), low, -9.5f - 3.5f * tap);
			and.set(-side * 3.5f, low, -11.5f);
		} else if (pose.kind == Work.Kind.DRESS) {
			float beat = pose.ticks % 16;
			float cut = beat < 4 ? 0 : beat < 12 ? (float) Mth.smoothstep((beat - 4) / 8) : 1 - (float) Mth.smoothstep((beat - 12) / 4);
			to.set(side * (2.5f + 1.5f * Mth.sin((int) (pose.ticks / 16) * 2.1f)), low - 1.5f * (beat >= 12 ? Mth.sin((beat - 12) / 4 * Mth.PI) : 0), -13 + 5.5f * cut);
			and.set(-side * 3, low - 1 - cut, -12 + cut);
		} else if (pose.kind == Work.Kind.TEND || pose.kind == Work.Kind.CARE) {
			float there = (float) Mth.smoothstep(Mth.clamp(pose.ticks / 8, 0, 1));
			to.set(side * (1.5f + Mth.sin(pose.ticks * 0.11f)), Mth.lerp(there, 14, low - 3 + 0.7f * Mth.sin(pose.ticks * 0.35f)), -8 - 4.5f * there);
			and.set(-side * 3.5f, Mth.lerp(there, 14, low - 3), -8 - 3.5f * there);
		} else if (pose.kind == Work.Kind.STRIKE) { // hits at 5, 11 and 17
			float beat = (pose.ticks + 1) % 6;
			float hit = pose.ticks > 18 ? 0 : beat < 4 ? 1 - beat / 4 : (beat - 4) / 2;
			to.set(side * (3 - 2 * hit), low - 5 + 3.5f * hit, -11);
			and.set(-side * 1.5f, low - 1, -11.5f);
		}
		Reaching.aim(tool, to, pose.weight);
		Reaching.aim(other, and, pose.weight);
	}

	// ------------------------------------------------------------------ first person

	/** Draws one's own hands at work, and what they hold. */
	public static void inView(PoseStack poses, Pose pose, ItemStack stack, BiConsumer<HumanoidArm, PoseStack> arm, Consumer<PoseStack> item) {
		if (MortarWork.at(pose)) {
			MortarWork.inView(poses, pose, stack, arm, item);
			return;
		}
		FirstPersonWork.Scene scene = FirstPersonWork.scene(pose, stack);
		for (boolean main : new boolean[] {true, false}) {
			poses.pushPose();
			FirstPersonWork.place(poses, main ? scene.main() : scene.other(), main, pose.right);
			arm.accept(main == pose.right ? HumanoidArm.RIGHT : HumanoidArm.LEFT, poses);
			poses.popPose();
		}
		if (scene.item() != null && !stack.isEmpty()) {
			poses.pushPose();
			FirstPersonWork.place(poses, scene.item(), pose.right, stack);
			item.accept(poses);
			poses.popPose();
		}
	}
}
