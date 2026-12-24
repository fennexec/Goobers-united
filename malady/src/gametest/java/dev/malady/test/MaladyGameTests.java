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
import dev.malady.needs.Condition;
import dev.malady.needs.Needs;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.effect.MobEffects;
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
		player.setHealth(10);
		check(helper, player.canEat(false), "may eat when full");
		for (int i = 0; i < 10; i++) {
			new ItemStack(Items.COOKED_BEEF).finishUsingItem(helper.getLevel(), player);
		}
		for (int i = 0; i < 100; i++) {
			player.getFoodData().addExhaustion(4);
			player.getFoodData().tick(player);
		}
		check(helper, player.getHealth() == 10, "ten steaks heal nothing");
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
		check(helper, player.getHealth() < 20, "hurt");
		remove(player);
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
}
