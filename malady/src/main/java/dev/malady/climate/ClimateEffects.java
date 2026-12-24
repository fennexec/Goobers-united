package dev.malady.climate;

import dev.malady.Malady;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;

/** The sounds, made by tools/sounds.py, and particles of the climate. */
public final class ClimateEffects {
	public static final SoundEvent WIND = sound("wind");
	public static final SoundEvent SHIVER = sound("shiver");
	/** Breath in cold air. */
	public static final SimpleParticleType BREATH = particle("breath");
	/** Sand and snow that the wind carries along the ground. */
	public static final SimpleParticleType BLOWN_SAND = particle("blown_sand");
	public static final SimpleParticleType BLOWN_SNOW = particle("blown_snow");

	private ClimateEffects() {
	}

	private static SoundEvent sound(String id) {
		return Registry.register(BuiltInRegistries.SOUND_EVENT, Malady.id(id), SoundEvent.createVariableRangeEvent(Malady.id(id)));
	}

	private static SimpleParticleType particle(String id) {
		return Registry.register(BuiltInRegistries.PARTICLE_TYPE, Malady.id(id), FabricParticleTypes.simple());
	}

	/** Loads this class in time. */
	static void register() {
	}
}
