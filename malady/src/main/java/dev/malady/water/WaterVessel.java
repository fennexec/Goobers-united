package dev.malady.water;

import dev.malady.food.MaladyItems;
import dev.malady.food.Meals;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;

/** A waterskin, a canteen or a bucket of clean water: drunk from one drink at a time, and filled up at any water. */
public final class WaterVessel extends Item {
	private final int capacity;
	private final boolean scoops;

	/** @param scoops whether it can be filled at a lake; else it is only a bucket again when it is empty */
	public WaterVessel(Properties properties, int capacity, boolean scoops) {
		super(properties.stacksTo(1));
		this.capacity = capacity;
		this.scoops = scoops;
	}

	public int capacity() {
		return capacity;
	}

	private static int drinks(@Nullable Water water) {
		return water == null ? 0 : water.drinks();
	}

	/** The vessel with other water in it, or without. */
	private ItemStack with(ItemStack stack, int drinks, boolean clean) {
		if (drinks > 0) {
			stack.set(Water.COMPONENT, new Water(Math.min(drinks, capacity), clean));
			return stack;
		}
		stack.remove(Water.COMPONENT);
		return scoops ? stack : new ItemStack(Items.BUCKET);
	}

	/** What a player holds at something with water in it: a vessel with dirty water is emptied into it, any other one filled. */
	public interface Tank {
		int room();

		int clean();

		void pour(int drinks);

		void take(int drinks);
	}

	/** Tells what is wrong, or null if it worked. */
	@Nullable
	public static String at(Tank tank, ServerPlayer player, InteractionHand hand) {
		ItemStack stack = player.getItemInHand(hand);
		if (!(stack.getItem() instanceof WaterVessel vessel)) {
			return "malady.purifier.empty";
		}
		Water water = stack.get(Water.COMPONENT);
		boolean dirty = water != null && !water.clean();
		int amount = dirty ? Math.min(tank.room(), water.drinks()) : Math.min(vessel.capacity - drinks(water), tank.clean());
		if (amount <= 0) {
			return dirty ? "malady.purifier.full" : tank.clean() > 0 ? "malady.water.full" : "malady.purifier.empty";
		}
		if (dirty) {
			tank.pour(amount);
			player.setItemInHand(hand, vessel.with(stack, water.drinks() - amount, false));
		} else {
			tank.take(amount);
			player.setItemInHand(hand, vessel.with(stack, drinks(water) + amount, true));
		}
		return null;
	}

	// ------------------------------------------------------------------ in the hand

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		ItemStack stack = player.getItemInHand(hand);
		Water water = stack.get(Water.COMPONENT);
		BlockHitResult hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY);
		boolean atWater = scoops && hit.getType() == HitResult.Type.BLOCK && level.mayInteract(player, hit.getBlockPos()) && level.getFluidState(hit.getBlockPos()).is(FluidTags.WATER);
		// Clean water is not spoiled by mistake
		if (atWater && drinks(water) < capacity && (water == null || !water.clean() || player.isShiftKeyDown())) {
			level.playSound(player, player.getX(), player.getY(), player.getZ(), SoundEvents.BOTTLE_FILL, SoundSource.PLAYERS, 1, 0.8f);
			with(stack, capacity, false);
			return InteractionResult.SUCCESS;
		}
		if (water == null) {
			if (!level.isClientSide()) {
				player.displayClientMessage(Component.translatable("malady.water.empty"), true);
			}
			return InteractionResult.FAIL;
		}
		return super.use(level, player, hand);
	}

	@Override
	public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
		Water water = stack.get(Water.COMPONENT);
		if (water == null) {
			return stack;
		}
		super.finishUsingItem(stack.copy(), level, entity); // the sound, and all that listens
		if (entity instanceof ServerPlayer player) {
			Meals.drink(player, water.clean());
		}
		return entity.hasInfiniteMaterials() ? stack : with(stack, water.drinks() - 1, water.clean());
	}

	// ------------------------------------------------------------------ in the inventory: a right click with something on the cursor

	@Override
	public boolean overrideOtherStackedOnMe(ItemStack stack, ItemStack other, Slot slot, ClickAction action, Player player, SlotAccess cursor) {
		if (action != ClickAction.SECONDARY || other.isEmpty() || !slot.allowModification(player)) {
			return false;
		}
		Water water = stack.get(Water.COMPONENT);
		if (other.is(MaladyItems.WATER_FILTER)) {
			if (water != null && !water.clean()) {
				slot.set(with(stack, water.drinks(), true));
				cursor.set(WaterFilter.used(other, water.drinks()));
				player.playSound(SoundEvents.SAND_PLACE, 0.6f, 1.3f);
			}
			return true;
		}
		if (other.is(Items.GLASS_BOTTLE)) {
			if (water != null) {
				ItemStack bottle = water.clean() ? new ItemStack(MaladyItems.CLEAN_WATER_BOTTLE) : PotionContents.createItemStack(Items.POTION, Potions.WATER);
				slot.set(with(stack, water.drinks() - 1, water.clean()));
				swap(other, bottle, player, cursor);
				player.playSound(SoundEvents.BOTTLE_FILL, 0.8f, 1);
			}
			return true;
		}
		Water more = Water.of(other);
		if (more == null) {
			return false;
		}
		int amount = Math.min(more.drinks(), capacity - drinks(water));
		boolean spoils = water != null && water.clean() && !more.clean() || !scoops && !more.clean();
		if (amount <= 0 || spoils) {
			return true;
		}
		slot.set(with(stack, drinks(water) + amount, more.clean() && (water == null || water.clean())));
		if (other.getItem() instanceof WaterVessel from) {
			cursor.set(from.with(other, more.drinks() - amount, more.clean()));
		} else {
			swap(other, new ItemStack(other.is(Items.WATER_BUCKET) ? Items.BUCKET : Items.GLASS_BOTTLE), player, cursor);
		}
		player.playSound(SoundEvents.BOTTLE_EMPTY, 0.8f, 1);
		return true;
	}

	/** One of the things on the cursor becomes another. */
	private static void swap(ItemStack held, ItemStack now, Player player, SlotAccess cursor) {
		held.shrink(1);
		if (held.isEmpty()) {
			cursor.set(now);
		} else if (!player.getInventory().add(now)) {
			player.drop(now, false);
		}
	}

	// ------------------------------------------------------------------ how it looks

	@Override
	public boolean isBarVisible(ItemStack stack) {
		return stack.has(Water.COMPONENT);
	}

	@Override
	public int getBarWidth(ItemStack stack) {
		return Math.round(13f * drinks(stack.get(Water.COMPONENT)) / capacity);
	}

	@Override
	public int getBarColor(ItemStack stack) {
		Water water = stack.get(Water.COMPONENT);
		return water != null && water.clean() ? 0x4AA3F0 : 0x9A9A5A;
	}

	@Override
	public boolean allowComponentsUpdateAnimation(Player player, InteractionHand hand, ItemStack before, ItemStack after) {
		return false;
	}
}
