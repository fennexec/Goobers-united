package dev.nextech.mod.content.machine;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How a charging pad fills one kind of item. The pad knows no item: each registers its own (the laptop does so
 * in {@code NetworkContent}). Server thread only; nothing may load a chunk.
 */
public interface Charger {
	/** What an item holds, FE. */
	record Level(long stored, long capacity) {
	}

	/**
	 * Reads an item.
	 *
	 * @param level the pad's level
	 * @param stack the item, one of it
	 * @return its charge, or {@code null} if this one cannot be charged (then the pad does not take it)
	 */
	@Nullable Level read(ServerLevel level, ItemStack stack);

	/**
	 * Adds energy, at most what {@link #read} leaves room for.
	 *
	 * @param level the pad's level
	 * @param stack the item on the pad; changed in place
	 * @param fe    the energy
	 * @param owner who put it there, if a player did
	 */
	void charge(ServerLevel level, ItemStack stack, long fe, @Nullable UUID owner);

	/** The registered chargers. */
	Map<Item, Charger> ALL = new ConcurrentHashMap<>();

	/**
	 * Registers how an item is charged.
	 *
	 * @param item    the item
	 * @param charger how
	 */
	static void register(Item item, Charger charger) {
		if (ALL.putIfAbsent(item, charger) != null) {
			throw new IllegalStateException("already chargeable: " + item);
		}
	}

	/**
	 * Reads any item.
	 *
	 * @param level the level
	 * @param stack the item
	 * @return its charge, or {@code null} if it cannot be charged
	 */
	static @Nullable Level of(ServerLevel level, ItemStack stack) {
		Charger charger = ALL.get(stack.getItem());
		return charger == null || stack.isEmpty() ? null : charger.read(level, stack);
	}
}
