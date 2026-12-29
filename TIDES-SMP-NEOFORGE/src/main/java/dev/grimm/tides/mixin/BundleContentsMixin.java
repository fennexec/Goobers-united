package dev.grimm.tides.mixin;

import dev.grimm.tides.mythic.Mythics;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A bundle would carry a Mythic into an Ender Chest or Shulker Box, so it has no room for one. */
@Mixin(BundleContents.Mutable.class)
public class BundleContentsMixin {
	@Inject(method = "getMaxAmountToAdd", at = @At("HEAD"), cancellable = true)
	private void tides$refuseMythics(ItemStack stack, CallbackInfoReturnable<Integer> cir) {
		if (Mythics.isMythic(stack)) {
			cir.setReturnValue(0);
		}
	}
}
