package com.example.moodlamp;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** An item with energy. NexTech's Charging Pad fills it (see {@link MoodLamp#onInitialize}); the bar shows how full it is. */
public final class EnergyCellItem extends Item {
	/** Most energy, FE. */
	public static final long CAPACITY = 20_000;

	public EnergyCellItem(Properties properties) {
		super(properties);
	}

	/**
	 * Its energy.
	 *
	 * @param stack the cell
	 * @return FE
	 */
	public static long energy(ItemStack stack) {
		return Math.clamp(stack.getOrDefault(MoodLamp.ENERGY, 0L), 0, CAPACITY);
	}

	@Override
	public boolean isBarVisible(ItemStack stack) {
		return true;
	}

	@Override
	public int getBarWidth(ItemStack stack) {
		return Math.round(13f * energy(stack) / CAPACITY);
	}

	@Override
	public int getBarColor(ItemStack stack) {
		return 0x2FE0C0;
	}
}
