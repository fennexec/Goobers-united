package dev.malady.mixin;

import dev.malady.wear.WearMenu;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractCraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Slots for what is worn besides armor, after those of Minecraft. */
@Mixin(InventoryMenu.class)
abstract class InventoryMenuMixin extends AbstractCraftingMenu {
	private InventoryMenuMixin(MenuType<?> type, int id, int width, int height) {
		super(type, id, width, height);
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void malady$wear(Inventory inventory, boolean active, Player player, CallbackInfo info) {
		WearMenu.slots(player).forEach(this::addSlot);
	}

	/** Shift and click puts something on. Taking it off works as Minecraft does it with everything else. */
	@Inject(method = "quickMoveStack", at = @At("HEAD"), cancellable = true)
	private void malady$putOn(Player player, int index, CallbackInfoReturnable<ItemStack> info) {
		Slot from = slots.get(index);
		if (index < InventoryMenu.INV_SLOT_START || index > InventoryMenu.SHIELD_SLOT || !from.hasItem()) {
			return;
		}
		for (Slot to : slots) {
			if (to instanceof WearMenu.Place place && place.index() >= 0 && !to.hasItem() && to.mayPlace(from.getItem())) {
				to.setByPlayer(from.remove(1));
				info.setReturnValue(ItemStack.EMPTY);
				return;
			}
		}
	}
}
