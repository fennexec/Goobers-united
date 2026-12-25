package dev.malady.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.malady.client.agility.Keys;
import dev.malady.needs.Needs;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sprinting takes stamina instead of food, and lasts as long as a key for it is down. */
@Mixin(LocalPlayer.class)
abstract class LocalPlayerMixin {
	@Inject(method = "hasEnoughFoodToSprint", at = @At("HEAD"), cancellable = true)
	private void malady$stamina(CallbackInfoReturnable<Boolean> info) {
		LocalPlayer player = (LocalPlayer) (Object) this;
		info.setReturnValue(player.isPassenger() || Needs.canSprint(player));
	}

	@ModifyExpressionValue(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Input;sprint()Z"))
	private boolean malady$jogs(boolean sprints) {
		return sprints || Keys.jogs();
	}

	@ModifyReturnValue(method = "shouldStopRunSprinting", at = @At("RETURN"))
	private boolean malady$walksAgain(boolean stops) {
		return stops || Keys.slowsDown((LocalPlayer) (Object) this);
	}
}
