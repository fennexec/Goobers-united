package dev.grimm.tides.mixin;

import dev.grimm.tides.mythic.FrameItem;
import dev.grimm.tides.mythic.MythicLedger;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A Frame that already exists is not even offered. */
@Mixin(CraftingMenu.class)
public class CraftingMenuMixin {
	@Inject(method = "slotChangedCraftingGrid", at = @At("TAIL"))
	private static void tides$hideExistingFrame(AbstractContainerMenu menu, net.minecraft.world.level.Level level, Player player,
			CraftingContainer grid, ResultContainer result, RecipeHolder<CraftingRecipe> hint, CallbackInfo ci) {
		if (level instanceof ServerLevel server && result.getItem(0).getItem() instanceof FrameItem frame
				&& MythicLedger.isClaimed(server.getServer(), frame)) {
			result.setItem(0, ItemStack.EMPTY);
			menu.broadcastChanges();
		}
	}
}
