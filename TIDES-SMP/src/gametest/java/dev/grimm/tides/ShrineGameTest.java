package dev.grimm.tides;

import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.block.ShrineBlock;
import dev.grimm.tides.block.ShrineBlockEntity;
import dev.grimm.tides.content.TidesBlocks;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.domain.DomainService;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.abilities.Bulwark;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

/** The Totem Shrine: building, breaking, charging a Domain in it, and what the Domain gives. */
public class ShrineGameTest {

	@GameTest
	public void shrineAndItsDomain(GameTestHelper context) {
		var level = context.getLevel();
		var server = level.getServer();
		BlockPos relative = new BlockPos(1, 2, 1);
		BlockPos base = context.absolutePos(relative);
		var storage = DomainService.storage(server);
		storage.removeAt(level.dimension(), base);
		Arena arena = new Arena(context, 2);
		ServerPlayer owner = arena.player(2, 0);
		context.setBlock(relative.below(), Blocks.STONE);

		// Built from its item, it stands three blocks tall.
		place(context, owner, relative);
		for (int part = 0; part < 3; part++) {
			var state = level.getBlockState(base.above(part));
			arena.check(state.is(TidesBlocks.TOTEM_SHRINE) && state.getValue(ShrineBlock.PART) == part,
					"Missing part " + part);
		}
		// No room above means no shrine at all.
		context.setBlock(relative.east(2).below(), Blocks.STONE);
		context.setBlock(relative.east(2).above(2), Blocks.STONE);
		place(context, owner, relative.east(2));
		arena.check(level.getBlockState(base.east(2)).isAir(), "A shrine was built under a ceiling");

		// Put a Totem in through the block itself.
		Arena.equip(owner, TidesContent.BULWARK_TOTEM, 3);
		ItemStack totem = EquipmentService.equipment(owner).totem().copy();
		EquipmentService.setTotem(owner, ItemStack.EMPTY);
		owner.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, totem);
		click(context, owner, base.above(1), totem);
		var domain = DomainService.at(storage, level, base).orElse(null);
		arena.check(domain != null && !domain.established() && totem.isEmpty(), "The Totem did not go in");
		var shrine = (ShrineBlockEntity) level.getBlockEntity(base);
		arena.check(shrine.shown().getItem() == TidesContent.BULWARK_TOTEM
				&& level.getBlockState(base.above(2)).getValue(ShrineBlock.CHARGE) == 1, "The shrine does not show it");

		for (int i = 0; i < DomainService.chargeTicks(); i++) {
			DomainService.tick(server);
		}
		DomainService.refresh(level, base);
		arena.check(domain.established() && level.getBlockState(base).getValue(ShrineBlock.CHARGE) == 2,
				"Not established after the full time");

		// Sneaking with an empty hand takes it back; the Domain stays.
		owner.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
		owner.setShiftKeyDown(true);
		click(context, owner, base, ItemStack.EMPTY);
		owner.setShiftKeyDown(false);
		ItemStack back = owner.getInventory().getNonEquipmentItems().stream()
				.filter(s -> s.getItem() == TidesContent.BULWARK_TOTEM).findFirst().orElse(ItemStack.EMPTY);
		arena.check(!back.isEmpty() && shrine.shown().isEmpty(), "Could not take the Totem back");
		EquipmentService.setTotem(owner, back.copy());
		AbilityService.tickPassive(owner);
		arena.check(DomainService.isInOwnDomain(owner), "Not in the Domain");
		// Twenty health plus two Domain hearts.
		arena.near(24, owner.getMaxHealth(), "Domain hearts");
		AbilityService.activate(owner, AbilitySlot.UTILITY);
		arena.check(AbilityService.cooldownRemaining(owner, Bulwark.WINDBURST.id()) == 252,
				"Domain cooldown: " + AbilityService.cooldownRemaining(owner, Bulwark.WINDBURST.id()));

		// Breaking the middle takes the whole shrine and returns the item once.
		AABB around = new AABB(base).inflate(4);
		level.getEntitiesOfClass(ItemEntity.class, around).forEach(ItemEntity::discard);
		var middle = level.getBlockState(base.above(1));
		middle.getBlock().playerWillDestroy(level, base.above(1), middle, owner);
		level.removeBlock(base.above(1), false);
		for (int part = 0; part < 3; part++) {
			arena.check(level.getBlockState(base.above(part)).isAir(), "Part " + part + " was left standing");
		}
		var dropped = level.getEntitiesOfClass(ItemEntity.class, around,
				item -> item.getItem().getItem() == TidesBlocks.TOTEM_SHRINE_ITEM);
		arena.check(dropped.size() == 1 && dropped.getFirst().getItem().getCount() == 1,
				"Expected one shrine item, found " + dropped.size());
		DomainService.tick(server);
		AbilityService.tickPassive(owner);
		arena.check(!DomainService.isInOwnDomain(owner), "A broken shrine still gives its Domain");
		arena.near(20, owner.getMaxHealth(), "Domain hearts lingered");
		dropped.forEach(ItemEntity::discard);
		storage.removeAt(level.dimension(), base);
		context.setBlock(relative.east(2).above(2), Blocks.AIR);
		arena.finish();
	}

	@GameTest
	public void shrineAndRuneCanBeCrafted(GameTestHelper context) {
		craft(context, TidesBlocks.TOTEM_SHRINE_ITEM, "GAG C CCC", Items.GOLD_INGOT, 'G', Items.AMETHYST_BLOCK, 'A',
				Items.CHISELED_STONE_BRICKS, 'C');
		craft(context, TidesContent.RUNE_OF_FATE, "DADAEADAD", Items.DIAMOND, 'D', Items.AMETHYST_SHARD, 'A',
				Items.ENDER_PEARL, 'E');
		context.succeed();
	}

	private static void craft(GameTestHelper context, Item result, String grid, Object... keys) {
		var stacks = new java.util.ArrayList<ItemStack>();
		for (char symbol : grid.toCharArray()) {
			ItemStack stack = ItemStack.EMPTY;
			for (int i = 0; i < keys.length; i += 2) {
				if (keys[i + 1].equals(symbol)) {
					stack = new ItemStack((Item) keys[i]);
				}
			}
			stacks.add(stack);
		}
		CraftingInput input = CraftingInput.of(3, 3, stacks);
		var recipe = context.getLevel().recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, context.getLevel());
		context.assertTrue(recipe.isPresent() && recipe.get().value().assemble(input).getItem() == result,
				net.minecraft.network.chat.Component.literal("No recipe for " + result));
	}

	private static void place(GameTestHelper context, ServerPlayer player, BlockPos relative) {
		BlockPos below = context.absolutePos(relative.below());
		ItemStack item = new ItemStack(TidesBlocks.TOTEM_SHRINE_ITEM);
		player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, item);
		item.useOn(new net.minecraft.world.item.context.UseOnContext(player, net.minecraft.world.InteractionHand.MAIN_HAND,
				new BlockHitResult(Vec3.atCenterOf(below).add(0, 0.5, 0), Direction.UP, below, false)));
	}

	private static void click(GameTestHelper context, ServerPlayer player, BlockPos pos, ItemStack held) {
		player.gameMode.useItemOn(player, context.getLevel(), held, net.minecraft.world.InteractionHand.MAIN_HAND,
				new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false));
	}

	private static int count(ServerPlayer player, Item item) {
		return player.getInventory().getNonEquipmentItems().stream().filter(s -> s.getItem() == item)
				.mapToInt(ItemStack::getCount).sum();
	}

	private static net.minecraft.world.inventory.CraftingMenu grid(GameTestHelper context, ServerPlayer player) {
		var menu = new net.minecraft.world.inventory.CraftingMenu(1, player.getInventory(),
				net.minecraft.world.inventory.ContainerLevelAccess.create(context.getLevel(), player.blockPosition()));
		Item[] recipe = {Items.GOLD_BLOCK, Items.GOLDEN_APPLE, Items.GOLD_BLOCK, Items.DRAGON_BREATH,
				Items.HEART_OF_THE_SEA, Items.DRAGON_BREATH, Items.GOLD_BLOCK, Items.GOLDEN_APPLE, Items.GOLD_BLOCK};
		for (int i = 0; i < recipe.length; i++) {
			menu.getSlot(1 + i).set(new ItemStack(recipe[i]));
		}
		return menu;
	}
}
