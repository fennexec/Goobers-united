package dev.grimm.tides.vfx;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;

/**
 * The format of {@code assets/<namespace>/vfx/<name>.json}: what one visual effect looks like.
 * Only clients read it. It holds no gameplay values, so it can be changed freely.
 * Documented in docs/VISUAL_ASSETS.md. All times are in ticks (20 per second).
 */
public record VfxDefinition(int duration, List<Actor> actors, List<Cue> cues) {

	public static final int MAX_DURATION = 20 * 60;
	public static final int MAX_ACTORS = 32;

	/** "#RRGGBB". Declared first: the codecs below read it while the class initialises. */
	private static final Codec<Integer> COLOR = Codec.STRING.comapFlatMap(text -> {
		if (text.matches("#[0-9a-fA-F]{6}")) {
			return DataResult.success(Integer.parseInt(text.substring(1), 16));
		}
		return DataResult.error(() -> "Colours are written #RRGGBB, not " + text);
	}, color -> String.format("#%06X", color));

	/** What something is placed relative to: the middle or the feet of either end of the effect. */
	public enum Anchor { SOURCE, TARGET, SOURCE_FEET, TARGET_FEET }

	/** Where a model's front points: at its anchor, along the attack, or the way it is moving. */
	public enum Face { ANCHOR, FORWARD, TRAVEL }

	/** How the particles of a burst are arranged; {@code spread} is the size of the shape. */
	public enum Shape {
		/** Random cloud. */
		SCATTER,
		/** A flat circle expanding outwards: a shockwave. */
		RING,
		/** From a sphere towards the middle: charging up. */
		INWARD,
		/** From a disc upwards: a column. */
		RISE
	}

	public enum Ease {
		LINEAR, IN, OUT, IN_OUT;

		public double apply(double x) {
			return switch (this) {
				case LINEAR -> x;
				case IN -> x * x;
				case OUT -> 1 - (1 - x) * (1 - x);
				case IN_OUT -> x * x * (3 - 2 * x);
			};
		}
	}

	/**
	 * A point of a path. {@code offset} is [right, up, forward] in blocks from the actor's anchor, or
	 * from the key's own {@code anchor}, which lets a path run from one end of an effect to the other.
	 */
	public record Key(int time, Vec3 offset, Ease ease, float scale, Optional<Anchor> anchor) {
		static final Codec<Key> CODEC = RecordCodecBuilder.create(i -> i.group(
				Codec.intRange(0, MAX_DURATION).fieldOf("time").forGetter(Key::time),
				Vec3.CODEC.fieldOf("offset").forGetter(Key::offset),
				names(Ease.class).optionalFieldOf("ease", Ease.LINEAR).forGetter(Key::ease),
				Codec.floatRange(0, 128).optionalFieldOf("scale", 1F).forGetter(Key::scale),
				names(Anchor.class).optionalFieldOf("anchor").forGetter(Key::anchor)
		).apply(i, Key::new));
	}

	public record Trail(ResourceLocation particle, int interval, Optional<Integer> color) {
		static final Codec<Trail> CODEC = RecordCodecBuilder.create(i -> i.group(
				ResourceLocation.CODEC.fieldOf("particle").forGetter(Trail::particle),
				Codec.intRange(1, 100).optionalFieldOf("interval", 2).forGetter(Trail::interval),
				COLOR.optionalFieldOf("color").forGetter(Trail::color)
		).apply(i, Trail::new));
	}

	/** How an actor is drawn. Its fields are written directly in the actor's JSON object. */
	public record Look(float scale, int tint, float alpha, boolean glow, boolean fullbright, int fadeIn,
			int fadeOut, float spin) {
		static final MapCodec<Look> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
				Codec.floatRange(0.05F, 32).optionalFieldOf("scale", 1F).forGetter(Look::scale),
				COLOR.optionalFieldOf("tint", 0xFFFFFF).forGetter(Look::tint),
				Codec.floatRange(0, 1).optionalFieldOf("alpha", 1F).forGetter(Look::alpha),
				Codec.BOOL.optionalFieldOf("glow", false).forGetter(Look::glow),
				Codec.BOOL.optionalFieldOf("fullbright", false).forGetter(Look::fullbright),
				Codec.intRange(0, MAX_DURATION).optionalFieldOf("fade_in", 0).forGetter(Look::fadeIn),
				Codec.intRange(0, MAX_DURATION).optionalFieldOf("fade_out", 0).forGetter(Look::fadeOut),
				Codec.floatRange(-90, 90).optionalFieldOf("spin", 0F).forGetter(Look::spin)
		).apply(i, Look::new));
	}

	/**
	 * One model taking part in the effect. {@code start} is relative to the effect and path times
	 * are relative to {@code start}.
	 */
	public record Actor(ResourceLocation model, ResourceLocation texture, Optional<ResourceLocation> animations,
			Optional<String> animation, int start, int duration, Anchor anchor, List<Key> path, Face face,
			Look look, Optional<Trail> trail) {

		static final Codec<Actor> CODEC = RecordCodecBuilder.create(i -> i.group(
				ResourceLocation.CODEC.fieldOf("model").forGetter(Actor::model),
				ResourceLocation.CODEC.fieldOf("texture").forGetter(Actor::texture),
				ResourceLocation.CODEC.optionalFieldOf("animations").forGetter(Actor::animations),
				Codec.STRING.optionalFieldOf("animation").forGetter(Actor::animation),
				Codec.intRange(0, MAX_DURATION).optionalFieldOf("start", 0).forGetter(Actor::start),
				Codec.intRange(1, MAX_DURATION).fieldOf("duration").forGetter(Actor::duration),
				names(Anchor.class).optionalFieldOf("anchor", Anchor.TARGET).forGetter(Actor::anchor),
				Key.CODEC.listOf(1, 64).fieldOf("path").forGetter(Actor::path),
				names(Face.class).optionalFieldOf("face", Face.ANCHOR).forGetter(Actor::face),
				Look.CODEC.forGetter(Actor::look),
				Trail.CODEC.optionalFieldOf("trail").forGetter(Actor::trail)
		).apply(i, Actor::new));

		/** Scale multiplier from the path, {@code time} ticks after this actor started. */
		public float scaleAt(double time) {
			Key previous = path.getFirst();
			for (Key key : path) {
				if (time < key.time()) {
					if (key == previous) {
						return key.scale();
					}
					double progress = (time - previous.time()) / (key.time() - previous.time());
					return (float) (previous.scale() + (key.scale() - previous.scale()) * key.ease().apply(progress));
				}
				previous = key;
			}
			return previous.scale();
		}

		/**
		 * Position {@code time} ticks after this actor started. {@code place} turns an anchor and an
		 * offset into a point; points of different anchors are blended directly.
		 */
		public Vec3 positionAt(double time, BiFunction<Anchor, Vec3, Vec3> place) {
			Key previous = path.getFirst();
			for (Key key : path) {
				if (time < key.time()) {
					if (key == previous) {
						return place.apply(key.anchor().orElse(anchor), key.offset());
					}
					double progress = (time - previous.time()) / (key.time() - previous.time());
					return place.apply(previous.anchor().orElse(anchor), previous.offset()).lerp(
							place.apply(key.anchor().orElse(anchor), key.offset()), key.ease().apply(progress));
				}
				previous = key;
			}
			return place.apply(previous.anchor().orElse(anchor), previous.offset());
		}

		/** The offset alone, for paths that stay at one anchor. */
		public Vec3 offsetAt(double time) {
			return positionAt(time, (anchor, offset) -> offset);
		}

		/** Opacity including the fades, {@code time} ticks after this actor started. */
		public float alphaAt(double time) {
			double alpha = look.alpha();
			if (look.fadeIn() > 0) {
				alpha *= Math.clamp(time / look.fadeIn(), 0, 1);
			}
			if (look.fadeOut() > 0) {
				alpha *= Math.clamp((duration - time) / look.fadeOut(), 0, 1);
			}
			return (float) alpha;
		}
	}

	public record Sound(ResourceLocation id, float volume, float pitch) {
		static final Codec<Sound> CODEC = RecordCodecBuilder.create(i -> i.group(
				ResourceLocation.CODEC.fieldOf("id").forGetter(Sound::id),
				Codec.floatRange(0, 4).optionalFieldOf("volume", 1F).forGetter(Sound::volume),
				Codec.floatRange(0.5F, 2).optionalFieldOf("pitch", 1F).forGetter(Sound::pitch)
		).apply(i, Sound::new));
	}

	public record Burst(ResourceLocation particle, int count, double spread, double speed, Shape shape,
			Optional<Integer> color) {
		static final Codec<Burst> CODEC = RecordCodecBuilder.create(i -> i.group(
				ResourceLocation.CODEC.fieldOf("particle").forGetter(Burst::particle),
				Codec.intRange(1, 64).optionalFieldOf("count", 8).forGetter(Burst::count),
				Codec.doubleRange(0, 64).optionalFieldOf("spread", 0.3).forGetter(Burst::spread),
				Codec.doubleRange(0, 4).optionalFieldOf("speed", 0.05).forGetter(Burst::speed),
				names(Shape.class).optionalFieldOf("shape", Shape.SCATTER).forGetter(Burst::shape),
				COLOR.optionalFieldOf("color").forGetter(Burst::color)
		).apply(i, Burst::new));
	}

	/**
	 * A sound and/or particle burst at a moment of the effect. With {@code every} it repeats until
	 * {@code until}, for channelling.
	 */
	public record Cue(int time, Anchor anchor, Vec3 offset, Optional<Sound> sound, Optional<Burst> particles,
			int every, int until, float shake) {
		static final Codec<Cue> CODEC = RecordCodecBuilder.create(i -> i.group(
				Codec.intRange(0, MAX_DURATION).fieldOf("time").forGetter(Cue::time),
				names(Anchor.class).optionalFieldOf("anchor", Anchor.TARGET).forGetter(Cue::anchor),
				Vec3.CODEC.optionalFieldOf("offset", Vec3.ZERO).forGetter(Cue::offset),
				Sound.CODEC.optionalFieldOf("sound").forGetter(Cue::sound),
				Burst.CODEC.optionalFieldOf("particles").forGetter(Cue::particles),
				Codec.intRange(0, MAX_DURATION).optionalFieldOf("every", 0).forGetter(Cue::every),
				Codec.intRange(0, MAX_DURATION).optionalFieldOf("until", 0).forGetter(Cue::until),
				Codec.floatRange(0, 4).optionalFieldOf("shake", 0F).forGetter(Cue::shake)
		).apply(i, Cue::new));

		/** True if the cue fires at this age of the effect. */
		public boolean firesAt(int age) {
			return age == time || every > 0 && age > time && age <= until && (age - time) % every == 0;
		}
	}

	public static final Codec<VfxDefinition> CODEC = RecordCodecBuilder.<VfxDefinition>create(i -> i.group(
			Codec.intRange(1, MAX_DURATION).fieldOf("duration").forGetter(VfxDefinition::duration),
			Actor.CODEC.listOf(0, MAX_ACTORS).optionalFieldOf("actors", List.of()).forGetter(VfxDefinition::actors),
			Cue.CODEC.listOf(0, 64).optionalFieldOf("cues", List.of()).forGetter(VfxDefinition::cues)
	).apply(i, VfxDefinition::new)).validate(VfxDefinition::validate);

	private static DataResult<VfxDefinition> validate(VfxDefinition definition) {
		for (Actor actor : definition.actors()) {
			if (actor.start() + actor.duration() > definition.duration()) {
				return DataResult.error(() -> "Actor with model " + actor.model() + " ends after the effect");
			}
			for (int i = 1; i < actor.path().size(); i++) {
				if (actor.path().get(i).time() <= actor.path().get(i - 1).time()) {
					return DataResult.error(() -> "Path times must increase for model " + actor.model());
				}
			}
		}
		return DataResult.success(definition);
	}

	/**
	 * World position of an offset. Forward is the horizontal direction from source to target, so a
	 * path looks the same whichever way the attack goes.
	 */
	public static Vec3 place(Vec3 anchor, Vec3 source, Vec3 target, Vec3 offset) {
		Vec3 forward = new Vec3(target.x - source.x, 0, target.z - source.z);
		forward = forward.lengthSqr() < 1.0E-6 ? new Vec3(0, 0, 1) : forward.normalize();
		Vec3 right = new Vec3(-forward.z, 0, forward.x);
		return anchor.add(right.scale(offset.x)).add(0, offset.y, 0).add(forward.scale(offset.z));
	}

	private static <E extends Enum<E>> Codec<E> names(Class<E> type) {
		return Codec.STRING.comapFlatMap(name -> {
			for (E value : type.getEnumConstants()) {
				if (value.name().equalsIgnoreCase(name)) {
					return DataResult.success(value);
				}
			}
			return DataResult.error(() -> "Unknown value " + name);
		}, value -> value.name().toLowerCase(java.util.Locale.ROOT));
	}
}
