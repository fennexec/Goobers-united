package dev.malady.enchanting;

import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * What one of the enchanting table's three offers costs instead of levels.
 *
 * @param lapis    from the table's slot
 * @param amethyst from the player's inventory
 * @param diamonds from the player's inventory
 * @param ticks    how long the table works
 */
public record EnchantingCost(int lapis, int amethyst, int diamonds, int ticks) {
	private static final EnchantingCost[] OFFERS = {
			new EnchantingCost(3, 0, 0, 200),
			new EnchantingCost(6, 2, 0, 400),
			new EnchantingCost(12, 4, 1, 800),
	};

	/** The cost of an offer, 0 to 2. */
	public static EnchantingCost of(int offer) {
		return OFFERS[offer];
	}

	/** Whether a player can pay, with this much lapis in the table. */
	public boolean canPay(Player player, int lapisInTable) {
		return player.hasInfiniteMaterials() || lapisInTable >= lapis && has(player, Items.AMETHYST_SHARD, amethyst) && has(player, Items.DIAMOND, diamonds);
	}

	/** Takes everything but the lapis. */
	public void takeFromInventory(Player player) {
		take(player, Items.AMETHYST_SHARD, amethyst);
		take(player, Items.DIAMOND, diamonds);
	}

	/** Whether a player carries this many of an item. */
	public static boolean has(Player player, Item item, int count) {
		return count <= 0 || player.getInventory().countItem(item) >= count;
	}

	/** Takes items from a player, except in creative mode. */
	public static void take(Player player, Item item, int count) {
		if (count > 0 && !player.hasInfiniteMaterials()) { // 0 would mean "only count" to Minecraft
			ContainerHelper.clearOrCountMatchingItems(player.getInventory(), stack -> stack.is(item), count, false);
			player.getInventory().setChanged();
		}
	}
}
