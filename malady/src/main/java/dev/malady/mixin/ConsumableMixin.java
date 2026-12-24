package dev.malady.mixin;

import dev.malady.food.Meals;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Everything eaten or drunk counts. */
@Mixin(Consumable.class)
abstract class ConsumableMixin {
	@Inject(method = "onConsume", at = @At("HEAD"))
	private void malady$consumed(Level level, LivingEntity entity, ItemStack stack, CallbackInfoReturnable<ItemStack> info) {
		if (entity instanceof ServerPlayer player) {
			Meals.consumed(player, stack);
		}
	}
}
