package dev.malady.test;

import dev.malady.Balance;
import dev.malady.api.Health;
import dev.malady.api.Rate;
import dev.malady.body.BodyRates;
import dev.malady.body.BodyStat;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Injuries;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Trauma;
import dev.malady.needs.Needs;
import dev.malady.treatment.Treatment;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;

import java.util.function.Predicate;

/** How long things take on Normal with the usual game rules, in minutes: a day of the game has 20. What docs/DESIGN.md promises has to stay so. */
public final class BalanceGameTests {
	/** What a player does who walks, mines and fights a little, in Minecraft's units of exhaustion a second. */
	private static final float WORK = 0.12f;
	private static final float NEVER = 999;

	private enum With { NOTHING, A_RAG, ALL_THERE_IS }

	private record Course(float minutes, boolean collapsed, float leastBlood, float mostInfection) {
		boolean healed() {
			return !collapsed && minutes < NEVER;
		}
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	/** Lets time pass for a player until something is so, and tells the minutes. */
	private static float until(ServerPlayer player, float work, float most, Predicate<ServerPlayer> end) {
		int ticks = player.tickCount;
		player.tickCount = 0;
		float minutes = NEVER;
		while (minutes == NEVER && player.tickCount < most * 1200 && player.isAlive()) {
			player.tickCount += 5;
			player.invulnerableTime = 0;
			BodyRates.tick(player);
			Needs.exert(player, work / 4);
			Needs.tick(player);
			Trauma.tick(player);
			if (end.test(player)) {
				minutes = player.tickCount / 1200f;
			}
		}
		player.tickCount = ticks;
		return minutes;
	}

	private static float alone(GameTestHelper helper, float work, Predicate<ServerPlayer> end) {
		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		float minutes = until(player, work, 100, end);
		ApiGameTests.remove(player);
		return minutes;
	}

	private static Predicate<ServerPlayer> below(BodyStat stat, float limit) {
		return player -> Health.body(player).get(stat) < limit;
	}

	private static void feed(ServerPlayer player) {
		Health.change(player, body -> body.with(BodyStat.HYDRATION, 90).with(BodyStat.NUTRITION, 90).with(BodyStat.PROTEIN, 60).with(BodyStat.VITAMINS, 60));
	}

	private static Injury treat(Injury injury, With with) {
		Treatment[] steps = switch (with) {
			case NOTHING -> new Treatment[0];
			case A_RAG -> new Treatment[] {Treatment.RAG};
			case ALL_THERE_IS -> new Treatment[] {Treatment.UNDRESS, Treatment.RINSE, Treatment.DISINFECT, Treatment.STITCH, Treatment.SPLINT, Treatment.SALVE, Treatment.WARM, Treatment.BANDAGE};
		};
		for (Treatment step : steps) {
			if (step.applies(injury)) {
				injury = step.apply(injury);
			}
		}
		return injury;
	}

	/** One wound of a player who eats and drinks, until it is gone or they lie there. */
	private static Course course(GameTestHelper helper, InjuryType type, float severity, With with) {
		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		Health.injure(player, treat(Injury.fresh(type, BodyPart.LEFT_LEG, severity), with));
		float[] seen = {100, 0};
		float minutes = until(player, 0, 100, p -> {
			feed(p);
			seen[0] = Math.min(seen[0], Health.body(p).get(BodyStat.BLOOD));
			seen[1] = Math.max(seen[1], Health.injuries(p).infection());
			if (with == With.ALL_THERE_IS && Health.injuries(p).list().stream().anyMatch(injury -> injury.care().dirty())) {
				Health.changeInjuries(p, all -> new Injuries(all.list().stream().map(injury -> treat(injury, with)).toList()));
			}
			return Health.collapsed(p) || Health.injuries(p).list().isEmpty();
		});
		Course course = new Course(minutes, Health.collapsed(player), seen[0], seen[1]);
		ApiGameTests.remove(player);
		return course;
	}

	/** About a drink a day and a meal every other, and a warning long before it hurts. */
	@GameTest(maxTicks = 100)
	public void needsLeaveTimeToActOnThem(GameTestHelper helper) {
		float thirsty = alone(helper, WORK, below(BodyStat.HYDRATION, 50));
		float down = alone(helper, WORK, Health::collapsed);
		check(helper, thirsty > 8 && thirsty < 14 && down > thirsty + 10 && down < 30, "thirsty after " + thirsty + ", collapses after " + down);
		float hungry = alone(helper, WORK, below(BodyStat.NUTRITION, 50));
		check(helper, hungry > 1.6f * thirsty && hungry < 30, "hungry after " + hungry);
		float poor = alone(helper, WORK, below(BodyStat.PROTEIN, 25));
		check(helper, poor > 30 && poor < 50 || down < poor, "low on protein after " + poor);
		helper.succeed();
	}

	/** "An untreated wound gets worse however well one eats", but small ones are only a nuisance. */
	@GameTest(maxTicks = 100)
	public void treatmentIsWorthIt(GameTestHelper helper) {
		for (InjuryType type : InjuryType.values()) {
			if (type.organ() != null) {
				continue; // InsideGameTests
			}
			for (float severity : new float[] {20, 40, 70}) {
				Course nothing = course(helper, type, severity, With.NOTHING);
				Course rag = course(helper, type, severity, With.A_RAG);
				Course all = course(helper, type, severity, With.ALL_THERE_IS);
				String what = type.getSerializedName() + " " + severity + ": " + nothing + ", with a rag " + rag + ", treated " + all;
				check(helper, all.healed() && all.mostInfection < 25 && all.leastBlood > 90 && all.minutes < 20, "treated it heals in a day. " + what);
				if (type != InjuryType.BRUISE) {
					check(helper, all.minutes < 0.7f * nothing.minutes, "treatment helps. " + what);
				} else {
					check(helper, nothing.healed() && nothing.minutes < 5, "only a bruise. " + what);
				}
				if (type == InjuryType.SCRATCH) {
					check(helper, nothing.healed() && nothing.mostInfection == 0, "scratches never fester. " + what);
				}
				if (type == InjuryType.BITE || type == InjuryType.DEEP_WOUND && severity == 70) {
					check(helper, nothing.collapsed, "kills if nobody cares. " + what);
				}
				if (type == InjuryType.LACERATION) {
					check(helper, severity == 20 ? nothing.healed() && nothing.mostInfection < 25 : nothing.mostInfection > 25, "deep cuts get infected, shallow ones do not. " + what);
				}
			}
		}
		helper.succeed();
	}

	/** In a test all worlds share their rules, so everything is put back within the tick. */
	@GameTest
	public void gameRulesChangeIt(GameTestHelper helper) {
		var level = helper.getLevel();
		var rules = level.getGameRules();
		var before = rules.copy(level.enabledFeatures());
		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		try {
			var command = level.getServer().createCommandSourceStack().withSuppressedOutput();
			level.getServer().getCommands().performPrefixedCommand(command, "gamerule maladyThirst 300");
			level.getServer().getCommands().performPrefixedCommand(command, "gamerule maladyDamage 0");
			level.getServer().getCommands().performPrefixedCommand(command, "gamerule maladyCollapse false");
			BodyRates.update(player);
			check(helper, BodyRates.of(player, Rate.THIRST) == 3 && Balance.of(level, Rate.HUNGER) == 1, "three times as thirsty: " + BodyRates.of(player, Rate.THIRST));
			player.hurtServer(level, level.damageSources().cactus(), 5);
			check(helper, Health.body(player).get(BodyStat.VITALITY) == 100 && Health.injuries(player).list().isEmpty(), "no damage");
			check(helper, !Balance.collapses(level), "no collapse");
		} finally {
			rules.assignFrom(before, level.getServer());
		}
		check(helper, Balance.of(level, Rate.THIRST) == 1 && Balance.collapses(level), "as before");
		ApiGameTests.remove(player);
		helper.succeed();
	}
}
