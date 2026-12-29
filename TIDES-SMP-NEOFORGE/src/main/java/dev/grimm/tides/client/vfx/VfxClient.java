package dev.grimm.tides.client.vfx;

import dev.grimm.tides.client.platform.ClientPlayNetworking;
import dev.grimm.tides.client.platform.ClientTickEvents;
import dev.grimm.tides.content.TidesParticles;
import dev.grimm.tides.vfx.VfxPayloads;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Wires the visual effect system into the client. */
public final class VfxClient {

	private static final float PARTICLE_SCALE = 0.45F;

	private VfxClient() {}

	public static void init(IEventBus modBus) {
		modBus.addListener(RegisterParticleProvidersEvent.class, event -> {
			// Life, gravity, friction, rise, sway, size from and to, fade from, frames, bright, spin.
			register(event, TidesParticles.GLINT, new TidesParticle.Behaviour(7, 12, 0, 0.9F, 0, 0, 0.22F, 0.16F, 0.7F,
					TidesParticle.Frames.LIFETIME, true, 0, 1));
			register(event, TidesParticles.MOTE, new TidesParticle.Behaviour(22, 36, 0, 0.94F, 0.12F, 0.5F, 0.13F, 0.06F, 0.5F,
					TidesParticle.Frames.LIFETIME, true, 0, 0.9F));
			register(event, TidesParticles.WISP, new TidesParticle.Behaviour(14, 24, 0, 0.93F, 0.5F, 0.25F, 0.3F, 0.1F, 0.55F,
					TidesParticle.Frames.LOOP, true, 0, 0.95F));
			register(event, TidesParticles.RUNE, new TidesParticle.Behaviour(26, 40, 0, 0.9F, 0.25F, 0, 0.2F, 0.2F, 0.6F,
					TidesParticle.Frames.LOOP, true, 0, 1));
			register(event, TidesParticles.SHARD, new TidesParticle.Behaviour(14, 24, 1F, 0.93F, 0, 0, 0.16F, 0.11F, 0.7F,
					TidesParticle.Frames.FIXED, true, 0.35F, 1));
			register(event, TidesParticles.VEIL, new TidesParticle.Behaviour(20, 32, 0, 0.9F, 0.3F, 0.15F, 0.14F, 0.34F, 0.3F,
					TidesParticle.Frames.LIFETIME, false, 0, 0.7F));
		});
		ClientPlayNetworking.registerGlobalReceiver(VfxPayloads.Play.TYPE,
				(payload, context) -> VfxManager.play(context.client(), payload));
		ClientPlayNetworking.registerGlobalReceiver(VfxPayloads.Stop.TYPE,
				(payload, context) -> VfxManager.stop(payload.instance()));
		ClientTickEvents.END_CLIENT_TICK.register(VfxManager::tick);
		CameraShake.init();
		NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, event -> {
			if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
				VfxRenderer.render(event);
			}
		});
	}

	private static void register(RegisterParticleProvidersEvent event,
			net.minecraft.core.particles.ParticleType<net.minecraft.core.particles.ColorParticleOption> type,
			TidesParticle.Behaviour behaviour) {
		event.registerSpriteSet(type, sprites -> (options, level, x, y, z, xSpeed, ySpeed, zSpeed) ->
				new TidesParticle(level, x, y, z, xSpeed, ySpeed, zSpeed, options, sprites, behaviour));
	}

	public static void reloadListeners(RegisterClientReloadListenersEvent event) {
		event.registerReloadListener(new VfxLibrary());
		event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager ->
				dev.grimm.tides.client.ability.AbilityIcons.reload());
	}
}
