package dev.malady.client.dressing;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.malady.Malady;
import dev.malady.client.animation.Wound;
import dev.malady.injury.BodyPart;
import dev.malady.injury.ForeignBody;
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
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelType;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;

/** Draws wounds, bandages, rags and splints on players, and on one's own arms in first person. */
public final class DressingLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
	private static final float PIXEL = 1 / 16f;
	private static final float THICKNESS = 0.32f;

	private final DressingModel wide;
	private final DressingModel slim;
	private final ModelPart arrow;
	private final ModelPart shard = box(0.25f, 0.65f, 0.6f);
	private final ModelPart slug = box(0.9f, 0.9f, 0.9f);
	/** Plain metal, tinted in the colour of the thing. */
	private static final ResourceLocation SMALL = Malady.id("textures/entity/wound/metal.png");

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
			if (stuck.what().body().shape().small()) {
				submitSmall(poses, collector, light, stuck);
				poses.popPose();
				continue;
			}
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

	/** Splinters stick out of the wound here and there; a bullet is only seen as it comes out. */
	private void submitSmall(PoseStack poses, SubmitNodeCollector collector, int light, WoundLook.Stuck stuck) {
		boolean shards = stuck.what().body().shape() == ForeignBody.Shape.SHARD;
		boolean limb = stuck.part() != BodyPart.HEAD && stuck.part() != BodyPart.TORSO;
		int count = Math.min(stuck.what().count(), 5);
		for (int i = shards ? 0 : count - 1; i < count; i++) {
			float out = i == count - 1 ? stuck.out() : 0;
			if (!shards && out == 0) {
				return;
			}
			var at = Wound.middle(stuck.part());
			if (stuck.second()) {
				at.add(limb ? 0 : 2, 3, 0);
			}
			if (shards) { // along the wound, which runs down a limb and across the rest
				float along = (i - (count - 1) / 2f) * 0.9f;
				float across = i % 2 == 0 ? 0.25f : -0.35f;
				at.add(limb ? across : along, limb ? along : across, 0);
			}
			poses.pushPose();
			poses.translate(at.x * PIXEL, at.y * PIXEL, (-(stuck.part() == BodyPart.HEAD ? 4 : 2) - 0.1f - 4 * out) * PIXEL);
			if (shards) {
				poses.mulPose(Axis.ZP.rotationDegrees(47 * i));
				poses.mulPose(Axis.XP.rotationDegrees(i % 2 == 0 ? 25 : -30));
			}
			collector.submitModelPart(shards ? shard : slug, poses, RenderType.entityCutoutNoCull(SMALL), light, OverlayTexture.NO_OVERLAY, null, 0xFF000000 | stuck.what().body().colour(), null);
			poses.popPose();
		}
	}

	private static ModelPart box(float width, float height, float depth) {
		return new ModelPart(List.of(new ModelPart.Cube(0, 0, -width / 2, -height / 2, -depth, width, height, depth * 1.5f, 0, 0, 0, false, 16, 16, EnumSet.allOf(Direction.class))), Map.of());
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
