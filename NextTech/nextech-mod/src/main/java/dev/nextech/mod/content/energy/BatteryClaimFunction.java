package dev.nextech.mod.content.energy;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.LootItemFunction;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

/**
 * Loot function {@code nextech:battery_claim} (docs/BATTERY_BANKS.md §3.3): when a battery drops as an
 * item, its charge and mode go into a claim and the item gets the claim component. Runs only for
 * drops that happen; a removal without a drop never calls it.
 */
public final class BatteryClaimFunction implements LootItemFunction {
	/** The only instance (no parameters). */
	public static final BatteryClaimFunction INSTANCE = new BatteryClaimFunction();
	/** Its registered type. */
	public static final LootItemFunctionType<BatteryClaimFunction> TYPE = Registry.register(BuiltInRegistries.LOOT_FUNCTION_TYPE,
			ResourceLocation.fromNamespaceAndPath("nextech", "battery_claim"), new LootItemFunctionType<>(MapCodec.unit(INSTANCE)));

	private BatteryClaimFunction() {
	}

	@Override
	public LootItemFunctionType<BatteryClaimFunction> getType() {
		return TYPE;
	}

	@Override
	public ItemStack apply(ItemStack stack, LootContext context) {
		if (context.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof BatteryBlockEntity battery && stack.is(EnergyContent.BATTERY.asItem())) {
			battery.claimForDrop().ifPresent(claim -> stack.set(EnergyContent.BATTERY_CLAIM, claim));
		}
		return stack;
	}

	/** Forces class loading (registration) during mod initialization. */
	static void register() {
		// TYPE is registered by the static initializer
	}
}
