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
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

import java.util.ArrayList;
import java.util.List;

/** NexTech: Oil. Fields under the world, what finds them and what empties them (docs/OIL_DESIGN.md). */
public final class NexTechOil implements ModInitializer {
	/** The mod's id. */
	public static final String ID = "nextech_oil";

	/** Crude oil: as it comes out of the ground. */
	public static final StoredFluid CRUDE_OIL = StoredFluid.register(id("crude_oil"), new StoredFluid.Settings(0x2A1D12).viscosity(3000));
	/** Dimensions with oil in the ground. */
	public static final TagKey<DimensionType> HAS_OIL = TagKey.create(Registries.DIMENSION_TYPE, id("has_oil"));
	/** What a seep may take the place of. */
	public static final TagKey<Block> SEEP_REPLACEABLE = TagKey.create(Registries.BLOCK, id("seep_replaceable"));

	/** The pumpjack. */
	public static final MachineKit<PumpjackBlockEntity> PUMPJACK = MachineKit.register(id("pumpjack"), OilPlugin.PUMPJACK, new MachineSize(5, 4, 1), PumpjackBlockEntity::new);
	/** The surveyor. */
	public static final MachineKit<OilSurveyorBlockEntity> SURVEYOR = MachineKit.register(id("oil_surveyor"), OilPlugin.SURVEYOR, MachineSize.ONE, OilSurveyorBlockEntity::new);

	/** A puddle of oil on the surface. */
	public static final Block SEEP = Registry.register(BuiltInRegistries.BLOCK, id("oil_seep"), new OilSeepBlock(BlockBehaviour.Properties.of()
			.setId(ResourceKey.create(Registries.BLOCK, id("oil_seep"))).mapColor(MapColor.COLOR_BLACK).strength(0.8f).sound(SoundType.HONEY_BLOCK)
			.speedFactor(0.4f).jumpFactor(0.7f).friction(0.8f).pushReaction(PushReaction.NORMAL)));

	private static final List<Item> ITEMS = new ArrayList<>();

	static {
		ITEMS.add(SURVEYOR.item());
		for (String part : List.of("wellhead", "pump_gearbox", "electric_motor", "heavy_electric_motor", "support_tower", "walking_beam", "connecting_rods", "pump_rod")) {
			ITEMS.add(item(part, new Item.Properties().stacksTo(16)));
		}
		ITEMS.add(CRUDE_OIL.getBucket());
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id("oil_seep"));
		ITEMS.add(Registry.register(BuiltInRegistries.ITEM, key, new BlockItem(SEEP, new Item.Properties().setId(key).useBlockDescriptionPrefix())));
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
