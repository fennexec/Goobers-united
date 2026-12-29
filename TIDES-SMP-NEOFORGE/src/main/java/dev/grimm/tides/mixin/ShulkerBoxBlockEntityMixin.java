package dev.grimm.tides.mixin;

import dev.grimm.tides.mythic.Mythics;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Hoppers and droppers cannot insert Mythics into a Shulker Box either. */
@Mixin(ShulkerBoxBlockEntity.class)
public class ShulkerBoxBlockEntityMixin {
	@Inject(method = "canPlaceItemThroughFace", at = @At("HEAD"), cancellable = true)
	private void tides$refuseMythics(int slot, ItemStack stack, Direction direction,
			CallbackInfoReturnable<Boolean> cir) {
		if (Mythics.containsMythic(stack)) {
			cir.setReturnValue(false);
		}
	}
}
