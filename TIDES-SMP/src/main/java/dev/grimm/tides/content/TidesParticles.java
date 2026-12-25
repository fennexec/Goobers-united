package dev.grimm.tides.content;

import dev.grimm.tides.TidesSMP;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * Glowing particles whose textures are replaceable: {@code assets/tides/particles/<name>.json}.
 * Effects may also use any other particle.
 */
public final class TidesParticles {

	public static final SimpleParticleType SPECTRAL_EMBER = register("spectral_ember");
	public static final SimpleParticleType SPECTRAL_SPARK = register("spectral_spark");
	public static final SimpleParticleType FROST_MOTE = register("frost_mote");
	public static final SimpleParticleType STORM_SPARK = register("storm_spark");
	public static final SimpleParticleType RADIANT_MOTE = register("radiant_mote");

	private TidesParticles() {}

	private static SimpleParticleType register(String name) {
		return Registry.register(BuiltInRegistries.PARTICLE_TYPE, TidesSMP.id(name), FabricParticleTypes.simple());
	}

	public static void init() {}
}
