package dev.grimm.tides.client.vfx;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.content.TidesParticles;
import dev.grimm.tides.vfx.VfxPayloads;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.client.particle.FlameParticle;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.server.packs.PackType;

/** Wires the visual effect system into the client. */
public final class VfxClient {

	private static final float PARTICLE_SCALE = 0.45F;

	private VfxClient() {}

	public static void init() {
		ResourceLoader.get(PackType.CLIENT_RESOURCES)
				.registerReloadListener(TidesSMP.id("vfx"), new VfxLibrary());

		for (SimpleParticleType particle : new SimpleParticleType[] {TidesParticles.SPECTRAL_EMBER,
				TidesParticles.SPECTRAL_SPARK, TidesParticles.FROST_MOTE, TidesParticles.STORM_SPARK,
				TidesParticles.RADIANT_MOTE}) {
			// A shrinking glow like a flame, small enough not to block the view up close.
			ParticleProviderRegistry.getInstance().register(particle, sprites -> {
				FlameParticle.Provider flame = new FlameParticle.Provider(sprites);
				return (type, level, x, y, z, xSpeed, ySpeed, zSpeed, random) ->
						flame.createParticle(type, level, x, y, z, xSpeed, ySpeed, zSpeed, random).scale(PARTICLE_SCALE);
			});
		}

		ClientPlayNetworking.registerGlobalReceiver(VfxPayloads.Play.TYPE,
				(payload, context) -> VfxManager.play(context.client(), payload));
		ClientPlayNetworking.registerGlobalReceiver(VfxPayloads.Stop.TYPE,
				(payload, context) -> VfxManager.stop(payload.instance()));
		ClientTickEvents.END_CLIENT_TICK.register(VfxManager::tick);
		LevelRenderEvents.COLLECT_SUBMITS.register(VfxRenderer::render);
	}
}
