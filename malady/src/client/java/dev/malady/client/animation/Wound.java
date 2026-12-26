package dev.malady.client.animation;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.client.mixin.LivingEntityRendererInvoker;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Trauma;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Where a part of a player's body is in the world, just as it is drawn: standing, lying, walking or holding out an arm.
 *
 * @param place  its surface, on the side from which it was asked
 * @param down   from its upper to its lower end, of length 1
 * @param out    out of that side, of length 1
 * @param behind whether it is seen from behind
 */
public record Wound(Vec3 place, Vec3 down, Vec3 out, boolean behind) {
	private static final float PIXEL = 1 / 16f;
	/** Hands move a little more than they do in the close-up, to be seen. */
	private static final double HAND = 1.3 * PIXEL * 0.9375;
	/** Finding a wound poses its owner, who may be tending a wound as well, and so on. */
	private static boolean finding;

	/** Null while another one is being found. */
	public static Wound find(AbstractClientPlayer patient, BodyPart part, Vec3 seenFrom, float partialTick) {
		return find(patient, part, 0, seenFrom, partialTick);
	}

	/** @param lower so many pixels nearer to the end of the part, as a wrist is */
	public static Wound find(AbstractClientPlayer patient, BodyPart part, float lower, Vec3 seenFrom, float partialTick) {
		if (finding) {
			return null;
		}
		finding = true;
		try {
			AvatarRenderer<AbstractClientPlayer> renderer = Minecraft.getInstance().getEntityRenderDispatcher().getPlayerRenderer(patient);
			AvatarRenderState state = renderer.createRenderState(patient, partialTick);
			PlayerModel model = renderer.getModel();
			model.setupAnim(state);
			PoseStack poses = new PoseStack();
			poses.mulPose(toBlocks(renderer, state));
			model.root().translateAndRotate(poses);
			part(model, part).translateAndRotate(poses);
			Matrix4f matrix = poses.last().pose();
			Vec3 feet = new Vec3(state.x, state.y, state.z).add(renderer.getRenderOffset(state));
			Vector3f middle = matrix.transformPosition(middle(part).add(0, lower, 0).mul(PIXEL));
			Vector3f down = matrix.transformDirection(new Vector3f(0, 1, 0)).normalize();
			Vector3f front = matrix.transformDirection(new Vector3f(0, 0, -1));
			Vec3 center = feet.add(new Vec3(middle));
			Vec3 towards = seenFrom.subtract(center);
			Vec3 across = towards.subtract(new Vec3(down).scale(towards.dot(new Vec3(down)))).normalize(); // out of the side, not the end
			return new Wound(center.add(across.scale(thick(part) * PIXEL * 0.9375 * state.scale)), new Vec3(down), across, across.dot(new Vec3(front)) < 0);
		} finally {
			finding = false;
		}
	}

	/** Where a hand is that works at it: see {@link dev.malady.treatment.TreatWork}. */
	public Vec3 hand(float along, float across, float off) {
		return place.add(down.scale(along * HAND)).add(down.cross(out).scale(across * HAND)).add(out.scale(off * HAND));
	}

	/** The same in pixels of a model that is posed, at the front of a part of its own. */
	static Vector3f onOwn(HumanoidModel<?> model, BodyPart part, float lower) {
		ModelPart on = part(model, part);
		return middle(part).add(0, lower, -thick(part)).rotate(new Quaternionf().rotationZYX(on.zRot, on.yRot, on.xRot)).add(on.x, on.y, on.z);
	}

	public static ModelPart part(HumanoidModel<?> model, BodyPart part) {
		return switch (part) {
			case HEAD -> model.head;
			case TORSO -> model.body;
			case RIGHT_ARM -> model.rightArm;
			case LEFT_ARM -> model.leftArm;
			case RIGHT_LEG -> model.rightLeg;
			case LEFT_LEG -> model.leftLeg;
		};
	}

	/** Where the dressing is, in pixels of the part. */
	public static Vector3f middle(BodyPart part) {
		return switch (part) {
			case HEAD -> new Vector3f(0, -5, 0);
			case TORSO, RIGHT_LEG, LEFT_LEG -> new Vector3f(0, 6, 0);
			case RIGHT_ARM -> new Vector3f(-1, 5, 0);
			case LEFT_ARM -> new Vector3f(1, 5, 0);
		};
	}

	private static float thick(BodyPart part) {
		return part == BodyPart.HEAD ? 4.5f : 2.5f;
	}

	/** From a model, in blocks, to the world around the player's feet: what LivingEntityRenderer does before it draws. */
	private static Matrix4f toBlocks(AvatarRenderer<?> renderer, AvatarRenderState state) {
		var invoker = (LivingEntityRendererInvoker) renderer;
		PoseStack poses = new PoseStack();
		Direction bed = state.bedOrientation;
		if (state.hasPose(Pose.SLEEPING) && bed != null) {
			float back = state.eyeHeight - 0.1f;
			poses.translate(-bed.getStepX() * back, 0, -bed.getStepZ() * back);
		}
		poses.scale(state.scale, state.scale, state.scale);
		invoker.malady$setupRotations(state, poses, state.bodyRot, state.scale);
		poses.scale(-1, -1, 1);
		invoker.malady$scale(state, poses);
		poses.translate(0, -1.501f, 0);
		return new Matrix4f(poses.last().pose());
	}

	/** A place in the world, in the pixels of a player's model that is about to be drawn. */
	public static Vector3f inModel(AvatarRenderer<?> renderer, AvatarRenderState state, Vec3 place) {
		Vec3 feet = new Vec3(state.x, state.y, state.z).add(renderer.getRenderOffset(state));
		return toBlocks(renderer, state).invert().transformPosition(place.subtract(feet).toVector3f()).div(PIXEL);
	}

	/** Whether a player lies, and has no shoulders to the left and right for one who stands before them. */
	public static boolean lies(AbstractClientPlayer player) {
		return Trauma.collapsed(player) || player.isSleeping();
	}
}
