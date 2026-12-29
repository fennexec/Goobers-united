package dev.grimm.tides.mixin;

import dev.grimm.tides.mythic.FrameItem;
import dev.grimm.tides.mythic.MythicLedger;
import dev.grimm.tides.mythic.Mythics;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Mythics cannot be placed into an Ender Chest, and a Frame still shown in one crafting grid after
 * it was crafted in another cannot be taken.
 */
@Mixin(Slot.class)
public class SlotMixin {
	@Shadow
	@Final
	public Container container;

	@Inject(method = "mayPlace", at = @At("HEAD"), cancellable = true)
	private void tides$refuseMythics(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
		if (container instanceof PlayerEnderChestContainer && Mythics.containsMythic(stack)) {
			cir.setReturnValue(false);
		}
	}

	@Inject(method = "mayPickup", at = @At("HEAD"), cancellable = true)
	private void tides$onlyOnce(Player player, CallbackInfoReturnable<Boolean> cir) {
		Slot slot = (Slot) (Object) this;
		if (slot instanceof ResultSlot && slot.getItem().getItem() instanceof FrameItem frame
				&& player instanceof ServerPlayer serverPlayer
				&& MythicLedger.isClaimed(serverPlayer.level().getServer(), frame)) {
			cir.setReturnValue(false);
		}
	}
}
