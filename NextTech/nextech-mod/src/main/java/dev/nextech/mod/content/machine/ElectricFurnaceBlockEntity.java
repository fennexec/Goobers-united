package dev.nextech.mod.content.machine;

import dev.nextech.api.device.DeviceType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Host of the electric furnace: every smelting recipe, {@link #FE_PER_TICK} FE for each tick a furnace would take. */
public final class ElectricFurnaceBlockEntity extends ProcessorBlockEntity {
	/** Most energy taken, FE/t. */
	public static final long RATE = 96;
	/** Energy per tick of the recipe's furnace time: at full power it is twice as fast as a furnace. */
	public static final long FE_PER_TICK = RATE / 2;

	private final RecipeManager.CachedCheck<SingleRecipeInput, SmeltingRecipe> recipes = RecipeManager.createCheck(RecipeType.SMELTING);

	public ElectricFurnaceBlockEntity(BlockPos pos, BlockState state) {
		super(MachineContent.ELECTRIC_FURNACE_BLOCK_ENTITY, pos, state);
	}

	@Override
	public DeviceType deviceType() {
		return MachineContent.ELECTRIC_FURNACE_TYPE;
	}

	@Override
	public long rate() {
		return RATE;
	}

	@Override
	protected @Nullable Job recipe(ServerLevel level, ItemStack input) {
		SingleRecipeInput in = new SingleRecipeInput(input);
		return recipes.getRecipeFor(in, level).map(r -> new Job(r.value().assemble(in, level.registryAccess()),
				Math.max(1, r.value().cookingTime()) * FE_PER_TICK, r.value().experience())).filter(j -> !j.result().isEmpty()).orElse(null);
	}

	@Override
	protected String verb() {
		return "smelting";
	}
}
