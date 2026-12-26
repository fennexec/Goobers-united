package dev.malady.mixin;

import dev.malady.hunting.Hunting;
import dev.malady.injury.Trauma;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Healing and totems for players, monsters that take the unconscious for dead, and animals that are hunted. */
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

	@ModifyVariable(method = "actuallyHurt", at = @At("HEAD"), argsOnly = true)
	private float malady$arrow(float damage, ServerLevel level, DamageSource source) {
		LivingEntity body = (LivingEntity) (Object) this;
		return body.isInvulnerableTo(level, source) ? damage : Hunting.arrow(body, source, damage);
	}

	@Inject(method = "dropFromLootTable(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;Z)V", at = @At("HEAD"), cancellable = true)
	private void malady$carcass(ServerLevel level, DamageSource source, boolean byPlayer, CallbackInfo info) {
		if (Hunting.falls((LivingEntity) (Object) this)) {
			info.cancel();
		}
	}

	@Inject(method = "tickDeath", at = @At("HEAD"), cancellable = true)
	private void malady$rests(CallbackInfo info) {
		if (Hunting.rests((LivingEntity) (Object) this)) {
			info.cancel();
		}
	}

	@Inject(method = "getDimensions", at = @At("HEAD"), cancellable = true)
	private void malady$lies(Pose pose, CallbackInfoReturnable<EntityDimensions> info) {
		EntityDimensions size = Hunting.size((LivingEntity) (Object) this);
		if (size != null) {
			info.setReturnValue(size);
		}
	}

	@Inject(method = "canBeSeenAsEnemy", at = @At("HEAD"), cancellable = true)
	private void malady$playsDead(CallbackInfoReturnable<Boolean> info) {
		if ((Object) this instanceof Player player && Trauma.collapsed(player) && Trauma.collapse(player).unseen()) {
			info.setReturnValue(false);
		}
	}
}
