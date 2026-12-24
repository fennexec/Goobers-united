package dev.malady.food;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.malady.Malady;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/**
 * What some foods or drinks give a body, in % of each stat. From {@code data/<namespace>/malady/nutrition/*.json}, so data packs and other mods can add theirs.
 *
 * @param risk the chance of food poisoning, 0 to 1
 */
public record Nutrition(HolderSet<Item> items, float energy, float water, float protein, float vitamins, float carbohydrates, float risk) {
	public static final ResourceKey<Registry<Nutrition>> REGISTRY = ResourceKey.createRegistryKey(Malady.id("nutrition"));

	public static final Codec<Nutrition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			RegistryCodecs.homogeneousList(Registries.ITEM).fieldOf("items").forGetter(Nutrition::items),
			Codec.FLOAT.optionalFieldOf("energy", 0f).forGetter(Nutrition::energy),
			Codec.FLOAT.optionalFieldOf("water", 0f).forGetter(Nutrition::water),
			Codec.FLOAT.optionalFieldOf("protein", 0f).forGetter(Nutrition::protein),
			Codec.FLOAT.optionalFieldOf("vitamins", 0f).forGetter(Nutrition::vitamins),
			Codec.FLOAT.optionalFieldOf("carbohydrates", 0f).forGetter(Nutrition::carbohydrates),
			Codec.floatRange(0, 1).optionalFieldOf("risk", 0f).forGetter(Nutrition::risk)
	).apply(instance, Nutrition::new));

	/** What an item gives. A food nobody described gives energy after its vanilla value. */
	public static Optional<Nutrition> of(ItemStack stack, HolderLookup.Provider registries) {
		Optional<Nutrition> described = registries.lookup(REGISTRY).flatMap(lookup ->
				lookup.listElements().map(holder -> holder.value()).filter(nutrition -> stack.is(nutrition.items())).findFirst());
		if (described.isPresent()) {
			return described;
		}
		FoodProperties food = stack.get(DataComponents.FOOD);
		return food == null ? Optional.empty()
				: Optional.of(new Nutrition(HolderSet.direct(stack.getItemHolder()), food.nutrition() * 3.5f, 0, 3, 3, 3, 0));
	}
}
