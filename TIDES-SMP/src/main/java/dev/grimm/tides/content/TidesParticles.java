package dev.grimm.tides.content;

import com.mojang.serialization.MapCodec;
import dev.grimm.tides.TidesSMP;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

/**
 * The mod's own particles: pixel-art sprites that animate through a few frames, drawn in greys and
 * tinted with the colour they are made with (see {@link #of}). Textures are replaceable:
 * {@code assets/tides/particles/<name>.json}. Effects may also use any other particle.
 *
 * <ul>
 * <li>{@link #GLINT}: a star that blinks open and shut;</li>
 * <li>{@link #MOTE}: a soft dot that drifts and shrinks away;</li>
 * <li>{@link #WISP}: a flame tongue that sways as it climbs;</li>
 * <li>{@link #RUNE}: a glyph that changes as it floats;</li>
 * <li>{@link #SHARD}: a chip that tumbles and falls;</li>
 * <li>{@link #VEIL}: a puff of smoke that comes apart.</li>
 * </ul>
 */
public final class TidesParticles {

	private static final java.util.List<ParticleType<ColorParticleOption>> ALL = new java.util.ArrayList<>();

	public static final ParticleType<ColorParticleOption> GLINT = register("glint");
	public static final ParticleType<ColorParticleOption> MOTE = register("mote");
	public static final ParticleType<ColorParticleOption> WISP = register("wisp");
	public static final ParticleType<ColorParticleOption> RUNE = register("rune");
	public static final ParticleType<ColorParticleOption> SHARD = register("shard");
	public static final ParticleType<ColorParticleOption> VEIL = register("veil");

	private TidesParticles() {}

	/** The particle in a colour, {@code 0xRRGGBB}. */
	public static ColorParticleOption of(ParticleType<ColorParticleOption> type, int rgb) {
		return ColorParticleOption.create(type, 0xFF000000 | rgb);
	}

	/** True for the mod's particles, which take a colour. */
	public static boolean isTinted(ParticleType<?> type) {
		return ALL.contains(type);
	}

	private static ParticleType<ColorParticleOption> register(String name) {
		ParticleType<ColorParticleOption> type = new ParticleType<>(false) {
			@Override
			public MapCodec<ColorParticleOption> codec() {
				return ColorParticleOption.codec(this);
			}

			@Override
			public StreamCodec<? super RegistryFriendlyByteBuf, ColorParticleOption> streamCodec() {
				return ColorParticleOption.streamCodec(this);
			}
		};
		ALL.add(type);
		return Registry.register(BuiltInRegistries.PARTICLE_TYPE, TidesSMP.id(name), type);
	}

	public static void init() {}
}
