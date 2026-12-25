package dev.grimm.tides.mixin;

import dev.grimm.tides.mythic.Mythics;
import net.minecraft.world.inventory.ShulkerBoxSlot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Mythics cannot be placed into a Shulker Box by hand. */
@Mixin(ShulkerBoxSlot.class)
public class ShulkerBoxSlotMixin {
	@Inject(method = "mayPlace", at = @At("HEAD"), cancellable = true)
	private void tides$refuseMythics(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
		if (Mythics.containsMythic(stack)) {
			cir.setReturnValue(false);
		}
	}
}
