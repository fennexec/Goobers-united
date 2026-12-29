package dev.grimm.tides.gametest;

import dev.grimm.tides.ability.LoadoutService;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.frame.FrameEffect;
import dev.grimm.tides.patron.Wounds;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.AABB;

/** What dying costs: wounds, and the Frames unless inventories are kept. Abilities always stay. */
@net.neoforged.neoforge.gametest.GameTestHolder("tides")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public class DeathGameTest {

	@GameTest(template = "empty")
	public void deathsWoundAndAshMendsThem(GameTestHelper context) {
		ServerPlayer player = TestPlayers.join(context);
		ServerPlayer killer = TestPlayers.join(context);
		boolean before = keepInventory(context, true);
		var damage = context.getLevel().damageSources();
		LoadoutService.set(player, dev.grimm.tides.ability.Loadout.EMPTY);
		EquipmentService.onDeath(player, damage.playerAttack(killer));
		check(context, Wounds.get(player) == 0, "A death with no ability chosen wounded");
		dev.grimm.tides.command.AdminCommands.equipKit(player, TidesContent.DRIFTER);
		var chosen = LoadoutService.loadout(player);

		// A fall is no wound by default; a player's blow is.
		EquipmentService.onDeath(player, damage.fall());
		check(context, Wounds.get(player) == 0, "A fall wounded");
		for (int death = 1; death <= 5; death++) {
			EquipmentService.onDeath(player, damage.playerAttack(killer));
			check(context, Wounds.get(player) == Math.min(death, 3), "Wrong wounds after death " + death);
			check(context, LoadoutService.loadout(player).equals(chosen), "Death took an ability after " + death);
		}
		// Wounds lengthen cooldowns by 10% each.
		int cooldown = dev.grimm.tides.ability.AbilityService.COOLDOWN_MODIFIER.invoker().modify(player, null, 100);
		check(context, cooldown == 130, "Three wounds should make 100 ticks 130, not " + cooldown);

		// Ash of Mending, used, closes one wound and is used up; with no wound it is kept.
		ItemStack ash = TestPlayers.use(player, new ItemStack(TidesContent.ASH_OF_MENDING.get(), 2));
		check(context, Wounds.get(player) == 2 && ash.getCount() == 1, "Ash did not mend one wound: "
				+ Wounds.get(player) + " left, " + ash.getCount() + " ash");
		Wounds.set(player, 0);
		ash = TestPlayers.use(player, ash);
		check(context, ash.getCount() == 1, "Ash was used up with no wound");
		keepInventory(context, before);
		TestPlayers.remove(context, player, killer);
		context.succeed();
	}

	@GameTest(template = "empty")
	public void framesDropOnDeathUnlessInventoriesAreKept(GameTestHelper context) {
		ServerPlayer keeper = TestPlayers.join(context);
		ServerPlayer loser = TestPlayers.join(context);
		ItemStack frame = new ItemStack(TidesContent.FRAMES.get(FrameEffect.TIDE_TEAR).get());
		for (ServerPlayer player : new ServerPlayer[] {keeper, loser}) {
			dev.grimm.tides.command.AdminCommands.equipKit(player, TidesContent.DRIFTER);
			EquipmentService.set(player, EquipmentService.equipment(player)
					.withFrame(dev.grimm.tides.TidesSMP.id("frame_1"), frame.copy()));
			player.getInventory().clearContent();
		}
		AABB around = new AABB(loser.blockPosition()).inflate(4);
		context.getLevel().getEntitiesOfClass(ItemEntity.class, around).forEach(ItemEntity::discard);

		boolean before = keepInventory(context, true);
		var keeperChosen = LoadoutService.loadout(keeper);
		keeper.die(context.getLevel().damageSources().generic());
		check(context, !EquipmentService.equipment(keeper).frame(dev.grimm.tides.TidesSMP.id("frame_1")).isEmpty()
				&& LoadoutService.loadout(keeper).equals(keeperChosen), "With keepInventory the Frame and abilities should stay");

		keepInventory(context, false);
		var loserChosen = LoadoutService.loadout(loser);
		loser.die(context.getLevel().damageSources().generic());
		var drops = context.getLevel().getEntitiesOfClass(ItemEntity.class, around);
		check(context, drops.stream().filter(d -> d.getItem().getItem() == frame.getItem()).count() == 1,
				"Expected the Frame to drop");
		check(context, EquipmentService.equipment(loser).frames().isEmpty(), "The Frame stayed in its slot");
		check(context, LoadoutService.loadout(loser).equals(loserChosen), "Death took abilities");

		keepInventory(context, before);
		drops.forEach(ItemEntity::discard);
		TestPlayers.remove(context, keeper, loser);
		context.succeed();
	}

	private static boolean keepInventory(GameTestHelper context, boolean value) {
		var rules = context.getLevel().getGameRules();
		boolean before = rules.getBoolean(GameRules.RULE_KEEPINVENTORY);
		rules.getRule(GameRules.RULE_KEEPINVENTORY).set(value, context.getLevel().getServer());
		return before;
	}

	private static void check(GameTestHelper context, boolean condition, String message) {
		if (!condition) {
			throw new net.minecraft.gametest.framework.GameTestAssertException(message);
		}
	}
}
