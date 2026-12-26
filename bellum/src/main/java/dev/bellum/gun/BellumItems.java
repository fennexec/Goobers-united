package dev.bellum.gun;

import dev.bellum.Bellum;
import dev.bellum.bench.Benches;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;
import java.util.function.Function;

public final class BellumItems {
	public static final int CORVUS_ROUNDS = 12;

	public static final DataComponentType<GunState> GUN = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, Bellum.id("gun"),
			DataComponentType.<GunState>builder().persistent(GunState.CODEC).networkSynchronized(GunState.STREAM_CODEC).build());
	public static final DataComponentType<Magazine> MAGAZINE_CONTENTS = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, Bellum.id("magazine"),
			DataComponentType.<Magazine>builder().persistent(Magazine.CODEC).networkSynchronized(Magazine.STREAM_CODEC).build());

	public static final GunItem CORVUS = item("corvus", properties -> new GunItem("corvus", properties.stacksTo(1).component(GUN, GunState.EMPTY)));
	public static final MagazineItem CORVUS_MAGAZINE = item("corvus_magazine", properties -> new MagazineItem(CORVUS_ROUNDS, properties.stacksTo(1).component(MAGAZINE_CONTENTS, Magazine.empty(CORVUS_ROUNDS))));
	public static final CartridgeItem CARTRIDGE_9MM = item("cartridge_9mm", properties -> new CartridgeItem(Cartridge.FMJ_9MM, properties));
	public static final CartridgeItem CARTRIDGE_9MM_HOLLOW = item("cartridge_9mm_hollow", properties -> new CartridgeItem(Cartridge.HOLLOW_9MM, properties));
	public static final Item CASE_9MM = item("case_9mm", Item::new);

	private BellumItems() {
	}

	private static <T extends Item> T item(String path, Function<Item.Properties, T> make) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Bellum.id(path));
		return Registry.register(BuiltInRegistries.ITEM, key, make.apply(new Item.Properties().setId(key)));
	}

	public static CartridgeItem cartridge(Cartridge cartridge) {
		return switch (cartridge) {
			case FMJ_9MM -> CARTRIDGE_9MM;
			case HOLLOW_9MM -> CARTRIDGE_9MM_HOLLOW;
		};
	}

	public static ItemStack magazine(Magazine contents) {
		ItemStack stack = new ItemStack(CORVUS_MAGAZINE);
		stack.set(MAGAZINE_CONTENTS, contents);
		return stack;
	}

	public static ItemStack loaded(Cartridge cartridge) {
		ItemStack stack = new ItemStack(CORVUS);
		stack.set(GUN, new GunState(Optional.of(cartridge), Optional.of(Magazine.full(CORVUS_ROUNDS, cartridge)), false, false));
		return stack;
	}

	public static void register() {
		Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, Bellum.id("bellum"), FabricItemGroup.builder().title(Component.translatable("itemGroup.bellum")).icon(() -> new ItemStack(CORVUS))
				.displayItems((parameters, output) -> {
					output.accept(Benches.ITEM);
					output.accept(CORVUS);
					output.accept(loaded(Cartridge.FMJ_9MM));
					output.accept(CORVUS_MAGAZINE);
					output.accept(magazine(Magazine.full(CORVUS_ROUNDS, Cartridge.FMJ_9MM)));
					output.accept(magazine(Magazine.full(CORVUS_ROUNDS, Cartridge.HOLLOW_9MM)));
					output.accept(CARTRIDGE_9MM);
					output.accept(CARTRIDGE_9MM_HOLLOW);
					output.accept(CASE_9MM);
				}).build());
	}
}
