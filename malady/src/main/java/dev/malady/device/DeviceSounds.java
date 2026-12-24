package dev.malady.device;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Sounds that go on for as long as a device runs. The client puts its player in here. */
public final class DeviceSounds {
	@FunctionalInterface
	public interface Player {
		void keep(BlockEntity device, SoundEvent sound, float volume, float pitch);
	}

	private static Player player = (device, sound, volume, pitch) -> { };

	private DeviceSounds() {
	}

	public static void player(Player now) {
		player = now;
	}

	/** Called on the client in every tick it is to be heard; it stops with the first one without. */
	static void keep(BlockEntity device, SoundEvent sound, float volume, float pitch) {
		player.keep(device, sound, volume, pitch);
	}
}
