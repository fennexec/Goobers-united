package dev.grimm.tides.mixin;

import dev.grimm.tides.mythic.Mythics;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A bundle would carry a Mythic into an Ender Chest or Shulker Box, so it cannot hold one. */
@Mixin(BundleContents.class)
public class BundleContentsMixin {
	@Inject(method = "canItemBeInBundle", at = @At("HEAD"), cancellable = true)
	private static void tides$refuseMythics(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
		if (Mythics.isMythic(stack)) {
			cir.setReturnValue(false);
		}
	}
}
