package dev.malady.hunting;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.malady.anatomy.Organ;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * What a creature that was hit carries around. Few numbers, looked at once a second; those that nobody hit have none of this.
 *
 * @param blood  % that is left
 * @param inside % lost each second from organs, which never stops by itself
 * @param flesh  % lost each second from everything else, which does
 * @param limp   how much of its speed broken legs take, 0 to 1
 * @param from   where the last shot came from
 * @param first  where it stood at the first
 * @param since  the game time of that
 * @param last   the game time of the last shot
 */
record Wounded(float blood, float inside, float flesh, float limp, List<Shot> shots, Optional<UUID> hunter, Vec3 from, Vec3 first, long since, long last) {
	private static final int MOST_SHOTS = 12;
	/** What a hole in muscle bleeds, and how much less each second. */
	private static final float MUSCLE = 0.5f;
	private static final float CLOTS = 0.012f;
	/** Broken legs get better by so much each second, once the bleeding has stopped. */
	private static final float MENDS = 0.002f;
	/** With less blood, they cannot stand. */
	private static final float FAINT = 25;

	static final Codec<Wounded> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.FLOAT.fieldOf("blood").forGetter(Wounded::blood),
			Codec.FLOAT.fieldOf("inside").forGetter(Wounded::inside),
			Codec.FLOAT.fieldOf("flesh").forGetter(Wounded::flesh),
			Codec.FLOAT.fieldOf("limp").forGetter(Wounded::limp),
			Shot.CODEC.listOf().fieldOf("shots").forGetter(Wounded::shots),
			UUIDUtil.CODEC.optionalFieldOf("hunter").forGetter(Wounded::hunter),
			Vec3.CODEC.fieldOf("from").forGetter(Wounded::from),
			Vec3.CODEC.fieldOf("first").forGetter(Wounded::first),
			Codec.LONG.fieldOf("since").forGetter(Wounded::since),
			Codec.LONG.fieldOf("last").forGetter(Wounded::last)
	).apply(instance, Wounded::new));

	static Wounded fresh(Vec3 at, long now) {
		return new Wounded(100, 0, 0, 0, List.of(), Optional.empty(), at, at, now, now);
	}

	/** % of blood lost each second through a hole in it. */
	private static float bleeds(Organ organ) {
		return switch (organ) {
			case HEART -> 30;
			case ARTERY -> 8;
			case RIGHT_LUNG, LEFT_LUNG -> 4;
			case LIVER -> 1.8f;
			case RIGHT_KIDNEY, LEFT_KIDNEY -> 1.4f;
			case STOMACH, GUTS -> 0.6f;
			default -> 0;
		};
	}

	Wounded with(Shot shot, Optional<UUID> hunter, Vec3 from, long now) {
		float more = 0;
		float slower = limp;
		for (Organ organ : shot.organs()) {
			more += bleeds(organ);
			slower += organ == Organ.SPINE ? 1 : organ == Organ.BONE ? 0.35f : 0;
		}
		List<Shot> all = new ArrayList<>(shots);
		if (all.size() < MOST_SHOTS) {
			all.add(shot);
		}
		return new Wounded(blood, inside + more, flesh + MUSCLE, Math.min(1, slower), List.copyOf(all), hunter.or(() -> this.hunter), from, first, since, now);
	}

	Wounded second() {
		float left = Math.max(0, flesh - CLOTS);
		boolean heals = inside == 0 && left == 0;
		return new Wounded(Math.clamp(blood - inside - left + (heals ? 0.4f : 0), 0, 100), inside, left, heals && limp < 1 ? Math.max(0, limp - MENDS) : limp, shots, hunter, from, first, since, last);
	}

	/** Whether nothing of it is left to be seen. */
	boolean healed() {
		return inside == 0 && flesh == 0 && limp == 0 && blood >= 100;
	}

	/** The part of its speed that it has lost. */
	float slowed() {
		return Math.min(1, limp + 0.65f * (1 - blood / 100));
	}

	/** Whether it lies there: its spine or most legs are broken, or it has bled too much. */
	boolean down() {
		return limp >= 1 || blood < FAINT;
	}

	float bleeding() {
		return inside + flesh;
	}

	boolean hit(Organ... organs) {
		List<Organ> any = List.of(organs);
		return shots.stream().anyMatch(shot -> shot.organs().stream().anyMatch(any::contains));
	}

	/** @param animal others do not lie down */
	Trail trail(boolean animal) {
		Trail.Kind kind = Trail.Kind.MUSCLE;
		for (Shot shot : shots) {
			for (Organ organ : shot.organs()) {
				Trail.Kind each = Trail.Kind.of(organ);
				kind = each.ordinal() < kind.ordinal() ? each : kind;
			}
		}
		// Guts bleed little outside, but leave enough to be followed
		int strength = bleeding() < 0.08f ? 0 : Math.clamp(Math.round(1 + (float) Math.sqrt(bleeding()) * 2), 1, 10);
		return strength == 0 && !(down() && animal) ? null : new Trail(kind, strength, down() && animal);
	}
}
