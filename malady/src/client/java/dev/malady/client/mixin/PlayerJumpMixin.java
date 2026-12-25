package dev.malady.client.mixin;

import dev.malady.client.agility.AgilityClient;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** One's own player goes over things instead of jumping at them. */
@Mixin(LivingEntity.class)
abstract class PlayerJumpMixin {
	@Inject(method = "jumpFromGround", at = @At("HEAD"), cancellable = true)
	private void malady$over(CallbackInfo info) {
		if ((Object) this instanceof LocalPlayer player && AgilityClient.jump(player)) {
			info.cancel();
		}
	}
}
