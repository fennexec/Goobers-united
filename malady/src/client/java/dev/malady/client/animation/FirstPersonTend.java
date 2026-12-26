package dev.malady.client.animation;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.client.TreatingClient;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** One's own hands while treating a wound: one works, the other holds still or is the one being treated. */
public final class FirstPersonTend {
	private static final Quaternionf ACROSS = FirstPersonArm.turn(-0.9f, 0.3f, -0.35f, 180);
	private static final Quaternionf TOWARDS = FirstPersonArm.turn(-0.45f, 0.25f, -0.8f, 120);
	private static final Quaternionf AHEAD = FirstPersonArm.turn(-0.25f, 0.1f, -1, 60);
	/** An arm of one's own with its wrist up, and the fingers that come to it from the side. */
	private static final Quaternionf WRIST = FirstPersonArm.turn(-0.42f, 0.5f, -0.75f, 60);
	private static final Quaternionf FINGERS = FirstPersonArm.turn(-0.86f, 0.28f, -0.42f, 100);
	private static final Quaternionf UP = FirstPersonArm.turn(-0.15f, 1, -0.25f, 0);

	private FirstPersonTend() {
	}

	/** Where the wound of another player is seen, as far as the arms go that way. */
	private static Vector3f seen(Vec3 place) {
		Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
		Vector3f way = place.subtract(camera.getPosition()).toVector3f().rotate(camera.rotation().conjugate(new Quaternionf()));
		way.mul(Math.min(1, 0.95f / Math.max(way.length(), 0.01f)));
		return new Vector3f(Mth.clamp(way.x, -0.35f, 0.35f), Mth.clamp(way.y, -0.4f, -0.12f), Mth.clamp(way.z, -0.95f, -0.75f));
	}

	/** Where a hand is; x to its own side. */
	private static Vector3f hand(TreatingClient.Pose pose, boolean right) {
		boolean works = right == pose.rightWorks();
		Vector3f wound = pose.place() == null ? null : seen(pose.place());
		Vector3f hand = wound != null ? wound.mul(right ? 1 : -1, 1, 1).add(0.12f, 0, 0) : switch (pose.stance()) {
			case RIGHT_ARM, LEFT_ARM -> pose.pulse() ? works ? new Vector3f(-0.08f, -0.2f, -0.8f) : new Vector3f(0.1f, -0.1f, -0.98f) : works ? new Vector3f(0.1f, -0.2f, -0.72f) : new Vector3f(-0.28f, -0.26f, -0.75f);
			case HEAD -> new Vector3f(0.42f, 0.02f, -0.62f);
			case FRONT -> new Vector3f(0.14f, -0.18f, -0.95f);
			default -> new Vector3f(0.13f, -0.3f, -0.8f);
		};
		if (pose.pulse()) { // still
			if (wound != null) {
				hand.add(works ? -0.02f : 0.04f, works ? 0.03f : -0.09f, 0);
			}
		} else if (works) {
			float turn = pose.ticks() / 20 * Mth.TWO_PI;
			if (pose.wraps()) {
				hand.add(0.07f * Mth.cos(turn), 0.06f * Mth.sin(turn), 0.05f * Mth.sin(turn));
			} else { // in, and a longer pull out
				float pull = Math.max(0, Mth.sin(turn));
				hand.add(0.1f * pull, 0.1f * pull, 0.04f * pull);
			}
		}
		return hand.add(0, -0.8f * (1 - pose.weight()), 0); // comes up from below
	}

	/** Moves the arm that Minecraft is about to draw. */
	public static void placeArm(PoseStack poses, TreatingClient.Pose pose, boolean right) {
		Quaternionf turn = switch (pose.stance()) {
			case RIGHT_ARM, LEFT_ARM -> pose.pulse() ? right == pose.rightWorks() ? FINGERS : WRIST : right == pose.rightWorks() ? TOWARDS : ACROSS;
			case HEAD -> UP;
			default -> AHEAD;
		};
		FirstPersonArm.place(poses, hand(pose, right), turn, right);
	}

	/** One's own arm, held out to the one who treats it. */
	public static void placeOffered(PoseStack poses, float weight, boolean right) {
		FirstPersonArm.place(poses, new Vector3f(0.3f, -0.34f - 0.8f * (1 - weight), -0.95f), AHEAD, right);
	}

	/** Moves what the working hand holds. */
	public static void placeItem(PoseStack poses, TreatingClient.Pose pose) {
		Vector3f hand = hand(pose, pose.rightWorks());
		float side = pose.rightWorks() ? 1 : -1;
		boolean low = pose.stance() != Stance.RIGHT_ARM && pose.stance() != Stance.LEFT_ARM && pose.stance() != Stance.HEAD;
		poses.translate(side * (hand.x - (low ? 0.13f : 0.05f)), hand.y + (low ? 0.11f : 0.05f), hand.z - 0.02f);
		if (Holding.instrument(pose.item())) {
			poses.translate(side * 0.03f, 0.07f, 0.02f);
		}
		poses.mulPose(Holding.atWork(pose.item(), pose.rightWorks()));
		float scale = Holding.instrument(pose.item()) ? 0.36f : 0.25f;
		poses.scale(scale, scale, scale);
	}
}
