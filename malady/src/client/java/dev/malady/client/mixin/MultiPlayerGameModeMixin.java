package dev.malady.client.mixin;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No experience bar or level; the jump and locator bars stay. */
@Mixin(MultiPlayerGameMode.class)
abstract class MultiPlayerGameModeMixin {
	@Inject(method = "hasExperience", at = @At("HEAD"), cancellable = true)
	private void malady$noExperience(CallbackInfoReturnable<Boolean> info) {
		info.setReturnValue(false);
	}
}
