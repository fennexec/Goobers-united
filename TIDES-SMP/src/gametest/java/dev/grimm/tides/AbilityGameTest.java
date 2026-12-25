package dev.grimm.tides;

import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.ability.AbilityService.Result;
import dev.grimm.tides.ability.AbilityState;
import dev.grimm.tides.combat.CombatTracker;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.SoulTimers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import net.fabricmc.fabric.api.entity.event.v1.EntityElytraEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;

/** Every patron ability, on a real server, including how they meet each other. */
public class AbilityGameTest {

	@GameTest
	public void fateGivesOneTotemAndTheRuneRerollsIt(GameTestHelper context) {
		Arena arena = new Arena(context, 180);
		ServerPlayer player = arena.player(0, 0);
		dev.grimm.tides.patron.Fate.greet(player);
		ItemStack first = EquipmentService.equipment(player).totem().copy();
		arena.check(first.getItem() instanceof dev.grimm.tides.patron.TotemItem, "No Totem on first join");
		EquipmentService.setTotem(player, ItemStack.EMPTY);
		dev.grimm.tides.patron.Fate.greet(player);
		arena.check(EquipmentService.equipment(player).totem().isEmpty(), "A second free Totem");

		TestPlayers.use(player, new ItemStack(TidesContent.RUNE_OF_FATE));
		arena.check(player.getMainHandItem().getCount() == 1, "A Rune was spent with no Totem");

		Arena.equip(player, TidesContent.BULWARK_TOTEM, 4);
		var soulless = EquipmentService.equipment(player);
		ItemStack runes = TestPlayers.use(player, new ItemStack(TidesContent.RUNE_OF_FATE, 2));
		var after = EquipmentService.equipment(player);
		arena.check(after.totem().getItem() != soulless.totem().getItem() && runes.getCount() == 1,
				"The Rune did not change the patron");
		arena.check(after.avatar() && dev.grimm.tides.patron.TotemItem.stageOf(after.totem())
				== dev.grimm.tides.patron.TotemStage.ACTIVE, "The reroll lost progression");

		EquipmentService.onDeath(player, null);
		arena.check(EquipmentService.equipment(player).totem().getItem() == after.totem().getItem(),
				"The Totem did not stay through death");
		arena.finish();
	}

	@GameTest
	public void creativeSkipsEveryTimer(GameTestHelper context) {
		Arena arena = new Arena(context, 200);
		ServerPlayer player = arena.player(0, 0);
		Arena.equip(player, TidesContent.BULWARK_TOTEM, 4);
		player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);

		for (int i = 0; i < 2; i++) {
			arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "Creative skill waited");
		}
		for (int i = 0; i < 3; i++) {
			arena.place(player, 0, 0);
			arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "Creative ran out of charges");
		}
		arena.check(EquipmentService.canRemoveSoul(player), "Creative Soul was bound");

		player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS
				&& arena.use(player, AbilitySlot.UTILITY) == Result.ON_COOLDOWN, "No cooldown back in survival");
		arena.finish();
	}
}
