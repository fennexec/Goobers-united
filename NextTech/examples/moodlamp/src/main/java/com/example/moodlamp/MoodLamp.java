package com.example.moodlamp;

import com.mojang.serialization.Codec;
import dev.nextech.mod.api.HiddenCableItem;
import dev.nextech.mod.api.ItemCharging;
import dev.nextech.mod.api.NexTechTab;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.function.Function;

/** Registers the blocks and items, as in any Fabric mod. The "main" entrypoint in fabric.mod.json. */
public final class MoodLamp implements ModInitializer {
	/** The mod's id. */
	public static final String ID = "moodlamp";

	/** Energy in an energy cell, FE. */
	public static final DataComponentType<Long> ENERGY = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, id("energy"),
			DataComponentType.<Long>builder().persistent(Codec.LONG).networkSynchronized(ByteBufCodecs.VAR_LONG).build());

	public static final Block LAMP = Registry.register(BuiltInRegistries.BLOCK, id("mood_lamp"), new LampBlock(BlockBehaviour.Properties.of()
			.setId(ResourceKey.create(Registries.BLOCK, id("mood_lamp"))).strength(2).sound(SoundType.METAL).requiresCorrectToolForDrops()
			.lightLevel(state -> state.getValue(LampBlock.LIT) ? 15 : 0)));
	public static final BlockEntityType<LampBlockEntity> LAMP_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("mood_lamp"),
			FabricBlockEntityTypeBuilder.create(LampBlockEntity::new, LAMP).build());

	public static final Item LAMP_ITEM = item("mood_lamp", p -> new BlockItem(LAMP, p.useBlockDescriptionPrefix()));
	/** The item of a cable kind has the kind's id. */
	public static final Item GOLD_CABLE = item("gold_cable", p -> new HiddenCableItem(MoodLampPlugin.GOLD_CABLE, p));
	public static final Item ENERGY_CELL = item("energy_cell", p -> new EnergyCellItem(p.stacksTo(1)));

	@Override
	public void onInitialize() {
		ItemCharging.register(ENERGY_CELL, EnergyCellItem.CAPACITY, ENERGY);
		ItemGroupEvents.modifyEntriesEvent(NexTechTab.KEY).register(entries -> {
			entries.accept(LAMP_ITEM);
			entries.accept(GOLD_CABLE);
			entries.accept(ENERGY_CELL);
		});
	}

	static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath(ID, path);
	}

	private static Item item(String name, Function<Item.Properties, Item> factory) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id(name));
		return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(new Item.Properties().setId(key)));
	}
}
