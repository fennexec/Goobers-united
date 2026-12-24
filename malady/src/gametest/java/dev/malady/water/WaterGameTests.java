package dev.malady.water;

import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.device.Devices;
import dev.malady.device.WaterPurifierBlock;
import dev.malady.food.MaladyItems;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Cleaning and carrying water by simple means. In this package to boil it faster. */
public final class WaterGameTests {
	private static final BlockPos FIRE = new BlockPos(2, 2, 2);
	private static final BlockPos BUCKET = FIRE.above();

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	@SuppressWarnings("removal")
	private static ServerPlayer player(GameTestHelper helper) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
		player.setNoGravity(true);
		Vec3 at = helper.absoluteVec(new Vec3(2.5, 2, 0.5));
		player.snapTo(at.x, at.y, at.z);
		Bodies.update(player, body -> body.with(BodyStat.HYDRATION, 20));
		return player;
	}

	private static void remove(ServerPlayer player) {
		player.level().getServer().getPlayerList().remove(player);
	}

	/** Uses what is in the hand at a block, through the game's own way. */
	private static ItemStack use(GameTestHelper helper, ServerPlayer player, BlockPos where, ItemStack stack) {
		player.setItemInHand(InteractionHand.MAIN_HAND, stack);
		BlockPos pos = helper.absolutePos(where);
		player.gameMode.useItemOn(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
		return player.getMainHandItem();
	}

	private static ItemStack filled(Item item, int drinks, boolean clean) {
		ItemStack stack = new ItemStack(item);
		stack.set(Water.COMPONENT, new Water(drinks, clean));
		return stack;
	}

	private static void boil(GameTestHelper helper, int steps) {
		for (int i = 0; i < steps; i++) {
			helper.getBlockState(BUCKET).tick(helper.getLevel(), helper.absolutePos(BUCKET), helper.getLevel().getRandom());
		}
	}

	private static float water(ServerPlayer player) {
		return Bodies.get(player).get(BodyStat.HYDRATION);
	}

	@GameTest
	public void aBucketBoilsOverACampfire(GameTestHelper helper) {
		helper.setBlock(FIRE, Blocks.CAMPFIRE);
		ServerPlayer player = player(helper);
		check(helper, use(helper, player, FIRE, new ItemStack(Items.WATER_BUCKET)).isEmpty(), "hung up");
		BlockState hung = helper.getBlockState(BUCKET);
		check(helper, hung.is(HangingBucketBlock.BLOCK) && hung.getValue(HangingBucketBlock.WATER) == 3 && hung.getValue(HangingBucketBlock.HEAT) == 0, "there it is: " + hung);
		check(helper, helper.getBlockState(FIRE).getValue(BlockStateProperties.LIT), "the fire still burns");
		check(helper, helper.getLevel().getBlockTicks().hasScheduledTick(helper.absolutePos(BUCKET), HangingBucketBlock.BLOCK), "it is timed");
		check(helper, use(helper, player, BUCKET, new ItemStack(Items.GLASS_BOTTLE)).is(Items.GLASS_BOTTLE), "not yet");
		boil(helper, 3);
		helper.setBlock(FIRE, Blocks.CAMPFIRE.defaultBlockState().setValue(BlockStateProperties.LIT, false));
		boil(helper, 2);
		check(helper, helper.getBlockState(BUCKET).getValue(HangingBucketBlock.HEAT) == 1, "cools without fire");
		helper.setBlock(FIRE, Blocks.CAMPFIRE);
		boil(helper, 3);
		check(helper, use(helper, player, BUCKET, new ItemStack(Items.GLASS_BOTTLE)).is(MaladyItems.CLEAN_WATER_BOTTLE), "a clean bottle");
		use(helper, player, BUCKET, ItemStack.EMPTY);
		check(helper, water(player) == 55 && helper.getBlockState(BUCKET).getValue(HangingBucketBlock.WATER) == 1, "drank one: " + water(player));
		check(helper, use(helper, player, BUCKET, PotionContents.createItemStack(Items.POTION, Potions.WATER)).is(Items.POTION), "nothing dirty gets in");
		player.setShiftKeyDown(true);
		ItemStack taken = use(helper, player, BUCKET, ItemStack.EMPTY);
		check(helper, taken.is(MaladyItems.CLEAN_WATER_BUCKET) && new Water(1, true).equals(Water.of(taken)) && helper.getBlockState(BUCKET).isAir(), "taken off with one drink: " + taken);
		player.setShiftKeyDown(false);
		remove(player);
		helper.succeed();
	}

	/** The scheduled ticks alone, without a hand in it. */
	@GameTest(maxTicks = 1000)
	public void itBoilsByItself(GameTestHelper helper) {
		helper.setBlock(FIRE, Blocks.CAMPFIRE);
		helper.setBlock(BUCKET, HangingBucketBlock.BLOCK.defaultBlockState().setValue(HangingBucketBlock.WATER, 2));
		helper.runAfterDelay(780, () -> check(helper, helper.getBlockState(BUCKET).getValue(HangingBucketBlock.HEAT) == 3, "not before 40 seconds"));
		helper.runAfterDelay(820, () -> {
			check(helper, helper.getBlockState(BUCKET).getValue(HangingBucketBlock.HEAT) == HangingBucketBlock.CLEAN, "clean after 40 seconds");
			helper.setBlock(FIRE, Blocks.AIR);
			helper.assertItemEntityPresent(MaladyItems.CLEAN_WATER_BUCKET, BUCKET, 2);
			check(helper, helper.getBlockState(BUCKET).isAir(), "falls down without the campfire");
			helper.succeed();
		});
	}

	@GameTest
	public void vesselsAreFilledAndDrunkFrom(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		helper.setBlock(new BlockPos(2, 2, 2), Blocks.WATER);
		Vec3 eye = helper.absoluteVec(new Vec3(2.5, 2.6, 2.5));
		player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, eye);
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(MaladyItems.WATERSKIN));
		player.gameMode.useItem(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
		check(helper, new Water(3, false).equals(Water.of(player.getMainHandItem())), "filled: " + Water.of(player.getMainHandItem()));
		helper.setBlock(new BlockPos(2, 2, 2), Blocks.AIR);
		ItemStack left = player.getMainHandItem().finishUsingItem(player.level(), player);
		check(helper, water(player) == 50 && new Water(2, false).equals(Water.of(left)), "a dirty drink: " + water(player) + ", " + Water.of(left));
		left = filled(MaladyItems.CANTEEN, 1, true).finishUsingItem(player.level(), player);
		check(helper, water(player) == 85 && left.is(MaladyItems.CANTEEN) && Water.of(left) == null, "the last clean one");
		check(helper, filled(MaladyItems.CLEAN_WATER_BUCKET, 1, true).finishUsingItem(player.level(), player).is(Items.BUCKET), "an empty bucket is a bucket");
		player.setItemInHand(InteractionHand.MAIN_HAND, left);
		player.gameMode.useItem(player, player.level(), left, InteractionHand.MAIN_HAND);
		check(helper, !player.isUsingItem(), "nothing to drink");
		remove(player);
		helper.succeed();
	}

	/** Right clicks in the inventory. */
	private static ItemStack[] click(ServerPlayer player, ItemStack vessel, ItemStack held) {
		player.getInventory().setItem(9, vessel);
		ItemStack[] cursor = {held};
		vessel.overrideOtherStackedOnMe(held, player.inventoryMenu.getSlot(9), ClickAction.SECONDARY, player, new SlotAccess() {
			@Override
			public ItemStack get() {
				return cursor[0];
			}

			@Override
			public boolean set(ItemStack stack) {
				cursor[0] = stack;
				return true;
			}
		});
		return new ItemStack[] {player.getInventory().getItem(9), cursor[0]};
	}

	@GameTest
	public void waterIsPouredInTheInventory(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		ItemStack[] both = click(player, new ItemStack(MaladyItems.CANTEEN), new ItemStack(MaladyItems.CLEAN_WATER_BUCKET));
		check(helper, new Water(3, true).equals(Water.of(both[0])) && both[1].is(Items.BUCKET), "a bucket into a canteen: " + Water.of(both[0]) + ", " + both[1]);
		both = click(player, both[0], new ItemStack(Items.WATER_BUCKET));
		check(helper, new Water(3, true).equals(Water.of(both[0])) && both[1].is(Items.WATER_BUCKET), "clean water is not spoiled");
		both = click(player, both[0], new ItemStack(Items.GLASS_BOTTLE));
		check(helper, new Water(2, true).equals(Water.of(both[0])) && both[1].is(MaladyItems.CLEAN_WATER_BOTTLE), "into a bottle");
		both = click(player, filled(MaladyItems.WATERSKIN, 3, false), new ItemStack(MaladyItems.WATER_FILTER));
		check(helper, new Water(3, true).equals(Water.of(both[0])) && both[1].getDamageValue() == 3, "filtered: " + both[1].getDamageValue());
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void aFilterCleansBottlesUntilItIsClogged(GameTestHelper helper) {
		ItemStack filter = new ItemStack(MaladyItems.WATER_FILTER);
		for (int drink = 1; drink <= WaterFilter.DRINKS; drink++) {
			var input = CraftingInput.of(2, 1, List.of(filter, PotionContents.createItemStack(Items.POTION, Potions.WATER)));
			var recipe = helper.getLevel().recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, helper.getLevel()).orElseThrow().value();
			check(helper, recipe.assemble(input, helper.getLevel().registryAccess()).is(MaladyItems.CLEAN_WATER_BOTTLE), "clean");
			filter = recipe.getRemainingItems(input).getFirst();
			check(helper, filter.isEmpty() == (drink == WaterFilter.DRINKS), "after " + drink + ": " + filter);
		}
		helper.succeed();
	}

	/** Lies on the fire like food, and keeps its amount. */
	@GameTest(maxTicks = 1000)
	public void aCanteenBoilsOnTheCampfire(GameTestHelper helper) {
		helper.setBlock(FIRE, Blocks.CAMPFIRE);
		ServerPlayer player = player(helper);
		check(helper, !use(helper, player, FIRE, filled(MaladyItems.CANTEEN, 5, true)).isEmpty(), "clean water stays in the hand");
		check(helper, !use(helper, player, FIRE, filled(MaladyItems.WATERSKIN, 3, false)).isEmpty(), "leather would burn");
		check(helper, use(helper, player, FIRE, filled(MaladyItems.CANTEEN, 5, false)).isEmpty(), "on the fire");
		remove(player);
		check(helper, helper.getBlockEntity(FIRE, CampfireBlockEntity.class).getItems().stream().anyMatch(stack -> stack.is(MaladyItems.CANTEEN)), "lies there");
		helper.runAfterDelay(920, () -> {
			var items = helper.getEntities(net.minecraft.world.entity.EntityType.ITEM);
			check(helper, items.stream().anyMatch(item -> new Water(5, true).equals(Water.of(item.getItem()))), "boiled: " + items);
			helper.succeed();
		});
	}

	@GameTest
	public void vesselsFitThePurifier(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		helper.setBlock(FIRE, Devices.WATER_PURIFIER.defaultBlockState().setValue(WaterPurifierBlock.CLEAN, 2));
		ItemStack canteen = use(helper, player, FIRE, filled(MaladyItems.CANTEEN, 6, false));
		check(helper, new Water(2, false).equals(Water.of(canteen)) && helper.getBlockState(FIRE).getValue(WaterPurifierBlock.RAW) == 4, "poured in: " + Water.of(canteen));
		ItemStack skin = use(helper, player, FIRE, new ItemStack(MaladyItems.WATERSKIN));
		check(helper, new Water(2, true).equals(Water.of(skin)) && helper.getBlockState(FIRE).getValue(WaterPurifierBlock.CLEAN) == 0, "filled: " + Water.of(skin));
		remove(player);
		helper.succeed();
	}
}
