package dev.malady.food;

import dev.malady.Malady;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Consumables;

/** Malady's items. */
public final class MaladyItems {
	private static final ResourceKey<Item> CLEAN_WATER_KEY = ResourceKey.create(Registries.ITEM, Malady.id("clean_water_bottle"));
	/** Boiled water: a water bottle from a furnace, smoker or campfire. Never makes ill. */
	public static final Item CLEAN_WATER_BOTTLE = Registry.register(BuiltInRegistries.ITEM, CLEAN_WATER_KEY, new Item(new Item.Properties()
			.setId(CLEAN_WATER_KEY).stacksTo(16).component(DataComponents.CONSUMABLE, Consumables.DEFAULT_DRINK)
			.craftRemainder(Items.GLASS_BOTTLE).usingConvertsTo(Items.GLASS_BOTTLE)));

	private MaladyItems() {
	}

	public static void register() {
		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FOOD_AND_DRINKS).register(entries -> entries.accept(CLEAN_WATER_BOTTLE));
	}
}
