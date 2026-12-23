package dev.nextech.mod.api;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * How a Charging Pad fills one kind of item. Most items need none: see
 * {@link ItemCharging#register(net.minecraft.world.item.Item, long, net.minecraft.core.component.DataComponentType)}.
 * Server thread only; must not load chunks.
 */
public interface ItemCharger {
	/**
	 * What an item holds.
	 *
	 * @param stored   its energy, FE
	 * @param capacity the most it holds, FE
	 */
	record Charge(long stored, long capacity) {
	}

	/**
	 * Reads an item. Called every tick while it lies on a pad, so it must be cheap.
	 *
	 * @param level the pad's level
	 * @param stack one item; not changed
	 * @return its charge, or {@code null} if this one cannot be charged (then the pad does not take it)
	 */
	@Nullable Charge read(ServerLevel level, ItemStack stack);

	/**
	 * Adds energy.
	 *
	 * @param level the pad's level
	 * @param stack the item on the pad; changed in place
	 * @param fe    the energy, more than 0 and at most what {@link #read} leaves room for
	 * @param owner who put it there, if a player did
	 */
	void charge(ServerLevel level, ItemStack stack, long fe, @Nullable UUID owner);
}
