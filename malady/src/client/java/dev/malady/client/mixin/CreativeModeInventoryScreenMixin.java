package dev.malady.client.mixin;

import dev.malady.client.wear.WearPanel;
import dev.malady.wear.WearMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.CreativeModeTab;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The slots for worn things, beside the inventory tab. Minecraft would put them among the others. */
@Mixin(CreativeModeInventoryScreen.class)
abstract class CreativeModeInventoryScreenMixin extends AbstractContainerScreen<CreativeModeInventoryScreen.ItemPickerMenu> {
	private static final String WRAPPER = "Lnet/minecraft/client/gui/screens/inventory/CreativeModeInventoryScreen$SlotWrapper;<init>(Lnet/minecraft/world/inventory/Slot;III)V";

	@Shadow
	private static CreativeModeTab selectedTab;

	@Shadow
	private boolean hasClickedOutside;

	private CreativeModeInventoryScreenMixin(CreativeModeInventoryScreen.ItemPickerMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title);
	}

	@ModifyArg(method = "selectTab", at = @At(value = "INVOKE", target = WRAPPER), index = 2)
	private int malady$x(Slot slot, int index, int x, int y) {
		return slot instanceof WearMenu.Place place ? place.index() < 0 ? -2000 : WearMenu.x(place.index(), WearMenu.CREATIVE_ROWS) : x;
	}

	@ModifyArg(method = "selectTab", at = @At(value = "INVOKE", target = WRAPPER), index = 3)
	private int malady$y(Slot slot, int index, int x, int y) {
		return slot instanceof WearMenu.Place place ? place.index() < 0 ? -2000 : WearMenu.y(place.index(), WearMenu.CREATIVE_ROWS) : y;
	}

	@Inject(method = "renderBg", at = @At("TAIL"))
	private void malady$wear(GuiGraphics graphics, float delta, int mouseX, int mouseY, CallbackInfo info) {
		WearMenu.covered = false;
		if (selectedTab.getType() == CreativeModeTab.Type.INVENTORY) {
			WearPanel.draw(graphics, leftPos, topPos, WearMenu.CREATIVE_ROWS, mouseX, mouseY);
		}
	}

	@Inject(method = "hasClickedOutside", at = @At("HEAD"), cancellable = true)
	private void malady$onPanel(double x, double y, int left, int top, CallbackInfoReturnable<Boolean> info) {
		if (selectedTab.getType() == CreativeModeTab.Type.INVENTORY && WearPanel.covers(x, y, left, top, WearMenu.CREATIVE_ROWS)) {
			hasClickedOutside = false;
			info.setReturnValue(false);
		}
	}
}
