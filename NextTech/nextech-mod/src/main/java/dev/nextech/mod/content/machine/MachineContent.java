package dev.nextech.mod.content.machine;

import com.mojang.serialization.MapCodec;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.id.NamespacedId;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.RecipeType;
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
 * The machines (docs/POWER_SYSTEM.md §14.1): electric furnace, crusher and charging pad, and the dusts. They use only what
 * an addon has: the device types, capabilities and recipes registered here; nothing elsewhere names them.
 */
public final class MachineContent {
	private static final List<Item> ITEMS = new ArrayList<>();

	/** Electric furnace. */
	public static final DeviceType ELECTRIC_FURNACE_TYPE = type("electric_furnace");
	/** Crusher. */
	public static final DeviceType CRUSHER_TYPE = type("crusher");
	/** Charging pad. */
	public static final DeviceType CHARGING_PAD_TYPE = type("charging_pad");

	static final MapCodec<ProcessorBlock> FURNACE_CODEC = BlockBehaviour.simpleCodec(p -> new ProcessorBlock(ProcessorBlock.Kind.FURNACE, p));
	static final MapCodec<ProcessorBlock> CRUSHER_CODEC = BlockBehaviour.simpleCodec(p -> new ProcessorBlock(ProcessorBlock.Kind.CRUSHER, p));
	static final MapCodec<ChargingPadBlock> PAD_CODEC = BlockBehaviour.simpleCodec(ChargingPadBlock::new);

	/** Electric furnace. */
	public static final ProcessorBlock ELECTRIC_FURNACE = block("electric_furnace", p -> new ProcessorBlock(ProcessorBlock.Kind.FURNACE, p),
			base(MapColor.METAL).strength(2.0f, 6.0f).noOcclusion().lightLevel(s -> s.getValue(MachineBlock.ACTIVE) ? 9 : 0));
	/** Crusher. */
	public static final ProcessorBlock CRUSHER = block("crusher", p -> new ProcessorBlock(ProcessorBlock.Kind.CRUSHER, p),
			base(MapColor.METAL).strength(2.0f, 6.0f).noOcclusion());
	/** Charging pad. */
	public static final ChargingPadBlock CHARGING_PAD = block("charging_pad", ChargingPadBlock::new,
			base(MapColor.COLOR_GRAY).strength(1.0f, 6.0f).noOcclusion().lightLevel(s -> s.getValue(MachineBlock.ACTIVE) ? 5 : 0));

	/** Iron dust: smelts into an ingot. */
	public static final Item IRON_DUST = item("iron_dust");
	/** Gold dust. */
	public static final Item GOLD_DUST = item("gold_dust");
	/** Copper dust. */
	public static final Item COPPER_DUST = item("copper_dust");

	/** Host of the electric furnace. */
	public static final BlockEntityType<ElectricFurnaceBlockEntity> ELECTRIC_FURNACE_BLOCK_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
			id("electric_furnace"), FabricBlockEntityTypeBuilder.create(ElectricFurnaceBlockEntity::new, ELECTRIC_FURNACE).build());
	/** Host of the crusher. */
	public static final BlockEntityType<CrusherBlockEntity> CRUSHER_BLOCK_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
			id("crusher"), FabricBlockEntityTypeBuilder.create(CrusherBlockEntity::new, CRUSHER).build());
	/** Host of the charging pad. */
	public static final BlockEntityType<ChargingPadBlockEntity> CHARGING_PAD_BLOCK_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
			id("charging_pad"), FabricBlockEntityTypeBuilder.create(ChargingPadBlockEntity::new, CHARGING_PAD).build());

	/** The electric furnace's screen. */
	public static final MenuType<ProcessorMenu> ELECTRIC_FURNACE_MENU = Registry.register(BuiltInRegistries.MENU, id("electric_furnace"),
			new MenuType<>((i, inv) -> new ProcessorMenu(ProcessorBlock.Kind.FURNACE, i, inv), FeatureFlags.VANILLA_SET));
	/** The crusher's screen. */
	public static final MenuType<ProcessorMenu> CRUSHER_MENU = Registry.register(BuiltInRegistries.MENU, id("crusher"),
			new MenuType<>((i, inv) -> new ProcessorMenu(ProcessorBlock.Kind.CRUSHER, i, inv), FeatureFlags.VANILLA_SET));

	/** Recipe type {@code nextech:crushing}. */
	public static final RecipeType<CrushingRecipe> CRUSHING = Registry.register(BuiltInRegistries.RECIPE_TYPE, id("crushing"), new RecipeType<CrushingRecipe>() {
		@Override
		public String toString() {
			return "nextech:crushing";
		}
	});
	/** Its serializer. */
	public static final CrushingRecipe.Serializer CRUSHING_SERIALIZER = Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, id("crushing"),
			new CrushingRecipe.Serializer());

	private MachineContent() {
	}

	private static ResourceLocation id(String name) {
		return ResourceLocation.fromNamespaceAndPath("nextech", name);
	}

	private static DeviceType type(String name) {
		return DeviceType.builder(NamespacedId.of("nextech", name)).capability(NexTechCapabilities.ENERGY_CONSUMER).capability(NexTechCapabilities.MACHINE).build();
	}

	private static BlockBehaviour.Properties base(MapColor color) {
		return BlockBehaviour.Properties.of().mapColor(color).sound(SoundType.METAL).pushReaction(PushReaction.BLOCK);
	}

	private static <B extends Block> B block(String name, Function<BlockBehaviour.Properties, B> factory, BlockBehaviour.Properties properties) {
		ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id(name));
		ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id(name));
		B block = Registry.register(BuiltInRegistries.BLOCK, key, factory.apply(properties.setId(key)));
		ITEMS.add(Registry.register(BuiltInRegistries.ITEM, itemKey, new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix())));
		return block;
	}

	private static Item item(String name) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id(name));
		Item item = Registry.register(BuiltInRegistries.ITEM, key, new Item(new Item.Properties().setId(key)));
		ITEMS.add(item);
		return item;
	}

	/** @return the device types */
	public static List<DeviceType> deviceTypes() {
		return List.of(ELECTRIC_FURNACE_TYPE, CRUSHER_TYPE, CHARGING_PAD_TYPE);
	}

	/** Forces class initialisation (registration) and adds the items to the redstone creative tab. */
	public static void register() {
		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.REDSTONE_BLOCKS).register(entries -> ITEMS.forEach(entries::accept));
	}
}
