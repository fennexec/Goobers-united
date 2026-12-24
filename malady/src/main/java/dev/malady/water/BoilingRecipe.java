package dev.malady.water;

import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.CampfireCookingRecipe;
import net.minecraft.world.item.crafting.CookingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;

/** A metal vessel on a campfire: the dirty water in it gets clean, and stays as much. */
public final class BoilingRecipe extends CampfireCookingRecipe {
	static final RecipeSerializer<CampfireCookingRecipe> SERIALIZER = new AbstractCookingRecipe.Serializer<>(BoilingRecipe::new, 900);

	private BoilingRecipe(String group, CookingBookCategory category, Ingredient ingredient, ItemStack result, float experience, int ticks) {
		super(group, category, ingredient, result, experience, ticks);
	}

	@Override
	public boolean matches(SingleRecipeInput input, Level level) {
		Water water = input.item().get(Water.COMPONENT);
		return super.matches(input, level) && water != null && !water.clean();
	}

	@Override
	public ItemStack assemble(SingleRecipeInput input, HolderLookup.Provider registries) {
		ItemStack boiled = input.item().copyWithCount(1);
		Water water = boiled.get(Water.COMPONENT);
		if (water != null) {
			boiled.set(Water.COMPONENT, new Water(water.drinks(), true));
		}
		return boiled;
	}

	@Override
	public RecipeSerializer<CampfireCookingRecipe> getSerializer() {
		return SERIALIZER;
	}
}
