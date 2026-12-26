package dev.malady.hunting;

import dev.malady.Malady;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;

/** What is heard of it. */
final class HuntingSounds {
	private static final ResourceLocation ID = Malady.id("hide_cut");
	static final SoundEvent CUT = Registry.register(BuiltInRegistries.SOUND_EVENT, ID, SoundEvent.createVariableRangeEvent(ID));

	private HuntingSounds() {
	}

	static void register() {
		// loads the class
	}
}
