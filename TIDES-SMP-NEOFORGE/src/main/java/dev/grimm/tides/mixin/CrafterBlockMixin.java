package dev.grimm.tides.mixin;

import dev.grimm.tides.mythic.MythicLedger;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.CrafterBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/** A Frame is made by hand; an automatic Crafter would make one after another. */
@Mixin(CrafterBlock.class)
public class CrafterBlockMixin {
	@Inject(method = "getPotentialResults", at = @At("HEAD"), cancellable = true)
	private static void tides$noFrames(net.minecraft.world.level.Level level, CraftingInput input,
			CallbackInfoReturnable<Optional<RecipeHolder<CraftingRecipe>>> cir) {
		if (level instanceof ServerLevel server && MythicLedger.craftedFrame(server, input).isPresent()) {
			cir.setReturnValue(Optional.empty());
		}
	}
}
