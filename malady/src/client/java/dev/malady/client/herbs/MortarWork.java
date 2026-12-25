package dev.malady.client.herbs;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.client.animation.FirstPersonArm;
import dev.malady.client.animation.Wound;
import dev.malady.client.hearth.WorkClient;
import dev.malady.client.mixin.GameRendererAccessor;
import dev.malady.hearth.Work;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Hands at a mortar. They are where the pestle really is, for oneself and for others. */
public final class MortarWork {
	/** An arm is no longer than that in first person. */
	private static final float REACH = 1.1f;
	private static final Vector3f SHOULDER = new Vector3f(0.42f, -0.75f, 0.15f);
	private static final Vector3f AWAY = new Vector3f(0.5f, -1.15f, -0.45f);
	/** Others see one kneel so near to it, in blocks. */
	private static final double NEAR = 0.85;
	private static final double NEAR_STANDING = 0.68;
	/** How much the view goes to the bowl by itself. */
	private static final float LOOKS = 0.85f;
	/** In which Minecraft draws hands, half of it, whatever the view is. */
	private static final float HAND_VIEW = 35 * Mth.DEG_TO_RAD;

	private MortarWork() {
	}

	public static boolean at(WorkClient.Pose pose) {
		return pose.kind() == Work.Kind.PUT || pose.kind() == Work.Kind.GRIND || pose.kind() == Work.Kind.SCOOP;
	}

	/** Where a hand is in the world, for one who looks at the mortar from a side. */
	private static Vec3 hand(WorkClient.Pose pose, Vec3 from, boolean main) {
		Vec3 middle = Vec3.atBottomCenterOf(pose.at());
		Vec3 ahead = middle.subtract(from).multiply(1, 0, 1);
		ahead = ahead.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : ahead.normalize();
		Vec3 out = new Vec3(-ahead.z, 0, ahead.x).scale(pose.right() == main ? 1 : -1); // to the side of this hand
		if (!main) { // holds the bowl
			return middle.add(out.scale(0.4)).add(ahead.scale(-0.08)).add(0, 0.36, 0);
		}
		if (pose.kind() == Work.Kind.GRIND) {
			Vector3f grip = Pestle.at(pose.ticks(), pose.weight()).along(WorkClient.kneels(pose) ? 0.88f : 0.7f).div(16);
			return Vec3.atLowerCornerOf(pose.at()).add(grip.x, grip.y, grip.z);
		}
		float reach = pose.reach();
		Vec3 waits = middle.add(ahead.scale(-0.4)).add(out.scale(0.3)).add(0, 0.85, 0);
		return waits.lerp(middle.add(ahead.scale(-0.05)).add(0, pose.kind() == Work.Kind.PUT ? 0.62 : 0.48, 0), reach);
	}

	// ------------------------------------------------------------------ as others see it

	/** Kneels down right before it, wherever the player stands, and has the hands at it. */
	public static WorkClient.Pose stepUp(AvatarRenderer<?> renderer, AvatarRenderState state, WorkClient.Pose pose, Vec3 from) {
		Vec3 middle = Vec3.atBottomCenterOf(pose.at());
		double x = from.x - middle.x;
		double z = from.z - middle.z;
		double far = Math.sqrt(x * x + z * z);
		if (far > 0.05) {
			double nearer = Mth.lerp(pose.weight(), 1, (WorkClient.kneels(pose) ? NEAR : NEAR_STANDING) / far);
			state.x = middle.x + x * nearer;
			state.z = middle.z + z * nearer;
			state.bodyRot = Mth.rotLerp(pose.weight(), state.bodyRot, (float) Math.toDegrees(Math.atan2(x, -z)));
			state.yRot *= 1 - pose.weight();
		}
		return pose.withHands(Wound.inModel(renderer, state, hand(pose, from, true)), Wound.inModel(renderer, state, hand(pose, from, false)));
	}

	// ------------------------------------------------------------------ first person

	/** Yaw and pitch of one's own view at work, or null if it stays as it is: at the bowl, unless one looks somewhere else altogether. */
	public static float[] looks(WorkClient.Pose pose, Vec3 eyes, float yaw, float pitch) {
		if (!at(pose)) {
			return null;
		}
		Vec3 way = Vec3.atBottomCenterOf(pose.at()).add(0, 0.42, 0).subtract(eyes);
		float toYaw = (float) Math.toDegrees(Math.atan2(-way.x, way.z));
		float toPitch = (float) Math.toDegrees(-Math.atan2(way.y, way.horizontalDistance()));
		float off = Math.max(Math.abs(Mth.wrapDegrees(toYaw - yaw)), Math.abs(toPitch - pitch));
		float weight = LOOKS * pose.weight() * (1 - Pestle.smooth((off - 50) / 30));
		return new float[] {Mth.rotLerp(weight, yaw, toYaw), Mth.lerp(weight, pitch, toPitch)};
	}

	public static void inView(PoseStack poses, WorkClient.Pose pose, ItemStack stack, BiConsumer<HumanoidArm, PoseStack> arm, Consumer<PoseStack> item) {
		Minecraft client = Minecraft.getInstance();
		Vec3 from = client.player.getPosition(client.getDeltaTracker().getGameTimeDeltaPartialTick(false));
		for (boolean main : new boolean[] {true, false}) {
			boolean right = main == pose.right();
			Vector3f hand = view(hand(pose, from, main), right ? 1 : -1);
			hand = new Vector3f(AWAY).lerp(hand, pose.weight());
			Vector3f way = new Vector3f(hand).sub(SHOULDER);
			poses.pushPose();
			FirstPersonArm.place(poses, hand, FirstPersonArm.turn(way.x, way.y, way.z, 0), right);
			arm.accept(right ? HumanoidArm.RIGHT : HumanoidArm.LEFT, poses);
			poses.popPose();
			boolean holds = pose.kind() == Work.Kind.PUT ? pose.ticks() <= pose.kind().effect : pose.kind() == Work.Kind.SCOOP && pose.ticks() > pose.kind().effect;
			if (main && holds && !stack.isEmpty()) {
				int side = right ? 1 : -1;
				boolean plant = stack.getItem() instanceof BlockItem;
				poses.pushPose();
				poses.translate(side * (hand.x - 0.04f), hand.y + (plant ? 0.13f : 0.1f), hand.z - 0.05f);
				poses.mulPose(new Quaternionf().rotateY(side * -0.35f).rotateX(plant ? -0.5f * pose.reach() : 0.35f));
				float size = plant ? 0.34f : 0.27f;
				poses.scale(size, size, size);
				item.accept(poses);
				poses.popPose();
			}
		}
	}

	/** From the world to where hands are drawn, so that both are seen at the same place. */
	private static Vector3f view(Vec3 place, int side) {
		Minecraft client = Minecraft.getInstance();
		Camera camera = client.gameRenderer.getMainCamera();
		float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		float view = ((GameRendererAccessor) client.gameRenderer).malady$getFov(camera, partialTick, true) * Mth.DEG_TO_RAD / 2;
		Vector3f hand = new Quaternionf(camera.rotation()).conjugate().transform(place.subtract(camera.getPosition()).toVector3f());
		hand.z = Math.min(hand.z, -0.35f);
		float wider = (float) (Math.tan(HAND_VIEW) / Math.tan(view));
		hand.mul(side * wider, wider, 1);
		if (hand.length() > REACH) { // nearer, but still seen at the same place
			hand.normalize(REACH);
		}
		return hand;
	}
}
