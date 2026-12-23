package dev.nextech.mod.content.machine;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeBookCategories;
import net.minecraft.world.item.crafting.RecipeBookCategory;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleItemRecipe;

/**
 * A crusher recipe, from data ({@code "type": "nextech:crushing"}): one item of {@code ingredient} becomes {@code result} for
 * {@code energy} FE. Data packs and addons add their own files; nothing in the crusher names an item.
 */
public final class CrushingRecipe extends SingleItemRecipe {
	/** Energy of a recipe that names none, FE: ten seconds at full power. */
	public static final int DEFAULT_ENERGY = 12_800;

	private final int energy;

	public CrushingRecipe(String group, Ingredient ingredient, ItemStack result, int energy) {
		super(group, ingredient, result);
		this.energy = energy;
	}

	/** @return its cost, FE */
	public int energy() {
		return energy;
	}

	@Override
	public RecipeSerializer<CrushingRecipe> getSerializer() {
		return MachineContent.CRUSHING_SERIALIZER;
	}

	@Override
	public RecipeType<CrushingRecipe> getType() {
		return MachineContent.CRUSHING;
	}

	/** Never shown: it has no recipe book display. */
	@Override
	public RecipeBookCategory recipeBookCategory() {
		return RecipeBookCategories.STONECUTTER;
	}

	/** Reads and writes it. */
	static final class Serializer implements RecipeSerializer<CrushingRecipe> {
		private static final MapCodec<CrushingRecipe> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
				Codec.STRING.optionalFieldOf("group", "").forGetter(CrushingRecipe::group),
				Ingredient.CODEC.fieldOf("ingredient").forGetter(CrushingRecipe::input),
				ItemStack.STRICT_CODEC.fieldOf("result").forGetter(CrushingRecipe::result),
				Codec.intRange(1, 100_000_000).optionalFieldOf("energy", DEFAULT_ENERGY).forGetter(CrushingRecipe::energy)
		).apply(i, CrushingRecipe::new));
		private static final StreamCodec<RegistryFriendlyByteBuf, CrushingRecipe> STREAM_CODEC = StreamCodec.composite(
				ByteBufCodecs.STRING_UTF8, CrushingRecipe::group,
				Ingredient.CONTENTS_STREAM_CODEC, CrushingRecipe::input,
				ItemStack.STREAM_CODEC, CrushingRecipe::result,
				ByteBufCodecs.VAR_INT, CrushingRecipe::energy,
				CrushingRecipe::new);

		@Override
		public MapCodec<CrushingRecipe> codec() {
			return CODEC;
		}

		@Override
		@Deprecated // vanilla never calls it, but still asks for one
		public StreamCodec<RegistryFriendlyByteBuf, CrushingRecipe> streamCodec() {
			return STREAM_CODEC;
		}
	}
}
