package dev.nextech.oil;

import dev.nextech.mod.api.NexTechTab;
import dev.nextech.mod.api.StoredFluid;
import dev.nextech.mod.api.machine.MachineKit;
import dev.nextech.mod.api.machine.MachineSize;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

import java.util.ArrayList;
import java.util.List;

/** NexTech: Oil. Fields under the world, what finds them and what empties them (docs/OIL_DESIGN.md). */
public final class NexTechOil implements ModInitializer {
	/** The mod's id. */
	public static final String ID = "nextech_oil";

	private static final ResourceLocation DIESEL = ResourceLocation.fromNamespaceAndPath("nextech", "diesel");

	/** Crude oil: as it comes out of the ground. */
	public static final StoredFluid CRUDE_OIL = StoredFluid.register(id("crude_oil"), new StoredFluid.Settings(0x2A1D12).viscosity(3000));
	/** Petrol: from the refinery. For the vehicles to come. */
	public static final StoredFluid PETROL = StoredFluid.register(id("petrol"), new StoredFluid.Settings(0xD8604E));
	/** Bitumen: what is left in the refinery. Asphalt is made of it. */
	public static final StoredFluid BITUMEN = StoredFluid.register(id("bitumen"), new StoredFluid.Settings(0x17151A).viscosity(6000));
	/** Dimensions with oil in the ground. */
	public static final TagKey<DimensionType> HAS_OIL = TagKey.create(Registries.DIMENSION_TYPE, id("has_oil"));
	/** What a seep may take the place of. */
	public static final TagKey<Block> SEEP_REPLACEABLE = TagKey.create(Registries.BLOCK, id("seep_replaceable"));

	/** The pumpjack. */
	public static final MachineKit<PumpjackBlockEntity> PUMPJACK = MachineKit.register(id("pumpjack"), OilPlugin.PUMPJACK, new MachineSize(5, 4, 1), PumpjackBlockEntity::new);
	/** The refinery. */
	public static final MachineKit<RefineryBlockEntity> REFINERY = MachineKit.register(id("refinery"), OilPlugin.REFINERY, new MachineSize(4, 5, 2), RefineryBlockEntity::new);
	/** The surveyor. */
	public static final MachineKit<OilSurveyorBlockEntity> SURVEYOR = MachineKit.register(id("oil_surveyor"), OilPlugin.SURVEYOR, MachineSize.ONE, OilSurveyorBlockEntity::new);

	/** A puddle of oil on the surface. */
	public static final Block SEEP = Registry.register(BuiltInRegistries.BLOCK, id("oil_seep"), new OilSeepBlock(BlockBehaviour.Properties.of()
			.setId(ResourceKey.create(Registries.BLOCK, id("oil_seep"))).mapColor(MapColor.COLOR_BLACK).strength(0.8f).sound(SoundType.HONEY_BLOCK)
			.speedFactor(0.4f).jumpFactor(0.7f).friction(0.8f).pushReaction(PushReaction.NORMAL)));

	/** A road: whoever walks on it is a little faster. */
	public static final Block ASPHALT = Registry.register(BuiltInRegistries.BLOCK, id("asphalt"), new Block(BlockBehaviour.Properties.of()
			.setId(ResourceKey.create(Registries.BLOCK, id("asphalt"))).mapColor(MapColor.COLOR_BLACK).strength(1.8f, 6).requiresCorrectToolForDrops().sound(SoundType.STONE).speedFactor(1.1f)));

	private static final List<Item> ITEMS = new ArrayList<>();

	static {
		ITEMS.add(SURVEYOR.item());
		for (String part : List.of("heavy_burner")) {
			ITEMS.add(item(part, new Item.Properties().stacksTo(16)));
		}
		for (StoredFluid fluid : List.of(CRUDE_OIL, PETROL, BITUMEN)) {
			ITEMS.add(fluid.getBucket());
		}
		ITEMS.add(item("bitumen_lump", new Item.Properties()));
		ITEMS.add(blockItem("asphalt", ASPHALT));
		ITEMS.add(blockItem("oil_seep", SEEP));
	}

	private static Item blockItem(String name, Block block) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id(name));
		return Registry.register(BuiltInRegistries.ITEM, key, new BlockItem(block, new Item.Properties().setId(key).useBlockDescriptionPrefix()));
	}

	/** @return NexTech's diesel */
	static Fluid diesel() {
		return BuiltInRegistries.FLUID.getValue(DIESEL);
	}

	private static Item item(String name, Item.Properties properties) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id(name));
		return Registry.register(BuiltInRegistries.ITEM, key, new Item(properties.setId(key)));
	}

	/**
	 * An id of this mod.
	 *
	 * @param name the name
	 * @return the id
	 */
	public static ResourceLocation id(String name) {
		return ResourceLocation.fromNamespaceAndPath(ID, name);
	}

	@Override
	public void onInitialize() {
		Registry.register(BuiltInRegistries.FEATURE, id("oil_seep"), new OilSeepFeature(NoneFeatureConfiguration.CODEC));
		// before plants grow, so that none stands in the oil
		BiomeModifications.addFeature(BiomeSelectors.foundInOverworld(), GenerationStep.Decoration.LOCAL_MODIFICATIONS, ResourceKey.create(Registries.PLACED_FEATURE, id("oil_seep")));
		ItemGroupEvents.modifyEntriesEvent(NexTechTab.KEY).register(entries -> ITEMS.forEach(entries::accept));
		CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> OilCommand.register(dispatcher));
	}
}
