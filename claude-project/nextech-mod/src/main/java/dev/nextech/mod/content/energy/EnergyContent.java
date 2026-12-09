package dev.nextech.mod.content.energy;

import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Minecraft registrations of NexTech's first energy content (M3): one generator, one battery,
 * two cable tiers, one consumer (electric lamp), one switch and one breaker.
 *
 * <p>Every block hosts a device whose type is in {@link EnergyDeviceTypes}; the energy world finds
 * them through their capabilities only. Pistons cannot move them ({@link PushReaction#BLOCK}),
 * because a moved host would get a new identity.
 */
public final class EnergyContent {
	private static final List<Item> ITEMS = new ArrayList<>();

	/** Copper cable (256 FE/t). */
	public static final CableBlock COPPER_CABLE = block(CableTier.COPPER.name(), p -> new CableBlock(CableTier.COPPER, p),
			base(MapColor.COLOR_ORANGE).strength(0.5f).noOcclusion());
	/** Reinforced cable (4096 FE/t). */
	public static final CableBlock REINFORCED_CABLE = block(CableTier.REINFORCED.name(), p -> new CableBlock(CableTier.REINFORCED, p),
			base(MapColor.COLOR_GRAY).strength(1.0f).noOcclusion());
	/** Generator. */
	public static final GeneratorBlock GENERATOR = block("generator", GeneratorBlock::new, base(MapColor.METAL).strength(2.0f, 6.0f));
	/** Battery. */
	public static final BatteryBlock BATTERY = block("battery", BatteryBlock::new, base(MapColor.COLOR_GREEN).strength(2.0f, 6.0f));
	/** Electric lamp (consumer). */
	public static final ElectricLampBlock ELECTRIC_LAMP = block("electric_lamp", ElectricLampBlock::new,
			base(MapColor.COLOR_YELLOW).strength(0.8f).sound(SoundType.GLASS)
					.lightLevel(state -> state.getValue(ElectricLampBlock.LIT) ? 15 : 0));
	/** Power switch. */
	public static final PowerSwitchBlock POWER_SWITCH = block("power_switch", PowerSwitchBlock::new, base(MapColor.COLOR_GRAY).strength(1.5f, 6.0f));
	/** Circuit breaker. */
	public static final CircuitBreakerBlock CIRCUIT_BREAKER = block("circuit_breaker", CircuitBreakerBlock::new,
			base(MapColor.COLOR_GRAY).strength(1.5f, 6.0f));

	/** Block entity type shared by all cable tiers. */
	public static final BlockEntityType<CableBlockEntity> CABLE_BLOCK_ENTITY = blockEntity("cable",
			FabricBlockEntityTypeBuilder.create(CableBlockEntity::new, COPPER_CABLE, REINFORCED_CABLE));
	/** Generator block entity type. */
	public static final BlockEntityType<GeneratorBlockEntity> GENERATOR_BLOCK_ENTITY = blockEntity("generator",
			FabricBlockEntityTypeBuilder.create(GeneratorBlockEntity::new, GENERATOR));
	/** Battery block entity type. */
	public static final BlockEntityType<BatteryBlockEntity> BATTERY_BLOCK_ENTITY = blockEntity("battery",
			FabricBlockEntityTypeBuilder.create(BatteryBlockEntity::new, BATTERY));
	/** Electric lamp block entity type. */
	public static final BlockEntityType<ElectricLampBlockEntity> ELECTRIC_LAMP_BLOCK_ENTITY = blockEntity("electric_lamp",
			FabricBlockEntityTypeBuilder.create(ElectricLampBlockEntity::new, ELECTRIC_LAMP));
	/** Power switch block entity type. */
	public static final BlockEntityType<PowerSwitchBlockEntity> POWER_SWITCH_BLOCK_ENTITY = blockEntity("power_switch",
			FabricBlockEntityTypeBuilder.create(PowerSwitchBlockEntity::new, POWER_SWITCH));
	/** Circuit breaker block entity type. */
	public static final BlockEntityType<CircuitBreakerBlockEntity> CIRCUIT_BREAKER_BLOCK_ENTITY = blockEntity("circuit_breaker",
			FabricBlockEntityTypeBuilder.create(CircuitBreakerBlockEntity::new, CIRCUIT_BREAKER));

	private EnergyContent() {
	}

	private static BlockBehaviour.Properties base(MapColor color) {
		return BlockBehaviour.Properties.of().mapColor(color).sound(SoundType.METAL).pushReaction(PushReaction.BLOCK);
	}

	private static <B extends Block> B block(String name, Function<BlockBehaviour.Properties, B> factory, BlockBehaviour.Properties properties) {
		ResourceLocation id = ResourceLocation.fromNamespaceAndPath("nextech", name);
		ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id);
		ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);
		B block = Registry.register(BuiltInRegistries.BLOCK, blockKey, factory.apply(properties.setId(blockKey)));
		ITEMS.add(Registry.register(BuiltInRegistries.ITEM, itemKey,
				new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix())));
		return block;
	}

	private static <T extends net.minecraft.world.level.block.entity.BlockEntity> BlockEntityType<T> blockEntity(String name,
			FabricBlockEntityTypeBuilder<T> builder) {
		return Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath("nextech", name), builder.build());
	}

	/** Forces class initialisation (registration) and adds the items to the redstone creative tab. */
	public static void register() {
		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.REDSTONE_BLOCKS).register(entries -> ITEMS.forEach(entries::accept));
	}
}
