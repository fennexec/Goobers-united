package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nextech.mod.device.MovingPartHost;
import dev.nextech.mod.device.Swing;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The player's own arm in first person while they move a device's lid or lever: it reaches for the
 * part, follows it to its other end and comes back. Other players see the usual arm swing.
 */
public final class Reach {
	/** Ticks until the hand is there; the part waits for it. */
	private static final float OUT = 3;
	/** Ticks back. */
	private static final float BACK = 5;
	/** How far before the eyes the hand is drawn (the hand has its own depth: it never sinks into blocks). */
	private static final float DEPTH = 1.05f;
	/** The arm is drawn a little longer than it is, so that its end stays out of the picture. */
	private static final float LENGTH = 1.7f;

	private static @Nullable BlockPos pos;
	private static double start;
	private static float hold;

	private Reach() {
	}

	private static double now(float partial) {
		Minecraft client = Minecraft.getInstance();
		return client.level == null ? 0 : client.level.getGameTime() + (double) partial;
	}

	/** The player used a device whose part they move by hand. */
	static void touched(BlockPos at) {
		Minecraft client = Minecraft.getInstance();
		if (client.level != null && client.level.getBlockEntity(at) instanceof MovingPartHost) {
			pos = at.immutable();
			start = now(0);
			hold = MovingParts.ticks(client.level.getBlockState(at)) + 1;
		}
	}

	/** Moves a device's part on for this frame. */
	static float advance(BlockEntity device, Swing swing, float partial) {
		double now = now(partial);
		double delay = device.getBlockPos().equals(pos) && now - start < OUT ? OUT - (now - start) : 0;
		return swing.update(MovingParts.on(device.getBlockState()), now, delay, MovingParts.ticks(device.getBlockState()));
	}

	/**
	 * @param partial the partial tick
	 * @return how far the arm is on its way: 0 (at rest) to 1 (at the part)
	 */
	public static float amount(float partial) {
		Minecraft client = Minecraft.getInstance();
		if (pos == null || client.level == null || !(client.level.getBlockEntity(pos) instanceof MovingPartHost)) {
			return 0;
		}
		double t = now(partial) - start;
		if (t < 0 || t >= OUT + hold + BACK) {
			pos = null;
			return 0;
		}
		return Swing.ease((float) (t < OUT ? t / OUT : t < OUT + hold ? 1 : 1 - (t - OUT - hold) / BACK));
	}

	/** Draws the arm; the pose is the one hands are drawn in (the camera's, without the world's field of view). */
	public static void draw(AbstractClientPlayer player, float amount, PoseStack pose, SubmitNodeCollector out, int light) {
		Minecraft client = Minecraft.getInstance();
		if (pos == null || client.level == null || !(client.level.getBlockEntity(pos) instanceof MovingPartHost host)) {
			return;
		}
		var state = client.level.getBlockState(pos);
		// the grip in the world, then as the camera sees it
		PoseStack part = new PoseStack();
		MovingParts.turn(part, state, host.swing().position());
		Vector3f grip = part.last().pose().transformPosition(MovingParts.grip(state));
		Camera camera = client.gameRenderer.getMainCamera();
		grip.add((float) (pos.getX() - camera.getPosition().x), (float) (pos.getY() - camera.getPosition().y), (float) (pos.getZ() - camera.getPosition().z));
		grip.rotate(new Quaternionf(camera.rotation()).conjugate());
		int side = player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
		Vector3f rest = new Vector3f(0.6f * side, -0.75f, -0.9f);
		Vector3f hand = new Vector3f(rest);
		if (grip.z < -0.1f) {
			// hands are drawn with a field of view of 70 degrees whatever the world's is
			float scale = (float) (Math.tan(Math.toRadians(35)) / Math.tan(Math.toRadians(client.options.fov().get() / 2.0)));
			hand.set(grip.x / -grip.z * scale * DEPTH, grip.y / -grip.z * scale * DEPTH, -DEPTH);
			hand.x = Math.clamp(hand.x, -0.9f, 0.9f);
			hand.y = Math.clamp(hand.y, -0.8f, 0.5f);
		}
		rest.lerp(hand, amount, hand);
		arm(player, side, hand, pose, out, light);
	}

	/**
	 * Draws one of the player's arms, reaching from below the picture to a point before the eyes.
	 *
	 * @param side 1 for the right arm, -1 for the left
	 * @param hand where its hand is, in the pose hands are drawn in
	 */
	static void arm(AbstractClientPlayer player, int side, Vector3f hand, PoseStack pose, SubmitNodeCollector out, int light) {
		Vector3f shoulder = new Vector3f(0.55f * side, -1.0f, -0.2f);
		Vector3f along = new Vector3f(hand).sub(shoulder).normalize();
		pose.pushPose();
		pose.translate(hand.x, hand.y, hand.z);
		pose.mulPose(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), along));
		pose.scale(1, LENGTH, 1);
		pose.translate(6 / 16f * side, -12 / 16f, 0); // the arm model's fingertips: x -6 (right), y 12 px
		var renderer = Minecraft.getInstance().getEntityRenderDispatcher().getPlayerRenderer(player);
		var skin = player.getSkin().body().texturePath();
		if (side > 0) {
			renderer.renderRightHand(pose, out, light, skin, player.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE));
		} else {
			renderer.renderLeftHand(pose, out, light, skin, player.isModelPartShown(PlayerModelPart.LEFT_SLEEVE));
		}
		pose.popPose();
	}
}
