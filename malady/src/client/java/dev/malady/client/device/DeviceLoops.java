package dev.malady.client.device;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.HashMap;
import java.util.Map;

/** Plays the sounds of running devices, one for each, and ends them as soon as the device does. */
public final class DeviceLoops {
	/** Farther away nothing is heard anyway. */
	private static final double NEAR = 18;
	private static final Map<BlockPos, Loop> LOOPS = new HashMap<>();

	private static final class Loop extends AbstractTickableSoundInstance {
		private final BlockEntity device;
		private final SoundEvent event;
		private final float loud;
		private int age;
		private int alone;

		Loop(BlockEntity device, SoundEvent event, float loud, float pitch) {
			super(event, SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
			this.device = device;
			this.event = event;
			this.loud = loud;
			this.pitch = pitch;
			looping = true;
			volume = loud * 0.2f;
			x = device.getBlockPos().getX() + 0.5;
			y = device.getBlockPos().getY() + 0.5;
			z = device.getBlockPos().getZ() + 0.5;
		}

		@Override
		public void tick() {
			age++;
			// Cut off at once it would click: gone within an eighth of a second
			volume = ++alone > 1 ? volume - loud * 0.5f : Math.min(loud, volume + loud * 0.2f);
			if (volume <= 0) {
				stop();
			}
		}
	}

	private DeviceLoops() {
	}

	static void keep(BlockEntity device, SoundEvent event, float volume, float pitch) {
		Minecraft client = Minecraft.getInstance();
		if (client.player == null || client.player.distanceToSqr(device.getBlockPos().getCenter()) > NEAR * NEAR) {
			return;
		}
		Loop loop = LOOPS.get(device.getBlockPos());
		boolean gone = loop == null || loop.device != device || loop.event != event || loop.isStopped() || loop.age == 0 && loop.alone > 20;
		if (!gone && loop.age > 0 && loop.age % 20 == 0) {
			gone = !client.getSoundManager().isActive(loop); // the sounds were loaded again
		}
		if (gone) {
			loop = new Loop(device, event, volume, pitch);
			LOOPS.put(device.getBlockPos().immutable(), loop);
			client.getSoundManager().play(loop);
		}
		loop.alone = 0;
	}

	static void tick(Minecraft client) {
		if (client.level == null) {
			LOOPS.clear();
		} else {
			LOOPS.values().removeIf(Loop::isStopped);
		}
	}

	/** Whether something is heard from a place, for the pictures. */
	public static boolean plays(BlockPos pos) {
		Loop loop = LOOPS.get(pos);
		return loop != null && !loop.isStopped() && Minecraft.getInstance().getSoundManager().isActive(loop);
	}
}
