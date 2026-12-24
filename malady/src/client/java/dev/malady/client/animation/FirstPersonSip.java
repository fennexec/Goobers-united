package dev.malady.client.animation;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.client.DrinkingClient;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** One's own arm while drinking from the hand. */
public final class FirstPersonSip {
	/** Reaching ahead and down into the water. */
	private static final Vector3f SCOOP_HAND = new Vector3f(0.3f, -0.32f, -1.05f);
	private static final Quaternionf SCOOP_TURN = FirstPersonArm.turn(-0.1f, 0.05f, -1, 60);
	/** Close to the mouth, the forearm coming from the right. */
	private static final Vector3f MOUTH_HAND = new Vector3f(-0.1f, -0.21f, -0.45f);
	private static final Quaternionf MOUTH_TURN = FirstPersonArm.turn(-0.75f, 0.45f, -0.1f, 180);

	private FirstPersonSip() {
	}

	/** Moves the arm that Minecraft is about to draw. */
	public static void apply(PoseStack poses, DrinkingClient.Pose pose, boolean rightArm) {
		float mouth = DrinkingClient.atMouth(pose) / Math.max(pose.weight(), 0.001f);
		Vector3f hand = new Vector3f(FirstPersonArm.HAND).lerp(new Vector3f(SCOOP_HAND).lerp(MOUTH_HAND, mouth), pose.weight());
		Quaternionf turn = new Quaternionf().slerp(new Quaternionf(SCOOP_TURN).slerp(MOUTH_TURN, mouth), pose.weight());
		FirstPersonArm.place(poses, hand, turn, rightArm);
	}
}
