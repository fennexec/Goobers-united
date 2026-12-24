package dev.malady.test;

import dev.malady.api.Ailment;
import dev.malady.api.Health;
import dev.malady.api.HealthEvents;
import dev.malady.api.Rate;
import dev.malady.body.BodyRates;
import dev.malady.body.BodyStat;
import dev.malady.climate.Climate;
import dev.malady.food.MaladyItems;
import dev.malady.food.Meals;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Trauma;
import dev.malady.needs.Condition;
import dev.malady.needs.Needs;
import dev.malady.wear.WearSlots;
import dev.malady.wear.Wearing;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** What other mods build on, used as they would: see {@link TestIllness}. */
public final class ApiGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	@SuppressWarnings("removal")
	static ServerPlayer player(GameTestHelper helper, double z) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
		player.setNoGravity(true);
		Vec3 at = helper.absoluteVec(new Vec3(2.5, 2, z));
		player.snapTo(at.x, at.y, at.z);
		return player;
	}

	static void remove(ServerPlayer player) {
		player.level().getServer().getPlayerList().remove(player);
	}

	@GameTest
	public void anIllnessWorksOnTheBody(GameTestHelper helper) {
		ServerPlayer player = player(helper, 2.5);
		BodyRates.update(player);
		float thirst = BodyRates.of(player, Rate.THIRST);
		HealthEvents.DRANK_FROM_WATER.invoker().drank(player, BlockPos.ZERO, false);
		check(helper, !player.hasAttached(TestIllness.FLU), "only salty water");
		HealthEvents.DRANK_FROM_WATER.invoker().drank(player, BlockPos.ZERO, true);
		player.setAttached(TestIllness.FLU, 2f);
		BodyRates.update(player);
		var body = Health.body(player);
		check(helper, BodyRates.of(player, Rate.THIRST) == 2 * thirst, "twice as thirsty: " + BodyRates.of(player, Rate.THIRST));
		check(helper, body.get(BodyStat.FEVER) == 2 && body.get(BodyStat.ACHE) == 20 && Health.pain(player) == 20, "fever and pain: " + body);
		check(helper, Condition.PAIN.severity(body, Health.injuries(player)) == 1, "seen as pain");
		check(helper, Climate.fever(body, 0) == 2 && Climate.fever(body, 100) == 4, "fever adds up to 4");
		check(helper, Condition.HOT.severity(body.with(BodyStat.TEMPERATURE, 39.5f)) == 0 && Condition.HOT.severity(body.with(BodyStat.TEMPERATURE, 39.5f).with(BodyStat.FEVER, 0)) == 2,
				"fever is no heat");
		var flu = Ailment.all().stream().filter(ailment -> ailment.id().getPath().equals("flu")).findFirst().orElseThrow();
		check(helper, flu.of(player) == 2 && flu.name(2).getString().toLowerCase(java.util.Locale.ROOT).contains("flu"), "its icon: " + flu.of(player));
		int ticks = player.tickCount;
		player.tickCount = 20;
		Needs.tick(player);
		player.tickCount = ticks;
		check(helper, Health.body(player).get(BodyStat.STAMINA) <= 50, "short of breath");
		Meals.consumed(player, new ItemStack(Items.HONEY_BOTTLE));
		BodyRates.update(player);
		check(helper, Health.pain(player) == 0 && Health.body(player).get(BodyStat.FEVER) == 0, "all gone");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void masksKeepItFromOthers(GameTestHelper helper) {
		ServerPlayer ill = player(helper, 2.5);
		ServerPlayer near = player(helper, 3.5);
		Wearing.set(near, WearSlots.FACE, new ItemStack(MaladyItems.SURGICAL_MASK));
		TestIllness.cough(ill);
		check(helper, !near.hasAttached(TestIllness.FLU), "a mask protects");
		Wearing.set(near, WearSlots.FACE, ItemStack.EMPTY);
		TestIllness.cough(ill);
		check(helper, near.hasAttached(TestIllness.FLU), "caught it");
		remove(ill);
		remove(near);
		helper.succeed();
	}

	/** From a blow to waking up. Also: an illness that wears a body down lets it collapse. */
	@GameTest
	public void eventsTellWhatHappens(GameTestHelper helper) {
		ServerPlayer player = player(helper, 2.5);
		List<String> told = new ArrayList<>();
		HealthEvents.INJURED.register((who, injury, cause) -> {
			if (who == player) {
				told.add(injury.type().getSerializedName() + (cause == null ? "" : " by " + cause.getMsgId()));
			}
		});
		HealthEvents.COLLAPSED.register(who -> {
			if (who == player) {
				told.add("collapsed");
			}
		});
		HealthEvents.WOKE.register((who, by) -> {
			if (who == player) {
				told.add("woke" + (by == null ? "" : " by a helper"));
			}
		});
		HealthEvents.SLEPT.register((who, sheltered) -> {
			if (who == player) {
				told.add("slept");
			}
		});
		Health.injure(player, Injury.fresh(InjuryType.BITE, BodyPart.LEFT_ARM, 20));
		player.hurtServer(helper.getLevel(), helper.getLevel().damageSources().cactus(), 1);
		Needs.sleptThroughNight(player);
		Health.change(player, body -> body.with(BodyStat.VITALITY, 0));
		int ticks = player.tickCount;
		player.tickCount = 20;
		Trauma.tick(player);
		check(helper, Health.collapsed(player) && player.isAlive(), "worn down, so it lies there");
		for (int second = 0; second < 45 && Health.collapsed(player); second++) {
			Trauma.tick(player);
		}
		player.tickCount = ticks;
		check(helper, told.equals(List.of("bite", "scratch by cactus", "slept", "collapsed", "woke")), "told: " + told);
		remove(player);
		helper.succeed();
	}
}
