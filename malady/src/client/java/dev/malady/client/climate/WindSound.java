package dev.malady.client.climate;

import dev.malady.climate.Climate;
import dev.malady.climate.ClimateEffects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;

/** The wind around one's ears: louder and higher the harder it blows, and gone behind a wall. */
final class WindSound extends AbstractTickableSoundInstance {
	private final LocalPlayer player;

	WindSound(LocalPlayer player) {
		super(ClimateEffects.WIND, SoundSource.WEATHER, SoundInstance.createUnseededRandom());
		this.player = player;
		looping = true;
		delay = 0;
		volume = 0.001f; // silent ones are not started
		relative = true;
		attenuation = SoundInstance.Attenuation.NONE;
	}

	@Override
	public boolean canStartSilent() {
		return true;
	}

	@Override
	public void tick() {
		if (player.isRemoved() || Minecraft.getInstance().player != player) {
			stop();
			return;
		}
		float wind = Climate.around(player).wind();
		float goal = player.isUnderWater() ? 0 : Mth.clamp((wind - 2) / 14, 0, 1) * 0.7f;
		volume = Mth.lerp(0.03f, volume, goal);
		pitch = Mth.lerp(0.03f, pitch, 0.8f + 0.03f * Math.min(wind, 15));
	}
}
