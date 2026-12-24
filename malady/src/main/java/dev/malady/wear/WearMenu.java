package dev.malady.wear;

import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The slots in the player's own inventory: in columns to the left of it. */
public final class WearMenu {
	/** Rows in a column, beside the inventory of survival and of creative. */
	public static final int ROWS = 8;
	public static final int CREATIVE_ROWS = 6;
	public static final int MARGIN = 7;
	/** Between the panel and the inventory. */
	public static final int GAP = 2;

	/** Set by the client while something else is where the slots are. */
	public static boolean covered;

	private static Set<WearSlot> shown;

	private WearMenu() {
	}

	/** Slots that are always there, and those that some item fits into. */
	private static Set<WearSlot> shown() {
		if (shown == null) {
			Set<WearSlot> found = new HashSet<>();
			WearSlots.REGISTRY.stream().filter(WearSlot::always).forEach(found::add);
			BuiltInRegistries.ITEM.forEach(item -> {
				Wearable wearable = item.components().get(Wearable.COMPONENT);
				if (wearable != null) {
					found.addAll(wearable.slots());
				}
			});
			shown = found;
		}
		return shown;
	}

	public static int count() {
		return shown().size();
	}

	public static int x(int index, int rows) {
		return -GAP - MARGIN - 17 - 18 * (index / rows);
	}

	public static int y(int index, int rows) {
		return MARGIN + 1 + 18 * (index % rows);
	}

	/** One for every slot there is, so that they have the same numbers everywhere. */
	public static List<Slot> slots(Player player) {
		List<WearSlot> all = WearSlots.REGISTRY.stream().toList();
		Items items = new Items(player, all);
		List<Slot> slots = new ArrayList<>();
		int index = 0;
		for (int i = 0; i < all.size(); i++) {
			boolean visible = shown().contains(all.get(i));
			slots.add(new Place(items, i, visible ? index : -1, player, all.get(i)));
			index += visible ? 1 : 0;
		}
		return slots;
	}

	/** A slot of the inventory for something to wear. */
	public static final class Place extends Slot {
		private final Player player;
		private final WearSlot slot;
		private final int index;

		private Place(Container items, int number, int index, Player player, WearSlot slot) {
			super(items, number, x(Math.max(index, 0), ROWS), y(Math.max(index, 0), ROWS));
			this.player = player;
			this.slot = slot;
			this.index = index;
		}

		public WearSlot slot() {
			return slot;
		}

		/** Its place among those that are shown, or -1. */
		public int index() {
			return index;
		}

		@Override
		public boolean isActive() {
			return index >= 0 && !covered;
		}

		@Override
		public boolean mayPlace(ItemStack stack) {
			return Wearing.fits(stack, slot);
		}

		@Override
		public boolean mayPickup(Player user) {
			return user.isCreative() || !net.minecraft.world.item.enchantment.EnchantmentHelper.has(getItem(),
					net.minecraft.world.item.enchantment.EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE);
		}

		@Override
		public int getMaxStackSize() {
			return 1;
		}

		@Override
		public void setByPlayer(ItemStack stack, ItemStack before) {
			if (!stack.isEmpty() && !ItemStack.isSameItem(stack, before)) {
				Wearing.sound(player, stack);
			}
			super.setByPlayer(stack, before);
		}

		@Override
		public ResourceLocation getNoItemIcon() {
			return slot.icon();
		}
	}

	/** On the server a view of what is worn. On a client only what the menu was told, as with every other slot. */
	private static final class Items implements Container {
		private final Player player;
		private final List<WearSlot> slots;
		private final NonNullList<ItemStack> stacks;
		private Worn seen = Worn.NOTHING;

		Items(Player player, List<WearSlot> slots) {
			this.player = player;
			this.slots = slots;
			this.stacks = NonNullList.withSize(slots.size(), ItemStack.EMPTY);
		}

		/** Menus change stacks as they like, so they get copies. */
		private NonNullList<ItemStack> stacks() {
			if (player instanceof ServerPlayer && Wearing.worn(player) != seen) {
				seen = Wearing.worn(player);
				for (int i = 0; i < slots.size(); i++) {
					stacks.set(i, seen.get(slots.get(i)).copy());
				}
			}
			return stacks;
		}

		@Override
		public void setChanged() {
			if (player instanceof ServerPlayer server) {
				List<ItemStack> now = List.copyOf(stacks()); // before the first change makes them old
				for (int i = 0; i < slots.size(); i++) {
					Wearing.set(server, slots.get(i), now.get(i));
				}
			}
		}

		@Override
		public int getContainerSize() {
			return stacks.size();
		}

		@Override
		public boolean isEmpty() {
			return stacks().stream().allMatch(ItemStack::isEmpty);
		}

		@Override
		public ItemStack getItem(int slot) {
			return stacks().get(slot);
		}

		@Override
		public ItemStack removeItem(int slot, int count) {
			ItemStack removed = ContainerHelper.removeItem(stacks(), slot, count);
			if (!removed.isEmpty()) {
				setChanged();
			}
			return removed;
		}

		@Override
		public ItemStack removeItemNoUpdate(int slot) {
			ItemStack removed = ContainerHelper.takeItem(stacks(), slot);
			setChanged();
			return removed;
		}

		@Override
		public void setItem(int slot, ItemStack stack) {
			stacks().set(slot, stack);
			setChanged();
		}

		@Override
		public int getMaxStackSize() {
			return 1;
		}

		@Override
		public boolean stillValid(Player user) {
			return user == player;
		}

		@Override
		public void clearContent() {
			stacks().clear();
			setChanged();
		}
	}
}
