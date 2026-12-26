package dev.malady.api;

import dev.malady.Balance;
import dev.malady.anatomy.Passage;
import dev.malady.body.Bodies;
import dev.malady.body.Body;
import dev.malady.climate.Climate;
import dev.malady.climate.Surroundings;
import dev.malady.hunting.Hunting;
import dev.malady.injury.Injuries;
import dev.malady.injury.Injury;
import dev.malady.injury.Organs;
import dev.malady.injury.Trauma;
import dev.malady.needs.Needs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.UnaryOperator;

/** The health of players. What takes a {@link Player} works on both sides, what takes a {@link ServerPlayer} on the server. */
public final class Health {
	private Health() {
	}

	/** Blood, water, temperature and the rest. */
	public static Body body(Player player) {
		return Bodies.get(player);
	}

	/**
	 * Changes the body: {@code Health.change(player, body -> body.add(BodyStat.HYDRATION, -5))}. Each call is sent to clients, so make several changes in one.
	 * A body whose vitality or blood runs out collapses. Fever and pain without a wound belong into {@link HealthEvents#RATES}.
	 */
	public static void change(ServerPlayer player, UnaryOperator<Body> change) {
		Bodies.update(player, change);
	}

	public static Injuries injuries(Player player) {
		return Trauma.injuries(player);
	}

	/** Adds a wound: {@code Health.injure(player, Injury.fresh(InjuryType.BITE, BodyPart.LEFT_ARM, 30))}. */
	public static void injure(ServerPlayer player, Injury injury) {
		Trauma.injure(player, injury);
	}

	/** Changes wounds that are there. */
	public static void changeInjuries(ServerPlayer player, UnaryOperator<Injuries> change) {
		Trauma.change(player, change);
	}

	/** What a player feels, 0 to 100. */
	public static float pain(Player player) {
		return Trauma.pain(player);
	}

	/** Whether a player lies unconscious. */
	public static boolean collapsed(Player player) {
		return Trauma.collapsed(player);
	}

	/** The weather around a player, and the closed room if there is one. */
	public static Surroundings surroundings(Player player) {
		return Climate.around(player);
	}

	/** Whether something that goes this way through a player kills at once: it hits the brain or the heart, and the game rule does not spare them. */
	public static boolean deadly(ServerPlayer player, Passage passage) {
		return passage.vital() && Balance.deadlyOrgans(player.level());
	}

	/**
	 * What something does to the organs of a player on its way, to be added to the wounds outside: in {@link HealthEvents#WOUNDS}, for example. Bones only break, which is left to whoever asks; the spine
	 * is among the organs. None if the game rule {@code maladyOrgans} is off.
	 *
	 * @param passage what was reached, see {@link Passage#until}
	 * @param force   the severity, 0 to 100, for an organ that is hit right through the middle
	 */
	public static List<Injury> hurtInside(ServerPlayer player, Passage passage, float force) {
		return Balance.organs(player.level()) ? Organs.wounds(passage, force) : List.of();
	}

	/**
	 * Tells what something did on its way through a creature that is no player, right before it is hurt. It then bleeds, flees and dies by what was hit, and keeps the way to be looked at.
	 * Arrows and tridents do this by themselves.
	 *
	 * @param shooter who did it, or null
	 * @param passage what was reached, see {@link Passage#until}; from the same place in the same direction as given here
	 * @param damage  what it would do anywhere
	 * @return the damage to do instead: more for zombies and the like with a hit in the brain, less for animals, whose wounds do the rest
	 */
	public static float struck(LivingEntity body, @Nullable Entity shooter, Passage passage, Vec3 from, Vec3 way, float damage) {
		return Hunting.struck(body, shooter, passage, from, way, damage);
	}

	/** Whether the body changes at all: not in creative or spectator mode, and not in peaceful. An illness should then stand still too. */
	public static boolean active(ServerPlayer player) {
		return Needs.active(player);
	}

	/** Heals everything that Malady knows about. */
	public static void healFully(ServerPlayer player) {
		Trauma.healFully(player);
	}
}
