package dev.grimm.tides.client.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.vfx.VfxDefinition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoObjectRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;
import software.bernie.geckolib.util.Color;

import java.util.HashMap;
import java.util.Map;

/** Draws the models of the running effects into the world. No entities are involved. */
final class VfxRenderer {

	private static final Map<VfxDefinition.Actor, GeoObjectRenderer<VfxActor>> RENDERERS = new HashMap<>();

	private VfxRenderer() {}

	static void reload() {
		RENDERERS.clear();
	}

	static void render(RenderLevelStageEvent event) {
		Minecraft client = Minecraft.getInstance();
		ClientLevel level = client.level;
		PoseStack poses = event.getPoseStack();
		if (level == null || poses == null || VfxManager.active() == 0) {
			return;
		}
		float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
		Vec3 camera = event.getCamera().getPosition();
		MultiBufferSource.BufferSource buffers = client.renderBuffers().bufferSource();

		for (VfxInstance instance : VfxManager.instances()) {
			instance.follow(level, partialTick);
			// Your own aura would fill the screen in first person.
			if (instance.ambient && client.options.getCameraType().isFirstPerson()
					&& client.player != null && instance.sourceId() == client.player.getId()) {
				continue;
			}
			for (VfxActor actor : instance.actors) {
				VfxDefinition.Actor definition = actor.definition;
				double time = instance.age + partialTick - definition.start();
				if (actor.broken || time < 0 || time >= definition.duration()) {
					continue;
				}
				actor.position = definition.positionAt(time, instance::position);
				actor.alpha = definition.alphaAt(time);
				actor.time = time;
				float scale = definition.scaleAt(time);
				if (actor.alpha <= 0.01F || scale <= 0.01F) {
					continue;
				}
				Vec3 facing = facing(instance, definition, actor.position, time);

				int light = definition.look().fullbright() ? LightTexture.FULL_BRIGHT
						: LevelRenderer.getLightColor(level, BlockPos.containing(actor.position));
				poses.pushPose();
				poses.translate(actor.position.x - camera.x, actor.position.y - camera.y, actor.position.z - camera.z);
				// The front of a Blockbench model is north (-Z).
				poses.mulPose(Axis.YP.rotation((float) (Math.atan2(-facing.x, -facing.z)
						+ Math.toRadians(definition.look().spin() * time))));
				poses.mulPose(Axis.XP.rotation((float) Math.asin(Math.clamp(facing.y, -1, 1))));
				poses.scale(scale, scale, scale);
				try {
					renderer(definition).render(poses, actor, buffers, null, null, light, partialTick);
				} catch (RuntimeException e) {
					actor.broken = true;
					TidesSMP.LOGGER.error("Could not draw effect model {}", definition.model(), e);
				}
				poses.popPose();
			}
		}
		buffers.endBatch();
	}

	/** The unit direction the front of the model points. */
	private static Vec3 facing(VfxInstance instance, VfxDefinition.Actor definition, Vec3 position, double time) {
		Vec3 forward = instance.position(definition.anchor(), new Vec3(0, 0, 1))
				.subtract(instance.anchor(definition.anchor()));
		Vec3 facing = switch (definition.face()) {
			case FORWARD -> forward;
			case ANCHOR -> instance.anchor(definition.anchor()).subtract(position);
			case TRAVEL -> definition.positionAt(time + 0.5, instance::position)
					.subtract(definition.positionAt(time - 0.5, instance::position));
		};
		return facing.lengthSqr() < 1.0E-4 ? forward.normalize() : facing.normalize();
	}

	private static GeoObjectRenderer<VfxActor> renderer(VfxDefinition.Actor definition) {
		return RENDERERS.computeIfAbsent(definition, VfxRenderer::create);
	}

	private static GeoObjectRenderer<VfxActor> create(VfxDefinition.Actor definition) {
		GeoObjectRenderer<VfxActor> renderer = new GeoObjectRenderer<>(new Model(definition)) {
			/** GeckoLib centres an object on a block; effects are placed at their own position. */
			@Override
			public void preRender(PoseStack poseStack, VfxActor animatable, BakedGeoModel model,
					MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender, float partialTick,
					int packedLight, int packedOverlay, int colour) {
				this.objectRenderTranslations = new Matrix4f(poseStack.last().pose());
				scaleModelForRender(this.scaleWidth, this.scaleHeight, poseStack, animatable, model, isReRender,
						partialTick, packedLight, packedOverlay);
			}

			@Override
			public RenderType getRenderType(VfxActor animatable, ResourceLocation texture,
					MultiBufferSource bufferSource, float partialTick) {
				return RenderType.entityTranslucent(texture);
			}

			@Override
			public Color getRenderColor(VfxActor actor, float partialTick, int packedLight) {
				int tint = actor.definition.look().tint();
				return new Color(Math.round(actor.alpha * 255) << 24 | tint & 0xFFFFFF);
			}
		};
		renderer.withScale(definition.look().scale());
		if (definition.look().glow()) {
			renderer.addRenderLayer(new AutoGlowingGeoLayer<>(renderer));
		}
		return renderer;
	}

	/** Takes the three asset references straight from the definition; GeckoLib 4 keeps models in geo/. */
	private static final class Model extends GeoModel<VfxActor> {
		private final VfxDefinition.Actor definition;

		Model(VfxDefinition.Actor definition) {
			this.definition = definition;
		}

		@Override
		public ResourceLocation getModelResource(VfxActor actor) {
			return definition.model().withPath(path -> "geo/" + path + ".geo.json");
		}

		@Override
		public ResourceLocation getTextureResource(VfxActor actor) {
			return definition.texture();
		}

		@Override
		public ResourceLocation getAnimationResource(VfxActor actor) {
			return definition.animations().orElse(definition.model()).withPath(path -> "animations/" + path + ".animation.json");
		}
	}
}
