package dev.malady.injury;

import dev.malady.Malady;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/** What others notice of an injury inside. */
public final class InnerSigns {
	private static final SoundEvent COUGH = Registry.register(BuiltInRegistries.SOUND_EVENT, Malady.id("cough"), SoundEvent.createVariableRangeEvent(Malady.id("cough")));

	/** Felt rather than heard, and only by whose fingers are at a wrist. */
	public static final SoundEvent PULSE = Registry.register(BuiltInRegistries.SOUND_EVENT, Malady.id("pulse"), SoundEvent.createVariableRangeEvent(Malady.id("pulse")));

	private InnerSigns() {
	}

	/** Loads this class in time. */
	public static void register() {
	}

	/** Coughs a little blood. */
	static void cough(ServerPlayer player) {
		player.level().playSound(null, player.getX(), player.getEyeY(), player.getZ(), COUGH, SoundSource.PLAYERS, 0.6f, 0.92f + 0.16f * player.getRandom().nextFloat());
		var mouth = player.getEyePosition().add(player.getLookAngle().scale(0.45)).subtract(0, 0.18, 0);
		player.level().sendParticles(new DustParticleOptions(0xC23A3A, 0.6f), mouth.x, mouth.y, mouth.z, 5, 0.06, 0.04, 0.06, 0.02);
	}
}
