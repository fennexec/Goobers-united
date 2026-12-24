package dev.malady.water;

import dev.malady.Malady;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;

/** Registers what has to do with cleaning water by simple means. */
public final class Waters {
	private Waters() {
	}

	public static void register() {
		HangingBucketBlock.register();
		Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, Malady.id("boiling"), BoilingRecipe.SERIALIZER);
	}
}
