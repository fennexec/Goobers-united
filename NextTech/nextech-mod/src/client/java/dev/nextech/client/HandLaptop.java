package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.Swing;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * A laptop in a player's hand, as they and everyone else see it: carried shut under the arm, bobbing with
 * their steps, and raised in both hands before its lid swings open while they use it. Which of the two is
 * right the item says ({@code nextech:laptop_open}, set by the server); this shows the way there.
 */
public final class HandLaptop {
	/** Ticks from under the arm to open. */
	static final int TICKS = 16;
	/** The part of the way in which it is raised, and where the lid starts. */
	private static final float RAISED = 0.55f;
	private static final float LID_FROM = 0.4f;

	/**
	 * How a player holds a laptop now.
	 *
	 * @param right whether it is the right arm's
	 * @param way   0 under the arm to 1 open
	 * @param step  the walk's phase
	 * @param speed how fast they walk, 0–1
	 * @param age   the time, ticks
	 */
	public record Hold(boolean right, float way, float step, float speed, float age) {
		private float raise() {
			return Swing.ease(Math.clamp(way / RAISED, 0, 1));
		}

		private float lid() {
			return Math.clamp((way - LID_FROM) / (1 - LID_FROM), 0, 1);
		}

		/** Up and down with each step, 0–1. */
		private float bounce() {
			return Math.abs(Mth.cos(step * 0.6662f)) * Math.min(1, speed);
		}

		private float sway() {
			return Mth.sin(step * 0.6662f) * Math.min(1, speed);
		}
	}

	/** The hold, handed to the player's model with its render state. */
	public static final RenderStateDataKey<Hold> HOLD = RenderStateDataKey.create(() -> "nextech:laptop_hold");

	private static final Map<LivingEntity, Swing> WAYS = new WeakHashMap<>();

	private HandLaptop() {
	}

	private static boolean laptop(ItemStack stack) {
		return stack.is(NetworkContent.LAPTOP.asItem());
	}

	/** @return the hand a laptop is held in, the main hand first, or {@code null} */
	private static @Nullable InteractionHand hand(LivingEntity entity) {
		return laptop(entity.getMainHandItem()) ? InteractionHand.MAIN_HAND : laptop(entity.getOffhandItem()) ? InteractionHand.OFF_HAND : null;
	}

	/**
	 * How an entity holds a laptop in this frame.
	 *
	 * @param entity  the entity
	 * @param partial the partial tick
	 * @return the hold, or {@code null} without a laptop in hand
	 */
	public static @Nullable Hold hold(LivingEntity entity, float partial) {
		InteractionHand hand = hand(entity);
		if (hand == null) {
			WAYS.remove(entity);
			return null;
		}
		double now = entity.level().getGameTime() + (double) partial;
		float way = WAYS.computeIfAbsent(entity, e -> new Swing()).update(entity.getItemInHand(hand).has(NetworkContent.LAPTOP_OPEN), now, 0, TICKS);
		return new Hold((hand == InteractionHand.MAIN_HAND) == (entity.getMainArm() == HumanoidArm.RIGHT), way,
				entity.walkAnimation.position(partial), entity.walkAnimation.speed(partial), entity.tickCount + partial);
	}

	/** Whether the player's laptop is up and open, so that its screen may take over. */
	static boolean opened(LivingEntity entity) {
		Swing way = WAYS.get(entity);
		return way != null && way.position() >= 1;
	}

	// ------------------------------------------------------------------ seen by others

	/** Poses the arms, after the model posed itself. */
	public static void pose(HumanoidModel<?> model, HumanoidRenderState state, Hold hold) {
		if (state.swimAmount > 0 || state.isFallFlying) {
			return;
		}
		float up = hold.raise();
		float crouch = state.isCrouching ? 0.4f : 0;
		// under the arm: held still against the side, the other arm swings on
		var own = hold.right() ? model.rightArm : model.leftArm;
		int side = hold.right() ? 1 : -1;
		own.xRot = Mth.lerp(up, own.xRot * 0.15f, own.xRot);
		own.yRot *= up;
		own.zRot = Mth.lerp(up, 0.17f * side, own.zRot);
		if (up <= 0) {
			return;
		}
		// in front of the chest with both hands, the fingers at the keys once it is open
		float typing = hold.lid() >= 1 ? 0.045f : 0;
		model.rightArm.xRot = Mth.lerp(up, model.rightArm.xRot, -0.92f + crouch + typing * Mth.sin(hold.age() * 0.9f));
		model.leftArm.xRot = Mth.lerp(up, model.leftArm.xRot, -0.92f + crouch + typing * Mth.sin(hold.age() * 0.7f + 2));
		model.rightArm.yRot = Mth.lerp(up, model.rightArm.yRot, -0.28f);
		model.leftArm.yRot = Mth.lerp(up, model.leftArm.yRot, 0.28f);
		model.rightArm.zRot = Mth.lerp(up, model.rightArm.zRot, 0);
		model.leftArm.zRot = Mth.lerp(up, model.leftArm.zRot, 0);
	}

	/** Draws the laptop on a player's model (the pose is the model's). */
	public static void onBody(HumanoidModel<?> model, Hold hold, PoseStack pose, SubmitNodeCollector out, int light) {
		int side = hold.right() ? 1 : -1;
		float up = hold.raise();
		pose.pushPose();
		model.body.translateAndRotate(pose);
		pose.mulPose(new Quaternionf().rotationZ(Mth.PI)); // models stand on their heads: now x is the player's right, y up, z back
		Vector3f under = new Vector3f(5.1f * side, -8.6f + 0.35f * hold.bounce(), -0.8f);
		Vector3f front = new Vector3f(0, -8.4f + 0.3f * hold.bounce(), -10.5f);
		under.lerp(front, up).div(16);
		Quaternionf shut = new Quaternionf().rotationX(0.05f * hold.sway()).rotateZ(-0.06f * side).rotateZ(Mth.HALF_PI * side).rotateY(Mth.HALF_PI * side);
		Quaternionf open = new Quaternionf().rotationZ(0.03f * hold.sway()).rotateX(0.12f).rotateY(Mth.PI);
		pose.translate(under.x, under.y, under.z);
		pose.mulPose(shut.slerp(open, up));
		pose.scale(0.8f, 0.8f, 0.8f);
		laptop(hold, pose, out, light);
		pose.popPose();
	}

	/** Draws the laptop about its middle. */
	private static void laptop(Hold hold, PoseStack pose, SubmitNodeCollector out, int light) {
		pose.translate(-0.5f, -1 / 16f, -7 / 16f);
		MovingParts.draw(MovingParts.LAPTOP_BASE, pose, out, light);
		MovingParts.lid(pose, hold.lid());
		MovingParts.draw(MovingParts.LID, pose, out, light);
		if (hold.lid() >= 0.1f) {
			MovingParts.glow(MovingParts.LID_SCREEN, pose, out);
		}
	}

	// ------------------------------------------------------------------ seen by the player

	/**
	 * Draws the player's own hands and the laptop in them, in place of the game's way to show an item.
	 *
	 * @param player  the player
	 * @param partial the partial tick
	 * @param hand    the hand being drawn
	 * @param swing   its attack swing, 0–1
	 * @param equip   how far it is lowered, 0–1
	 * @param pose    the camera's pose
	 * @param out     the collector
	 * @param light   the light
	 * @return whether this hand is done
	 */
	public static boolean firstPerson(AbstractClientPlayer player, float partial, InteractionHand hand, float swing, float equip, PoseStack pose,
			SubmitNodeCollector out, int light) {
		InteractionHand own = hand(player);
		Hold hold = own == null ? null : hold(player, partial);
		if (hold == null) {
			return false;
		}
		if (own != hand) {
			return hold.way() > 0; // both hands are at the laptop
		}
		int side = hold.right() ? 1 : -1;
		float up = hold.raise();
		float hit = Mth.sin(swing * Mth.PI);
		Vector3f low = new Vector3f(0.42f * side, -0.5f + 0.02f * hold.bounce(), -0.85f - 0.15f * hit);
		Vector3f high = new Vector3f(0, -0.31f + 0.012f * hold.bounce(), -0.78f);
		Vector3f at = low.lerp(high, up, new Vector3f()).add(0, -0.7f * equip * (1 - up), 0);
		Quaternionf shut = new Quaternionf().rotationZ(0.035f * hold.sway() - 0.12f * side).rotateX(0.35f - 0.5f * hit).rotateY(Mth.PI + 0.5f * side);
		Quaternionf open = new Quaternionf().rotationX(0.3f).rotateZ(0.012f * hold.sway()).rotateY(Mth.PI);
		Quaternionf turn = shut.slerp(open, up);
		if (!player.isInvisible()) {
			// the hands hold its sides; the other hand comes up as it is raised
			for (int arm : new int[] {side, -side}) {
				Vector3f grip = new Vector3f(-arm * 6.2f, -0.3f, Mth.lerp(up, 0, -0.5f)).div(16).mul(0.62f).rotate(turn).add(at);
				if (arm != side) {
					grip = new Vector3f(0.6f * arm, -1.2f, -0.6f).lerp(grip, up);
				}
				if (arm == side || up > 0) {
					Reach.arm(player, arm, grip, pose, out, light);
				}
			}
		}
		pose.pushPose();
		pose.translate(at.x, at.y, at.z);
		pose.mulPose(turn);
		pose.scale(0.62f, 0.62f, 0.62f);
		laptop(hold, pose, out, light);
		pose.popPose();
		return true;
	}

	/** @return whether the client's player holds a laptop that is open now (its screen may show) */
	static boolean ready(Minecraft client) {
		return client.player != null && opened(client.player);
	}
}
