package dev.malady.client.agility;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.malady.client.animation.FirstPersonArm;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

/** One's own hands in first person: they swing with the steps, and an empty one hangs down while it has nothing to do. */
public final class HandSwing {
	/** An empty hand stays up for so long after a blow. */
	private static final int STAYS_UP = 12;
	private static final float DOWN = -0.78f;
	/** Places of the hand and where the arm points, see {@link FirstPersonArm}. */
	private static final Vector3f JOG_BACK = new Vector3f(0.36f, -0.72f, -0.42f);
	private static final Vector3f JOG_AHEAD = new Vector3f(0.25f, -0.33f, -0.88f);
	private static final Vector3f JOG_WAY = new Vector3f(-0.16f, 0.32f, -1);
	private static final Vector3f SPRINT_BACK = new Vector3f(0.4f, -0.8f, -0.35f);
	private static final Vector3f SPRINT_AHEAD = new Vector3f(0.09f, -0.2f, -0.8f);
	private static final Vector3f SPRINT_WAY = new Vector3f(-0.5f, 0.55f, -0.8f);
	private static final Vector3f AWAY = new Vector3f(0.42f, -1.2f, -0.35f);

	private static int idle = STAYS_UP;
	private static float up;
	private static float upBefore;
	private static float calm;
	private static float calmBefore;

	private HandSwing() {
	}

	static void tick(LocalPlayer player) {
		idle = DoorHands.of(player, 1) != null ? STAYS_UP : player.swinging || player.isUsingItem() ? 0 : idle + 1; // a door is no blow
		upBefore = up;
		up = idle < STAYS_UP ? 1 : Mth.approach(up, 0, 0.15f); // a blow does not wait for the hand
		calmBefore = calm;
		calm = Mth.approach(calm, idle < 3 ? 1 : 0, 0.34f); // what is used is held still
	}

	/** Whether the main hand is still on its way down after a blow. */
	public static boolean stillUp() {
		return up > 0;
	}

	/** How much the hands swing, 0 to 1. */
	public static float strength(LocalPlayer player, float partialTick) {
		Running.Pose pose = Running.of(player, partialTick);
		if (pose == null || !Minecraft.getInstance().options.bobView().get()) {
			return 0;
		}
		float speed = Mth.clamp(player.walkAnimation.speed(partialTick) * 1.6f, 0, 1);
		return Math.max(Math.max(pose.run(), 0.6f * pose.walk()) * (1 - pose.slide()), player.onGround() ? 0.35f * (1 - pose.slide()) : 0) * speed;
	}

	/** Against the leg of its side, as others see it: 1 is ahead. */
	private static float ahead(Running.Pose pose, int side) {
		return -side * Mth.cos(pose.phase());
	}

	/** How much of an empty hand is seen because of steps or a jump. A main hand that has just hit something is where Minecraft has it. */
	public static float runs(LocalPlayer player, boolean main, float partialTick) {
		Running.Pose pose = Running.of(player, partialTick);
		if (pose == null) {
			return 0;
		}
		float air = Minecraft.getInstance().options.bobView().get() ? pose.air() * (1 - pose.slide()) : 0;
		return Math.max(strength(player, partialTick), air) * (main ? 1 - smooth(Mth.lerp(partialTick, upBefore, up)) : 1);
	}

	/** Puts an empty arm where it is while running: it points straight ahead and a little inwards, in a sprint up to the middle. */
	public static void place(PoseStack poses, LocalPlayer player, boolean right, boolean main, float partialTick) {
		Running.Pose pose = Running.of(player, partialTick);
		float sprint = pose.sprint();
		float at = ahead(pose, right ? 1 : -1) * 0.5f + 0.5f;
		Vector3f hand = new Vector3f(JOG_BACK).lerp(JOG_AHEAD, at).lerp(new Vector3f(SPRINT_BACK).lerp(SPRINT_AHEAD, at), sprint);
		Vector3f way = new Vector3f(JOG_WAY).lerp(new Vector3f(JOG_WAY).lerp(SPRINT_WAY, at), sprint);
		float air = 0.75f * pose.air();
		hand.lerp(new Vector3f(0.36f, -0.36f - 0.35f * pose.climbs(), -0.8f), air); // the hands come after the body
		way.lerp(JOG_WAY, air);
		hand = new Vector3f(AWAY).lerp(hand, runs(player, main, partialTick));
		FirstPersonArm.place(poses, hand, FirstPersonArm.turn(way.x, way.y, way.z, 0), right);
	}

	/**
	 * Moves a hand from where Minecraft holds it.
	 *
	 * @param right  whether it is the right one
	 * @param empty  whether it holds nothing
	 * @param raised 0 lets it hang down, 1 leaves it up
	 */
	public static void apply(PoseStack poses, LocalPlayer player, boolean right, boolean empty, float raised, float partialTick) {
		if (empty) {
			poses.translate(0, DOWN * (1 - Math.max(raised, smooth(Mth.lerp(partialTick, upBefore, up)))), 0);
			return;
		}
		Running.Pose pose = Running.of(player, partialTick);
		if (pose == null) {
			return;
		}
		float sprint = pose.sprint();
		int side = right ? 1 : -1;
		float ahead = ahead(pose, side);
		float inwards = ahead * 0.5f + 0.5f;
		float free = 1 - smooth(Mth.lerp(partialTick, calmBefore, calm));
		float swing = strength(player, partialTick) * free * (1 - pose.air());
		poses.translate(-side * Mth.lerp(sprint, 0.05f, 0.2f) * inwards * swing, (Mth.lerp(sprint, -0.03f, -0.1f) + Mth.lerp(sprint, 0.05f, 0.1f) * ahead) * swing
				- 0.22f * pose.climbs() * pose.air() * free * (Minecraft.getInstance().options.bobView().get() ? 1 : 0), -Mth.lerp(sprint, 0.07f, 0.15f) * ahead * swing);
		poses.translate(side * 0.5f, -0.6f, -0.4f); // around the elbow, about
		poses.mulPose(Axis.YP.rotationDegrees(side * Mth.lerp(sprint, 4, 16) * inwards * swing));
		poses.mulPose(Axis.XP.rotationDegrees(Mth.lerp(sprint, 4, 9) * ahead * swing));
		poses.translate(-side * 0.5f, 0.6f, 0.4f);
	}

	private static float smooth(float at) {
		return (float) Mth.smoothstep(at);
	}
}
