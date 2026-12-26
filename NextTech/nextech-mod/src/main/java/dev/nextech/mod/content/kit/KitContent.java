package dev.nextech.mod.content.kit;

import dev.nextech.mod.api.machine.BuildIdea;
import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.api.machine.MachinePanelItem;
import net.fabricmc.fabric.api.event.registry.DynamicRegistries;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.item.InventoryStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

import java.util.function.Consumer;

/** What all machines of the kit share (docs/MACHINE_KIT.md). */
public final class KitContent {
	/** A tick of a machine on the client. Set by the client entrypoint. */
	public static Consumer<MachineKitBlockEntity> clientTick = machine -> {
	};
	/** A machine looks different now: its cells are to be drawn anew. Set by the client entrypoint. */
	public static Consumer<MachineKitBlockEntity> clientLook = machine -> {
	};

	/** Opens the menu of what can be built at a frame. Set by the client entrypoint. */
	public static Consumer<net.minecraft.core.BlockPos> clientMenu = frame -> {
	};

	private static final ResourceKey<Block> SPACE_KEY = ResourceKey.create(Registries.BLOCK, id("machine_space"));
	/** Every cell of a machine but its control block. */
	public static final MachineSpaceBlock SPACE = Registry.register(BuiltInRegistries.BLOCK, SPACE_KEY, new MachineSpaceBlock(BlockBehaviour.Properties.of().setId(SPACE_KEY)
			.mapColor(MapColor.METAL).sound(SoundType.METAL).strength(2.5f, 6).noOcclusion().noLootTable().pushReaction(PushReaction.BLOCK)
			.isRedstoneConductor((s, l, p) -> false).isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p) -> false).isValidSpawn((s, l, p, e) -> false)));
	private static final ResourceKey<Block> FRAME_KEY = ResourceKey.create(Registries.BLOCK, id("machine_frame"));
	/** What larger machines are built in. */
	public static final MachineFrameBlock FRAME = Registry.register(BuiltInRegistries.BLOCK, FRAME_KEY, new MachineFrameBlock(BlockBehaviour.Properties.of().setId(FRAME_KEY)
			.mapColor(MapColor.METAL).sound(SoundType.METAL).strength(1.5f, 6).noOcclusion()
			.isRedstoneConductor((s, l, p) -> false).isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p) -> false).isValidSpawn((s, l, p, e) -> false)));
	private static final ResourceKey<Item> FRAME_ITEM_KEY = ResourceKey.create(Registries.ITEM, id("machine_frame"));
	/** Its item. */
	public static final Item FRAME_ITEM = Registry.register(BuiltInRegistries.ITEM, FRAME_ITEM_KEY,
			new BlockItem(FRAME, new Item.Properties().setId(FRAME_ITEM_KEY).useBlockDescriptionPrefix()));
	/** A plain panel to cover a machine with. */
	public static final Item PANEL = panel("machine_panel");
	/** A panel with slots for air. */
	public static final Item VENTED_PANEL = panel("vented_panel");
	/** The screen of every machine. */
	public static final MenuType<MachineKitMenu> MENU = Registry.register(BuiltInRegistries.MENU, id("machine_kit"),
			new ExtendedScreenHandlerType<>(MachineKitMenu::new, MachineKitMenu.Opening.CODEC));

	private KitContent() {
	}

	private static ResourceLocation id(String name) {
		return ResourceLocation.fromNamespaceAndPath("nextech", name);
	}

	private static Item panel(String name) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id(name));
		return Registry.register(BuiltInRegistries.ITEM, key, new MachinePanelItem(id("machine_part/" + name), new Item.Properties().setId(key)));
	}

	/** Registers what is not a block or an item. */
	public static void register() {
		DynamicRegistries.registerSynced(BuildPlan.KEY, BuildPlan.CODEC);
		DynamicRegistries.registerSynced(BuildIdea.KEY, BuildIdea.CODEC);
		BuildingSite.register();
		Assembly.register();
		PayloadTypeRegistry.playS2C().register(MachineKitMenu.Payload.TYPE, MachineKitMenu.Payload.CODEC);
		FluidStorage.SIDED.registerForBlocks((level, pos, state, entity, side) -> {
			MachineKitBlockEntity machine = MachineSpaceBlock.machine(level, pos, state);
			return machine == null ? null : machine.pipes(MachineSpaceBlock.cell(state), side);
		}, SPACE);
		ItemStorage.SIDED.registerForBlocks((level, pos, state, entity, side) -> {
			MachineKitBlockEntity machine = MachineSpaceBlock.machine(level, pos, state);
			return machine == null || machine.getContainerSize() == 0 ? null : InventoryStorage.of(machine, side);
		}, SPACE);
	}
}
