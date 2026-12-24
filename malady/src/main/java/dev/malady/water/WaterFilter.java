package dev.malady.water;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Charcoal, sand and gravel in a cloth: cleans water without fire, some drinks until it is clogged. It stays in the crafting grid. */
public final class WaterFilter extends Item {
	public static final int DRINKS = 12;

	public WaterFilter(Properties properties) {
		super(properties.durability(DRINKS));
	}

	/** The filter after some drinks, or nothing. */
	static ItemStack used(ItemStack filter, int drinks) {
		int damage = filter.getDamageValue() + drinks;
		if (damage >= filter.getMaxDamage()) {
			return ItemStack.EMPTY;
		}
		ItemStack left = filter.copy();
		left.setDamageValue(damage);
		return left;
	}

	@Override
	public ItemStack getRecipeRemainder(ItemStack stack) {
		return used(stack, 1);
	}
}
