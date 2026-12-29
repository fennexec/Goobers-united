package dev.grimm.tides.client.vfx;

import net.minecraft.core.particles.ParticleType;

/** Which particle types take a colour. */
final class TidesParticleColours {

	private TidesParticleColours() {}

	static boolean tinted(ParticleType<?> type) {
		return dev.grimm.tides.content.TidesParticles.isTinted(type);
	}
}
