package dev.malady.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Turns hunger off: always full, so nothing heals, starves or stops sprinting because of it. */
@Mixin(FoodData.class)
abstract class FoodDataMixin {
	@Inject(method = "tick", at = @At("HEAD"), cancellable = true)
	private void malady$noHunger(ServerPlayer player, CallbackInfo info) {
		info.cancel();
	}

	@Inject(method = "getFoodLevel", at = @At("HEAD"), cancellable = true)
	private void malady$alwaysFull(CallbackInfoReturnable<Integer> info) {
		info.setReturnValue(20);
	}

	@Inject(method = "needsFood", at = @At("HEAD"), cancellable = true)
	private void malady$needsNothing(CallbackInfoReturnable<Boolean> info) {
		info.setReturnValue(false);
	}
}
