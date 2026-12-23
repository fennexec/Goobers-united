package dev.nextech.mod.api;

import dev.nextech.mod.NexTechLog;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The items a Charging Pad can fill. Register yours once, in your mod's initializer.
 * Another mod's code runs behind {@link #read} and {@link #charge}: what it throws is logged once and the item then counts
 * as one that cannot be charged.
 */
public final class ItemCharging {
	private static final Map<Item, ItemCharger> ALL = new ConcurrentHashMap<>();
	private static final Set<Item> FAILED = ConcurrentHashMap.newKeySet();

	private ItemCharging() {
	}

	/**
	 * Makes an item chargeable that keeps its energy in a data component.
	 *
	 * @param item     the item
	 * @param capacity the most it holds, FE
	 * @param energy   your component with its energy, FE; an item without it is empty
	 * @throws IllegalStateException if the item is registered already
	 */
	public static void register(Item item, long capacity, DataComponentType<Long> energy) {
		if (capacity <= 0) {
			throw new IllegalArgumentException("A capacity is more than 0 FE, not " + capacity);
		}
		Objects.requireNonNull(energy, "energy");
		register(item, new ItemCharger() {
			@Override
			public Charge read(ServerLevel level, ItemStack stack) {
				return new Charge(stack.getOrDefault(energy, 0L), capacity);
			}

			@Override
			public void charge(ServerLevel level, ItemStack stack, long fe, @Nullable UUID owner) {
				stack.set(energy, Math.min(capacity, stack.getOrDefault(energy, 0L) + fe));
			}
		});
	}

	/**
	 * Makes an item chargeable in your own way.
	 *
	 * @param item    the item
	 * @param charger how
	 * @throws IllegalStateException if the item is registered already
	 */
	public static void register(Item item, ItemCharger charger) {
		Objects.requireNonNull(charger, "charger");
		if (ALL.putIfAbsent(item, charger) != null) {
			throw new IllegalStateException("already chargeable: " + BuiltInRegistries.ITEM.getKey(item));
		}
	}

	/**
	 * Whether some of these items can be charged.
	 *
	 * @param stack the items
	 * @return whether a charger is registered for them
	 */
	public static boolean knows(ItemStack stack) {
		return ALL.containsKey(stack.getItem());
	}

	/**
	 * Reads any item.
	 *
	 * @param level the level
	 * @param stack the item
	 * @return its charge, within 0 and its capacity, or {@code null} if it cannot be charged
	 */
	public static ItemCharger.@Nullable Charge read(ServerLevel level, ItemStack stack) {
		ItemCharger charger = stack.isEmpty() ? null : ALL.get(stack.getItem());
		if (charger == null) {
			return null;
		}
		try {
			ItemCharger.Charge now = charger.read(level, stack);
			return now == null || now.capacity() <= 0 ? null
					: new ItemCharger.Charge(Math.clamp(now.stored(), 0, now.capacity()), now.capacity());
		} catch (RuntimeException | LinkageError e) {
			failed(stack, e);
			return null;
		}
	}

	/**
	 * Fills any item, by what it has room for.
	 *
	 * @param level the level
	 * @param stack one item; changed in place
	 * @param fe    the energy
	 * @param owner whose it is, if known
	 * @return the energy it took
	 */
	public static long charge(ServerLevel level, ItemStack stack, long fe, @Nullable UUID owner) {
		ItemCharger.Charge now = read(level, stack);
		long room = now == null ? 0 : Math.min(fe, now.capacity() - now.stored());
		if (room <= 0) {
			return 0;
		}
		try {
			ALL.get(stack.getItem()).charge(level, stack, room, owner);
			return room;
		} catch (RuntimeException | LinkageError e) {
			failed(stack, e);
			return 0;
		}
	}

	private static void failed(ItemStack stack, Throwable e) {
		if (FAILED.add(stack.getItem())) {
			NexTechLog.MAIN.error("Charging {} failed; it counts as not chargeable (logged once)", BuiltInRegistries.ITEM.getKey(stack.getItem()), e);
		}
	}
}
