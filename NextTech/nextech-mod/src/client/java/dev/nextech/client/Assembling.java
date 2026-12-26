package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.nextech.mod.api.machine.Fastening;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.content.kit.Assembly;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.HumanoidArm;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Players who build a machine ({@link Assembly}), as they and others see it: they turn to the place, kneel if it is low, push the part in with both
 * hands, and then one hand works with a tool while the other holds the part.
 */
public final class Assembling {
	/** Ticks from one posture to another. */
	private static final float BLEND = 5;
	private static final ResourceLocation WRENCH = ResourceLocation.fromNamespaceAndPath("nextech", "machine_part/wrench");
	private static final ResourceLocation HAMMER = ResourceLocation.fromNamespaceAndPath("nextech", "machine_part/hammer");
	private static final ResourceLocation TORCH = ResourceLocation.fromNamespaceAndPath("nextech", "machine_part/torch");

	/** What was last seen of somebody's work, so that they do not jump from one posture to another. */
	private static final class Track {
		private Assembly.Work work;
		private double time = Double.NaN;
		private float weight;
	}

	/**
	 * How somebody works now.
	 *
	 * @param kind   what they do once the part is in
	 * @param weight 0 (not at all) to 1
	 * @param ticks  since they began
	 * @param right  whether the right hand holds the tool
	 * @param target where the hands go, in the model's pixels, the body turned towards it
	 * @param kneel  how far they kneel, 0 to 1
	 */
	public record Pose(Fastening kind, float weight, float ticks, boolean right, Vector3f target, float kneel) {
		boolean pushes() {
			return kind == Fastening.NONE;
		}
	}

	/** With what is drawn of a player: how they work, or {@code null}. */
	public static final RenderStateDataKey<Pose> POSE = RenderStateDataKey.create(() -> "nextech:assembling");
	private static final Map<Avatar, Track> TRACKS = new WeakHashMap<>();

	private Assembling() {
	}

	// ------------------------------------------------------------------ postures

	private static @Nullable Track track(Avatar avatar, float partial) {
		Assembly.Work work = avatar.getAttached(Assembly.WORK);
		Track track = TRACKS.get(avatar);
		if (work == null && track == null) {
			return null;
		}
		if (track == null) {
			track = new Track();
			TRACKS.put(avatar, track);
		}
		if (work != null) {
			track.work = work;
		}
		double now = avatar.level().getGameTime() + (double) partial;
		float ticks = Double.isNaN(track.time) ? 0 : (float) Math.clamp(now - track.time, 0, BLEND);
		track.time = now;
		track.weight = Math.clamp(track.weight + (work == null ? -ticks : ticks) / BLEND, 0, 1);
		if (work == null && track.weight == 0) {
			TRACKS.remove(avatar);
			return null;
		}
		return track;
	}

	private static float smooth(float x) {
		return x * x * (3 - 2 * x);
	}

	/** Notes how somebody works with what is drawn of them, and turns them to it. */
	public static void extract(Avatar avatar, AvatarRenderState state, float partial) {
		Track track = track(avatar, partial);
		if (track == null || state.swimAmount > 0 || state.isFallFlying || state.isPassenger) {
			state.setData(POSE, null);
			return;
		}
		Assembly.Work work = track.work;
		float weight = smooth(track.weight);
		double dx = work.place().x - state.x;
		double dz = work.place().z - state.z;
		float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
		float head = state.bodyRot + state.yRot;
		state.bodyRot = Mth.rotLerp(weight, state.bodyRot, yaw);
		state.yRot = Mth.clamp(Mth.wrapDegrees(head - state.bodyRot), -60, 60);
		state.attackTime = 0;
		float pixels = 16 / 0.9375f;
		float up = (float) (work.place().y - state.y);
		Vector3f target = new Vector3f(0, 24 - up * pixels, -Math.max(0.55f, (float) Math.sqrt(dx * dx + dz * dz)) * pixels);
		state.setData(POSE, new Pose(work.kind(), weight, (float) (track.time - work.since()), avatar.getMainArm() == HumanoidArm.RIGHT, target,
				state.isCrouching ? 0 : Mth.clamp((1.15f - up) * 2.5f, 0, 1)));
		state.rightHandItem.clear(); // the hands are full
		state.leftHandItem.clear();
		state.rightArmPose = HumanoidModel.ArmPose.EMPTY;
		state.leftArmPose = HumanoidModel.ArmPose.EMPTY;
	}

	/** Poses a player's model, or that of their armour. */
	public static void pose(HumanoidModel<?> model, Pose pose) {
		float w = pose.weight;
		float down = pose.kneel * w;
		if (down > 0) { // one foot ahead, one behind, the body lower
			float drop = 5.6f * down;
			for (ModelPart part : new ModelPart[] {model.head, model.body, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg}) {
				part.y += drop;
			}
			ModelPart ahead = pose.right ? model.leftLeg : model.rightLeg;
			ModelPart behind = pose.right ? model.rightLeg : model.leftLeg;
			ahead.xRot = Mth.lerp(down, ahead.xRot, -1.02f);
			behind.xRot = Mth.lerp(down, behind.xRot, 1.02f);
			ahead.zRot = Mth.lerp(down, ahead.zRot, 0);
			behind.zRot = Mth.lerp(down, behind.zRot, 0);
		}
		float lean = 0.16f * w; // the shoulders go ahead, the hips stay
		float ahead = 12 * Mth.sin(lean);
		model.body.xRot += lean;
		for (ModelPart part : new ModelPart[] {model.head, model.body, model.rightArm, model.leftArm}) {
			part.z -= ahead;
		}
		Vector3f works = new Vector3f(pose.target);
		Vector3f holds = new Vector3f(pose.target);
		int side = pose.right ? -1 : 1;
		if (pose.pushes()) {
			works.x += 3.5f * side;
			holds.x -= 3.5f * side;
			float push = Mth.sin(Mth.clamp(pose.ticks / Assembly.PUSH, 0, 1) * Mth.PI);
			works.y -= 2 * push;
			holds.y -= 2 * push;
		} else {
			float turn = pose.ticks * 0.45f;
			switch (pose.kind) {
				case BOLTS -> works.add(3 * side + 4.5f * Mth.cos(turn), 4.5f * Mth.sin(turn), 0);
				case HAMMER -> works.add(2 * side, -11 * blow(pose.ticks), 3 * blow(pose.ticks)); // up is less
				case WELD -> works.add((1 + 2 * Mth.sin(turn * 0.3f)) * side, 0.4f * Mth.sin(turn * 4), 1.5f);
				default -> works.add(2 * side, 2.5f * Mth.sin(turn), 2 * Mth.cos(turn * 0.5f)); // feeling for the socket
			}
			holds.add(-4.5f * side, 2, 0);
		}
		aim(pose.right ? model.rightArm : model.leftArm, works, w);
		aim(pose.right ? model.leftArm : model.rightArm, holds, w);
		float look = (float) Math.atan2(pose.target.y - model.head.y, -pose.target.z);
		model.head.xRot = Mth.lerp(w, model.head.xRot, Mth.clamp(look, -0.7f, 0.9f));
		model.head.yRot *= 1 - w;
	}

	/** How far a hammer is lifted, 0 to 1: slowly up, fast down. */
	private static float blow(float ticks) {
		float t = ticks % 14 / 14;
		return t < 0.7f ? smooth(t / 0.7f) : square(1 - (t - 0.7f) / 0.3f);
	}

	private static float square(float x) {
		return x * x;
	}

	/** Points an arm from its shoulder at a place. */
	private static void aim(ModelPart arm, Vector3f at, float weight) {
		Vector3f way = new Vector3f(at.x - arm.x, at.y - arm.y, at.z - arm.z).normalize();
		arm.xRot = Mth.rotLerpRad(weight, arm.xRot, -(float) Math.acos(Mth.clamp(way.y, -1, 1)));
		arm.yRot = Mth.rotLerpRad(weight, arm.yRot, (float) Math.atan2(-way.x, -way.z));
		arm.zRot = Mth.rotLerpRad(weight, arm.zRot, 0);
	}

	private static @Nullable ResourceLocation tool(Fastening kind) {
		return switch (kind) {
			case BOLTS -> WRENCH;
			case HAMMER -> HAMMER;
			case WELD -> TORCH;
			case NONE, PIPES, WIRES -> null;
		};
	}

	/** Draws the tool in the working hand of a model. */
	public static void tool(HumanoidModel<?> model, Pose pose, PoseStack stack, SubmitNodeCollector out, int light) {
		ResourceLocation tool = tool(pose.kind);
		if (tool == null || pose.pushes()) {
			return;
		}
		stack.pushPose();
		(pose.right ? model.rightArm : model.leftArm).translateAndRotate(stack);
		stack.translate((pose.right ? -1 : 1) / 16f, 10 / 16f, 0);
		stack.mulPose(Axis.XP.rotationDegrees(pose.kind == Fastening.WELD ? 90 : 45)); // ahead of the hand
		stack.scale(0.9f, 0.9f, 0.9f);
		stack.translate(-0.5f, -0.5f, -0.7f);
		KitModels.draw(tool, stack, out, light);
		stack.popPose();
	}

	/** Draws one's own hands at work, in place of what they hold. */
	public static boolean firstPerson(AbstractClientPlayer player, float partial, InteractionHand hand, PoseStack stack, SubmitNodeCollector out, int light) {
		Track track = track(player, partial);
		if (track == null || player.isInvisible()) {
			return false;
		}
		if (hand != InteractionHand.MAIN_HAND) {
			return true;
		}
		int side = player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
		float ticks = (float) (track.time - track.work.since());
		float below = -0.8f * (1 - smooth(track.weight));
		Vector3f works;
		Vector3f holds;
		Fastening kind = track.work.kind();
		boolean pushes = kind == Fastening.NONE;
		if (pushes) {
			float push = smooth(Mth.clamp(ticks / Assembly.PUSH, 0, 1));
			works = new Vector3f(0.3f * side, -0.34f + 0.08f * push, -0.75f - 0.4f * push);
			holds = new Vector3f(-works.x, works.y, works.z);
		} else {
			float turn = ticks * 0.45f;
			works = switch (kind) {
				case HAMMER -> new Vector3f(0.5f * side, -0.42f + 0.3f * blow(ticks), -1 + 0.1f * blow(ticks));
				case BOLTS -> new Vector3f((0.5f + 0.07f * Mth.cos(turn)) * side, -0.3f - 0.07f * Mth.sin(turn), -1);
				default -> new Vector3f(0.42f * side, -0.36f + 0.02f * Mth.sin(turn), -1.05f);
			};
			holds = new Vector3f(-0.52f * side, -0.38f, -0.95f);
		}
		works.y += below;
		holds.y += below;
		Reach.arm(player, side, works, stack, out, light);
		Reach.arm(player, -side, holds, stack, out, light);
		ResourceLocation tool = tool(kind);
		if (tool != null && !pushes) {
			stack.pushPose();
			stack.translate(works.x, works.y + 0.04f, works.z);
			stack.mulPose(Axis.YP.rotationDegrees(38 * side));
			stack.mulPose(Axis.XP.rotationDegrees(35));
			stack.scale(0.85f, 0.85f, 0.85f);
			stack.translate(-0.5f, -0.5f, -0.75f);
			KitModels.draw(tool, stack, out, light);
			stack.popPose();
		}
		return true;
	}
}
