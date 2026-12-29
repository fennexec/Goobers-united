package dev.grimm.tides.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Class rules about living things that no NeoForge event covers. Damage bonuses are in ClassHooks. */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
	@Shadow
	public abstract net.minecraft.world.item.ItemStack getUseItem();

	/** A Wraith's servants cannot aim at the Wraith or its friends, and no mob aims at a vanished Mirage. */
	@Inject(method = "canAttack(Lnet/minecraft/world/entity/LivingEntity;)Z", at = @At("HEAD"), cancellable = true)
	private void tides$servantsSpareTheirOwner(LivingEntity target, CallbackInfoReturnable<Boolean> cir) {
		if (dev.grimm.tides.patron.abilities.Wraith.protects(tides$self(), target)
				|| tides$self() instanceof net.minecraft.world.entity.Mob && dev.grimm.tides.patron.abilities.Mirage.hidden(target)) {
			cir.setReturnValue(false);
		}
	}

	/** The Arbiter's sword guard is up at once; a shield still needs its quarter second. */
	@ModifyConstant(method = "isBlocking", constant = @Constant(intValue = 5))
	private int tides$instantGuard(int delay) {
		return dev.grimm.tides.patron.abilities.Arbiter.canGuard(tides$self(), getUseItem()) ? 0 : delay;
	}

	@Unique
	private LivingEntity tides$self() {
		return (LivingEntity) (Object) this;
	}
}
