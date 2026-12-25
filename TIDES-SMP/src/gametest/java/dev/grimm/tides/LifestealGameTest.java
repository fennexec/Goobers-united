package dev.grimm.tides;

import dev.grimm.tides.ally.AllyService;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.lifesteal.LifestealRules.Outcome;
import dev.grimm.tides.lifesteal.LifestealService;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import java.util.List;

/**
 * Real player kills on a real server. Everything runs within one tick, so changing the shared
 * settings here cannot affect other tests.
 */
public class LifestealGameTest {

	@GameTest
	public void heartsMoveOnKillsAndResistFarming(GameTestHelper context) {
		var rules = TidesConfig.get().lifesteal;
		int playtime = rules.minVictimPlayMinutes;
		rules.minVictimPlayMinutes = 0;
		ServerPlayer hunter = TestPlayers.join(context);
		ServerPlayer prey = TestPlayers.join(context);
		ServerPlayer second = TestPlayers.join(context);
		ServerPlayer third = TestPlayers.join(context);

		kill(context, hunter, prey);
		check(context, hearts(hunter) == 11 && hearts(prey) == 9, "A kill did not move a heart");
		check(context, hunter.getMaxHealth() == 22 && prey.getMaxHealth() == 18, "Maximum health did not follow");

		// The hearts follow the player into the new body after dying.
		ServerPlayer respawned = context.getLevel().getServer().getPlayerList().respawn(prey, false,
				Entity.RemovalReason.KILLED);
		check(context, respawned.getMaxHealth() == 18 && respawned.getHealth() == 18 && hearts(respawned) == 9,
				"Hearts were lost on respawn: " + respawned.getMaxHealth());
		prey = respawned;
		prey.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());

		// The same two cannot repeat or trade it back.
		kill(context, hunter, prey);
		kill(context, prey, hunter);
		check(context, hearts(hunter) == 11 && hearts(prey) == 9, "The same pair moved a second heart");

		// A victim is protected after two losses, whoever the killers are.
		kill(context, second, prey);
		kill(context, third, prey);
		check(context, hearts(prey) == 8 && hearts(third) == 10, "No limit on losses");

		// Allies, and allies who have just parted.
		AllyService allies = AllyService.get(context.getLevel().getServer());
		allies.sendRequest(second.getUUID(), third.getUUID());
		allies.acceptRequest(third.getUUID(), second.getUUID());
		check(context, LifestealService.settle(second, third) == Outcome.ALLIES, "Allies could farm each other");
		allies.removeAlly(second.getUUID(), third.getUUID());
		LifestealService.ledger(context.getLevel().getServer()).recordParting(second.getUUID(), third.getUUID(),
				System.currentTimeMillis());
		check(context, LifestealService.settle(second, third) == Outcome.ALLIES, "Parting opened farming");

		// A full killer leaves the heart on the ground.
		LifestealService.setHearts(hunter, rules.maxHearts);
		AABB around = new AABB(third.blockPosition()).inflate(4);
		context.getLevel().getEntitiesOfClass(ItemEntity.class, around).forEach(ItemEntity::discard);
		check(context, LifestealService.settle(hunter, third) == Outcome.DROP, "Expected a dropped heart");
		List<ItemEntity> drops = context.getLevel().getEntitiesOfClass(ItemEntity.class, around,
				item -> item.getItem().getItem() == TidesContent.STOLEN_HEART);
		check(context, drops.size() == 1 && hearts(third) == 9 && hearts(hunter) == rules.maxHearts, "Wrong drop");
		drops.forEach(ItemEntity::discard);

		// Anyone below the maximum can take the heart in; a full player keeps the item.
		check(context, TestPlayers.use(third, new ItemStack(TidesContent.STOLEN_HEART)).isEmpty()
				&& hearts(third) == 10, "The Stolen Heart did nothing");
		check(context, TestPlayers.use(hunter, new ItemStack(TidesContent.STOLEN_HEART)).getCount() == 1,
				"A full player consumed a heart");

		// The floor.
		LifestealService.setHearts(prey, 1);
		check(context, hearts(prey) == rules.minHearts && prey.getMaxHealth() == rules.minHearts * 2,
				"Fell below the minimum");
		check(context, LifestealService.settle(third, prey) == Outcome.VICTIM_AT_MINIMUM, "Took from the minimum");

		rules.minVictimPlayMinutes = 120;
		check(context, LifestealService.settle(third, hunter) == Outcome.NEW_PLAYER, "A new account could be farmed");
		rules.minVictimPlayMinutes = playtime;
		TestPlayers.remove(context, hunter, prey, second, third);
		context.succeed();
	}

	@GameTest
	public void totemsCombatLoggingAndIndirectDeaths(GameTestHelper context) {
		var rules = TidesConfig.get().lifesteal;
		int playtime = rules.minVictimPlayMinutes;
		rules.minVictimPlayMinutes = 0;
		var damage = context.getLevel().damageSources();
		ServerPlayer hunter = TestPlayers.join(context);
		ServerPlayer saved = TestPlayers.join(context);
		ServerPlayer faller = TestPlayers.join(context);
		ServerPlayer logger = TestPlayers.join(context);
		ServerPlayer loner = TestPlayers.join(context);

		// A Totem of Undying means there was no death.
		saved.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
		saved.hurtServer(context.getLevel(), damage.playerAttack(hunter), 1000);
		check(context, saved.isAlive() && saved.getOffhandItem().isEmpty(), "The Totem of Undying was not used");
		check(context, hearts(saved) == 10 && hearts(hunter) == 10, "A prevented death moved a heart");

		// Knocked about, then killed by something else.
		faller.hurtServer(context.getLevel(), damage.playerAttack(hunter), 1);
		faller.die(damage.fall());
		check(context, hearts(faller) == 9 && hearts(hunter) == 11, "A fall after a hit was not credited");

		// Logging out in a fight counts as that player's kill.
		logger.hurtServer(context.getLevel(), damage.playerAttack(hunter), 1);
		// Really leave, so that the event wiring is tested too.
		context.getLevel().getServer().getPlayerList().remove(logger);
		check(context, hearts(logger) == 9 && hearts(hunter) == 12, "Combat logging cost nothing");

		// With nobody involved, nothing moves.
		loner.die(damage.fall());
		check(context, hearts(loner) == 10, "A lonely death cost a heart");

		rules.minVictimPlayMinutes = playtime;
		TestPlayers.remove(context, hunter, saved, faller, loner);
		context.succeed();
	}

	private static void kill(GameTestHelper context, ServerPlayer killer, ServerPlayer victim) {
		victim.die(context.getLevel().damageSources().playerAttack(killer));
	}

	private static int hearts(ServerPlayer player) {
		return LifestealService.hearts(player);
	}

	private static void check(GameTestHelper context, boolean condition, String message) {
		context.assertTrue(condition, Component.literal(message));
	}
}
