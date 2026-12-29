package dev.grimm.tides.gametest;

import dev.grimm.tides.ability.AbilityService.Result;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.patron.AbilitySlot;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import net.minecraft.gametest.framework.GameTest;

/** Every patron ability, on a real server, including how they meet each other. */
@net.neoforged.neoforge.gametest.GameTestHolder("tides")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public class AbilityGameTest {

	@GameTest(template = "empty")
	public void glyphsTeachAbilitiesForGood(GameTestHelper context) {
		Arena arena = new Arena(context, 180);
		ServerPlayer player = arena.player(0, 0);
		dev.grimm.tides.ability.LoadoutService.set(player, dev.grimm.tides.ability.Loadout.EMPTY);
		var windburst = TidesContent.GLYPHS.get(dev.grimm.tides.patron.abilities.Bulwark.WINDBURST.id()).get();
		var grapple = TidesContent.GLYPHS.get(dev.grimm.tides.patron.abilities.Drifter.GRAPPLE_CLAW.id()).get();
		// Learned and used up; the first skill goes straight into the empty slot.
		ItemStack left = TestPlayers.use(player, new ItemStack(windburst, 2));
		var loadout = dev.grimm.tides.ability.LoadoutService.loadout(player);
		arena.check(left.getCount() == 1, "The Glyph was not used up: " + left.getCount());
		arena.check(loadout.knows(dev.grimm.tides.patron.abilities.Bulwark.WINDBURST.id())
				&& dev.grimm.tides.patron.abilities.Bulwark.WINDBURST.id().equals(loadout.equipped(AbilitySlot.UTILITY)),
				"Windburst was not learned into the empty slot: " + loadout);
		// A Glyph already learned is refused and kept.
		left = TestPlayers.use(player, left);
		arena.check(left.getCount() == 1, "A known Glyph was used up");
		// A second skill is learned but leaves the first in its slot until chosen.
		TestPlayers.use(player, new ItemStack(grapple));
		loadout = dev.grimm.tides.ability.LoadoutService.loadout(player);
		arena.check(loadout.knows(dev.grimm.tides.patron.abilities.Drifter.GRAPPLE_CLAW.id())
				&& dev.grimm.tides.patron.abilities.Bulwark.WINDBURST.id().equals(loadout.equipped(AbilitySlot.UTILITY)),
				"The second skill took the slot: " + loadout);
		arena.check(dev.grimm.tides.ability.LoadoutService.choose(player, dev.grimm.tides.patron.abilities.Drifter.GRAPPLE_CLAW.id())
				== dev.grimm.tides.ability.LoadoutService.Choice.EQUIPPED, "Choosing a known skill failed");
		arena.check(dev.grimm.tides.ability.LoadoutService.has(player, dev.grimm.tides.patron.abilities.Drifter.GRAPPLE_CLAW)
				&& !dev.grimm.tides.ability.LoadoutService.has(player, dev.grimm.tides.patron.abilities.Bulwark.WINDBURST),
				"Choosing did not replace the skill");
		// An ability not learned cannot be chosen.
		arena.check(dev.grimm.tides.ability.LoadoutService.choose(player, dev.grimm.tides.patron.abilities.Wraith.IMMORTAL_MARCH.id())
				== dev.grimm.tides.ability.LoadoutService.Choice.UNKNOWN, "An unknown ability was chosen");
		// Dying takes nothing learned or chosen.
		var before = dev.grimm.tides.ability.LoadoutService.loadout(player);
		EquipmentService.onDeath(player, null);
		arena.check(dev.grimm.tides.ability.LoadoutService.loadout(player).equals(before), "Death changed the abilities");
		arena.finish();
	}

	@GameTest(template = "empty")
	public void creativeSkipsEveryTimer(GameTestHelper context) {
		Arena arena = new Arena(context, 200);
		ServerPlayer player = arena.player(0, 0);
		Arena.equip(player, TidesContent.BULWARK);
		player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);

		for (int i = 0; i < 2; i++) {
			arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "Creative skill waited");
		}
		for (int i = 0; i < 3; i++) {
			arena.place(player, 0, 0);
			arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "Creative ran out of charges");
		}

		player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS
				&& arena.use(player, AbilitySlot.UTILITY) == Result.ON_COOLDOWN, "No cooldown back in survival");
		arena.finish();
	}
}
