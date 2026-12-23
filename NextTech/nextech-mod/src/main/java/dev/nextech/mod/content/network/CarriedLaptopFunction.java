package dev.nextech.mod.content.network;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.LootItemFunction;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

/** Loot function {@code nextech:carried_laptop}: the drop of a used laptop is that laptop ({@link LaptopBlockEntity#carry}). */
public final class CarriedLaptopFunction implements LootItemFunction {
	/** The only instance. */
	public static final CarriedLaptopFunction INSTANCE = new CarriedLaptopFunction();
	/** The type. */
	public static final LootItemFunctionType<CarriedLaptopFunction> TYPE = Registry.register(BuiltInRegistries.LOOT_FUNCTION_TYPE,
			ResourceLocation.fromNamespaceAndPath("nextech", "carried_laptop"), new LootItemFunctionType<>(MapCodec.unit(INSTANCE)));

	private CarriedLaptopFunction() {
	}

	@Override
	public LootItemFunctionType<CarriedLaptopFunction> getType() {
		return TYPE;
	}

	@Override
	public ItemStack apply(ItemStack stack, LootContext context) {
		if (stack.is(NetworkContent.LAPTOP.asItem()) && context.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof LaptopBlockEntity laptop) {
			laptop.carry().ifPresent(c -> stack.set(NetworkContent.CARRIED_LAPTOP, c));
		}
		return stack;
	}

	/** Forces class loading (registration) during mod initialization. */
	static void register() {
		// TYPE is registered by the static initializer
	}
}
