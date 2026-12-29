package dev.grimm.tides.mixin;

import dev.grimm.tides.mythic.MythicLedger;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A Frame taken from a crafting grid is the world's one; it cannot be crafted again. */
@Mixin(ResultSlot.class)
public class ResultSlotMixin {
	@Shadow
	@Final
	private CraftingContainer craftSlots;

	/** Before the ingredients are used up, so that the recipe can still be read from them. */
	@Inject(method = "onTake", at = @At("HEAD"))
	private void tides$claimFrame(Player player, ItemStack carried, CallbackInfo ci) {
		if (player.level() instanceof ServerLevel level) {
			MythicLedger.craftedFrame(level, craftSlots.asCraftInput())
					.ifPresent(frame -> MythicLedger.claim(level.getServer(), frame));
		}
	}
}
