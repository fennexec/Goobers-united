package dev.malady.client.animation;

import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Moves one's own arm in first person. In view space: x to the arm's own side, y up, -z ahead, in blocks from the eye.
 * Minecraft holds the empty arm at {@link #HAND}, pointing along {@link #ARM}; this moves the hand and turns the arm around it.
 */
public final class FirstPersonArm {
	public static final Vector3f HAND = new Vector3f(0.755f, -0.438f, -1.095f);
	private static final Vector3f ARM = new Vector3f(0.37f, 0.54f, -0.76f).normalize();

	private FirstPersonArm() {
	}

	/** Turns the arm to a direction, from the shoulder to the hand, and then the hand around the arm by an angle in degrees. */
	public static Quaternionf turn(float x, float y, float z, float roll) {
		Vector3f direction = new Vector3f(x, y, z).normalize();
		return new Quaternionf().rotateAxis((float) Math.toRadians(roll), direction).mul(new Quaternionf().rotationTo(ARM, direction));
	}

	/** Places the arm that Minecraft is about to draw. */
	public static void place(PoseStack poses, Vector3f hand, Quaternionf turn, boolean rightArm) {
		float side = rightArm ? 1 : -1;
		poses.translate(side * hand.x, hand.y, hand.z);
		poses.mulPose(rightArm ? turn : new Quaternionf(turn.x, -turn.y, -turn.z, turn.w)); // mirrored
		poses.translate(-side * HAND.x, -HAND.y, -HAND.z);
	}
}
