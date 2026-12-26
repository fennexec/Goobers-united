package dev.nextech.mod.content.diesel;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.feature.Feature;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.mod.api.StoredFluid;
import dev.nextech.mod.api.machine.MachineKit;
import dev.nextech.mod.api.machine.MachineSize;
import dev.nextech.mod.content.kit.KitContent;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.material.Fluid;

import java.util.ArrayList;
import java.util.List;

/** Diesel, the generator that burns it, and the materials machines are built from (docs/MACHINE_KIT.md §5). */
public final class DieselContent {
	private static final List<Item> ITEMS = new ArrayList<>();

	/** Device type of the generator. */
	public static final DeviceType GENERATOR_TYPE = DeviceType.builder(NamespacedId.of("nextech", "diesel_generator"))
			.capability(NexTechCapabilities.ENERGY_PRODUCER).capability(NexTechCapabilities.MACHINE)
			.feature(Feature.level("fuel")).feature(Feature.state("engine", "running", "stopped")).build();

	/** What the generator burns: NexTech's diesel and that of other mods. */
	public static final TagKey<Fluid> FUEL = TagKey.create(Registries.FLUID, id("diesel_fuel"));
	/** Diesel. */
	public static final StoredFluid DIESEL = StoredFluid.register(id("diesel"), new StoredFluid.Settings(0xD9A92B).viscosity(1500));

	/** The diesel generator. */
	public static final MachineKit<DieselGeneratorBlockEntity> GENERATOR = MachineKit.register(id("diesel_generator"), GENERATOR_TYPE, new MachineSize(3, 2, 2), DieselGeneratorBlockEntity::new);

	static {
		ITEMS.add(KitContent.FRAME_ITEM);
		for (String part : List.of("iron_plate", "copper_plate", "iron_rod", "bolts", "copper_wire", "wire_coil", "engine_piston", "rubber_hose", "circuit_board", "solar_cell", "turbocharger", "heavy_coil")) {
			ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id(part));
			ITEMS.add(Registry.register(BuiltInRegistries.ITEM, key, new Item(new Item.Properties().setId(key))));
		}
		ITEMS.add(KitContent.PANEL);
		ITEMS.add(KitContent.VENTED_PANEL);
		ITEMS.add(DIESEL.getBucket());
	}

	private DieselContent() {
	}

	private static ResourceLocation id(String name) {
		return ResourceLocation.fromNamespaceAndPath("nextech", name);
	}

	/** @return its items, for the creative tab */
	public static List<Item> items() {
		return List.copyOf(ITEMS);
	}
}
