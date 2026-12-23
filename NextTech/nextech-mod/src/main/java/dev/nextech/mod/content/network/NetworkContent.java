package dev.nextech.mod.content.network;

import com.mojang.serialization.MapCodec;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Minecraft registrations of the network blocks (M5.5), the wireless access point (M5.4), the laptop and the server (M11). */
public final class NetworkContent {
	private static final List<Item> ITEMS = new ArrayList<>();

	static final MapCodec<NetworkBlock> ROUTER_CODEC = BlockBehaviour.simpleCodec(p -> new NetworkBlock(NetworkKind.ROUTER, p));
	static final MapCodec<NetworkBlock> SWITCH_CODEC = BlockBehaviour.simpleCodec(p -> new NetworkBlock(NetworkKind.SWITCH, p));
	static final MapCodec<NetworkBlock> ACCESS_POINT_CODEC = BlockBehaviour.simpleCodec(p -> new NetworkBlock(NetworkKind.ACCESS_POINT, p));
	static final MapCodec<TerminalBlock> TERMINAL_CODEC = BlockBehaviour.simpleCodec(TerminalBlock::new);
	static final MapCodec<LaptopBlock> LAPTOP_CODEC = BlockBehaviour.simpleCodec(LaptopBlock::new);
	static final MapCodec<ServerBlock> SERVER_CODEC = BlockBehaviour.simpleCodec(ServerBlock::new);

	/** Router. */
	public static final NetworkBlock ROUTER = block(NetworkKind.ROUTER.id(), p -> new NetworkBlock(NetworkKind.ROUTER, p), MapColor.COLOR_BLUE);
	/** Switch. */
	public static final NetworkBlock SWITCH = block(NetworkKind.SWITCH.id(), p -> new NetworkBlock(NetworkKind.SWITCH, p), MapColor.COLOR_GRAY);
	/** Wireless access point. */
	public static final NetworkBlock ACCESS_POINT = block(NetworkKind.ACCESS_POINT.id(), p -> new NetworkBlock(NetworkKind.ACCESS_POINT, p),
			MapColor.SNOW);
	/** Terminal. */
	public static final TerminalBlock TERMINAL = block(NetworkKind.TERMINAL.id(), TerminalBlock::new, MapColor.COLOR_BLACK);
	/** What a picked-up laptop's item carries. */
	public static final net.minecraft.core.component.DataComponentType<CarriedLaptop> CARRIED_LAPTOP = Registry.register(
			BuiltInRegistries.DATA_COMPONENT_TYPE, ResourceLocation.fromNamespaceAndPath("nextech", "carried_laptop"),
			net.minecraft.core.component.DataComponentType.<CarriedLaptop>builder().persistent(CarriedLaptop.CODEC).networkSynchronized(CarriedLaptop.STREAM_CODEC).build());
	/** On the item of a laptop in use in a hand, for everyone who sees its player. Set and removed by {@link HeldLaptops} only. */
	public static final net.minecraft.core.component.DataComponentType<net.minecraft.util.Unit> LAPTOP_OPEN = Registry.register(
			BuiltInRegistries.DATA_COMPONENT_TYPE, ResourceLocation.fromNamespaceAndPath("nextech", "laptop_open"),
			net.minecraft.core.component.DataComponentType.<net.minecraft.util.Unit>builder().persistent(net.minecraft.util.Unit.CODEC)
					.networkSynchronized(net.minecraft.util.Unit.STREAM_CODEC).build());
	/** Laptop. */
	public static final LaptopBlock LAPTOP = block(NetworkKind.LAPTOP.id(), LaptopBlock::new, MapColor.COLOR_GRAY);
	/** Server (M11). */
	public static final ServerBlock SERVER = block(NetworkKind.SERVER.id(), ServerBlock::new, MapColor.COLOR_BLACK);

	/** Block entity of the router, switch and access point. */
	public static final BlockEntityType<NetworkBlockEntity> NETWORK_BLOCK_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath("nextech", "network_device"),
			FabricBlockEntityTypeBuilder.create(NetworkBlockEntity::new, ROUTER, SWITCH, ACCESS_POINT).build());
	/** Block entity of the terminal. */
	public static final BlockEntityType<TerminalBlockEntity> TERMINAL_BLOCK_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath("nextech", "terminal"),
			FabricBlockEntityTypeBuilder.create(TerminalBlockEntity::new, TERMINAL).build());
	/** Block entity of the laptop. */
	public static final BlockEntityType<LaptopBlockEntity> LAPTOP_BLOCK_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath("nextech", "laptop"),
			FabricBlockEntityTypeBuilder.create(LaptopBlockEntity::new, LAPTOP).build());
	/** Block entity of the server (M11). */
	public static final BlockEntityType<ServerBlockEntity> SERVER_BLOCK_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath("nextech", "server"),
			FabricBlockEntityTypeBuilder.create(ServerBlockEntity::new, SERVER).build());

	private NetworkContent() {
	}

	static BlockEntityType<?> typeFor(BlockState state) {
		if (state.getBlock() instanceof LaptopBlock) {
			return LAPTOP_BLOCK_ENTITY;
		}
		if (state.getBlock() instanceof ServerBlock) {
			return SERVER_BLOCK_ENTITY;
		}
		return state.getBlock() instanceof TerminalBlock ? TERMINAL_BLOCK_ENTITY : NETWORK_BLOCK_ENTITY;
	}

	private static <B extends Block> B block(String name, Function<BlockBehaviour.Properties, B> factory, MapColor color) {
		ResourceLocation id = ResourceLocation.fromNamespaceAndPath("nextech", name);
		ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id);
		ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);
		BlockBehaviour.Properties properties = BlockBehaviour.Properties.of().mapColor(color).sound(SoundType.METAL)
				.strength(1.5f, 6.0f).pushReaction(PushReaction.BLOCK).setId(blockKey);
		if (name.equals("router") || name.equals("network_switch") || name.equals("access_point") || name.equals("terminal")) {
			properties = properties.noOcclusion(); // compact mounted units (H3), not full blocks
		}
		if (name.equals("terminal")) {
			properties = properties.lightLevel(state -> state.getValue(TerminalBlock.LIT) ? 7 : 0);
		}
		if (name.equals("server")) {
			properties = properties.strength(2.0f, 6.0f).lightLevel(state -> state.getValue(NetworkBlock.POWERED) ? 3 : 0);
		}
		if (name.equals("laptop")) {
			properties = properties.strength(1.0f, 6.0f).noOcclusion().lightLevel(state -> state.getValue(LaptopBlock.ON) ? 5 : 0);
		}
		B block = Registry.register(BuiltInRegistries.BLOCK, blockKey, factory.apply(properties));
		ITEMS.add(Registry.register(BuiltInRegistries.ITEM, itemKey,
				block instanceof LaptopBlock laptop ? new LaptopItem(laptop, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix())
						: new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix())));
		return block;
	}

	/** Forces class initialisation (registration) and adds the items to the redstone creative tab. */
	public static void register() {
		CarriedLaptopFunction.register();
		HeldLaptops.register();
		dev.nextech.mod.content.machine.Charger.register(LAPTOP.asItem(), new LaptopCharger());
		net.fabricmc.fabric.api.item.v1.ComponentTooltipAppenderRegistry.addLast(CARRIED_LAPTOP);
		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.REDSTONE_BLOCKS).register(entries -> ITEMS.forEach(entries::accept));
	}

	/** @return the network device kinds' M1 types */
	public static List<dev.nextech.api.device.DeviceType> deviceTypes() {
		List<dev.nextech.api.device.DeviceType> types = new ArrayList<>();
		for (NetworkKind kind : NetworkKind.values()) {
			types.add(kind.type());
		}
		return types;
	}
}
