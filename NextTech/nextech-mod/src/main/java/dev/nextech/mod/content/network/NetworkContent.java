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

/** Minecraft registrations of the network blocks (M5.5) and the wireless access point (M5.4). */
public final class NetworkContent {
	private static final List<Item> ITEMS = new ArrayList<>();

	static final MapCodec<NetworkBlock> ROUTER_CODEC = BlockBehaviour.simpleCodec(p -> new NetworkBlock(NetworkKind.ROUTER, p));
	static final MapCodec<NetworkBlock> SWITCH_CODEC = BlockBehaviour.simpleCodec(p -> new NetworkBlock(NetworkKind.SWITCH, p));
	static final MapCodec<NetworkBlock> ACCESS_POINT_CODEC = BlockBehaviour.simpleCodec(p -> new NetworkBlock(NetworkKind.ACCESS_POINT, p));
	static final MapCodec<TerminalBlock> TERMINAL_CODEC = BlockBehaviour.simpleCodec(TerminalBlock::new);

	/** Router. */
	public static final NetworkBlock ROUTER = block(NetworkKind.ROUTER.id(), p -> new NetworkBlock(NetworkKind.ROUTER, p), MapColor.COLOR_BLUE);
	/** Switch. */
	public static final NetworkBlock SWITCH = block(NetworkKind.SWITCH.id(), p -> new NetworkBlock(NetworkKind.SWITCH, p), MapColor.COLOR_GRAY);
	/** Wireless access point. */
	public static final NetworkBlock ACCESS_POINT = block(NetworkKind.ACCESS_POINT.id(), p -> new NetworkBlock(NetworkKind.ACCESS_POINT, p),
			MapColor.SNOW);
	/** Terminal. */
	public static final TerminalBlock TERMINAL = block(NetworkKind.TERMINAL.id(), TerminalBlock::new, MapColor.COLOR_BLACK);

	/** Block entity of the router, switch and access point. */
	public static final BlockEntityType<NetworkBlockEntity> NETWORK_BLOCK_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath("nextech", "network_device"),
			FabricBlockEntityTypeBuilder.create(NetworkBlockEntity::new, ROUTER, SWITCH, ACCESS_POINT).build());
	/** Block entity of the terminal. */
	public static final BlockEntityType<TerminalBlockEntity> TERMINAL_BLOCK_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath("nextech", "terminal"),
			FabricBlockEntityTypeBuilder.create(TerminalBlockEntity::new, TERMINAL).build());

	private NetworkContent() {
	}

	static BlockEntityType<?> typeFor(BlockState state) {
		return state.getBlock() instanceof TerminalBlock ? TERMINAL_BLOCK_ENTITY : NETWORK_BLOCK_ENTITY;
	}

	private static <B extends Block> B block(String name, Function<BlockBehaviour.Properties, B> factory, MapColor color) {
		ResourceLocation id = ResourceLocation.fromNamespaceAndPath("nextech", name);
		ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id);
		ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);
		BlockBehaviour.Properties properties = BlockBehaviour.Properties.of().mapColor(color).sound(SoundType.METAL)
				.strength(1.5f, 6.0f).pushReaction(PushReaction.BLOCK).setId(blockKey);
		if (name.equals("terminal")) {
			properties = properties.lightLevel(state -> state.getValue(TerminalBlock.LIT) ? 7 : 0);
		}
		B block = Registry.register(BuiltInRegistries.BLOCK, blockKey, factory.apply(properties));
		ITEMS.add(Registry.register(BuiltInRegistries.ITEM, itemKey,
				new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix())));
		return block;
	}

	/** Forces class initialisation (registration) and adds the items to the redstone creative tab. */
	public static void register() {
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
