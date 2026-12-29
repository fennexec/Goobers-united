package dev.grimm.tides.mixin;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A raised sword counts as a shield for the game's blocking rules (it can only be raised by an Arbiter). */
@Mixin(SwordItem.class)
public class SwordItemMixin {
	@Inject(method = "canPerformAction", at = @At("HEAD"), cancellable = true)
	private void tides$guardBlocks(ItemStack stack, ItemAbility ability, CallbackInfoReturnable<Boolean> cir) {
		if (ability == ItemAbilities.SHIELD_BLOCK) {
			cir.setReturnValue(true);
		}
	}
}
