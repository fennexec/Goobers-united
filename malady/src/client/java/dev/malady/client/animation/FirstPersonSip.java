package dev.malady.client.animation;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.client.DrinkingClient;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One's own arm while drinking from the hand. In view space: x to the right, y up, -z ahead, in blocks from the eye.
 * Minecraft holds the empty arm at {@link #HAND}, pointing along {@link #ARM}; this moves the hand and turns the arm around it.
 */
public final class FirstPersonSip {
	private static final Vector3f HAND = new Vector3f(0.755f, -0.438f, -1.095f);
	private static final Vector3f ARM = new Vector3f(0.37f, 0.54f, -0.76f).normalize();

	/** Reaching ahead and down into the water. */
	private static final Vector3f SCOOP_HAND = new Vector3f(0.3f, -0.32f, -1.05f);
	private static final Quaternionf SCOOP_TURN = turn(-0.1f, 0.05f, -1, 60);
	/** Close to the mouth, the forearm coming from the right. */
	private static final Vector3f MOUTH_HAND = new Vector3f(-0.1f, -0.21f, -0.45f);
	private static final Quaternionf MOUTH_TURN = turn(-0.75f, 0.45f, -0.1f, 180);

	private FirstPersonSip() {
	}

	/** Turns the arm to a direction, and then the hand around the arm by an angle in degrees. */
	private static Quaternionf turn(float x, float y, float z, float roll) {
		Vector3f direction = new Vector3f(x, y, z).normalize();
		return new Quaternionf().rotateAxis((float) Math.toRadians(roll), direction).mul(new Quaternionf().rotationTo(ARM, direction));
	}

	/** Moves the arm that Minecraft is about to draw. */
	public static void apply(PoseStack poses, DrinkingClient.Pose pose, boolean rightArm) {
		float mouth = DrinkingClient.atMouth(pose) / Math.max(pose.weight(), 0.001f);
		Vector3f hand = new Vector3f(HAND).lerp(new Vector3f(SCOOP_HAND).lerp(MOUTH_HAND, mouth), pose.weight());
		Quaternionf turn = new Quaternionf().slerp(new Quaternionf(SCOOP_TURN).slerp(MOUTH_TURN, mouth), pose.weight());
		float side = rightArm ? 1 : -1;
		if (!rightArm) { // mirrored
			turn.set(turn.x, -turn.y, -turn.z, turn.w);
		}
		poses.translate(side * hand.x, hand.y, hand.z);
		poses.mulPose(turn);
		poses.translate(-side * HAND.x, -HAND.y, -HAND.z);
	}
}
