package dev.grimm.tides.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.grimm.tides.platform.ServerLivingEntityEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * "Is this blow allowed to kill?" is asked where a Totem of Undying would be checked, and before it:
 * a class that keeps its holder alive (Second Wind, the Immortal March) acts first, like a totem.
 * A death caused some other way than damage is not asked.
 */
@Mixin(LivingEntity.class)
public class LivingEntityDeathMixin {
	@WrapOperation(method = "hurt", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/entity/LivingEntity;checkTotemDeathProtection(Lnet/minecraft/world/damagesource/DamageSource;)Z"))
	private boolean tides$allowDeath(LivingEntity self, DamageSource source, Operation<Boolean> original,
			@Local(argsOnly = true) float amount) {
		if (!self.level().isClientSide && !ServerLivingEntityEvents.ALLOW_DEATH.invoker().allowDeath(self, source, amount)) {
			return true;
		}
		return original.call(self, source);
	}
}
