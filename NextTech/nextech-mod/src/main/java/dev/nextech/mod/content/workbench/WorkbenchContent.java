package dev.nextech.mod.content.workbench;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.mod.api.machine.MachineKit;
import dev.nextech.mod.api.machine.MachineSize;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.crafting.RecipeType;

/** The workbench, on which the parts of machines are made (docs/WORKBENCH.md). */
public final class WorkbenchContent {
	/** Its device type. */
	public static final DeviceType TYPE = DeviceType.builder(NamespacedId.of("nextech", "workbench"))
			.capability(NexTechCapabilities.ENERGY_CONSUMER).capability(NexTechCapabilities.MACHINE).build();
	/** The workbench: two blocks wide, with what stands on it two high. */
	public static final MachineKit<WorkbenchBlockEntity> WORKBENCH = MachineKit.register(id("workbench"), TYPE, new MachineSize(2, 2, 1), WorkbenchBlockEntity::new);
	/** Recipe type {@code nextech:workbench}. */
	public static final RecipeType<BenchRecipe> RECIPES = Registry.register(BuiltInRegistries.RECIPE_TYPE, id("workbench"), new RecipeType<BenchRecipe>() {
		@Override
		public String toString() {
			return "nextech:workbench";
		}
	});
	/** Its serializer. */
	public static final BenchRecipe.Serializer SERIALIZER = Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, id("workbench"), new BenchRecipe.Serializer());
	/** Its screen. */
	public static final MenuType<WorkbenchMenu> MENU = Registry.register(BuiltInRegistries.MENU, id("workbench"),
			new ExtendedScreenHandlerType<>(WorkbenchMenu::new, WorkbenchMenu.Opening.CODEC));

	private WorkbenchContent() {
	}

	private static ResourceLocation id(String name) {
		return ResourceLocation.fromNamespaceAndPath("nextech", name);
	}

	/** Registers all of it. */
	public static void register() {
		PayloadTypeRegistry.playS2C().register(WorkbenchMenu.Payload.TYPE, WorkbenchMenu.Payload.CODEC);
	}
}
