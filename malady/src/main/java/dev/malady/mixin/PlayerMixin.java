package dev.malady.mixin;

import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No experience, and eating whenever one likes. */
@Mixin(Player.class)
abstract class PlayerMixin {
	@Inject(method = {"giveExperiencePoints", "giveExperienceLevels"}, at = @At("HEAD"), cancellable = true)
	private void malady$noExperience(int amount, CallbackInfo info) {
		info.cancel();
	}

	@Inject(method = "canEat", at = @At("HEAD"), cancellable = true)
	private void malady$mayAlwaysEat(boolean always, CallbackInfoReturnable<Boolean> info) {
		info.setReturnValue(true);
	}
}
