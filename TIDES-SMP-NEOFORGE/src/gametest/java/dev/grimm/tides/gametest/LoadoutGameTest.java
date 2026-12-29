package dev.grimm.tides.gametest;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.ability.AbilityService.Result;
import dev.grimm.tides.ability.LoadoutService;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.frame.FrameEffect;
import dev.grimm.tides.frame.Frames;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.Resonance;
import dev.grimm.tides.patron.abilities.Bulwark;
import dev.grimm.tides.patron.abilities.Drifter;
import dev.grimm.tides.patron.abilities.Hermit;
import dev.grimm.tides.patron.abilities.Wraith;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;

/** Abilities chosen one by one: any mix works, and what each needs comes with it. */
@net.neoforged.neoforge.gametest.GameTestHolder("tides")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public class LoadoutGameTest {

	/** Learn these abilities and put each in its slot, replacing whatever was there. */
	private static void choose(ServerPlayer player, Ability... abilities) {
		dev.grimm.tides.platform.Attach.remove(player, TidesAttachments.COMBAT_UNTIL);
		dev.grimm.tides.platform.Attach.remove(player, TidesAttachments.COOLDOWNS);
		var loadout = dev.grimm.tides.ability.Loadout.EMPTY;
		for (Ability ability : abilities) {
			var entry = dev.grimm.tides.ability.AbilityRegistry.of(ability);
			loadout = loadout.learn(ability.id()).equip(entry.slot(), ability.id());
		}
		LoadoutService.set(player, loadout);
		dev.grimm.tides.ability.AbilityService.tickPassive(player);
	}

	private static net.minecraft.world.entity.monster.Zombie zombie(Arena arena, double x, double z) {
		var zombie = arena.mob(EntityType.ZOMBIE, x, z);
		// Daylight must not burn it: that would change its health on its own.
		zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,
				new ItemStack(net.minecraft.world.item.Items.STONE_BUTTON));
		return zombie;
	}

	@GameTest(template = "empty", timeoutTicks = 60)
	public void threePatronsAbilitiesMixAndEachWorks(GameTestHelper context) {
		Arena arena = new Arena(context, 400);
		ServerPlayer player = arena.player(0, 0);
		var target = zombie(arena, 0, 6);
		choose(player, Bulwark.IRON_STANCE, Drifter.GRAPPLE_CLAW, Wraith.IMMORTAL_MARCH);
		var poise = player.getAttribute(Attributes.KNOCKBACK_RESISTANCE).getModifier(TidesSMP.id("bonus/bulwark_poise"));
		arena.check(poise != null, "The Bulwark's passive did not apply with others' skill and ultimate");
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "The Drifter's claw failed");
		arena.check(target.getDeltaMovement().z < -0.3, "The claw did not pull: " + target.getDeltaMovement());
		dev.grimm.tides.platform.Attach.set(player, TidesAttachments.RESONANCE, Resonance.max());
		arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "The Wraith's march failed");
		player.hurt(context.getLevel().damageSources().generic(), 1000);
		arena.check(player.isAlive() && player.getHealth() == 1, "The march did not keep its user alive: " + player.getHealth());
		// The menu takes its look from the ultimate's patron.
		arena.check(TidesContent.WRAITH.equals(LoadoutService.theme(player)), "Theme: " + LoadoutService.theme(player));
		arena.finish();
	}

	@GameTest(template = "empty", timeoutTicks = 60)
	public void aFrameNeedsAnAbilityOfItsPatron(GameTestHelper context) {
		Arena arena = new Arena(context, 402);
		ServerPlayer player = arena.player(0, 0);
		choose(player, Bulwark.IRON_STANCE, Drifter.GRAPPLE_CLAW);
		EquipmentService.set(player, EquipmentService.equipment(player)
				.withFrame(TidesSMP.id("frame_1"), new ItemStack(TidesContent.FRAMES.get(FrameEffect.THORNWARD_BROOCH).get()))
				.withFrame(TidesSMP.id("frame_2"), new ItemStack(TidesContent.FRAMES.get(FrameEffect.RENDING_FANG).get()))
				.withFrame(TidesSMP.id("frame_3"), new ItemStack(TidesContent.FRAMES.get(FrameEffect.HOLLOW_BONE).get())));
		arena.check(Frames.active(player, FrameEffect.THORNWARD_BROOCH) && Frames.active(player, FrameEffect.RENDING_FANG),
				"A Bulwark passive and a Drifter skill should wake both their Frames");
		arena.check(!Frames.active(player, FrameEffect.HOLLOW_BONE), "A Hermit Frame worked with no Hermit ability");
		// Another passive: the Bulwark's Frame sleeps, the Drifter's still works.
		choose(player, Wraith.NECROMANCY, Drifter.GRAPPLE_CLAW);
		arena.check(!Frames.active(player, FrameEffect.THORNWARD_BROOCH) && Frames.active(player, FrameEffect.RENDING_FANG),
				"Frames did not follow the chosen abilities");
		arena.finish();
	}

	@GameTest(template = "empty", timeoutTicks = 60)
	public void choosingIsSealedInCombat(GameTestHelper context) {
		Arena arena = new Arena(context, 404);
		ServerPlayer player = arena.player(0, 0);
		choose(player, Bulwark.WINDBURST);
		LoadoutService.set(player, LoadoutService.loadout(player).learn(Drifter.GRAPPLE_CLAW.id()));
		dev.grimm.tides.platform.Attach.set(player, TidesAttachments.COMBAT_UNTIL, player.level().getGameTime() + 200);
		arena.check(LoadoutService.choose(player, Drifter.GRAPPLE_CLAW.id()) == LoadoutService.Choice.IN_COMBAT
				&& LoadoutService.has(player, Bulwark.WINDBURST), "A skill was changed in combat");
		dev.grimm.tides.equipment.EquipmentMenu.open(player);
		arena.check(!(player.containerMenu instanceof dev.grimm.tides.equipment.EquipmentMenu), "The menu opened in combat");
		dev.grimm.tides.platform.Attach.remove(player, TidesAttachments.COMBAT_UNTIL);
		arena.check(LoadoutService.choose(player, Drifter.GRAPPLE_CLAW.id()) == LoadoutService.Choice.EQUIPPED,
				"Choosing failed out of combat");
		player.closeContainer();
		arena.finish();
	}

	@GameTest(template = "empty", timeoutTicks = 60)
	public void theCocktailGathersItsOwnResidue(GameTestHelper context) {
		Arena arena = new Arena(context, 406);
		ServerPlayer player = arena.player(0, 0);
		var zombie = zombie(arena, 0, 2);
		var level = context.getLevel();
		// The Residue passive alone gathers nothing: the residue is the Cocktail's.
		choose(player, Hermit.RESIDUE);
		dev.grimm.tides.platform.Attach.set(player, dev.grimm.tides.ability.AbilityState.RESIDUES, 0);
		zombie.hurt(level.damageSources().playerAttack(player), 1);
		arena.check(Hermit.residues(player) == 0, "Residue gathered without the Cocktail");
		// The Cocktail with another patron's passive gathers it.
		choose(player, Bulwark.IRON_STANCE, Hermit.COCKTAIL);
		context.runAfterDelay(20, () -> {
			zombie.invulnerableTime = 0;
			zombie.hurt(level.damageSources().playerAttack(player), 1);
			arena.check(Hermit.residues(player) == 1, "The Cocktail gathered no residue: " + Hermit.residues(player));
			arena.finish();
		});
	}

	@GameTest(template = "empty", timeoutTicks = 60)
	public void capturingComesWithCallTheFallen(GameTestHelper context) {
		Arena arena = new Arena(context, 408);
		ServerPlayer player = arena.player(0, 0);
		var zombie = zombie(arena, 0, 3);
		choose(player, Wraith.NECROMANCY);
		arena.check(!Wraith.capture(player) && !Wraith.marked(zombie), "Necromancy alone captured");
		choose(player, Bulwark.IRON_STANCE, Wraith.SUMMON_SPIRIT);
		arena.check(Wraith.capture(player) && Wraith.marked(zombie), "Call the Fallen could not capture");
		arena.finish();
	}

	@GameTest(template = "empty")
	public void everyGlyphHasARecipe(GameTestHelper context) {
		var level = context.getLevel();
		var made = level.getRecipeManager().getRecipes().stream()
				.map(holder -> holder.value().getResultItem(level.registryAccess()).getItem())
				.collect(java.util.stream.Collectors.toSet());
		for (var glyph : TidesContent.GLYPHS.values()) {
			if (!made.contains(glyph.get())) {
				throw new net.minecraft.gametest.framework.GameTestAssertException("No recipe makes " + glyph.getId());
			}
		}
		if (TidesContent.GLYPHS.size() != 23) {
			throw new net.minecraft.gametest.framework.GameTestAssertException("Expected 23 Glyphs, not " + TidesContent.GLYPHS.size());
		}
		context.succeed();
	}
}
