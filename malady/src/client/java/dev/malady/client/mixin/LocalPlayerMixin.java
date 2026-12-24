package dev.malady.client.mixin;

import dev.malady.needs.Needs;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sprinting takes stamina instead of food. */
@Mixin(LocalPlayer.class)
abstract class LocalPlayerMixin {
	@Inject(method = "hasEnoughFoodToSprint", at = @At("HEAD"), cancellable = true)
	private void malady$stamina(CallbackInfoReturnable<Boolean> info) {
		LocalPlayer player = (LocalPlayer) (Object) this;
		info.setReturnValue(player.isPassenger() || Needs.canSprint(player));
	}
}
