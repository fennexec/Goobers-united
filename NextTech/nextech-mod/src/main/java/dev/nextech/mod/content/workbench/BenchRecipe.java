package dev.nextech.mod.content.workbench;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.mod.api.machine.BuildPlan;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.PlacementInfo;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeBookCategories;
import net.minecraft.world.item.crafting.RecipeBookCategory;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Something the workbench makes, from data ({@code "type": "nextech:workbench"}, docs/WORKBENCH.md §3).
 *
 * @param needs    the materials of one piece of work
 * @param result   what comes of it
 * @param station  the upgrade it is made with, the id of a step of the workbench's build plan; "" for none
 * @param required whether it cannot be made without that upgrade; else it only goes faster with it
 * @param work     ticks of work
 * @param batch    how many are made at once with the upgrade; without it a quarter
 */
public record BenchRecipe(List<BuildPlan.Need> needs, ItemStack result, String station, boolean required, int work, int batch) implements Recipe<BenchRecipe.Input> {
	/** Nothing: the workbench looks at a whole inventory. */
	public record Input() implements RecipeInput {
		@Override
		public ItemStack getItem(int slot) {
			return ItemStack.EMPTY;
		}

		@Override
		public int size() {
			return 0;
		}
	}

	/**
	 * A recipe with its name.
	 *
	 * @param id     its name
	 * @param recipe the recipe
	 */
	public record Entry(ResourceLocation id, BenchRecipe recipe) {
		static final StreamCodec<RegistryFriendlyByteBuf, Entry> CODEC = StreamCodec.composite(ResourceLocation.STREAM_CODEC, Entry::id, STREAM_CODEC, Entry::recipe, Entry::new);
	}

	private static final StreamCodec<RegistryFriendlyByteBuf, BuildPlan.Need> NEED = StreamCodec.composite(Ingredient.CONTENTS_STREAM_CODEC, BuildPlan.Need::item,
			ByteBufCodecs.VAR_INT, BuildPlan.Need::count, BuildPlan.Need::new);
	private static final MapCodec<BenchRecipe> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			BuildPlan.Need.CODEC.listOf(1, 8).fieldOf("needs").forGetter(BenchRecipe::needs),
			ItemStack.STRICT_CODEC.fieldOf("result").forGetter(BenchRecipe::result),
			Codec.STRING.optionalFieldOf("station", "").forGetter(BenchRecipe::station),
			Codec.BOOL.optionalFieldOf("required", false).forGetter(BenchRecipe::required),
			Codec.intRange(1, 72_000).optionalFieldOf("work", 40).forGetter(BenchRecipe::work),
			Codec.intRange(1, 64).optionalFieldOf("batch", 8).forGetter(BenchRecipe::batch)
	).apply(i, BenchRecipe::new));
	static final StreamCodec<RegistryFriendlyByteBuf, BenchRecipe> STREAM_CODEC = StreamCodec.composite(
			NEED.apply(ByteBufCodecs.list(8)), BenchRecipe::needs,
			ItemStack.STREAM_CODEC, BenchRecipe::result,
			ByteBufCodecs.STRING_UTF8, BenchRecipe::station,
			ByteBufCodecs.BOOL, BenchRecipe::required,
			ByteBufCodecs.VAR_INT, BenchRecipe::work,
			ByteBufCodecs.VAR_INT, BenchRecipe::batch,
			BenchRecipe::new);

	/**
	 * How many are made in one go.
	 *
	 * @param equipped whether the workbench has the upgrade
	 * @param left     how many are to be made
	 * @return how many at once
	 */
	public int together(boolean equipped, int left) {
		return Math.min(left, station.isEmpty() || equipped ? batch : Math.max(1, batch / 4));
	}

	@Override
	public boolean matches(Input input, Level level) {
		return false;
	}

	@Override
	public ItemStack assemble(Input input, HolderLookup.Provider registries) {
		return result.copy();
	}

	/** Never shown in the recipe book, nor announced. */
	@Override
	public boolean isSpecial() {
		return true;
	}

	@Override
	public RecipeSerializer<BenchRecipe> getSerializer() {
		return WorkbenchContent.SERIALIZER;
	}

	@Override
	public RecipeType<BenchRecipe> getType() {
		return WorkbenchContent.RECIPES;
	}

	@Override
	public PlacementInfo placementInfo() {
		return PlacementInfo.NOT_PLACEABLE;
	}

	@Override
	public RecipeBookCategory recipeBookCategory() {
		return RecipeBookCategories.STONECUTTER;
	}

	/** Reads and writes it. */
	static final class Serializer implements RecipeSerializer<BenchRecipe> {
		@Override
		public MapCodec<BenchRecipe> codec() {
			return CODEC;
		}

		@Override
		@Deprecated // vanilla never calls it, but still asks for one
		public StreamCodec<RegistryFriendlyByteBuf, BenchRecipe> streamCodec() {
			return STREAM_CODEC;
		}
	}
}
