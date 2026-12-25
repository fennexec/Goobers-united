package dev.nextech.mod.content.fluid;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.mod.fluid.FluidData;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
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
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

import java.util.List;
import java.util.Optional;

/**
 * A recipe of the melter, mixer or bottler, from data (docs/FLUID_SYSTEM.md §7). Data packs and addons add their own files;
 * nothing in the machines names an item or a fluid. Which parts a recipe has depends on its {@link FluidMachineBlock.Kind}.
 */
public final class FluidRecipe implements Recipe<FluidRecipe.Input> {
	/** Energy of a recipe that names none, FE. */
	public static final int DEFAULT_ENERGY = 3_200;

	/**
	 * An amount of a fluid.
	 *
	 * @param fluid  the fluid
	 * @param amount millibuckets, at most what a machine's tank holds
	 */
	public record Amount(Fluid fluid, int amount) {
		private static final Codec<Amount> CODEC = RecordCodecBuilder.create(i -> i.group(
				BuiltInRegistries.FLUID.byNameCodec().validate(f -> f == Fluids.EMPTY || !f.isSource(f.defaultFluidState())
						? DataResult.error(() -> "not a fluid at rest: " + BuiltInRegistries.FLUID.getKey(f)) : DataResult.success(f)).fieldOf("id").forGetter(Amount::fluid),
				Codec.intRange(1, FluidMachineBlockEntity.TANK_MB).fieldOf("amount").forGetter(Amount::amount)
		).apply(i, Amount::new));
		private static final StreamCodec<RegistryFriendlyByteBuf, Amount> STREAM_CODEC = StreamCodec.composite(
				ByteBufCodecs.registry(net.minecraft.core.registries.Registries.FLUID), Amount::fluid, ByteBufCodecs.VAR_INT, Amount::amount, Amount::new);

		/** @return the amount in droplets */
		public long droplets() {
			return amount * FluidData.MB;
		}

		/** @return the fluid as tanks hold it */
		public FluidVariant variant() {
			return FluidVariant.of(fluid);
		}
	}

	/**
	 * What a machine has to work with.
	 *
	 * @param item the item in its input
	 */
	public record Input(ItemStack item) implements RecipeInput {
		@Override
		public ItemStack getItem(int slot) {
			return item;
		}

		@Override
		public int size() {
			return 1;
		}
	}

	private final FluidMachineBlock.Kind kind;
	private final Optional<Ingredient> ingredient;
	private final List<Amount> fluids;
	private final Optional<ItemStack> item;
	private final Optional<Amount> fluid;
	private final int energy;

	private FluidRecipe(FluidMachineBlock.Kind kind, Optional<Ingredient> ingredient, List<Amount> fluids, Optional<ItemStack> item, Optional<Amount> fluid, int energy) {
		this.kind = kind;
		this.ingredient = ingredient;
		this.fluids = List.copyOf(fluids);
		this.item = item;
		this.fluid = fluid;
		this.energy = energy;
	}

	/** @return the item it uses up; empty for the mixer, and for a bottler recipe that needs none */
	public Optional<Ingredient> ingredient() {
		return ingredient;
	}

	/** @return the fluids it uses up */
	public List<Amount> fluids() {
		return fluids;
	}

	/** @return the item it makes (bottler) */
	public Optional<ItemStack> item() {
		return item;
	}

	/** @return the fluid it makes (melter, mixer) */
	public Optional<Amount> fluid() {
		return fluid;
	}

	/** @return its cost, FE */
	public int energy() {
		return energy;
	}

	/**
	 * Whether it uses a fluid.
	 *
	 * @param variant the fluid
	 * @return whether it is one of {@link #fluids}
	 */
	boolean uses(FluidVariant variant) {
		return fluids.stream().anyMatch(a -> a.variant().equals(variant));
	}

	/** Whether the item fits; machines look at the fluids themselves. */
	@Override
	public boolean matches(Input input, Level level) {
		return ingredient.map(i -> i.test(input.item())).orElse(input.item().isEmpty());
	}

	@Override
	public ItemStack assemble(Input input, HolderLookup.Provider registries) {
		return item.map(ItemStack::copy).orElse(ItemStack.EMPTY);
	}

	/** Never shown in the recipe book, nor announced. */
	@Override
	public boolean isSpecial() {
		return true;
	}

	@Override
	public RecipeSerializer<FluidRecipe> getSerializer() {
		return kind.serializer();
	}

	@Override
	public RecipeType<FluidRecipe> getType() {
		return kind.recipes();
	}

	@Override
	public PlacementInfo placementInfo() {
		return PlacementInfo.NOT_PLACEABLE;
	}

	@Override
	public RecipeBookCategory recipeBookCategory() {
		return RecipeBookCategories.STONECUTTER;
	}

	/** Reads and writes the recipes of one kind of machine. */
	static final class Serializer implements RecipeSerializer<FluidRecipe> {
		private final MapCodec<FluidRecipe> codec;
		private final StreamCodec<RegistryFriendlyByteBuf, FluidRecipe> streamCodec;

		Serializer(FluidMachineBlock.Kind kind) {
			codec = switch (kind) {
				case MELTER -> RecordCodecBuilder.mapCodec(i -> i.group(
						Ingredient.CODEC.fieldOf("ingredient").forGetter(r -> r.ingredient.orElseThrow()),
						Amount.CODEC.fieldOf("result").forGetter(r -> r.fluid.orElseThrow()),
						energyField()
				).apply(i, (in, out, fe) -> new FluidRecipe(kind, Optional.of(in), List.of(), Optional.empty(), Optional.of(out), fe)));
				case MIXER -> RecordCodecBuilder.mapCodec(i -> i.group(
						Amount.CODEC.listOf(2, 2).validate(f -> f.get(0).fluid == f.get(1).fluid ? DataResult.error(() -> "a mixture needs two different fluids")
								: DataResult.success(f)).fieldOf("fluids").forGetter(FluidRecipe::fluids),
						Amount.CODEC.fieldOf("result").forGetter(r -> r.fluid.orElseThrow()),
						energyField()
				).apply(i, (in, out, fe) -> new FluidRecipe(kind, Optional.empty(), in, Optional.empty(), Optional.of(out), fe)));
				case BOTTLER -> RecordCodecBuilder.mapCodec(i -> i.group(
						Amount.CODEC.fieldOf("fluid").forGetter(r -> r.fluids.getFirst()),
						Ingredient.CODEC.optionalFieldOf("ingredient").forGetter(FluidRecipe::ingredient),
						ItemStack.STRICT_CODEC.fieldOf("result").forGetter(r -> r.item.orElseThrow()),
						energyField()
				).apply(i, (in, with, out, fe) -> new FluidRecipe(kind, with, List.of(in), Optional.of(out), Optional.empty(), fe)));
			};
			streamCodec = StreamCodec.composite(
					Ingredient.OPTIONAL_CONTENTS_STREAM_CODEC, FluidRecipe::ingredient,
					Amount.STREAM_CODEC.apply(ByteBufCodecs.list()), FluidRecipe::fluids,
					ByteBufCodecs.optional(ItemStack.STREAM_CODEC), FluidRecipe::item,
					ByteBufCodecs.optional(Amount.STREAM_CODEC), FluidRecipe::fluid,
					ByteBufCodecs.VAR_INT, FluidRecipe::energy,
					(with, in, item, fluid, fe) -> new FluidRecipe(kind, with, in, item, fluid, fe));
		}

		private static RecordCodecBuilder<FluidRecipe, Integer> energyField() {
			return Codec.intRange(1, 100_000_000).optionalFieldOf("energy", DEFAULT_ENERGY).forGetter(FluidRecipe::energy);
		}

		@Override
		public MapCodec<FluidRecipe> codec() {
			return codec;
		}

		@Override
		@Deprecated // vanilla never calls it, but still asks for one
		public StreamCodec<RegistryFriendlyByteBuf, FluidRecipe> streamCodec() {
			return streamCodec;
		}
	}
}
