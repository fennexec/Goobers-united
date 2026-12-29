package dev.grimm.tides.mixin;

import dev.grimm.tides.patron.abilities.Arbiter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The Arbiter's sword guard: an Arbiter raises a sword like a shield. Only the Arbiter can start
 * using a sword this way; for everyone else swords are unchanged.
 */
@Mixin(Item.class)
public class SwordGuardMixin {
	@Inject(method = "use", at = @At("HEAD"), cancellable = true)
	private void tides$raiseGuard(Level level, Player player, InteractionHand hand,
			CallbackInfoReturnable<InteractionResultHolder<ItemStack>> cir) {
		ItemStack stack = player.getItemInHand(hand);
		if (Arbiter.canGuard(player, stack)) {
			player.startUsingItem(hand);
			cir.setReturnValue(InteractionResultHolder.consume(stack));
		}
	}

	@Inject(method = "getUseDuration", at = @At("HEAD"), cancellable = true)
	private void tides$guardDuration(ItemStack stack, LivingEntity entity, CallbackInfoReturnable<Integer> cir) {
		if (Arbiter.canGuard(entity, stack)) {
			cir.setReturnValue(72000);
		}
	}

	/** Drawn as a raised guard. Harmless for others: a sword only gets used through the guard above. */
	@Inject(method = "getUseAnimation", at = @At("HEAD"), cancellable = true)
	private void tides$guardPose(ItemStack stack, CallbackInfoReturnable<UseAnim> cir) {
		if (stack.is(net.minecraft.tags.ItemTags.SWORDS)) {
			cir.setReturnValue(UseAnim.BLOCK);
		}
	}
}
