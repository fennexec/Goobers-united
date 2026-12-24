package dev.malady.client.wear;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.malady.Malady;
import dev.malady.client.animation.Wound;
import dev.malady.client.dressing.DressingModel;
import dev.malady.injury.BodyPart;
import dev.malady.wear.WearSlot;
import dev.malady.wear.Wearable;
import dev.malady.wear.Wearing;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Draws what players wear besides armor, also on one's own arms in first person. */
public final class WearLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
	public static final RenderStateDataKey<List<WearRenderer.View>> KEY = RenderStateDataKey.create(() -> "malady worn");

	private static final Map<Wearable.Layer, ModelPart[]> ownBodies = new EnumMap<>(Wearable.Layer.class);

	private final Map<Wearable.Layer, DressingModel[]> bodies = new EnumMap<>(Wearable.Layer.class);

	private WearLayer(RenderLayerParent<AvatarRenderState, PlayerModel> parent, EntityModelSet models) {
		super(parent);
		for (Wearable.Layer layer : Wearable.Layer.values()) {
			bodies.put(layer, new DressingModel[] {new DressingModel(models.bakeLayer(location(layer, false)), false), new DressingModel(models.bakeLayer(location(layer, true)), true)});
		}
		ownBodies.clear(); // the resources were loaded again
	}

	private static ModelLayerLocation location(Wearable.Layer layer, boolean slim) {
		return new ModelLayerLocation(Malady.id("worn_" + layer.getSerializedName()), slim ? "slim" : "wide");
	}

	@SuppressWarnings("unchecked")
	static void register() {
		for (Wearable.Layer layer : Wearable.Layer.values()) {
			for (boolean slim : new boolean[] {false, true}) { // armor has wide arms on everyone
				EntityModelLayerRegistry.registerModelLayer(location(layer, slim), () -> DressingModel.create(slim && layer != Wearable.Layer.OVER_ARMOR, layer.thickness()));
			}
		}
		LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
			if (renderer instanceof AvatarRenderer<?> avatar) {
				helper.register(new WearLayer((RenderLayerParent<AvatarRenderState, PlayerModel>) (Object) avatar, context.getModelSet()));
			}
		});
	}

	public static List<WearRenderer.View> look(Player player, float partialTick, boolean firstPerson) {
		var worn = Wearing.all(player);
		if (worn.isEmpty()) {
			return List.of();
		}
		boolean slim = player instanceof AbstractClientPlayer seen && seen.getSkin().model() == PlayerModelType.SLIM;
		List<WearRenderer.View> views = new ArrayList<>();
		worn.forEach((slot, stack) -> views.add(new WearRenderer.View(player, slot, stack, slim, firstPerson, partialTick)));
		return views;
	}

	private static ResourceLocation texture(Wearable wearable) {
		return wearable.texture().map(id -> id.withPath(path -> "textures/entity/wear/" + path + ".png")).orElse(null);
	}

	@Override
	public void submit(PoseStack poses, SubmitNodeCollector collector, int light, AvatarRenderState state, float yRot, float xRot) {
		List<WearRenderer.View> look = state.getData(KEY);
		if (look == null || state.isInvisible) {
			return;
		}
		for (WearRenderer.View view : look) {
			WearRenderer renderer = WearRenderer.REGISTERED.get(view.stack().getItem());
			Wearable wearable = view.stack().get(Wearable.COMPONENT);
			if (renderer != null) {
				poses.pushPose();
				Wound.part(getParentModel(), view.slot().parts().getFirst()).translateAndRotate(poses);
				renderer.render(view, poses, collector, light);
				poses.popPose();
			} else if (wearable != null && texture(wearable) != null) {
				DressingModel body = bodies.get(wearable.layer())[state.skin.model() == PlayerModelType.SLIM ? 1 : 0];
				for (BodyPart part : view.slot().parts()) {
					collector.order(1).submitModel(body, new DressingModel.Worn(state, part), poses, RenderType.entityCutoutNoCull(texture(wearable)), light,
							LivingEntityRenderer.getOverlayCoords(state, 0), state.outlineColor, null);
				}
			}
		}
	}

	/** On an arm in first person, posed as Minecraft poses the arm itself. */
	public static void submitOwnArm(PoseStack poses, SubmitNodeCollector collector, int light, boolean right) {
		Player player = Minecraft.getInstance().player;
		if (player == null) {
			return;
		}
		BodyPart arm = right ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM;
		for (WearRenderer.View view : look(player, Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false), true)) {
			WearSlot slot = view.slot();
			WearRenderer renderer = WearRenderer.REGISTERED.get(view.stack().getItem());
			Wearable wearable = view.stack().get(Wearable.COMPONENT);
			if (renderer != null && slot.parts().getFirst() == arm) {
				poses.pushPose();
				poses.translate((right ? -5 : 5) / 16f, 2 / 16f, 0);
				poses.mulPose(Axis.ZP.rotation(right ? 0.1f : -0.1f));
				renderer.render(view, poses, collector, light);
				poses.popPose();
			} else if (renderer == null && wearable != null && texture(wearable) != null && slot.parts().contains(arm)) {
				ModelPart part = ownBody(wearable.layer(), view.slim()).getChild(right ? "right_arm" : "left_arm");
				part.getChild(right ? "right_sleeve" : "left_sleeve").visible = false;
				part.zRot = right ? 0.1f : -0.1f;
				collector.order(1).submitModelPart(part, poses, RenderType.entityCutoutNoCull(texture(wearable)), light, OverlayTexture.NO_OVERLAY, null);
			}
		}
	}

	private static ModelPart ownBody(Wearable.Layer layer, boolean slim) {
		EntityModelSet models = Minecraft.getInstance().getEntityModels();
		return ownBodies.computeIfAbsent(layer, key -> new ModelPart[] {models.bakeLayer(location(layer, false)), models.bakeLayer(location(layer, true))})[slim ? 1 : 0];
	}
}
