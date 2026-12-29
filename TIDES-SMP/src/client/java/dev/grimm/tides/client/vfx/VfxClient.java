package dev.grimm.tides.client.vfx;

import dev.grimm.tides.content.TidesParticles;
import dev.grimm.tides.vfx.VfxPayloads;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.server.packs.PackType;

/** Wires the visual effect system into the client. */
public final class VfxClient {

	private VfxClient() {}

	public static void init() {
		ResourceLoader.get(PackType.CLIENT_RESOURCES)
				.registerReloadListener(dev.grimm.tides.TidesSMP.id("vfx"), new VfxLibrary());
		ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(dev.grimm.tides.TidesSMP.id("ability_icons"),
				(net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager ->
						dev.grimm.tides.client.ability.AbilityIcons.reload());

		// Life, gravity, friction, rise, sway, size from and to, fade from, frames, bright, spin.
		register(TidesParticles.GLINT, new TidesParticle.Behaviour(7, 12, 0, 0.9F, 0, 0, 0.22F, 0.16F, 0.7F,
				TidesParticle.Frames.LIFETIME, true, 0, 1));
		register(TidesParticles.MOTE, new TidesParticle.Behaviour(22, 36, 0, 0.94F, 0.12F, 0.5F, 0.13F, 0.06F, 0.5F,
				TidesParticle.Frames.LIFETIME, true, 0, 0.9F));
		register(TidesParticles.WISP, new TidesParticle.Behaviour(14, 24, 0, 0.93F, 0.5F, 0.25F, 0.3F, 0.1F, 0.55F,
				TidesParticle.Frames.LOOP, true, 0, 0.95F));
		register(TidesParticles.RUNE, new TidesParticle.Behaviour(26, 40, 0, 0.9F, 0.25F, 0, 0.2F, 0.2F, 0.6F,
				TidesParticle.Frames.LOOP, true, 0, 1));
		register(TidesParticles.SHARD, new TidesParticle.Behaviour(14, 24, 1F, 0.93F, 0, 0, 0.16F, 0.11F, 0.7F,
				TidesParticle.Frames.FIXED, true, 0.35F, 1));
		register(TidesParticles.VEIL, new TidesParticle.Behaviour(20, 32, 0, 0.9F, 0.3F, 0.15F, 0.14F, 0.34F, 0.3F,
				TidesParticle.Frames.LIFETIME, false, 0, 0.7F));
		CameraShake.init();

		ClientPlayNetworking.registerGlobalReceiver(VfxPayloads.Play.TYPE,
				(payload, context) -> VfxManager.play(context.client(), payload));
		ClientPlayNetworking.registerGlobalReceiver(VfxPayloads.Stop.TYPE,
				(payload, context) -> VfxManager.stop(payload.instance()));
		ClientTickEvents.END_CLIENT_TICK.register(VfxManager::tick);
		LevelRenderEvents.COLLECT_SUBMITS.register(VfxRenderer::render);
	}

	private static void register(net.minecraft.core.particles.ParticleType<net.minecraft.core.particles.ColorParticleOption> type,
			TidesParticle.Behaviour behaviour) {
		ParticleProviderRegistry.getInstance().register(type, sprites -> (options, level, x, y, z, xSpeed, ySpeed, zSpeed, random) ->
				new TidesParticle(level, x, y, z, xSpeed, ySpeed, zSpeed, options, sprites, behaviour));
	}
}
