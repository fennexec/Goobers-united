package dev.nextech.mod.content.machine;

import dev.nextech.api.device.DeviceType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Host of the crusher: the {@code nextech:crushing} recipes ({@link CrushingRecipe}). */
public final class CrusherBlockEntity extends ProcessorBlockEntity {
	/** Most energy taken, FE/t. */
	public static final long RATE = 64;

	private final RecipeManager.CachedCheck<SingleRecipeInput, CrushingRecipe> recipes = RecipeManager.createCheck(MachineContent.CRUSHING);
	/** Client only: how far its rollers have turned, and when they were last drawn. */
	private double turned;
	private double drawnAt;

	public CrusherBlockEntity(BlockPos pos, BlockState state) {
		super(MachineContent.CRUSHER_BLOCK_ENTITY, pos, state);
	}

	@Override
	public DeviceType deviceType() {
		return MachineContent.CRUSHER_TYPE;
	}

	@Override
	public long rate() {
		return RATE;
	}

	@Override
	protected @Nullable Job recipe(ServerLevel level, ItemStack input) {
		SingleRecipeInput in = new SingleRecipeInput(input);
		return recipes.getRecipeFor(in, level).map(r -> new Job(r.value().assemble(in, level.registryAccess()), r.value().energy(), 0)).orElse(null);
	}

	@Override
	protected String verb() {
		return "crushing";
	}

	/**
	 * Turns the rollers on for this frame (client).
	 *
	 * @param now the time, ticks
	 * @return their angle, degrees
	 */
	public float turn(double now) {
		double passed = Math.clamp(now - drawnAt, 0, 5);
		drawnAt = now;
		if (getBlockState().getValue(MachineBlock.ACTIVE)) {
			turned = (turned + passed * 9) % 360;
		}
		return (float) turned;
	}
}
