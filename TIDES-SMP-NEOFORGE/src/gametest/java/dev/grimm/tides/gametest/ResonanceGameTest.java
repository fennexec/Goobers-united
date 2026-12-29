package dev.grimm.tides.gametest;

import dev.grimm.tides.ability.AbilityService.Result;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.content.TidesRules;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.lifesteal.LifestealRules;
import dev.grimm.tides.lifesteal.LifestealService;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.Resonance;
import dev.grimm.tides.patron.Wounds;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Resonance, Primed abilities and the Lifesteal game rule. */
@net.neoforged.neoforge.gametest.GameTestHolder("tides")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public class ResonanceGameTest {

	@GameTest(template = "empty", timeoutTicks = 100)
	public void resonanceFillsFromFightsAndChargesTheNextAbility(GameTestHelper context) {
		Arena arena = new Arena(context, 260);
		ServerPlayer player = arena.player(0, 0);
		ServerPlayer friend = arena.player(2, 0);
		var zombie = arena.mob(EntityType.ZOMBIE, 0, 3);
		arena.ally(player, friend);
		Arena.equip(player, TidesContent.BULWARK);
		var level = context.getLevel();
		var damage = level.damageSources();

		arena.check(Resonance.value(player) == 0, "Resonance did not start empty");
		friend.hurt(damage.playerAttack(player), 2);
		arena.check(Resonance.value(player) == 0, "Hitting an ally filled the meter");
		zombie.hurt(damage.playerAttack(player), 2);
		arena.check(Resonance.value(player) > 0, "Hitting an enemy did not fill the meter");

		// A skill works with an empty gauge and does not spend it.
		int before = Resonance.value(player);
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "The skill needs no gauge");
		arena.check(Resonance.value(player) >= before, "A skill spent the gauge");
		// An ultimate needs a full gauge and empties it.
		arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.NOT_READY, "An empty gauge allowed the ultimate");
		dev.grimm.tides.platform.Attach.set(player, TidesAttachments.RESONANCE, Resonance.max());
		arena.check(Resonance.full(player), "A full gauge was not full");
		arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "The ultimate failed");
		arena.check(Resonance.value(player) == 0, "The ultimate did not empty the gauge");
		arena.finish();
	}

	@GameTest(template = "empty")
	public void chargeSpeedRuleScalesTheGauge(GameTestHelper context) {
		Arena arena = new Arena(context, 265);
		ServerPlayer player = arena.player(0, 0);
		Arena.equip(player, TidesContent.BULWARK);
		var level = context.getLevel();
		var server = level.getServer();
		int before = level.getGameRules().getInt(TidesRules.CHARGE_SPEED);
		level.getGameRules().getRule(TidesRules.CHARGE_SPEED).set(100, server);
		Resonance.gain(player, 5);
		arena.check(Resonance.value(player) == 5, "Normal speed: " + Resonance.value(player));
		level.getGameRules().getRule(TidesRules.CHARGE_SPEED).set(300, server);
		Resonance.gain(player, 5);
		arena.check(Resonance.value(player) == 20, "Triple speed: " + Resonance.value(player));
		level.getGameRules().getRule(TidesRules.CHARGE_SPEED).set(0, server);
		Resonance.gain(player, 5);
		arena.check(Resonance.value(player) == 20, "Speed 0 still charged: " + Resonance.value(player));
		level.getGameRules().getRule(TidesRules.CHARGE_SPEED).set(before, server);
		arena.finish();
	}

	@GameTest(template = "empty", timeoutTicks = 120)
	public void gaugeChargesByItselfWithNoFighting(GameTestHelper context) {
		Arena arena = new Arena(context, 266);
		ServerPlayer player = arena.player(0, 0);
		Arena.equip(player, TidesContent.BULWARK);
		var level = context.getLevel();
		int before = level.getGameRules().getInt(TidesRules.CHARGE_SPEED);
		level.getGameRules().getRule(TidesRules.CHARGE_SPEED).set(100, level.getServer());
		dev.grimm.tides.platform.Attach.set(player, TidesAttachments.RESONANCE, 0);
		context.runAfterDelay(70, () -> {
			level.getGameRules().getRule(TidesRules.CHARGE_SPEED).set(before, level.getServer());
			arena.check(Resonance.value(player) >= 2, "The gauge did not charge by itself: " + Resonance.value(player));
			arena.finish();
		});
	}

	@GameTest(template = "empty")
	public void lifestealFollowsItsGameRule(GameTestHelper context) {
		var level = context.getLevel();
		var server = level.getServer();
		Arena arena = new Arena(context, 300);
		ServerPlayer player = arena.player(0, 0);
		ServerPlayer killer = arena.player(2, 0);
		boolean before = level.getGameRules().getBoolean(TidesRules.LIFESTEAL);
		LifestealService.setHearts(player, 12);
		arena.check(player.getAttributeValue(Attributes.MAX_HEALTH) == 24, "Hearts did not change health");

		level.getGameRules().getRule(TidesRules.LIFESTEAL).set(false, server);
		LifestealService.refresh(server);
		arena.check(player.getAttributeValue(Attributes.MAX_HEALTH) == 20, "Hearts counted with the rule off");
		arena.check(LifestealService.settle(killer, player) == LifestealRules.Outcome.DISABLED,
				"A kill moved a heart with the rule off");
		level.getGameRules().getRule(TidesRules.LIFESTEAL).set(true, server);
		LifestealService.refresh(server);
		arena.check(player.getAttributeValue(Attributes.MAX_HEALTH) == 24, "Hearts did not return with the rule on");

		level.getGameRules().getRule(TidesRules.LIFESTEAL).set(before, server);
		LifestealService.setHearts(player, 10);
		arena.finish();
	}

	private static void click(GameTestHelper context, ServerPlayer player, BlockPos pos, ItemStack held) {
		player.setItemInHand(InteractionHand.MAIN_HAND, held);
		player.gameMode.useItemOn(player, context.getLevel(), held, InteractionHand.MAIN_HAND,
				new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false));
	}
}
