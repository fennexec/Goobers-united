package dev.malady.mixin;

import dev.malady.agility.Agility;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Commands cannot set experience either, and jumping out of a sprint is hard. */
@Mixin(ServerPlayer.class)
abstract class ServerPlayerMixin {
	@Inject(method = {"setExperiencePoints", "setExperienceLevels"}, at = @At("HEAD"), cancellable = true)
	private void malady$noExperience(int amount, CallbackInfo info) {
		info.cancel();
	}

	@Inject(method = "jumpFromGround", at = @At("HEAD"))
	private void malady$jump(CallbackInfo info) {
		Agility.jumped((ServerPlayer) (Object) this);
	}
}
