package dev.malady.wear;

import net.fabricmc.api.ModInitializer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

/** As another mod would add clothes: nothing here but an item with a component and a texture. */
public final class TestClothes implements ModInitializer {
	public static final Item SHIRT = item("shirt", Wearable.in(WearSlots.UNDERWEAR).layer(Wearable.Layer.UNDER_CLOTHES));
	public static final Item RAINCOAT = item("raincoat", Wearable.in(WearSlots.OUTERWEAR).layer(Wearable.Layer.OVER_ARMOR));

	private static Item item(String name, Wearable wearable) {
		ResourceLocation id = ResourceLocation.fromNamespaceAndPath("malady-test", name);
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id);
		return Registry.register(BuiltInRegistries.ITEM, key, new Item(new Item.Properties().setId(key).stacksTo(1).component(Wearable.COMPONENT, wearable.texture(id))));
	}

	@Override
	public void onInitialize() {
	}
}
