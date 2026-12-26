package dev.bellum.client.bench;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Hands at the bench: one's own before the eyes, and those of others at the same places. */
public final class BenchArms {
	/** As thick as that, and somewhat longer, so that they reach out of the picture. */
	private static final float THICK = 0.66f / BenchClient.SCALE;
	private static final float LONG = 1.75f;

	private BenchArms() {
	}

	/** In the bench's space: the palm at a place, the arm coming from another. */
	static void submit(PoseStack poses, SubmitNodeCollector collector, LocalPlayer player, boolean right, Vector3f at, Vector3f from, int light) {
		int side = right ? 1 : -1;
		Vector3f way = new Vector3f(at).sub(from).normalize();
		poses.pushPose();
		poses.translate(at.x, at.y, at.z);
		// Minecraft's arm points along y: first to where it reaches, then around itself, so that its inner side is at the work
		poses.mulPose(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), way));
		poses.mulPose(new Quaternionf().rotationY(side * 0.5f));
		poses.scale(THICK, THICK * LONG, THICK);
		poses.translate(side * 1 / 16f, -8.6f / 16, 0);
		poses.mulPose(new Quaternionf().rotationZ(-side * 0.1f));
		poses.translate(side * 5 / 16f, -2 / 16f, 0);
		AvatarRenderer<AbstractClientPlayer> renderer = Minecraft.getInstance().getEntityRenderDispatcher().getPlayerRenderer(player);
		var skin = player.getSkin().body().texturePath();
		if (right) {
			renderer.renderRightHand(poses, collector, light, skin, player.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE));
		} else {
			renderer.renderLeftHand(poses, collector, light, skin, player.isModelPartShown(PlayerModelPart.LEFT_SLEEVE));
		}
		poses.popPose();
	}

	/** Of the whole body as others see it. After everything else that moves the arms. */
	public static void apply(BenchClient.Reach reach, HumanoidModel<?> model, HumanoidRenderState state) {
		reach(model.rightArm, reach.right(), state, 1);
		reach(model.leftArm, reach.left(), state, -1);
		Vec3 middle = reach.right().add(reach.left()).scale(0.5).subtract(state.x, state.y + 1.5, state.z).yRot(state.bodyRot * Mth.DEG_TO_RAD);
		model.head.yRot = Mth.clamp((float) -Mth.atan2(middle.x, middle.z), -0.9f, 0.9f);
		model.head.xRot = Mth.clamp((float) Mth.atan2(-middle.y, middle.horizontalDistance()), 0, 0.9f);
	}

	private static void reach(ModelPart arm, Vec3 to, HumanoidRenderState state, int side) {
		// With the body turned to z, its left is at x
		Vec3 way = to.subtract(state.x, state.y, state.z).yRot(state.bodyRot * Mth.DEG_TO_RAD).subtract(-side * 0.3, 1.3, 0);
		arm.xRot = (float) Mth.atan2(-way.horizontalDistance(), -way.y);
		arm.yRot = (float) Mth.atan2(-way.x, way.z);
		arm.zRot = 0;
	}
}
