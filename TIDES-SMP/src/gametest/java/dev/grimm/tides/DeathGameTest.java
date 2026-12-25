package dev.grimm.tides;

import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.patron.TotemItem;
import dev.grimm.tides.patron.Wounds;
import dev.grimm.tides.patron.TotemStage;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

/** The progression slots and what repeated deaths do to them. */
public class DeathGameTest {

	@GameTest
	public void upgradeItemsSitInSlots(GameTestHelper context) {
		ServerPlayer player = TestPlayers.join(context);
		TestPlayers.use(player, new ItemStack(TidesContent.BULWARK_TOTEM));
		player.getInventory().clearContent();
		EquipmentMenu.open(player);
		var menu = player.containerMenu;

		menu.setCarried(new ItemStack(TidesContent.DEMON_HEART));
		menu.clicked(3, 0, ContainerInput.PICKUP, player);
		check(context, stage(player) == TotemStage.PASSIVE && menu.getCarried().getCount() == 1,
				"The Demon Heart went in before the Seed");

		menu.setCarried(new ItemStack(TidesContent.SEED_OF_LIFE, 3));
		menu.clicked(2, 0, ContainerInput.PICKUP, player);
		check(context, stage(player) == TotemStage.UTILITY && menu.getCarried().getCount() == 2,
				"Expected exactly one Seed to be installed");
		menu.clicked(2, 0, ContainerInput.PICKUP, player);
		check(context, menu.getCarried().getCount() == 2, "A second Seed was accepted");
		menu.setCarried(ItemStack.EMPTY);

		player.getInventory().setItem(9, new ItemStack(TidesContent.DEMON_HEART, 2));
		// Menu slots 4 and 5 are Frame slots, so inventory slot 9 is menu slot 6.
		menu.clicked(8, 0, ContainerInput.QUICK_MOVE, player);
		check(context, stage(player) == TotemStage.ACTIVE && player.getInventory().getItem(9).getCount() == 1,
				"Shift-click did not install one Demon Heart");

		for (ContainerInput input : new ContainerInput[] {ContainerInput.PICKUP, ContainerInput.QUICK_MOVE,
				ContainerInput.SWAP, ContainerInput.THROW, ContainerInput.PICKUP_ALL}) {
			menu.clicked(2, 0, input, player);
			menu.clicked(3, 0, input, player);
		}
		check(context, stage(player) == TotemStage.ACTIVE && menu.getCarried().isEmpty()
				&& menu.getSlot(2).getItem().getItem() == TidesContent.SEED_OF_LIFE
				&& menu.getSlot(3).getItem().getItem() == TidesContent.DEMON_HEART,
				"An installed item could be taken out by hand");
		player.closeContainer();
		TestPlayers.remove(context, player);
		context.succeed();
	}

	@GameTest
	public void deathsWoundAndNothingIsTaken(GameTestHelper context) {
		ServerPlayer player = TestPlayers.join(context);
		ServerPlayer killer = TestPlayers.join(context);
		boolean before = keepInventory(context, true);
		var damage = context.getLevel().damageSources();
		EquipmentService.onDeath(player, damage.playerAttack(killer));
		check(context, Wounds.get(player) == 0, "A death without a Totem wounded");
		equipActive(player);
		player.getInventory().clearContent();

		// A fall is no wound by default; a player's blow is.
		EquipmentService.onDeath(player, damage.fall());
		check(context, Wounds.get(player) == 0, "A fall wounded");
		for (int death = 1; death <= 5; death++) {
			EquipmentService.onDeath(player, damage.playerAttack(killer));
			check(context, Wounds.get(player) == Math.min(death, 3), "Wrong wounds after death " + death);
			check(context, stage(player) == TotemStage.ACTIVE && count(player, TidesContent.DEMON_HEART) == 0
					&& count(player, TidesContent.SEED_OF_LIFE) == 0, "Death took progression after " + death);
		}
		// Wounds lengthen cooldowns by 10% each, and cost Resonance gain.
		int cooldown = dev.grimm.tides.ability.AbilityService.COOLDOWN_MODIFIER.invoker().modify(player, null, 100);
		check(context, cooldown == 130, "Three wounds should make 100 ticks 130, not " + cooldown);

		// Nothing else heals a wound; Ash of Mending does, at the shrine only.
		check(context, Wounds.mend(player) && Wounds.get(player) == 2, "Could not mend");
		keepInventory(context, before);
		TestPlayers.remove(context, player, killer);
		context.succeed();
	}

	@GameTest
	public void removedUpgradesAndSoulFollowDeathRules(GameTestHelper context) {
		ServerPlayer keeper = TestPlayers.join(context);
		ServerPlayer loser = TestPlayers.join(context);
		for (ServerPlayer player : new ServerPlayer[] {keeper, loser}) {
			equipActive(player);
			TestPlayers.use(player, new ItemStack(TidesContent.SOUL_OF_THE_END));
			player.getInventory().clearContent();
		}
		AABB around = new AABB(loser.blockPosition()).inflate(4);
		context.getLevel().getEntitiesOfClass(ItemEntity.class, around).forEach(ItemEntity::discard);

		boolean before = keepInventory(context, true);
		keeper.die(context.getLevel().damageSources().generic());
		check(context, EquipmentService.equipment(keeper).avatar()
				&& count(keeper, TidesContent.SOUL_OF_THE_END) == 0,
				"With keepInventory the Totem and Soul should both stay equipped");

		keepInventory(context, false);
		loser.die(context.getLevel().damageSources().generic());
		var drops = context.getLevel().getEntitiesOfClass(ItemEntity.class, around);
		for (Item item : new Item[] {TidesContent.SOUL_OF_THE_END}) {
			check(context, drops.stream().filter(d -> d.getItem().getItem() == item).count() == 1,
					"Expected one dropped " + item);
		}
		var kept = EquipmentService.equipment(loser);
		check(context, kept.totem().getItem() == TidesContent.DRIFTER_TOTEM
				&& TotemItem.stageOf(kept.totem()) == TotemStage.ACTIVE, "The Totem should stay, unweakened");
		check(context, kept.soul().isEmpty()
				&& drops.stream().noneMatch(d -> d.getItem().getItem() == TidesContent.DRIFTER_TOTEM),
				"Only the Totem should remain");

		keepInventory(context, before);
		drops.forEach(ItemEntity::discard);
		TestPlayers.remove(context, keeper, loser);
		context.succeed();
	}

	private static boolean keepInventory(GameTestHelper context, boolean value) {
		var rules = context.getLevel().getGameRules();
		boolean before = rules.get(GameRules.KEEP_INVENTORY);
		rules.set(GameRules.KEEP_INVENTORY, value, context.getLevel().getServer());
		return before;
	}

	private static void equipActive(ServerPlayer player) {
		TestPlayers.use(player, new ItemStack(TidesContent.DRIFTER_TOTEM));
		TestPlayers.use(player, new ItemStack(TidesContent.SEED_OF_LIFE));
		TestPlayers.use(player, new ItemStack(TidesContent.DEMON_HEART));
	}

	private static int count(ServerPlayer player, Item item) {
		return player.getInventory().getNonEquipmentItems().stream().filter(s -> s.getItem() == item)
				.mapToInt(ItemStack::getCount).sum();
	}

	private static TotemStage stage(ServerPlayer player) {
		return TotemItem.stageOf(EquipmentService.equipment(player).totem());
	}

	private static void check(GameTestHelper context, boolean condition, String message) {
		context.assertTrue(condition, Component.literal(message));
	}
}
