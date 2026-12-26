package dev.bellum.client.gun;

import dev.bellum.client.model.Models;
import dev.bellum.client.model.Movement;
import dev.bellum.gun.GunItem;
import dev.bellum.gun.Grip;
import dev.malady.client.api.Hands;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * How others see someone who holds a gun.
 *
 * @param up    0 is held low, 1 before the eyes
 * @param kick  0 to 1, just after a shot
 * @param left  how far the other hand is from the gun, in millimetres
 * @param tilts how the gun is turned while something is done to it, in degrees
 * @param holds whether the main hand and the other one are free for it
 */
public record GunPose(boolean right, float up, float low, float kick, Vector3f left, Vector3f tilts, boolean holds, boolean helps) {
	public static final RenderStateDataKey<GunPose> KEY = RenderStateDataKey.create(() -> "bellum gun");

	/** Up and down take some ticks, and so does a hurt arm that drops: the values, and when they were last looked at. */
	private static final Map<Player, float[]> RAISED = new WeakHashMap<>();

	public static GunPose of(Player player, float partialTick) {
		if (!(player.getMainHandItem().getItem() instanceof GunItem item) || player.isSleeping() || player.isFallFlying() || player.isSwimming()) {
			return null;
		}
		float now = player.tickCount + partialTick;
		float shot = HandlingClient.sinceShot(player, partialTick);
		HandlingClient.Now doing = HandlingClient.now(player, partialTick);
		float[] raised = RAISED.computeIfAbsent(player, key -> new float[] {0, now, Grip.oneHanded(player) ? 1 : 0});
		raised[0] = Mth.approach(raised[0], GunClient.aims(player) || shot < 30 || player.isVisuallyCrawling() ? 1 : 0, 0.18f * Mth.clamp(now - raised[1], 0, 5));
		raised[2] = Mth.approach(raised[2], doing == null && Grip.oneHanded(player) ? 1 : 0, 0.14f * Mth.clamp(now - raised[1], 0, 5));
		raised[1] = now;
		Vector3f left = new Vector3f();
		Vector3f tilts = new Vector3f();
		if (doing != null) {
			Movement movement = Models.movement(item.model(), doing.handling().animation());
			if (movement != null) {
				Movement.Pose pose = new Movement.Pose();
				movement.apply(pose, doing.seconds());
				left.set(pose.at("left_hand").position());
				tilts.set(pose.at("root").rotation());
			}
		}
		left.y -= 290 * (float) Mth.smoothstep(raised[2]);
		HumanoidArm main = player.getMainArm();
		Hands.Gait gait = Hands.gait(player, partialTick);
		return new GunPose(main == HumanoidArm.RIGHT, (float) Mth.smoothstep(raised[0]), gait.run() * (1 - raised[0]), shot < 5 ? 1 - shot / 5 : 0, left, tilts,
				!Hands.busy(player, main, partialTick), !Hands.busy(player, main.getOpposite(), partialTick));
	}

	/** After everything else that moves the arms. */
	public void apply(HumanoidModel<?> model, HumanoidRenderState state) {
		if (!holds) {
			return;
		}
		ModelPart main = right ? model.rightArm : model.leftArm;
		ModelPart other = right ? model.leftArm : model.rightArm;
		int side = right ? 1 : -1;
		float d = Mth.DEG_TO_RAD;
		float looksDown = model.head.xRot;
		float looksAside = model.head.yRot;
		float still = 1 + 0.02f * Mth.sin(state.ageInTicks * 0.08f);
		main.xRot = Mth.lerp(up, (-48 + 6 * low) * d * still + 0.35f * looksDown, -90 * d + looksDown) - 0.16f * kick - 0.5f * tilts.x * d;
		main.yRot = side * Mth.lerp(up, -20 * d, -9 * d) + looksAside * Mth.lerp(up, 0.4f, 1) + side * 0.3f * tilts.y * d;
		main.zRot = 0.4f * tilts.z * d;
		if (!helps) {
			return;
		}
		// The other hand is at the gun, or on its way to the belt or the slide
		float away = Mth.clamp(-left.y / 290, 0, 1);
		float above = Mth.clamp(left.y / 90, 0, 1);
		float x = Mth.lerp(up, (-54 + 6 * low) * d * still + 0.35f * looksDown, -88 * d + looksDown) - 0.12f * kick;
		float y = side * Mth.lerp(up, 38 * d, 36 * d) + looksAside * Mth.lerp(up, 0.4f, 1);
		other.xRot = Mth.lerp(away, x - 16 * d * above, 8 * d);
		other.yRot = Mth.lerp(away, y + side * 6 * d * above, -side * 12 * d);
		other.zRot = Mth.lerp(away, 0, -side * 9 * d);
	}
}
