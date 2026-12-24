package dev.malady.client.dressing;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.malady.client.animation.Wound;
import dev.malady.injury.BodyPart;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.TippableArrowRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelType;

/** Draws wounds, bandages, rags and splints on players, and on one's own arms in first person. */
public final class DressingLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
	private static final float PIXEL = 1 / 16f;
	private static final float THICKNESS = 0.32f;

	private final DressingModel wide;
	private final DressingModel slim;
	private final ModelPart arrow;

	private DressingLayer(RenderLayerParent<AvatarRenderState, PlayerModel> parent, EntityModelSet models) {
		super(parent);
		wide = new DressingModel(models.bakeLayer(DressingModel.WIDE), false);
		slim = new DressingModel(models.bakeLayer(DressingModel.SLIM), true);
		arrow = models.bakeLayer(ModelLayers.ARROW);
	}

	@SuppressWarnings("unchecked")
	public static void register() {
		EntityModelLayerRegistry.registerModelLayer(DressingModel.WIDE, () -> DressingModel.create(false, THICKNESS));
		EntityModelLayerRegistry.registerModelLayer(DressingModel.SLIM, () -> DressingModel.create(true, THICKNESS));
		LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
			if (renderer instanceof AvatarRenderer<?> avatar) {
				helper.register(new DressingLayer((RenderLayerParent<AvatarRenderState, PlayerModel>) (Object) avatar, context.getModelSet()));
			}
		});
	}

	@Override
	public void submit(PoseStack poses, SubmitNodeCollector collector, int light, AvatarRenderState state, float yRot, float xRot) {
		WoundLook look = WoundLook.of(state);
		if (look == WoundLook.NONE || state.isInvisible) {
			return;
		}
		DressingModel model = state.skin.model() == PlayerModelType.SLIM ? slim : wide;
		int order = 1; // all lie in one plane, the last on top
		for (WoundLook.Layer layer : look.layers()) {
			collector.order(order++).submitModel(model, new DressingModel.Worn(state, layer.part()), poses, model.renderType(layer.texture()), light,
					LivingEntityRenderer.getOverlayCoords(state, 0), state.outlineColor, null);
		}
		for (WoundLook.Stuck stuck : look.stuck()) {
			poses.pushPose();
			Wound.part(getParentModel(), stuck.part()).translateAndRotate(poses);
			var at = Wound.middle(stuck.part());
			boolean limb = stuck.part() != BodyPart.HEAD && stuck.part() != BodyPart.TORSO;
			if (stuck.second()) {
				at.add(limb ? 0 : 2, 3, 0);
			}
			poses.translate(at.x * PIXEL, at.y * PIXEL, (-(stuck.part() == BodyPart.HEAD ? 4 : 2) - 6 * stuck.out()) * PIXEL);
			poses.mulPose(Axis.YP.rotationDegrees(-78)); // its tip is at +x
			poses.mulPose(Axis.ZP.rotationDegrees(18));
			poses.scale(0.8f, 0.8f, 0.8f);
			collector.submitModelPart(arrow, poses, RenderType.entityCutoutNoCull(TippableArrowRenderer.NORMAL_ARROW_LOCATION), light, OverlayTexture.NO_OVERLAY, null);
			poses.popPose();
		}
	}

	private static ModelPart[] ownArms;

	/** On an arm in first person, posed as Minecraft poses the arm itself. */
	public static void submitOwnArm(PoseStack poses, SubmitNodeCollector collector, int light, boolean right) {
		Player player = Minecraft.getInstance().player;
		WoundLook look = player == null ? WoundLook.NONE : WoundLook.of(player, Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false));
		if (look == WoundLook.NONE) {
			return;
		}
		if (ownArms == null) {
			EntityModelSet models = Minecraft.getInstance().getEntityModels();
			ownArms = new ModelPart[4];
			for (int i = 0; i < 4; i++) {
				ModelPart arm = models.bakeLayer(i < 2 ? DressingModel.WIDE : DressingModel.SLIM).getChild(i % 2 == 0 ? "right_arm" : "left_arm");
				arm.getChild(i % 2 == 0 ? "right_sleeve" : "left_sleeve").visible = false;
				arm.zRot = i % 2 == 0 ? 0.1f : -0.1f;
				ownArms[i] = arm;
			}
		}
		boolean slim = Minecraft.getInstance().player.getSkin().model() == PlayerModelType.SLIM;
		ModelPart arm = ownArms[(slim ? 2 : 0) + (right ? 0 : 1)];
		int order = 1;
		for (WoundLook.Layer layer : look.layers()) {
			if (layer.part() == (right ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM)) {
				collector.order(order++).submitModelPart(arm, poses, RenderType.entityCutoutNoCull(layer.texture()), light, OverlayTexture.NO_OVERLAY, null);
			}
		}
	}
}
