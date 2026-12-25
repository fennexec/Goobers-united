package dev.nextech.mod.fluid;

import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributes;
import net.fabricmc.fabric.api.transfer.v1.storage.base.SingleVariantStorage;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/** Saves and names fluids. A saved fluid whose mod is not installed is kept as it is, never turned into nothing. */
public final class FluidData {
	/** Droplets in a millibucket. */
	public static final long MB = FluidConstants.BUCKET / 1000;

	private FluidData() {
	}

	/**
	 * A fluid as saved.
	 *
	 * @param fluid the fluid, not blank
	 * @return its tag
	 */
	static CompoundTag write(FluidVariant fluid) {
		return (CompoundTag) FluidVariant.CODEC.encodeStart(NbtOps.INSTANCE, fluid).getOrThrow();
	}

	/**
	 * Reads a saved fluid.
	 *
	 * @param tag the tag
	 * @return the fluid, or blank if this game does not know it
	 */
	static FluidVariant read(CompoundTag tag) {
		ResourceLocation id = tag.getString("fluid").map(ResourceLocation::tryParse).orElse(null);
		if (id == null || !BuiltInRegistries.FLUID.containsKey(id) || BuiltInRegistries.FLUID.getValue(id) == Fluids.EMPTY) {
			return FluidVariant.blank();
		}
		return FluidVariant.CODEC.parse(NbtOps.INSTANCE, tag).result().orElse(FluidVariant.blank());
	}

	/** The saved content of a tank whose fluid this game does not know. */
	public static final class Unknown {
		private @Nullable CompoundTag fluid;
		private long amount;

		/**
		 * Loads a tank.
		 *
		 * @param tank  the tank
		 * @param input its data
		 */
		public void load(SingleVariantStorage<FluidVariant> tank, ValueInput input) {
			fluid = input.read("fluid", CompoundTag.CODEC).orElse(null);
			amount = Math.max(0, input.getLongOr("amount", 0));
			FluidVariant known = fluid == null ? FluidVariant.blank() : read(fluid);
			tank.variant = amount == 0 ? FluidVariant.blank() : known;
			tank.amount = tank.variant.isBlank() ? 0 : amount;
			if (!known.isBlank() || amount == 0) {
				fluid = null;
			}
		}

		/**
		 * Saves a tank.
		 *
		 * @param tank   the tank
		 * @param output where to
		 */
		public void save(SingleVariantStorage<FluidVariant> tank, ValueOutput output) {
			boolean has = tank.amount > 0 && !tank.variant.isBlank();
			if (has || fluid != null) {
				output.store("fluid", CompoundTag.CODEC, has ? write(tank.variant) : fluid);
				output.putLong("amount", has ? tank.amount : amount);
			}
		}
	}

	/**
	 * What something holds, for players: {@code Water, 1,250 / 16,000 mB}.
	 *
	 * @param fluid    the fluid
	 * @param amount   droplets
	 * @param capacity droplets
	 * @return the text
	 */
	public static String text(FluidVariant fluid, long amount, long capacity) {
		return fluid.isBlank() || amount <= 0 ? String.format(Locale.ROOT, "Empty, 0 / %,d mB", capacity / MB)
				: String.format(Locale.ROOT, "%s, %,d / %,d mB", FluidVariantAttributes.getName(fluid).getString(), Math.max(1, amount / MB), capacity / MB);
	}
}
