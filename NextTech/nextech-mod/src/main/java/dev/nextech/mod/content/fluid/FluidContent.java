package dev.nextech.mod.content.fluid;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.feature.Feature;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.mod.api.StoredFluid;
import dev.nextech.mod.content.fluid.FluidMachineBlock.Kind;
import dev.nextech.mod.content.machine.MachineBlock;
import dev.nextech.mod.fluid.FluidWorld;
import dev.nextech.mod.fluid.PipeChunk;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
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
import java.util.function.BiFunction;
import java.util.function.Function;

/** Pipes, tanks, pumps, the machines that work with fluids, and the first fluids (docs/FLUID_SYSTEM.md). */
public final class FluidContent {
	private static final List<Item> ITEMS = new ArrayList<>();

	/** Tank. */
	public static final DeviceType TANK_TYPE = DeviceType.builder(NamespacedId.of("nextech", "tank")).capability(NexTechCapabilities.FEATURES)
			.feature(Feature.level("fill")).build();
	/** Pump. */
	public static final DeviceType PUMP_TYPE = machine("pump");
	/** Melter. */
	public static final DeviceType MELTER_TYPE = machine("melter");
	/** Mixer. */
	public static final DeviceType MIXER_TYPE = machine("mixer");
	/** Bottler. */
	public static final DeviceType BOTTLER_TYPE = machine("bottler");

	/** What a tank item holds. */
	public static final DataComponentType<FluidContents> CONTENTS = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, id("fluid_contents"),
			DataComponentType.<FluidContents>builder().persistent(FluidContents.CODEC).networkSynchronized(FluidContents.STREAM_CODEC).build());

	/** Glass pipe: shows what is in it. */
	public static final PipeBlock GLASS_PIPE = block("glass_pipe", p -> new PipeBlock(false, p), BlockItem::new, base(MapColor.METAL).strength(0.5f, 6.0f).sound(SoundType.COPPER).noOcclusion().forceSolidOn());
	/** Metal pipe: the same, closed. */
	public static final PipeBlock METAL_PIPE = block("metal_pipe", p -> new PipeBlock(true, p), BlockItem::new, base(MapColor.METAL).strength(1.0f, 6.0f).sound(SoundType.METAL).noOcclusion().forceSolidOn());
	/** Tank. */
	public static final TankBlock TANK = block("tank", TankBlock::new, TankItem::new, base(MapColor.METAL).strength(1.5f, 6.0f).sound(SoundType.COPPER).noOcclusion()
			.isValidSpawn((s, l, p, e) -> false).isRedstoneConductor((s, l, p) -> false).isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p) -> false));
	/** Pump. */
	public static final PumpBlock PUMP = block("pump", PumpBlock::new, BlockItem::new, base(MapColor.METAL).strength(2.0f, 6.0f).noOcclusion());
	/** Melter. */
	public static final FluidMachineBlock MELTER = block("melter", p -> new FluidMachineBlock(Kind.MELTER, p), BlockItem::new,
			base(MapColor.METAL).strength(2.0f, 6.0f).noOcclusion().lightLevel(s -> s.getValue(MachineBlock.ACTIVE) ? 9 : 0));
	/** Mixer. */
	public static final FluidMachineBlock MIXER = block("mixer", p -> new FluidMachineBlock(Kind.MIXER, p), BlockItem::new, base(MapColor.METAL).strength(2.0f, 6.0f).noOcclusion());
	/** Bottler. */
	public static final FluidMachineBlock BOTTLER = block("bottler", p -> new FluidMachineBlock(Kind.BOTTLER, p), BlockItem::new, base(MapColor.METAL).strength(2.0f, 6.0f).noOcclusion());

	/** Slime, melted: an example of an item turned into a fluid. */
	public static final StoredFluid LIQUID_SLIME = fluid("liquid_slime", new StoredFluid.Settings(0x74C05C).viscosity(3000));
	/** Liquid slime mixed with lava: magma cream, melted. */
	public static final StoredFluid MAGMA_CREAM = fluid("magma_cream", new StoredFluid.Settings(0xC98A26).viscosity(4000).temperature(900).light(10));

	/** Host of the tank. */
	public static final BlockEntityType<TankBlockEntity> TANK_BLOCK_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("tank"),
			FabricBlockEntityTypeBuilder.create(TankBlockEntity::new, TANK).build());
	/** Host of the pump. */
	public static final BlockEntityType<PumpBlockEntity> PUMP_BLOCK_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("pump"),
			FabricBlockEntityTypeBuilder.create(PumpBlockEntity::new, PUMP).build());
	/** Host of melter, mixer and bottler. */
	public static final BlockEntityType<FluidMachineBlockEntity> FLUID_MACHINE_BLOCK_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("fluid_machine"),
			FabricBlockEntityTypeBuilder.create(FluidMachineBlockEntity::new, MELTER, MIXER, BOTTLER).build());

	/** The melter's screen. */
	public static final MenuType<FluidMachineMenu> MELTER_MENU = menu("melter", Kind.MELTER);
	/** The mixer's screen. */
	public static final MenuType<FluidMachineMenu> MIXER_MENU = menu("mixer", Kind.MIXER);
	/** The bottler's screen. */
	public static final MenuType<FluidMachineMenu> BOTTLER_MENU = menu("bottler", Kind.BOTTLER);

	/** Recipe type {@code nextech:melting}. */
	public static final RecipeType<FluidRecipe> MELTING = recipes("melting");
	/** Recipe type {@code nextech:mixing}. */
	public static final RecipeType<FluidRecipe> MIXING = recipes("mixing");
	/** Recipe type {@code nextech:bottling}. */
	public static final RecipeType<FluidRecipe> BOTTLING = recipes("bottling");
	static final FluidRecipe.Serializer MELTING_SERIALIZER = serializer("melting", Kind.MELTER);
	static final FluidRecipe.Serializer MIXING_SERIALIZER = serializer("mixing", Kind.MIXER);
	static final FluidRecipe.Serializer BOTTLING_SERIALIZER = serializer("bottling", Kind.BOTTLER);

	private FluidContent() {
	}

	private static ResourceLocation id(String name) {
		return ResourceLocation.fromNamespaceAndPath("nextech", name);
	}

	private static DeviceType machine(String name) {
		return DeviceType.builder(NamespacedId.of("nextech", name)).capability(NexTechCapabilities.ENERGY_CONSUMER).capability(NexTechCapabilities.MACHINE).build();
	}

	private static BlockBehaviour.Properties base(MapColor color) {
		return BlockBehaviour.Properties.of().mapColor(color).sound(SoundType.METAL).pushReaction(PushReaction.BLOCK);
	}

	private static <B extends Block> B block(String name, Function<BlockBehaviour.Properties, B> factory, BiFunction<Block, Item.Properties, Item> item,
			BlockBehaviour.Properties properties) {
		ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id(name));
		ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id(name));
		B block = Registry.register(BuiltInRegistries.BLOCK, key, factory.apply(properties.setId(key)));
		ITEMS.add(Registry.register(BuiltInRegistries.ITEM, itemKey, item.apply(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix())));
		return block;
	}

	private static StoredFluid fluid(String name, StoredFluid.Settings settings) {
		StoredFluid fluid = StoredFluid.register(id(name), settings);
		ITEMS.add(fluid.getBucket());
		return fluid;
	}

	private static MenuType<FluidMachineMenu> menu(String name, Kind kind) {
		return Registry.register(BuiltInRegistries.MENU, id(name), new MenuType<>((i, inventory) -> new FluidMachineMenu(kind, i, inventory), FeatureFlags.VANILLA_SET));
	}

	private static RecipeType<FluidRecipe> recipes(String name) {
		return Registry.register(BuiltInRegistries.RECIPE_TYPE, id(name), new RecipeType<FluidRecipe>() {
			@Override
			public String toString() {
				return "nextech:" + name;
			}
		});
	}

	private static FluidRecipe.Serializer serializer(String name, Kind kind) {
		return Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, id(name), new FluidRecipe.Serializer(kind));
	}

	/** @return the device types */
	public static List<DeviceType> deviceTypes() {
		return List.of(TANK_TYPE, PUMP_TYPE, MELTER_TYPE, MIXER_TYPE, BOTTLER_TYPE);
	}

	/** @return its items, for the creative tab */
	public static List<Item> items() {
		return List.copyOf(ITEMS);
	}

	/** Registers what is not a block or an item. */
	public static void register() {
		PipeChunk.register();
		PipeBlock.registerHook();
		FluidWorld.registerStorage();
		FluidStorage.SIDED.registerForBlockEntity((tank, side) -> tank.storage(), TANK_BLOCK_ENTITY);
		FluidStorage.SIDED.registerForBlockEntity(PumpBlockEntity::storage, PUMP_BLOCK_ENTITY);
		FluidStorage.SIDED.registerForBlockEntity(FluidMachineBlockEntity::storage, FLUID_MACHINE_BLOCK_ENTITY);
	}
}
