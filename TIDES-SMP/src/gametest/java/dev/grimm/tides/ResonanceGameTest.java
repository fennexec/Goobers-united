package dev.grimm.tides;

import dev.grimm.tides.ability.AbilityService.Result;
import dev.grimm.tides.block.ShrineBlock;
import dev.grimm.tides.content.TidesBlocks;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.content.TidesRules;
import dev.grimm.tides.domain.DomainService;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.lifesteal.LifestealRules;
import dev.grimm.tides.lifesteal.LifestealService;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.Resonance;
import dev.grimm.tides.patron.Wounds;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Resonance, Primed abilities, wounds mended at the shrine, and the Lifesteal game rule. */
public class ResonanceGameTest {

	@GameTest(maxTicks = 100)
	public void resonanceFillsFromFightsAndChargesTheNextAbility(GameTestHelper context) {
		Arena arena = new Arena(context, 260);
		ServerPlayer player = arena.player(0, 0);
		ServerPlayer friend = arena.player(2, 0);
		var zombie = arena.mob(EntityTypes.ZOMBIE, 0, 3);
		arena.ally(player, friend);
		Arena.equip(player, TidesContent.BULWARK_TOTEM, 3);
		var level = context.getLevel();
		var damage = level.damageSources();

		arena.check(Resonance.value(player) == 0, "Resonance did not start empty");
		friend.hurtServer(level, damage.playerAttack(player), 2);
		arena.check(Resonance.value(player) == 0, "Hitting an ally filled the meter");
		zombie.hurtServer(level, damage.playerAttack(player), 2);
		arena.check(Resonance.value(player) > 0, "Hitting an enemy did not fill the meter");

		// A skill works with an empty gauge and does not spend it.
		int before = Resonance.value(player);
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "The skill needs no gauge");
		arena.check(Resonance.value(player) >= before, "A skill spent the gauge");
		// An ultimate needs a full gauge and empties it.
		arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.NOT_READY, "An empty gauge allowed the ultimate");
		player.setAttached(TidesAttachments.RESONANCE, Resonance.max());
		arena.check(Resonance.full(player), "A full gauge was not full");
		arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "The ultimate failed");
		arena.check(Resonance.value(player) == 0, "The ultimate did not empty the gauge");
		arena.finish();
	}

	@GameTest
	public void chargeSpeedRuleScalesTheGauge(GameTestHelper context) {
		Arena arena = new Arena(context, 265);
		ServerPlayer player = arena.player(0, 0);
		Arena.equip(player, TidesContent.BULWARK_TOTEM, 2);
		var level = context.getLevel();
		var server = level.getServer();
		int before = level.getGameRules().get(TidesRules.CHARGE_SPEED);
		level.getGameRules().set(TidesRules.CHARGE_SPEED, 100, server);
		Resonance.gain(player, 5);
		arena.check(Resonance.value(player) == 5, "Normal speed: " + Resonance.value(player));
		level.getGameRules().set(TidesRules.CHARGE_SPEED, 300, server);
		Resonance.gain(player, 5);
		arena.check(Resonance.value(player) == 20, "Triple speed: " + Resonance.value(player));
		level.getGameRules().set(TidesRules.CHARGE_SPEED, 0, server);
		Resonance.gain(player, 5);
		arena.check(Resonance.value(player) == 20, "Speed 0 still charged: " + Resonance.value(player));
		level.getGameRules().set(TidesRules.CHARGE_SPEED, before, server);
		arena.finish();
	}

	@GameTest(maxTicks = 120)
	public void gaugeChargesByItselfWithNoFighting(GameTestHelper context) {
		Arena arena = new Arena(context, 266);
		ServerPlayer player = arena.player(0, 0);
		Arena.equip(player, TidesContent.BULWARK_TOTEM, 2);
		var level = context.getLevel();
		int before = level.getGameRules().get(TidesRules.CHARGE_SPEED);
		level.getGameRules().set(TidesRules.CHARGE_SPEED, 100, level.getServer());
		player.setAttached(TidesAttachments.RESONANCE, 0);
		context.runAfterDelay(70, () -> {
			level.getGameRules().set(TidesRules.CHARGE_SPEED, before, level.getServer());
			arena.check(Resonance.value(player) >= 2, "The gauge did not charge by itself: " + Resonance.value(player));
			arena.finish();
		});
	}

	@GameTest
	public void woundsAreMendedOnlyWithAshAtTheShrineHoldingYourTotem(GameTestHelper context) {
		var level = context.getLevel();
		var server = level.getServer();
		BlockPos relative = new BlockPos(1, 2, 1);
		BlockPos base = context.absolutePos(relative);
		DomainService.storage(server).removeAt(level.dimension(), base);
		Arena arena = new Arena(context, 280);
		ServerPlayer owner = arena.player(2, 0);
		ServerPlayer other = arena.player(3, 0);
		context.setBlock(relative.below(), Blocks.STONE);
		for (int part = 0; part < 3; part++) {
			level.setBlockAndUpdate(base.above(part), TidesBlocks.TOTEM_SHRINE.defaultBlockState()
					.setValue(ShrineBlock.PART, part));
		}
		Arena.equip(owner, TidesContent.MIRAGE_TOTEM, 2);
		Wounds.set(owner, 2);
		Wounds.set(other, 1);

		ItemStack ash = new ItemStack(TidesContent.ASH_OF_MENDING, 3);
		click(context, owner, base.above(1), ash);
		arena.check(Wounds.get(owner) == 2 && ash.getCount() == 3, "Ash healed with no Totem in the shrine");

		ItemStack totem = EquipmentService.equipment(owner).totem().copy();
		EquipmentService.setTotem(owner, ItemStack.EMPTY);
		DomainService.place(owner, base, ShrineBlock.STRUCTURE_ID, totem);
		click(context, other, base.above(1), ash);
		arena.check(Wounds.get(other) == 1 && ash.getCount() == 3, "Someone mended at another player's shrine");
		click(context, owner, base.above(1), ash);
		arena.check(Wounds.get(owner) == 1 && ash.getCount() == 2, "Ash did not close a wound");
		click(context, owner, base.above(1), ash);
		click(context, owner, base.above(1), ash);
		arena.check(Wounds.get(owner) == 0 && ash.getCount() == 1, "Ash was used with no wounds left");

		DomainService.storage(server).removeAt(level.dimension(), base);
		for (int part = 0; part < 3; part++) {
			level.setBlockAndUpdate(base.above(part), Blocks.AIR.defaultBlockState());
		}
		arena.finish();
	}

	@GameTest
	public void lifestealFollowsItsGameRule(GameTestHelper context) {
		var level = context.getLevel();
		var server = level.getServer();
		Arena arena = new Arena(context, 300);
		ServerPlayer player = arena.player(0, 0);
		ServerPlayer killer = arena.player(2, 0);
		boolean before = level.getGameRules().get(TidesRules.LIFESTEAL);
		LifestealService.setHearts(player, 12);
		arena.check(player.getAttributeValue(Attributes.MAX_HEALTH) == 24, "Hearts did not change health");

		level.getGameRules().set(TidesRules.LIFESTEAL, false, server);
		LifestealService.refresh(server);
		arena.check(player.getAttributeValue(Attributes.MAX_HEALTH) == 20, "Hearts counted with the rule off");
		arena.check(LifestealService.settle(killer, player) == LifestealRules.Outcome.DISABLED,
				"A kill moved a heart with the rule off");
		level.getGameRules().set(TidesRules.LIFESTEAL, true, server);
		LifestealService.refresh(server);
		arena.check(player.getAttributeValue(Attributes.MAX_HEALTH) == 24, "Hearts did not return with the rule on");

		level.getGameRules().set(TidesRules.LIFESTEAL, before, server);
		LifestealService.setHearts(player, 10);
		arena.finish();
	}

	private static void click(GameTestHelper context, ServerPlayer player, BlockPos pos, ItemStack held) {
		player.setItemInHand(InteractionHand.MAIN_HAND, held);
		player.gameMode.useItemOn(player, context.getLevel(), held, InteractionHand.MAIN_HAND,
				new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false));
	}
}
