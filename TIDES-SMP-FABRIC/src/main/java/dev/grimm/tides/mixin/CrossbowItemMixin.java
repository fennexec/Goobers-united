package dev.grimm.tides.mixin;

import dev.grimm.tides.patron.abilities.Farsight;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CrossbowItem.class)
public class CrossbowItemMixin {
	/** A Farsight's crossbow takes less time to charge. */
	@Inject(method = "getChargeDuration", at = @At("RETURN"), cancellable = true)
	private static void tides$quickCharge(ItemStack stack, LivingEntity entity, CallbackInfoReturnable<Integer> cir) {
		double speed = Farsight.drawSpeed(entity);
		if (speed > 1) {
			cir.setReturnValue(Math.max(1, (int) Math.round(cir.getReturnValueI() / speed)));
		}
	}
}
