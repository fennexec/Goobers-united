package dev.grimm.tides.mixin;

import dev.grimm.tides.platform.Platform;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** "After damage" is announced when the hurting is over: after knockback, as the game code expects. */
@Mixin(LivingEntity.class)
public class LivingEntityDamageMixin {
	@Inject(method = "hurt", at = @At("RETURN"))
	private void tides$afterDamage(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
		LivingEntity self = (LivingEntity) (Object) this;
		if (!self.level().isClientSide) {
			Platform.finishHurt(self);
		}
	}
}
