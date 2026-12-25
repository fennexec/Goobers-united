package dev.malady.client.agility;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.agility.Doors;
import dev.malady.client.animation.FirstPersonArm;
import dev.malady.client.animation.Reaching;
import dev.malady.injury.Trauma;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** A hand on the handle of a door, or a shoulder against it. */
public final class DoorHands {
	private static final float OPENS = 11;
	private static final float BARGES = 13;
	/** Players are seen where they were about so many ticks ago. */
	private static final float SEEN_LATE = 2;
	private static final Vector3f AWAY = new Vector3f(0.45f, -1.15f, -0.4f);
	/** The arm before the chest, as it hits the door: see {@link FirstPersonArm}. */
	private static final Vector3f SHIELD = new Vector3f(-0.3f, -0.2f, -0.72f);
	private static final Vector3f SHIELD_WAY = new Vector3f(-0.95f, 0.2f, -0.22f);

	/**
	 * @param weight against the normal pose, 0 to 1
	 * @param handle in the world, null when barging
	 */
	public record Pose(boolean barges, boolean right, float ticks, float weight, Vec3 handle) {
		/** The blow of the door, 1 and then fading. */
		private float jolt() {
			return ticks < 1.5f ? 0 : (float) Math.exp(-(ticks - 1.5f) * 0.45f);
		}
	}

	/** With the handle in pixels of the model. */
	public record InModel(Pose pose, Vector3f handle) {
	}

	public static final RenderStateDataKey<InModel> KEY = RenderStateDataKey.create(() -> "malady door");

	private DoorHands() {
	}

	/** Null for whoever has nothing to do with a door. */
	public static Pose of(Player player, float partialTick) {
		Doors.Touch touch = Doors.of(player);
		if (touch == null || Trauma.collapsed(player) || AgilityClient.over(player, partialTick) != null || Hanging.of(player, partialTick) != null) {
			return null;
		}
		float ticks = player.level().getGameTime() - touch.since() + partialTick - (player == Minecraft.getInstance().player ? 0 : SEEN_LATE);
		if (ticks <= 0 || ticks >= (touch.barges() ? BARGES : OPENS)) {
			return null;
		}
		if (touch.barges()) {
			return new Pose(true, touch.right(), ticks, smooth(ticks / 2) * (1 - smooth((ticks - 6) / (BARGES - 6))), null);
		}
		Vec3 handle = DoorSwings.handle(touch.door(), player.getPosition(partialTick), partialTick);
		return handle == null ? null : new Pose(false, touch.right(), ticks, smooth(ticks / 2.5f) * (1 - smooth((ticks - 6.5f) / (OPENS - 6.5f))), handle);
	}

	private static float smooth(float at) {
		return (float) Mth.smoothstep(Mth.clamp(at, 0, 1));
	}

	// ------------------------------------------------------------------ as others see it

	public static void apply(HumanoidModel<?> model, InModel door) {
		Pose pose = door.pose;
		int side = pose.right ? -1 : 1; // 1 is the left
		ModelPart arm = pose.right ? model.rightArm : model.leftArm;
		ModelPart other = pose.right ? model.leftArm : model.rightArm;
		float weight = pose.weight;
		if (!pose.barges) {
			AgilityPose.bend(model, 0.1f * weight);
			Reaching.aim(arm, door.handle, weight);
			return;
		}
		// The shoulder goes first, with the arm close to the chest; the legs run on
		float twist = side * 0.95f * weight;
		model.body.yRot = Mth.lerp(weight, model.body.yRot, twist);
		for (ModelPart part : new ModelPart[] {model.leftArm, model.rightArm}) {
			float x = part.x;
			part.x = x * Mth.cos(twist);
			part.z -= x * Mth.sin(twist);
		}
		AgilityPose.bend(model, (0.34f - 0.22f * pose.jolt()) * weight); // the door throws one back a little
		Reaching.aim(arm, new Vector3f(arm.x - side * 5, arm.y + 7, arm.z - 5), weight);
		Reaching.aim(other, new Vector3f(other.x + side * 4, other.y + 5, other.z - 7), 0.8f * weight);
		model.head.xRot += 0.22f * weight;
		model.head.zRot -= side * 0.16f * weight;
	}

	// ------------------------------------------------------------------ first person

	/** Raises the arm that takes the blow. */
	static void shield(PoseStack poses, Pose pose) {
		Vector3f hand = new Vector3f(AWAY).lerp(new Vector3f(SHIELD).add(0, -0.05f * pose.jolt(), 0.16f * pose.jolt()), pose.weight);
		FirstPersonArm.place(poses, hand, FirstPersonArm.turn(SHIELD_WAY.x, SHIELD_WAY.y, SHIELD_WAY.z, 0), pose.right);
	}

	/** How the view leans, in degrees: to the side and down. */
	static float[] lean(Pose pose) {
		return pose.barges ? new float[] {(pose.right ? -5 : 5) * pose.weight, 3 * pose.weight + 4 * pose.jolt()} : new float[2];
	}
}
