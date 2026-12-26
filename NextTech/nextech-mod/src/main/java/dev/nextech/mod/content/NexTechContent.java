package dev.nextech.mod.content;

import dev.nextech.mod.content.diagnostic.DiagnosticDeviceBlock;
import dev.nextech.mod.content.diagnostic.DiagnosticDeviceBlockEntity;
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
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

/** Minecraft registrations for NexTech's blocks, items and block entity types. */
public final class NexTechContent {
	private static final ResourceLocation DIAGNOSTIC_ID = ResourceLocation.fromNamespaceAndPath("nextech", "diagnostic_device");
	private static final ResourceKey<net.minecraft.world.level.block.Block> DIAGNOSTIC_BLOCK_KEY = ResourceKey.create(Registries.BLOCK, DIAGNOSTIC_ID);
	private static final ResourceKey<Item> DIAGNOSTIC_ITEM_KEY = ResourceKey.create(Registries.ITEM, DIAGNOSTIC_ID);

	/** Whether the development-only diagnostic device exists: in a development environment, never in a player's game. */
	public static final boolean DIAGNOSTICS = net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment();

	/** Development-only diagnostic device block; null without {@link #DIAGNOSTICS}. */
	public static final DiagnosticDeviceBlock DIAGNOSTIC_DEVICE = !DIAGNOSTICS ? null : Registry.register(BuiltInRegistries.BLOCK, DIAGNOSTIC_BLOCK_KEY,
			new DiagnosticDeviceBlock(BlockBehaviour.Properties.of()
					.setId(DIAGNOSTIC_BLOCK_KEY)
					.mapColor(MapColor.COLOR_GRAY)
					.strength(1.5f, 6.0f)
					.sound(SoundType.METAL)
					.pushReaction(PushReaction.BLOCK)));

	/** Item form of the diagnostic device; null without {@link #DIAGNOSTICS}. */
	public static final Item DIAGNOSTIC_DEVICE_ITEM = !DIAGNOSTICS ? null : Registry.register(BuiltInRegistries.ITEM, DIAGNOSTIC_ITEM_KEY,
			new BlockItem(DIAGNOSTIC_DEVICE, new Item.Properties().setId(DIAGNOSTIC_ITEM_KEY).useBlockDescriptionPrefix()));

	/** Block entity type of the diagnostic device; null without {@link #DIAGNOSTICS}. */
	public static final BlockEntityType<DiagnosticDeviceBlockEntity> DIAGNOSTIC_DEVICE_BLOCK_ENTITY = !DIAGNOSTICS ? null : Registry.register(
			BuiltInRegistries.BLOCK_ENTITY_TYPE, DIAGNOSTIC_ID,
			FabricBlockEntityTypeBuilder.create(DiagnosticDeviceBlockEntity::new, DIAGNOSTIC_DEVICE).build());

	private static final ResourceKey<Item> NETWORK_CABLE_KEY = ResourceKey.create(Registries.ITEM,
			ResourceLocation.fromNamespaceAndPath("nextech", "network_cable"));

	/** Hidden network cable (M5.3): lays cable cells inside blocks. */
	public static final Item NETWORK_CABLE = Registry.register(BuiltInRegistries.ITEM, NETWORK_CABLE_KEY,
			new dev.nextech.mod.content.network.NetworkCableItem(new Item.Properties().setId(NETWORK_CABLE_KEY)));

	private static final ResourceKey<Item> NETWORK_ANALYZER_KEY = ResourceKey.create(Registries.ITEM,
			ResourceLocation.fromNamespaceAndPath("nextech", "network_analyzer"));

	/** Network analyzer: read-only cable and port inspection for players. */
	public static final Item NETWORK_ANALYZER = Registry.register(BuiltInRegistries.ITEM, NETWORK_ANALYZER_KEY,
			new dev.nextech.mod.content.network.NetworkAnalyzerItem(new Item.Properties().setId(NETWORK_ANALYZER_KEY).stacksTo(1)));

	/**
	 * The cable tool's selected layer (H2): a {@link dev.nextech.core.network.cable.CableLayer#key()} name.
	 * Read and changed on the server only; a value this build does not know is kept and treated as
	 * network (docs/NETWORK_SYSTEM.md §17.13). Stored as {@link dev.nextech.mod.content.network.CableLayerSetting}.
	 */
	public static final DataComponentType<String> CABLE_LAYER = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
			ResourceLocation.fromNamespaceAndPath("nextech", "cable_layer"),
			DataComponentType.<String>builder()
					.persistent(dev.nextech.mod.content.network.CableLayerSetting.CODEC)
					.networkSynchronized(ByteBufCodecs.STRING_UTF8).build());

	private static final ResourceKey<Item> CABLE_TOOL_KEY = ResourceKey.create(Registries.ITEM,
			ResourceLocation.fromNamespaceAndPath("nextech", "cable_tool"));

	/** Cable tool (H2): lays and removes hidden cables of a selected layer from the main hand. */
	public static final Item CABLE_TOOL = Registry.register(BuiltInRegistries.ITEM, CABLE_TOOL_KEY,
			new dev.nextech.mod.content.network.CableToolItem(new Item.Properties().setId(CABLE_TOOL_KEY).stacksTo(1)));

	private NexTechContent() {
	}

	/** Forces class initialisation (registration) and adds the items to the creative tab. */
	public static void register() {
		// Development-only block: listed in the operator utilities tab only.
		if (DIAGNOSTICS) {
			ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.OP_BLOCKS).register(entries -> entries.accept(DIAGNOSTIC_DEVICE_ITEM));
		}
		dev.nextech.mod.content.energy.EnergyContent.register();
		dev.nextech.mod.content.machine.MachineContent.register();
		dev.nextech.mod.content.fluid.FluidContent.register();
		dev.nextech.mod.content.kit.KitContent.register();
		dev.nextech.mod.content.workbench.WorkbenchContent.register();
		dev.nextech.mod.cable.CableAttachment.register();
		dev.nextech.mod.content.network.NetworkContent.register();
		Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, dev.nextech.mod.api.NexTechTab.KEY, net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup.builder()
				.title(net.minecraft.network.chat.Component.translatable("itemGroup.nextech.main"))
				.icon(() -> new net.minecraft.world.item.ItemStack(dev.nextech.mod.content.network.NetworkContent.LAPTOP))
				.displayItems((parameters, entries) -> {
					dev.nextech.mod.content.energy.EnergyContent.items().forEach(entries::accept);
					dev.nextech.mod.content.machine.MachineContent.items().forEach(entries::accept);
					dev.nextech.mod.content.fluid.FluidContent.items().forEach(entries::accept);
					dev.nextech.mod.content.diesel.DieselContent.items().forEach(entries::accept);
					dev.nextech.mod.content.network.NetworkContent.items().forEach(entries::accept);
					entries.accept(NETWORK_CABLE);
					entries.accept(NETWORK_ANALYZER);
					entries.accept(CABLE_TOOL);
				}).build());
		dev.nextech.mod.content.network.CableToolItem.registerHooks();
	}
}
