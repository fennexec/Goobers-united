package dev.bellum.gun;

import dev.bellum.Bellum;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;

/** Made by tools/sounds.py. */
public final class BellumSounds {
	public static final SoundEvent SHOT = sound("shot");
	public static final SoundEvent SHOT_FAR = sound("shot_far");
	public static final SoundEvent MAGAZINE_OUT = sound("magazine_out");
	public static final SoundEvent MAGAZINE_IN = sound("magazine_in");
	public static final SoundEvent SLIDE_BACK = sound("slide_back");
	public static final SoundEvent SLIDE_FORWARD = sound("slide_forward");
	public static final SoundEvent DRY = sound("dry");
	public static final SoundEvent SAFETY = sound("safety");
	public static final SoundEvent ROUND_IN = sound("round_in");
	public static final SoundEvent WHIZZ = sound("whizz");
	public static final SoundEvent RICOCHET = sound("ricochet");
	public static final SoundEvent HIT_STONE = sound("hit_stone");
	public static final SoundEvent HIT_WOOD = sound("hit_wood");
	public static final SoundEvent HIT_METAL = sound("hit_metal");
	public static final SoundEvent HIT_SOFT = sound("hit_soft");
	public static final SoundEvent HIT_FLESH = sound("hit_flesh");
	public static final SoundEvent CASE = sound("case");

	private BellumSounds() {
	}

	private static SoundEvent sound(String path) {
		ResourceLocation id = Bellum.id(path);
		return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
	}

	public static void register() {
	}
}
