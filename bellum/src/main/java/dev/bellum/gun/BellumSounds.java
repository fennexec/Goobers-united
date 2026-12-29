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

	public static final SoundEvent BENCH_DRILL = sound("bench_drill");
	public static final SoundEvent BENCH_RIFLE = sound("bench_rifle");
	public static final SoundEvent BENCH_SAW = sound("bench_saw");
	public static final SoundEvent BENCH_FILE = sound("bench_file");
	public static final SoundEvent BENCH_RASP = sound("bench_rasp");
	public static final SoundEvent BENCH_WIND = sound("bench_wind");
	public static final SoundEvent BENCH_TAP = sound("bench_tap");
	public static final SoundEvent BENCH_LAY = sound("bench_lay");
	public static final SoundEvent BENCH_SCREW = sound("bench_screw");
	public static final SoundEvent BENCH_BRUSH = sound("bench_brush");
	public static final SoundEvent BENCH_OIL = sound("bench_oil");
	public static final SoundEvent BENCH_CLICK = sound("bench_click");

	private BellumSounds() {
	}

	private static SoundEvent sound(String path) {
		ResourceLocation id = Bellum.id(path);
		return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
	}

	public static void register() {
	}
}
