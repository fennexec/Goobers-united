package dev.bellum.wound;

import dev.bellum.Bellum;
import dev.bellum.ballistics.BulletSource;
import dev.bellum.ballistics.Track;
import dev.malady.anatomy.Organ;
import dev.malady.api.Health;
import dev.malady.api.HealthEvents;
import dev.malady.injury.BodyPart;
import dev.malady.injury.ForeignBody;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** What bullets leave in a player. */
public final class BulletWounds {
	public static final InjuryType GUNSHOT = InjuryType.register(Bellum.id("gunshot"), new InjuryType.Properties()
			.bleeding(20, 2.5f).pain(45).impairment(0.6f).healing(1.4f).germs(6).closedBy(InjuryType.Closing.STITCHES).look(InjuryType.Look.HOLE).looksLike(InjuryType.DEEP_WOUND));
	/** Where it came out again: larger, and torn. */
	public static final InjuryType EXIT = InjuryType.register(Bellum.id("exit"), new InjuryType.Properties()
			.bleeding(24, 2.5f).pain(45).impairment(0.6f).healing(1.4f).germs(6).closedBy(InjuryType.Closing.STITCHES).look(InjuryType.Look.DEEP_CUT).looksLike(InjuryType.DEEP_WOUND));
	public static final InjuryType SPLINTERS = InjuryType.register(Bellum.id("splinters"), new InjuryType.Properties()
			.bleeding(6, 5).pain(20).impairment(0.2f).healing(4).germs(5).closedBy(InjuryType.Closing.STITCHES).look(InjuryType.Look.CUT).looksLike(InjuryType.LACERATION));
	public static final ForeignBody BULLET = ForeignBody.register(Bellum.id("bullet"), ForeignBody.Shape.SLUG, 12, 0xB8733F);
	public static final ForeignBody FRAGMENT = ForeignBody.register(Bellum.id("fragment"), ForeignBody.Shape.SHARD, 6, 0xA8703F);
	public static final ForeignBody BONE_SPLINTER = ForeignBody.register(Bellum.id("bone_splinter"), ForeignBody.Shape.SHARD, 6, 0xEDE6CC);
	public static final ForeignBody SPLINTER = ForeignBody.register(Bellum.id("splinter"), ForeignBody.Shape.SHARD, 4, 0x8C8880);

	/** All 520 of a 9 mm at the muzzle are 66 points of severity. */
	private static final double JOULES_PER_SEVERITY = 7.9;
	/** Whoever took fewer joules than this was grazed. */
	private static final double GRAZED = 70;
	/** An organ is badly hurt by any bullet, and worse by a strong one. */
	private static final double ORGANS_AT_LEAST = 35;
	private static final double JOULES_PER_ORGAN = 12;
	private static final double SPLINTERS_REACH = 1.2;

	private BulletWounds() {
	}

	public static void register() {
		HealthEvents.WOUNDS.register((player, source, damage) -> !(source instanceof BulletSource bullet) ? null
				: bullet.track() != null ? wounds(player, bullet.track())
				: List.of(Injury.fresh(GUNSHOT, BodyPart.at(player, bullet.place()), damage * 7).lodged(BULLET, 1)));
	}

	private static List<Injury> wounds(ServerPlayer player, Track track) {
		RandomSource random = player.getRandom();
		List<Injury> inside = Health.hurtInside(player, track.passage(), (float) Math.min(100, ORGANS_AT_LEAST + track.given() / JOULES_PER_ORGAN));
		boolean spine = inside.stream().anyMatch(injury -> injury.type() == InjuryType.HURT_SPINE);
		List<Injury> wounds = new ArrayList<>();
		for (Track.Hole hole : track.parts()) {
			float severity = (float) (hole.joules() / JOULES_PER_SEVERITY);
			boolean bone = !hole.broken().isEmpty();
			if (hole.through() && !bone && hole.joules() < GRAZED) { // only cut open
				wounds.add(Injury.fresh(InjuryType.LACERATION, hole.part(), (float) hole.joules() / 3));
			} else if (hole.through()) {
				wounds.add(Injury.fresh(GUNSHOT, hole.part(), severity * 0.55f));
				Injury exit = Injury.fresh(EXIT, hole.part(), severity * 0.8f);
				wounds.add(bone && random.nextFloat() < 0.4f ? exit.lodged(BONE_SPLINTER, 1 + random.nextInt(3)) : exit);
			} else {
				Injury in = Injury.fresh(GUNSHOT, hole.part(), severity);
				wounds.add(track.burst() ? in.lodged(FRAGMENT, 2 + random.nextInt(4)) : in.lodged(BULLET, 1));
			}
			float broken = 0;
			for (Organ each : hole.broken()) {
				broken = Math.max(broken, switch (each) {
					case RIBS -> 30;
					case SPINE -> spine ? 0 : 75; // told by its own injury
					default -> 60;
				});
			}
			if (broken > 0) {
				wounds.add(Injury.fresh(InjuryType.BROKEN_BONE, hole.part(), broken));
			}
		}
		if (track.stopped() != null) { // it hurts even so, and may crack a rib
			float blow = (float) track.blow();
			wounds.add(Injury.fresh(InjuryType.BRUISE, track.stopped(), blow * 0.8f));
			if (track.stopped() == BodyPart.TORSO && random.nextFloat() < (blow - 40) / 100) {
				wounds.add(Injury.fresh(InjuryType.BROKEN_BONE, BodyPart.TORSO, 20));
			}
		}
		wounds.addAll(inside);
		return wounds;
	}

	/** What flies off a hard block may hit whoever stands beside it. @param strength of the bullet, 1 at the muzzle */
	public static void splinters(ServerLevel level, Vec3 place, float strength) {
		for (ServerPlayer player : level.getEntitiesOfClass(ServerPlayer.class, new AABB(place, place).inflate(SPLINTERS_REACH + 1), Health::active)) {
			double far = Math.sqrt(player.getBoundingBox().distanceToSqr(place));
			RandomSource random = level.getRandom();
			if (far < SPLINTERS_REACH && random.nextFloat() < 0.4f * strength * (1 - far / SPLINTERS_REACH)) {
				Health.injure(player, Injury.fresh(SPLINTERS, BodyPart.at(player, place), 8 + random.nextInt(14)).lodged(SPLINTER, 1 + random.nextInt(2)));
			}
		}
	}
}
