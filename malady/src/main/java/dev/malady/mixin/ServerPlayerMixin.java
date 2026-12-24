package dev.malady.mixin;

import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Commands cannot set experience either. */
@Mixin(ServerPlayer.class)
abstract class ServerPlayerMixin {
	@Inject(method = {"setExperiencePoints", "setExperienceLevels"}, at = @At("HEAD"), cancellable = true)
	private void malady$noExperience(int amount, CallbackInfo info) {
		info.cancel();
	}
}
