package dev.malady.hunting;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.malady.anatomy.Organ;
import dev.malady.treatment.Treatment;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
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
 * @param cared  what somebody has treated, only of pets
 */
record Wounded(float blood, float inside, float flesh, float limp, List<Shot> shots, Optional<UUID> hunter, Vec3 from, Vec3 first, long since, long last, List<Organ> cared) {
	private static final int MOST_SHOTS = 12;
	/** What a hole in muscle bleeds, and how much less each second. */
	private static final float MUSCLE = 0.5f;
	private static final float CLOTS = 0.012f;
	/** Broken legs get better by so much each second, once the bleeding has stopped. */
	private static final float MENDS = 0.002f;
	/** So many times as fast with a splint. */
	private static final float SPLINTED = 8;
	/** Bleeding of muscle that needs no bandage. */
	private static final float LITTLE = 0.2f;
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
			Codec.LONG.fieldOf("last").forGetter(Wounded::last),
			Organ.CODEC.listOf().optionalFieldOf("cared", List.of()).forGetter(Wounded::cared)
	).apply(instance, Wounded::new));

	static Wounded fresh(Vec3 at, long now) {
		return new Wounded(100, 0, 0, 0, List.of(), Optional.empty(), at, at, now, now, List.of());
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
		return new Wounded(blood, inside + more, flesh + MUSCLE, Math.min(1, slower), List.copyOf(all), hunter.or(() -> this.hunter), from, first, since, now, cared.stream().filter(organ -> !shot.organs().contains(organ) && !(organ == Organ.BONE && shot.organs().contains(Organ.SPINE))).toList());
	}

	/** @param loses the part of the bleeding that costs blood: pets hold out longer */
	Wounded second(float loses) {
		float left = Math.max(0, flesh - CLOTS);
		boolean heals = inside == 0 && left == 0;
		boolean splinted = cared.contains(Organ.BONE);
		return new Wounded(Math.clamp(blood - loses * (inside + left) + (heals ? 0.4f : 0), 0, 100), inside, left,
				heals && (limp < 1 || splinted) ? Math.max(0, limp - MENDS * (splinted ? SPLINTED : 1)) : limp, shots, hunter, from, first, since, last, cared);
	}

	/** Organs that bleed and that nobody has treated, the worst first. */
	private List<Organ> open() {
		return shots.stream().flatMap(shot -> shot.organs().stream()).distinct().filter(organ -> bleeds(organ) > 0 && !cared.contains(organ))
				.sorted(Comparator.comparingDouble(organ -> -bleeds(organ))).toList();
	}

	private static Treatment treatment(Organ organ) {
		return organ == Organ.LEFT_LUNG || organ == Organ.RIGHT_LUNG ? Treatment.SEAL : Treatment.PACK;
	}

	/** What would help, the most urgent first. */
	List<Treatment> needs() {
		List<Treatment> needs = new ArrayList<>(open().stream().map(Wounded::treatment).distinct().toList());
		if (flesh > LITTLE) {
			needs.add(Treatment.BANDAGE);
		}
		if (limp > 0 && !cared.contains(Organ.BONE)) {
			needs.add(Treatment.SPLINT);
		}
		return List.copyOf(needs);
	}

	/** After first aid. One seal is for both lungs, and gauze for the worst of the other organs. @param well 0 to 1 */
	Wounded treated(Treatment treatment, float well) {
		List<Organ> now = new ArrayList<>(cared);
		float in = inside;
		float out = flesh;
		float legs = limp;
		switch (treatment) {
			case SEAL, PACK -> {
				List<Organ> fits = open().stream().filter(organ -> treatment(organ) == treatment).limit(treatment == Treatment.SEAL ? 2 : 1).toList();
				for (Organ organ : fits) {
					float stopped = Math.min(in, bleeds(organ) * shots.stream().filter(shot -> shot.organs().contains(organ)).count());
					in -= stopped;
					out += stopped * (0.02f + 0.1f * (1 - well)); // what still seeps through closes by itself
					now.add(organ);
				}
			}
			case BANDAGE -> out *= 0.5f - 0.3f * well;
			case RAG -> out *= 0.7f - 0.3f * well;
			case SPLINT -> {
				legs *= 1 - 0.3f * well;
				now.add(Organ.BONE);
			}
			default -> {
			}
		}
		Wounded after = new Wounded(blood, in, out, legs, shots, hunter, from, first, since, last, List.copyOf(now));
		return after.open().isEmpty() ? new Wounded(blood, 0, out, legs, shots, hunter, from, first, since, last, after.cared) : after;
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
