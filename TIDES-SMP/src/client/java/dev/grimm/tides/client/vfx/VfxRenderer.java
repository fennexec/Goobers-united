package dev.grimm.tides.client.vfx;

import com.geckolib.model.GeoModel;
import com.geckolib.renderer.GeoObjectRenderer;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import com.geckolib.renderer.layer.builtin.AutoGlowingGeoLayer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.vfx.VfxDefinition;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/** Draws the models of the running effects into the world. No entities are involved. */
final class VfxRenderer {

	private static final Map<VfxDefinition.Actor, GeoObjectRenderer<VfxActor, Void, GeoRenderState>> RENDERERS =
			new HashMap<>();

	private VfxRenderer() {}

	static void reload() {
		RENDERERS.clear();
	}

	static void render(LevelSubmitContext context) {
		Minecraft client = Minecraft.getInstance();
		ClientLevel level = client.level;
		if (level == null || VfxManager.active() == 0) {
			return;
		}
		float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		CameraRenderState camera = context.levelState().cameraRenderState;
		PoseStack poses = context.poseStack();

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
				float scale = definition.scaleAt(time);
				if (actor.alpha <= 0.01F || scale <= 0.01F) {
					continue;
				}
				Vec3 facing = facing(instance, definition, actor.position, time);

				int light = definition.look().fullbright() ? LightCoordsUtil.FULL_BRIGHT : light(level, actor.position);
				poses.pushPose();
				poses.translate(actor.position.subtract(camera.pos));
				// The front of a Blockbench model is north (-Z).
				poses.rotate(Axis.YP, (float) (Math.atan2(-facing.x, -facing.z)
						+ Math.toRadians(definition.look().spin() * time)));
				poses.rotate(Axis.XP, (float) Math.asin(Math.clamp(facing.y, -1, 1)));
				poses.scale(scale, scale, scale);
				try {
					renderer(definition).performRenderPass(actor, null, poses, context.submitNodeCollector(),
							camera, light, partialTick);
				} catch (RuntimeException e) {
					actor.broken = true;
					TidesSMP.LOGGER.error("Could not draw effect model {}", definition.model(), e);
				}
				poses.popPose();
			}
		}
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

	private static int light(ClientLevel level, Vec3 position) {
		BlockPos pos = BlockPos.containing(position);
		return LightCoordsUtil.pack(level.getBrightness(LightLayer.BLOCK, pos),
				level.getBrightness(LightLayer.SKY, pos));
	}

	private static GeoObjectRenderer<VfxActor, Void, GeoRenderState> renderer(VfxDefinition.Actor definition) {
		return RENDERERS.computeIfAbsent(definition, VfxRenderer::create);
	}

	private static GeoObjectRenderer<VfxActor, Void, GeoRenderState> create(VfxDefinition.Actor definition) {
		GeoObjectRenderer<VfxActor, Void, GeoRenderState> renderer = new GeoObjectRenderer<>(new Model(definition)) {
			@Override
			public void adjustRenderPose(RenderPassInfo<GeoRenderState> pass) {
				// The default centres the model on a block; effects are placed at their own position.
			}

			@Override
			public RenderType getRenderType(GeoRenderState state, Identifier texture) {
				return RenderTypes.entityTranslucent(texture);
			}

			@Override
			public int getRenderColor(VfxActor actor, Void unused, float partialTick) {
				int tint = actor.definition.look().tint();
				return ARGB.color(Math.round(actor.alpha * 255), tint >> 16 & 255, tint >> 8 & 255, tint & 255);
			}
		};
		renderer.withScale(definition.look().scale());
		if (definition.look().glow()) {
			renderer.withRenderLayer(new AutoGlowingGeoLayer<>(renderer));
		}
		return renderer;
	}

	/** Takes the three asset references straight from the definition. */
	private static final class Model extends GeoModel<VfxActor> {
		private final VfxDefinition.Actor definition;

		Model(VfxDefinition.Actor definition) {
			this.definition = definition;
		}

		@Override
		public Identifier getModelResource(GeoRenderState state) {
			return definition.model();
		}

		@Override
		public Identifier getTextureResource(GeoRenderState state) {
			return definition.texture();
		}

		@Override
		public Identifier getAnimationResource(VfxActor actor) {
			return definition.animations().orElse(definition.model());
		}
	}
}
