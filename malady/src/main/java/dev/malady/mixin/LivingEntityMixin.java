package dev.malady.mixin;

import dev.malady.injury.Trauma;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Healing and totems for players, and monsters that take the unconscious for dead. */
@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
	@Inject(method = "heal", at = @At("HEAD"), cancellable = true)
	private void malady$mend(float amount, CallbackInfo info) {
		if ((Object) this instanceof ServerPlayer player) {
			Trauma.mend(player, amount);
			info.cancel();
		}
	}

	@Inject(method = "checkTotemDeathProtection", at = @At("RETURN"))
	private void malady$totem(DamageSource source, CallbackInfoReturnable<Boolean> info) {
		if (info.getReturnValue() && (Object) this instanceof ServerPlayer player) {
			Trauma.revive(player);
		}
	}

	@Inject(method = "canBeSeenAsEnemy", at = @At("HEAD"), cancellable = true)
	private void malady$playsDead(CallbackInfoReturnable<Boolean> info) {
		if ((Object) this instanceof Player player && Trauma.collapsed(player) && Trauma.collapse(player).unseen()) {
			info.setReturnValue(false);
		}
	}
}
