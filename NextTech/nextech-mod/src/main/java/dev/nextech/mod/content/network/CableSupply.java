package dev.nextech.mod.content.network;

import dev.nextech.core.network.cable.CableLayer;
import dev.nextech.mod.cable.CableTypes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** The cable items a player carries: which layer each lays, and using them up. A creative player needs none. */
public final class CableSupply {
	private CableSupply() {
	}

	/**
	 * The layer a cable item stands for.
	 *
	 * @param stack an item stack
	 * @return the layer, or {@code null} if the item is not a cable
	 */
	public static CableLayer layerOf(ItemStack stack) {
		for (CableLayer layer : CableLayer.values()) {
			Item item = CableTypes.item(layer);
			if (item != null && stack.is(item)) {
				return layer;
			}
		}
		return null;
	}

	/**
	 * Whether a player can pay for cells.
	 *
	 * @param player the player
	 * @param layer  the layer
	 * @param cells  how many
	 * @return whether they have that many items (always in creative mode)
	 */
	public static boolean has(Player player, CableLayer layer, int cells) {
		return player.getAbilities().instabuild || held(player, layer) >= cells;
	}

	/**
	 * Counts a player's cables.
	 *
	 * @param player the player
	 * @param layer  the layer
	 * @return the items in the inventory, off hand included
	 */
	public static int held(Player player, CableLayer layer) {
		return player.getInventory().countItem(CableTypes.item(layer));
	}

	/**
	 * Uses up cables: the off hand first, then the inventory. Nothing in creative mode.
	 *
	 * @param player the player
	 * @param layer  the layer
	 * @param cells  how many
	 */
	public static void take(Player player, CableLayer layer, int cells) {
		if (player.getAbilities().instabuild) {
			return;
		}
		Item item = CableTypes.item(layer);
		int left = cells;
		if (player.getOffhandItem().is(item)) {
			left -= shrink(player.getOffhandItem(), left);
		}
		Inventory inventory = player.getInventory();
		for (int i = 0; i < inventory.getContainerSize() && left > 0; i++) {
			if (inventory.getItem(i).is(item)) {
				left -= shrink(inventory.getItem(i), left);
			}
		}
	}

	private static int shrink(ItemStack stack, int most) {
		int n = Math.min(stack.getCount(), most);
		stack.shrink(n);
		return n;
	}

	/**
	 * Gives a removed cable back (not in creative mode).
	 *
	 * @param player the player
	 * @param layer  the layer
	 */
	public static void giveBack(Player player, CableLayer layer) {
		Item item = CableTypes.item(layer); // none if its mod is not installed
		if (!player.getAbilities().instabuild && item != null) {
			player.getInventory().placeItemBackInInventory(new ItemStack(item));
		}
	}
}
