package dev.bellum.bench;

import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.function.Predicate;

/** What someone has to carry before a gun is begun. It is laid on the bench all at once, so that no work stops halfway for want of an ingot. */
public record Material(Predicate<ItemStack> fits, Item shown, int many) {
	public static final List<Material> CORVUS = List.of(new Material(stack -> stack.is(Items.IRON_INGOT), Items.IRON_INGOT, 8), new Material(stack -> stack.is(Items.IRON_NUGGET), Items.IRON_NUGGET, 6),
			new Material(stack -> stack.is(ItemTags.PLANKS), Items.SPRUCE_PLANKS, 2));

	public int carried(Player player) {
		int many = 0;
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (fits.test(stack)) {
				many += stack.getCount();
			}
		}
		return many;
	}

	public static boolean all(Player player) {
		return player.hasInfiniteMaterials() || CORVUS.stream().allMatch(material -> material.carried(player) >= material.many);
	}

	/** Takes all from a player and says what it was. */
	static List<ItemStack> take(Player player) {
		if (player.hasInfiniteMaterials()) {
			return List.of();
		}
		List<ItemStack> taken = new java.util.ArrayList<>();
		for (Material material : CORVUS) {
			int left = material.many;
			for (int i = 0; i < player.getInventory().getContainerSize() && left > 0; i++) {
				if (material.fits.test(player.getInventory().getItem(i))) {
					ItemStack some = player.getInventory().removeItem(i, left);
					left -= some.getCount();
					taken.add(some);
				}
			}
		}
		return taken;
	}
}
