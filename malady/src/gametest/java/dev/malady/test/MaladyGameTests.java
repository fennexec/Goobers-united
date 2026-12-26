package dev.malady.test;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.malady.body.Bodies;
import dev.malady.body.Body;
import dev.malady.body.BodyStat;
import dev.malady.drinking.Drinking;
import dev.malady.food.MaladyItems;
import dev.malady.food.Meals;
import dev.malady.food.Nutrition;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Care;
import dev.malady.injury.Collapse;
import dev.malady.injury.Dressing;
import dev.malady.injury.Injuries;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Trauma;
import dev.malady.needs.Condition;
import dev.malady.needs.Needs;
import dev.malady.treatment.Medicine;
import dev.malady.treatment.TreatWork;
import dev.malady.treatment.Treating;
import dev.malady.treatment.Treatment;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Runs in a real server world: {@code ./gradlew runGameTest}. */
public final class MaladyGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	@SuppressWarnings("removal")
	private static ServerPlayer player(GameTestHelper helper) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		return player;
	}

	private static void remove(ServerPlayer player) {
		player.level().getServer().getPlayerList().remove(player);
	}

	@GameTest
	public void aBodyIsSavedAndOldSavesLoad(GameTestHelper helper) {
		Body body = Body.HEALTHY.with(BodyStat.HYDRATION, 12.5f).with(BodyStat.BLOOD, 500);
		check(helper, body.get(BodyStat.BLOOD) == 100, "a value keeps its limits");
		var saved = Body.CODEC.encodeStart(JsonOps.INSTANCE, body).getOrThrow();
		check(helper, Body.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().equals(body), "saved and loaded: the same");
		Body old = Body.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("{\"hydration\": 3, \"gone\": 1}")).getOrThrow();
		check(helper, old.equals(Body.HEALTHY.with(BodyStat.HYDRATION, 3)), "missing values are healthy, unknown ones skipped");
		helper.succeed();
	}

	@GameTest
	public void theCommandChangesABody(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		var server = helper.getLevel().getServer();
		var source = server.createCommandSourceStack().withEntity(player).withSuppressedOutput();
		server.getCommands().performPrefixedCommand(source, "malady body set @s temperature 39.5");
		check(helper, Bodies.get(player).get(BodyStat.TEMPERATURE) == 39.5f, "set");
		server.getCommands().performPrefixedCommand(source, "malady body reset @s");
		check(helper, Bodies.get(player).equals(Body.HEALTHY), "reset");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void thereIsNoExperience(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		player.giveExperiencePoints(1000);
		player.giveExperienceLevels(5);
		player.setExperienceLevels(5);
		check(helper, player.experienceLevel == 0 && player.totalExperience == 0, "no experience for a player");
		remove(player);
		ExperienceOrb.award(helper.getLevel(), Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 2, 1))), 50);
		helper.assertEntityNotPresent(EntityType.EXPERIENCE_ORB);
		helper.succeed();
	}

	@GameTest(maxTicks = 120)
	public void foodIsAlwaysEdibleAndDoesNotHeal(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		Bodies.update(player, body -> body.with(BodyStat.VITALITY, 40));
		check(helper, player.canEat(false), "may eat when full");
		for (int i = 0; i < 10; i++) {
			new ItemStack(Items.COOKED_BEEF).finishUsingItem(helper.getLevel(), player);
		}
		for (int i = 0; i < 100; i++) {
			player.getFoodData().addExhaustion(4);
			player.getFoodData().tick(player);
		}
		check(helper, stat(player, BodyStat.VITALITY) == 40, "ten steaks heal nothing");
		check(helper, player.getFoodData().getFoodLevel() == 20, "and no hunger");
		remove(player);
		helper.succeed();
	}

	/** The table takes ten seconds and three lapis for the first offer. */
	@GameTest(maxTicks = 260)
	public void enchantingTakesMaterialsAndTime(GameTestHelper helper) {
		BlockPos table = new BlockPos(1, 2, 1);
		helper.setBlock(table, Blocks.ENCHANTING_TABLE);
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		EnchantmentMenu menu = new EnchantmentMenu(1, player.getInventory(), ContainerLevelAccess.create(helper.getLevel(), helper.absolutePos(table)));
		menu.getSlot(0).set(new ItemStack(Items.DIAMOND_SWORD));
		menu.getSlot(1).set(new ItemStack(Items.LAPIS_LAZULI, 2));
		check(helper, menu.costs[0] > 0, "there is an offer");
		check(helper, !menu.clickMenuButton(player, 0), "two lapis are not enough");
		menu.getSlot(1).set(new ItemStack(Items.LAPIS_LAZULI, 12));
		check(helper, !menu.clickMenuButton(player, 2), "the third offer needs amethyst and a diamond");
		check(helper, menu.clickMenuButton(player, 0), "it starts");
		helper.onEachTick(menu::broadcastChanges);
		helper.runAfterDelay(150, () -> check(helper, !menu.getSlot(0).getItem().isEnchanted(), "not done yet"));
		helper.runAfterDelay(210, () -> {
			check(helper, menu.getSlot(0).getItem().isEnchanted(), "done");
			check(helper, menu.getSlot(1).getItem().getCount() == 9, "three lapis taken");
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 860)
	public void theBestEnchantingTakesADiamond(GameTestHelper helper) {
		BlockPos table = new BlockPos(1, 2, 1);
		helper.setBlock(table, Blocks.ENCHANTING_TABLE);
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		player.getInventory().add(new ItemStack(Items.AMETHYST_SHARD, 5));
		player.getInventory().add(new ItemStack(Items.DIAMOND, 2));
		EnchantmentMenu menu = new EnchantmentMenu(1, player.getInventory(), ContainerLevelAccess.create(helper.getLevel(), helper.absolutePos(table)));
		menu.getSlot(0).set(new ItemStack(Items.DIAMOND_SWORD));
		menu.getSlot(1).set(new ItemStack(Items.LAPIS_LAZULI, 12));
		menu.costs[2] = 30; // as with bookshelves
		check(helper, menu.clickMenuButton(player, 2), "it starts");
		helper.onEachTick(menu::broadcastChanges);
		helper.runAfterDelay(810, () -> {
			check(helper, menu.getSlot(0).getItem().isEnchanted(), "done");
			check(helper, menu.getSlot(1).getItem().isEmpty(), "all lapis taken");
			check(helper, player.getInventory().countItem(Items.AMETHYST_SHARD) == 1 && player.getInventory().countItem(Items.DIAMOND) == 1, "and the rest");
			helper.succeed();
		});
	}

	@GameTest
	public void anvilsTakeLapisForEnchantmentsOnly(GameTestHelper helper) {
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		AnvilMenu menu = new AnvilMenu(1, player.getInventory());
		menu.getSlot(0).set(new ItemStack(Items.DIAMOND_SWORD));
		menu.setItemName("Sting");
		check(helper, menu.getSlot(2).mayPickup(player), "renaming is free");

		var sharpness = helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS);
		menu.setItemName("");
		menu.getSlot(1).set(EnchantmentHelper.createBook(new EnchantmentInstance(sharpness, 3)));
		int cost = menu.getCost();
		check(helper, cost > 0 && !menu.getSlot(2).mayPickup(player), "a book costs lapis");
		player.getInventory().add(new ItemStack(Items.LAPIS_LAZULI, cost + 1));
		check(helper, menu.getSlot(2).mayPickup(player), "which the player has now");
		menu.getSlot(2).onTake(player, menu.getSlot(2).getItem());
		check(helper, player.getInventory().countItem(Items.LAPIS_LAZULI) == 1, "and pays");
		helper.succeed();
	}

	@GameTest
	public void mendingIsNotFound(GameTestHelper helper) {
		var mending = helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.MENDING);
		check(helper, !mending.is(EnchantmentTags.ON_RANDOM_LOOT) && !mending.is(EnchantmentTags.TRADEABLE), "it repairs with experience");
		helper.succeed();
	}

	// ------------------------------------------------------------------ needs

	/** Runs a player's needs without waiting: the server's own ticks are few beside these. */
	private static void pass(ServerPlayer player, int seconds, Runnable everyTick) {
		int ticks = player.tickCount;
		for (int tick = 0; tick < seconds * 20; tick++) {
			player.tickCount++;
			everyTick.run();
			Needs.tick(player);
		}
		player.tickCount = ticks;
	}

	private static float stat(ServerPlayer player, BodyStat stat) {
		return Bodies.get(player).get(stat);
	}

	@GameTest
	public void needsGrowAndExertionSpeedsThemUp(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		pass(player, 300, () -> { });
		check(helper, Math.abs(stat(player, BodyStat.HYDRATION) - 80) < 1, "five minutes: a fifth of the water, not " + stat(player, BodyStat.HYDRATION));
		check(helper, Math.abs(stat(player, BodyStat.NUTRITION) - 90) < 1, "and a tenth of the food");
		check(helper, stat(player, BodyStat.FATIGUE) > 5, "and tired");
		Bodies.update(player, body -> Body.HEALTHY);
		pass(player, 15, () -> player.causeFoodExhaustion(0.028f)); // sprinting
		check(helper, stat(player, BodyStat.STAMINA) > 10 && stat(player, BodyStat.STAMINA) < 65, "sprinting takes stamina: " + stat(player, BodyStat.STAMINA));
		pass(player, 60, () -> { });
		check(helper, stat(player, BodyStat.STAMINA) > 95, "which comes back");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void creativePlayersNeedNothing(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		player.setGameMode(GameType.CREATIVE);
		pass(player, 100, () -> { });
		check(helper, Bodies.get(player).equals(Body.HEALTHY), "nothing changed");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void thirstWeakensAndKills(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		player.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
		double speed = player.getAttributeValue(Attributes.MOVEMENT_SPEED);
		Bodies.update(player, body -> body.with(BodyStat.HYDRATION, 0));
		check(helper, Condition.THIRSTY.severity(Bodies.get(player)) == 3, "the worst thirst");
		pass(player, 30, () -> player.invulnerableTime = 0);
		check(helper, player.getAttributeValue(Attributes.MOVEMENT_SPEED) < speed, "slow");
		check(helper, stat(player, BodyStat.VITALITY) < 100, "hurt");
		check(helper, Trauma.injuries(player).list().isEmpty(), "but not wounded");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void iconsGetRedderTheWorseItIs(GameTestHelper helper) {
		for (Condition condition : new Condition[] {Condition.THIRSTY, Condition.TIRED, Condition.LOW_PROTEIN}) {
			BodyStat stat = condition == Condition.THIRSTY ? BodyStat.HYDRATION : condition == Condition.TIRED ? BodyStat.FATIGUE : BodyStat.PROTEIN;
			float last = 0;
			for (int step = 0; step <= 100; step++) {
				float red = condition.intensity(Body.HEALTHY.with(stat, stat == BodyStat.FATIGUE ? step : 100 - step), Injuries.NONE);
				check(helper, red >= last && red <= 1, condition + " never fades while it gets worse");
				last = red;
			}
			check(helper, last == 1, condition + " ends fully red");
		}
		check(helper, Condition.BLEEDING.intensity(Body.HEALTHY, Injuries.NONE) == 0, "nothing wrong");
		helper.succeed();
	}

	@GameTest
	public void theSameFoodGivesLessAndLess(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		float[] gained = new float[4];
		for (int i = 0; i < 4; i++) {
			Bodies.update(player, body -> Body.HEALTHY.with(BodyStat.NUTRITION, 10));
			Meals.consumed(player, new ItemStack(i == 3 ? Items.BREAD : Items.COOKED_BEEF));
			gained[i] = stat(player, BodyStat.NUTRITION) - 10;
		}
		check(helper, gained[0] > gained[1] && gained[1] > gained[2], "less each time");
		check(helper, Math.abs(gained[3] - 20) < 0.01, "something else gives all");
		check(helper, stat(player, BodyStat.CARBOHYDRATES) > 60 && stat(player, BodyStat.PROTEIN) < 65, "bread is carbohydrates");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void everyVanillaFoodIsDescribed(GameTestHelper helper) {
		var registries = helper.getLevel().registryAccess();
		var described = registries.lookupOrThrow(Nutrition.REGISTRY);
		check(helper, described.listElements().count() >= 20, "the data is loaded");
		for (var item : net.minecraft.core.registries.BuiltInRegistries.ITEM) {
			ItemStack stack = new ItemStack(item);
			if (stack.has(net.minecraft.core.component.DataComponents.FOOD) && net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("minecraft")) {
				check(helper, described.listElements().anyMatch(holder -> stack.is(holder.value().items())), "not described: " + item);
			}
		}
		helper.succeed();
	}

	@GameTest
	public void waterBottlesCanBeBoiledAndPotionsCannot(GameTestHelper helper) {
		var recipes = helper.getLevel().recipeAccess();
		var water = new SingleRecipeInput(PotionContents.createItemStack(Items.POTION, Potions.WATER));
		var healing = new SingleRecipeInput(PotionContents.createItemStack(Items.POTION, Potions.HEALING));
		for (RecipeType<? extends net.minecraft.world.item.crafting.AbstractCookingRecipe> type : java.util.List.of(RecipeType.SMELTING, RecipeType.SMOKING, RecipeType.CAMPFIRE_COOKING)) {
			var recipe = recipes.getRecipeFor(type, water, helper.getLevel()).orElseThrow();
			check(helper, recipe.value().assemble(water, helper.getLevel().registryAccess()).is(MaladyItems.CLEAN_WATER_BOTTLE), "boiled water is clean");
			check(helper, recipes.getRecipeFor(type, healing, helper.getLevel()).isEmpty(), "a potion is not water");
		}
		helper.succeed();
	}

	/** One sip after another until told to stop; walking away ends it. */
	@GameTest(maxTicks = 100)
	public void drinkingFromWater(GameTestHelper helper) {
		BlockPos water = new BlockPos(1, 2, 2);
		helper.setBlock(water, Blocks.WATER);
		ServerPlayer player = player(helper);
		player.setNoGravity(true);
		Vec3 beside = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
		player.snapTo(beside.x, beside.y, beside.z);
		Bodies.update(player, body -> body.with(BodyStat.HYDRATION, 20));
		player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
		Drinking.start(player, helper.absolutePos(water));
		check(helper, Drinking.startedAt(player) == null, "not with a full hand");
		player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
		Drinking.start(player, helper.absolutePos(water));
		check(helper, Drinking.startedAt(player) != null, "drinking");
		helper.runAfterDelay(60, () -> {
			check(helper, stat(player, BodyStat.HYDRATION) > 34, "two sips, not " + stat(player, BodyStat.HYDRATION));
			player.snapTo(beside.x, beside.y + 1, beside.z);
		});
		helper.runAfterDelay(63, () -> {
			check(helper, Drinking.startedAt(player) == null, "went away");
			remove(player);
			helper.succeed();
		});
	}

	@GameTest
	public void aNightRests(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		Bodies.update(player, body -> body.with(BodyStat.FATIGUE, 80).with(BodyStat.HYDRATION, 3));
		check(helper, Needs.mayNap(player), "tired enough for a nap");
		Needs.sleptThroughNight(player);
		check(helper, stat(player, BodyStat.FATIGUE) < 33 && stat(player, BodyStat.HYDRATION) == 3, "rested, and not dead of thirst");
		check(helper, !Needs.mayNap(player), "not tired any more");
		remove(player);
		helper.succeed();
	}

	/** By day only the tired sleep; it takes real time and does not move the clock. */
	@GameTest(maxTicks = 200)
	public void theTiredNapByDay(GameTestHelper helper) {
		check(helper, helper.getLevel().isBrightOutside(), "this test needs daylight");
		BlockPos bed = new BlockPos(1, 2, 2);
		helper.setBlock(bed, Blocks.RED_BED);
		ServerPlayer player = player(helper);
		player.setNoGravity(true);
		Vec3 beside = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
		player.snapTo(beside.x, beside.y, beside.z);
		check(helper, player.startSleepInBed(helper.absolutePos(bed)).left().isPresent(), "a rested player cannot sleep by day");
		Bodies.update(player, body -> body.with(BodyStat.FATIGUE, 60));
		check(helper, player.startSleepInBed(helper.absolutePos(bed)).right().isPresent(), "a tired one can");
		long day = helper.getLevel().getDayTime();
		helper.runAfterDelay(120, () -> { // longer than Minecraft needs to skip a night
			check(helper, player.isSleeping(), "still asleep");
			check(helper, stat(player, BodyStat.FATIGUE) < 55, "and less tired: " + stat(player, BodyStat.FATIGUE));
			check(helper, helper.getLevel().getDayTime() - day < 1000, "the day goes on");
			player.stopSleepInBed(true, true);
			remove(player);
			helper.succeed();
		});
	}

	@GameTest
	public void overeatingMakesSick(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		Meals.consumed(player, new ItemStack(Items.COOKED_BEEF));
		check(helper, player.hasEffect(MobEffects.NAUSEA), "too much");
		remove(player);
		helper.succeed();
	}

	// ------------------------------------------------------------------ injuries

	/** A player that can be hurt. */
	private static ServerPlayer mortal(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		player.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
		return player;
	}

	private static void hurt(ServerPlayer player, DamageSource source, float damage) {
		player.invulnerableTime = 0;
		player.hurtServer(player.level(), source, damage);
	}

	/** Seconds of bleeding, healing and lying, without needs. Stops at death. */
	private static void bleed(ServerPlayer player, int seconds) {
		int ticks = player.tickCount;
		for (int i = 0; i < seconds && player.isAlive(); i++) {
			player.tickCount = (player.tickCount / 20 + 1) * 20;
			Trauma.tick(player);
		}
		player.tickCount = ticks;
	}

	@GameTest
	public void injuriesAreSaved(GameTestHelper helper) {
		Injuries injuries = new Injuries(java.util.List.of(Injury.fresh(InjuryType.BITE, BodyPart.LEFT_ARM, 40), Injury.fresh(InjuryType.BROKEN_BONE, BodyPart.HEAD, 70)));
		var saved = Injuries.CODEC.encodeStart(JsonOps.INSTANCE, injuries).getOrThrow();
		check(helper, Injuries.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().equals(injuries), "injuries");
		Collapse collapse = new Collapse(12, true, 3);
		check(helper, Collapse.CODEC.parse(JsonOps.INSTANCE, Collapse.CODEC.encodeStart(JsonOps.INSTANCE, collapse).getOrThrow()).getOrThrow().equals(collapse), "collapse");
		helper.succeed();
	}

	@GameTest
	public void aBlowLeavesAWoundAndNoLostHearts(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		hurt(player, player.damageSources().arrow(EntityType.ARROW.create(helper.getLevel(), EntitySpawnReason.COMMAND), null), 5);
		var wounds = Trauma.injuries(player).list();
		check(helper, wounds.size() == 1 && wounds.getFirst().type() == InjuryType.DEEP_WOUND, "an arrow: a deep wound, not " + wounds);
		check(helper, Trauma.injuries(player).bleeding() > 0 && Trauma.pain(player) > 0, "it bleeds and hurts");
		check(helper, player.getHealth() == player.getMaxHealth(), "hearts are not used");
		check(helper, stat(player, BodyStat.VITALITY) < 100, "vitality is");
		float before = stat(player, BodyStat.BLOOD);
		bleed(player, 20);
		check(helper, stat(player, BodyStat.BLOOD) < before, "blood is lost");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void aFallBreaksALeg(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		double speed = player.getAttributeValue(Attributes.MOVEMENT_SPEED);
		check(helper, Needs.canSprint(player), "runs");
		hurt(player, player.damageSources().fall(), 7); // from ten blocks: always breaks
		check(helper, player.isAlive() && !Trauma.collapsed(player), "survived on its feet");
		check(helper, Trauma.injuries(player).broken(BodyPart.LEFT_LEG, BodyPart.RIGHT_LEG) > 20, "a broken leg");
		bleed(player, 1);
		check(helper, player.getAttributeValue(Attributes.MOVEMENT_SPEED) < speed * 0.85, "slow");
		check(helper, !Needs.canSprint(player) && Trauma.limp(player) != null, "limps, and cannot run");
		bleed(player, 7200);
		check(helper, Needs.canSprint(player) && Trauma.injuries(player).list().isEmpty(), "bones mend with much time: " + Trauma.injuries(player));
		check(helper, player.getAttributeValue(Attributes.MOVEMENT_SPEED) == speed, "as fast as before");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void oneCutClotsAndManyDeepWoundsKill(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		Trauma.injure(player, Injury.fresh(InjuryType.LACERATION, BodyPart.LEFT_ARM, 100));
		bleed(player, 400);
		check(helper, player.isAlive() && !Trauma.collapsed(player) && Trauma.injuries(player).bleeding() == 0, "one stops by itself");
		Trauma.healFully(player);
		for (BodyPart part : java.util.List.of(BodyPart.TORSO, BodyPart.LEFT_LEG, BodyPart.RIGHT_ARM)) {
			Trauma.injure(player, Injury.fresh(InjuryType.DEEP_WOUND, part, 100));
		}
		boolean collapsedFirst = false;
		for (int i = 0; i < 600 && player.isAlive(); i++) {
			bleed(player, 1);
			collapsedFirst |= Trauma.collapsed(player);
		}
		check(helper, collapsedFirst, "collapses");
		check(helper, !player.isAlive(), "and bleeds to death");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void collapseComesBeforeDeath(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		Bodies.update(player, body -> body.with(BodyStat.VITALITY, 5));
		hurt(player, player.damageSources().generic(), 4);
		check(helper, player.isAlive() && Trauma.collapsed(player), "collapsed, not dead");
		hurt(player, player.damageSources().generic(), 4);
		check(helper, player.isAlive(), "the next blow at once does not kill");
		bleed(player, 45);
		check(helper, player.isAlive() && !Trauma.collapsed(player), "wakes up");
		check(helper, stat(player, BodyStat.VITALITY) >= 20, "with a little strength");
		Bodies.update(player, body -> body.with(BodyStat.VITALITY, 5));
		hurt(player, player.damageSources().generic(), 4);
		check(helper, !player.isAlive(), "a second time so soon is death");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void beingHurtWhileUnconsciousKills(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		Bodies.update(player, body -> body.with(BodyStat.VITALITY, 5));
		hurt(player, player.damageSources().generic(), 4);
		bleed(player, 5);
		check(helper, Trauma.collapsed(player), "still lies there");
		hurt(player, player.damageSources().generic(), 1);
		check(helper, !player.isAlive(), "dead");
		remove(player);
		ServerPlayer fallen = mortal(helper);
		hurt(fallen, fallen.damageSources().fall(), 40);
		check(helper, !fallen.isAlive(), "some falls kill at once");
		remove(fallen);
		helper.succeed();
	}

	@GameTest
	public void anotherPlayerCanHelp(GameTestHelper helper) {
		ServerPlayer patient = mortal(helper);
		ServerPlayer friend = mortal(helper);
		Trauma.injure(patient, Injury.fresh(InjuryType.DEEP_WOUND, BodyPart.TORSO, 80));
		Bodies.update(patient, body -> body.with(BodyStat.VITALITY, 5));
		hurt(patient, patient.damageSources().generic(), 4);
		float bleeding = Trauma.injuries(patient).bleeding();
		friend.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
		net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.invoker().interact(friend, helper.getLevel(), net.minecraft.world.InteractionHand.MAIN_HAND, patient, null);
		check(helper, Trauma.collapse(patient).help() == 0, "not with a full hand");
		friend.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
		for (int i = 0; i < Trauma.HELP_NEEDED; i++) {
			check(helper, Trauma.collapsed(patient), "not yet awake");
			net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.invoker().interact(friend, helper.getLevel(), net.minecraft.world.InteractionHand.MAIN_HAND, patient, null);
		}
		check(helper, !Trauma.collapsed(patient) && patient.isAlive(), "awake");
		check(helper, Trauma.injuries(patient).bleeding() < bleeding / 2, "and bleeds less");
		remove(patient);
		remove(friend);
		helper.succeed();
	}

	@GameTest
	public void potionsDullPainAndCloseNoWounds(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		Trauma.injure(player, Injury.fresh(InjuryType.BROKEN_BONE, BodyPart.LEFT_ARM, 60));
		float pain = Trauma.pain(player);
		player.heal(4);
		check(helper, Trauma.pain(player) < pain, "less pain");
		check(helper, Trauma.injuries(player).broken() == 60, "the bone is still broken");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void aTotemStillSaves(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
		hurt(player, player.damageSources().fall(), 60);
		check(helper, player.isAlive() && !Trauma.collapsed(player), "alive and awake");
		check(helper, player.getOffhandItem().isEmpty(), "the totem is used up");
		check(helper, stat(player, BodyStat.VITALITY) >= 60, "with strength");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void creativePlayersAndTheVoid(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		player.setGameMode(GameType.CREATIVE);
		hurt(player, player.damageSources().fall(), 30);
		check(helper, Trauma.injuries(player).list().isEmpty(), "creative players are not hurt");
		player.setGameMode(GameType.SURVIVAL);
		for (int i = 0; i < 12 && player.isAlive(); i++) {
			hurt(player, player.damageSources().fellOutOfWorld(), 4);
		}
		check(helper, !player.isAlive(), "the void kills without a collapse");
		remove(player);
		helper.succeed();
	}

	// ------------------------------------------------------------------ treatment

	private static Injury only(ServerPlayer player) {
		return Trauma.injuries(player).list().getFirst();
	}

	private static void treatNow(ServerPlayer player, Treatment... treatments) {
		for (Treatment treatment : treatments) {
			Trauma.change(player, injuries -> injuries.with(0, treatment.apply(injuries.list().getFirst())));
		}
	}

	@GameTest
	public void careIsSavedAndOldInjuriesLoad(GameTestHelper helper) {
		Injury injury = Injury.fresh(InjuryType.DEEP_WOUND, BodyPart.TORSO, 50).withCare(new Care(true, 2, true, Dressing.RAG, 33, 44, 0.5f, 0.25f));
		var saved = Injury.CODEC.encodeStart(JsonOps.INSTANCE, injury).getOrThrow();
		check(helper, Injury.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().equals(injury), "saved");
		var old = Injury.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("{\"type\": \"bite\", \"part\": \"head\", \"severity\": 20}")).getOrThrow();
		check(helper, old.care().equals(Care.NONE), "from milestone 3");
		helper.succeed();
	}

	/** The whole way: takes time and the item, and a stitched wound hardly bleeds. */
	@GameTest(maxTicks = 300)
	public void stitchingTakesTimeAndTheKit(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		player.setNoGravity(true);
		Trauma.injure(player, Injury.fresh(InjuryType.LACERATION, BodyPart.LEFT_LEG, 60));
		Treating.start(player, player, 0, Treatment.STITCH, true);
		check(helper, Treating.active(player) == null, "not without a kit");
		player.getInventory().add(new ItemStack(MaladyItems.SUTURE_KIT, 2));
		Treating.start(player, player, 0, Treatment.SPLINT, true);
		check(helper, Treating.active(player) == null, "a cut needs no splint");
		Treating.start(player, player, 5, Treatment.STITCH, true);
		check(helper, Treating.active(player) == null, "no such wound");
		Treating.start(player, player, 0, Treatment.STITCH, true);
		check(helper, Treating.active(player) != null, "begins");
		float bleeding = Trauma.injuries(player).bleeding();
		helper.runAfterDelay(120, () -> check(helper, !only(player).care().closed(), "not done yet"));
		helper.runAfterDelay(170, () -> {
			check(helper, only(player).care().closed() && Treating.active(player) == null, "done");
			check(helper, Trauma.injuries(player).bleeding() < bleeding / 3, "bleeds much less");
			check(helper, player.getInventory().countItem(MaladyItems.SUTURE_KIT) == 1, "one kit used");
			remove(player);
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 100)
	public void walkingAwayInterruptsAndUsesNothing(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		player.setNoGravity(true);
		Trauma.injure(player, Injury.fresh(InjuryType.LACERATION, BodyPart.LEFT_ARM, 60));
		player.getInventory().add(new ItemStack(MaladyItems.BANDAGE));
		Treating.start(player, player, 0, Treatment.BANDAGE, true);
		helper.runAfterDelay(20, () -> player.snapTo(player.getX() + 2, player.getY(), player.getZ()));
		helper.runAfterDelay(90, () -> {
			check(helper, Treating.active(player) == null && !only(player).care().dressed(), "interrupted");
			check(helper, player.getInventory().countItem(MaladyItems.BANDAGE) == 1, "the bandage is still there");
			remove(player);
			helper.succeed();
		});
	}

	/** What the hand does is passed on while someone treats by hand, and only then. */
	@GameTest
	public void handsAreSeenWhileTreating(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		Trauma.injure(player, Injury.fresh(InjuryType.LACERATION, BodyPart.LEFT_ARM, 60));
		player.getInventory().add(new ItemStack(MaladyItems.BANDAGE));
		TreatWork work = new TreatWork(1, -2, true, 0.5f);
		Treating.work(player, work);
		check(helper, Treating.work(player) == null, "not without a treatment");
		Treating.start(player, player, 0, Treatment.BANDAGE, false);
		Treating.work(player, work);
		check(helper, work.equals(Treating.work(player)), "passed on");
		check(helper, !only(player).care().dressed(), "but it does not treat anything");
		Treating.result(player, -1);
		check(helper, Treating.work(player) == null, "gone when it ends");
		TreatWork odd = new TreatWork(Float.NaN, 1e9f, false, -3);
		check(helper, odd.along() == 0 && odd.across() <= 5 && odd.progress() == 0, "nonsense is limited");
		remove(player);
		helper.succeed();
	}

	/** Whoever treats another player steps up to them, which is not walking away; the patient can walk away as well. */
	@GameTest(maxTicks = 100)
	public void steppingUpToAPatientIsAllowed(GameTestHelper helper) {
		ServerPlayer patient = mortal(helper);
		ServerPlayer friend = mortal(helper);
		Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
		patient.setNoGravity(true);
		friend.setNoGravity(true);
		patient.snapTo(at.x, at.y, at.z);
		friend.snapTo(at.x + 2.8, at.y, at.z);
		Trauma.injure(patient, Injury.fresh(InjuryType.LACERATION, BodyPart.LEFT_ARM, 60));
		friend.getInventory().add(new ItemStack(MaladyItems.BANDAGE));
		Treating.start(friend, patient, 0, Treatment.BANDAGE, true);
		helper.runAfterDelay(5, () -> friend.snapTo(at.x + 0.9, at.y, at.z));
		helper.runAfterDelay(25, () -> {
			check(helper, Treating.active(friend) != null, "goes on after stepping up");
			patient.snapTo(at.x - 3, at.y, at.z);
		});
		helper.runAfterDelay(35, () -> {
			check(helper, Treating.active(friend) == null && !only(patient).care().dressed(), "the patient left");
			remove(patient);
			remove(friend);
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 120)
	public void onePlayerTreatsAnother(GameTestHelper helper) {
		ServerPlayer patient = mortal(helper);
		ServerPlayer friend = mortal(helper);
		Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
		patient.setNoGravity(true);
		friend.setNoGravity(true);
		patient.snapTo(at.x, at.y, at.z);
		friend.snapTo(at.x + 20, at.y, at.z);
		friend.getInventory().add(new ItemStack(MaladyItems.TWEEZERS));
		Trauma.injure(patient, Injury.fresh(InjuryType.DEEP_WOUND, BodyPart.TORSO, 40).lodged());
		check(helper, !Treatment.STITCH.applies(only(patient)) && !Treatment.BANDAGE.applies(only(patient)), "the arrow has to come out first");
		Treating.start(friend, patient, 0, Treatment.EXTRACT, true);
		check(helper, Treating.active(friend) == null, "too far away");
		friend.snapTo(at.x + 1.5, at.y, at.z);
		Treating.start(friend, patient, 0, Treatment.EXTRACT, true);
		helper.runAfterDelay(90, () -> {
			check(helper, !only(patient).care().lodged(), "it is out");
			check(helper, friend.getInventory().getItem(0).getDamageValue() == 1, "tweezers wear, but stay");
			remove(patient);
			remove(friend);
			helper.succeed();
		});
	}

	/** An untreated bite becomes deadly, a treated one heals. */
	@GameTest
	public void bitesGetInfectedUnlessTreated(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		Trauma.injure(player, Injury.fresh(InjuryType.BITE, BodyPart.RIGHT_ARM, 60));
		bleed(player, 240);
		check(helper, only(player).infected(), "infected after four minutes: " + only(player));
		boolean collapsed = false;
		for (int i = 0; i < 1800 && player.isAlive(); i++) {
			bleed(player, 1);
			collapsed |= Trauma.collapsed(player);
		}
		check(helper, collapsed && !player.isAlive(), "and dead in the end: " + only(player) + Bodies.get(player));
		remove(player);

		ServerPlayer careful = mortal(helper);
		Trauma.injure(careful, Injury.fresh(InjuryType.BITE, BodyPart.RIGHT_ARM, 60));
		bleed(careful, 60);
		treatNow(careful, Treatment.DISINFECT, Treatment.BANDAGE);
		bleed(careful, 1800);
		check(helper, careful.isAlive() && Trauma.injuries(careful).list().isEmpty(), "healed: " + Trauma.injuries(careful));
		remove(careful);
		helper.succeed();
	}

	@GameTest
	public void antibioticsStopASpreadingInfection(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		Trauma.injure(player, Injury.fresh(InjuryType.LACERATION, BodyPart.RIGHT_ARM, 80).withCare(Care.NONE.withInfection(70)));
		for (int i = 0; i < 3; i++) {
			new ItemStack(MaladyItems.ANTIBIOTICS).finishUsingItem(helper.getLevel(), player);
		}
		check(helper, stat(player, BodyStat.ANTIBIOTICS) > 0, "in the blood");
		bleed(player, 280);
		check(helper, only(player).care().infection() < 25, "nearly gone: " + only(player));
		for (int i = 0; i < 3; i++) {
			new ItemStack(MaladyItems.PAINKILLERS).finishUsingItem(helper.getLevel(), player);
		}
		check(helper, Trauma.pain(player) == 0, "and no pain");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void pillsAreTakenOneByOne(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		ItemStack pack = new ItemStack(MaladyItems.PAINKILLERS);
		check(helper, Medicine.left(pack) == Medicine.PILLS, "a full pack");
		pack = pack.finishUsingItem(helper.getLevel(), player);
		check(helper, pack.getCount() == 1 && Medicine.left(pack) == Medicine.PILLS - 1, "one is gone: " + pack);
		check(helper, stat(player, BodyStat.PAIN_RELIEF) == 30, "the effect of one");
		for (int i = 1; i < Medicine.PILLS; i++) {
			check(helper, !pack.isEmpty(), "not empty after " + i);
			pack = pack.finishUsingItem(helper.getLevel(), player);
		}
		check(helper, pack.isEmpty(), "used up");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void aSplintMendsABoneMuchFaster(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		Trauma.injure(player, Injury.fresh(InjuryType.BROKEN_BONE, BodyPart.LEFT_LEG, 60));
		Trauma.injure(player, Injury.fresh(InjuryType.BROKEN_BONE, BodyPart.HEAD, 60));
		check(helper, !Treatment.SPLINT.applies(Trauma.injuries(player).list().get(1)), "no splint for a head");
		treatNow(player, Treatment.SPLINT);
		bleed(player, 900);
		var list = Trauma.injuries(player).list();
		check(helper, list.getFirst().part() == BodyPart.HEAD || list.getFirst().severity() < list.get(1).severity() - 25, "faster: " + list);
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void dressingsGetDirty(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		Trauma.injure(player, Injury.fresh(InjuryType.LACERATION, BodyPart.LEFT_ARM, 100));
		float open = Trauma.injuries(player).bleeding();
		treatNow(player, Treatment.DISINFECT, Treatment.RAG);
		check(helper, Trauma.injuries(player).bleeding() < open / 2, "bleeds less");
		bleed(player, 600);
		check(helper, only(player).care().dirty(), "a rag is dirty after ten minutes");
		treatNow(player, Treatment.UNDRESS);
		check(helper, only(player).care().cleaned() == 0 && Treatment.DISINFECT.applies(only(player)), "the wound needs cleaning again");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void allRecipesLoad(GameTestHelper helper) {
		var recipes = helper.getLevel().getServer().getRecipeManager().getRecipes();
		long ours = recipes.stream().filter(recipe -> recipe.id().location().getNamespace().equals("malady")).count();
		check(helper, ours == 41, "a trowel, a mortar, a knife, 8 for water, 13 for medicine, 4 for clothes, 4 to wear and 9 for devices, not " + ours);
		helper.succeed();
	}

	/** By hand the client tells how well it went; the server decides when that counts. */
	@GameTest(maxTicks = 100)
	public void treatingByHandDependsOnTheResult(GameTestHelper helper) {
		ServerPlayer player = mortal(helper);
		player.setNoGravity(true);
		Trauma.injure(player, Injury.fresh(InjuryType.LACERATION, BodyPart.LEFT_LEG, 60));
		player.getInventory().add(new ItemStack(MaladyItems.SUTURE_KIT, 2));
		Treating.result(player, 1);
		Treating.start(player, player, 0, Treatment.STITCH, false);
		Treating.result(player, 5); // more than perfect is only perfect
		helper.runAfterDelay(10, () -> check(helper, !only(player).care().closed(), "nobody is that fast"));
		helper.runAfterDelay(30, () -> {
			check(helper, only(player).care().closed() && only(player).care().closedWell() == 1, "done");
			Trauma.injure(player, Injury.fresh(InjuryType.BITE, BodyPart.HEAD, 60));
			Treating.start(player, player, 1, Treatment.STITCH, false);
			Treating.result(player, -1);
			check(helper, Treating.active(player) == null && player.getInventory().countItem(MaladyItems.SUTURE_KIT) == 1, "giving up uses nothing");
		});
		helper.runAfterDelay(80, () -> {
			remove(player);
			helper.succeed();
		});
	}

	@GameTest
	public void goodWorkIsBetterThanRoughWork(GameTestHelper helper) {
		Injury wound = Injury.fresh(InjuryType.LACERATION, BodyPart.TORSO, 80);
		for (Treatment treatment : new Treatment[] {Treatment.STITCH, Treatment.BANDAGE, Treatment.RAG}) {
			check(helper, treatment.apply(wound, 1).flow() < treatment.apply(wound, 0.2f).flow(), treatment + ": bleeds less");
			check(helper, treatment.apply(wound, 0).flow() < wound.flow(), treatment + ": still better than nothing");
		}
		Injury stuck = wound.lodged();
		check(helper, Treatment.EXTRACT.apply(stuck, 1).flow() < Treatment.EXTRACT.apply(stuck, 0).flow(), "a careful hand tears less");
		Injury dirty = wound.withCare(Care.NONE.withInfection(60));
		check(helper, Treatment.DISINFECT.apply(dirty, 1).care().infection() < Treatment.DISINFECT.apply(dirty, 0.2f).care().infection(), "cleaner");
		helper.succeed();
	}
}
