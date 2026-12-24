package dev.malady.client.mixin;

import dev.malady.client.wear.WearPanel;
import dev.malady.wear.WearMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractRecipeBookScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The recipe book opens where the slots for worn things are, so they make room for it. */
@Mixin(AbstractRecipeBookScreen.class)
abstract class AbstractRecipeBookScreenMixin {
	@Shadow
	@Final
	private RecipeBookComponent<?> recipeBookComponent;

	@Inject(method = "render", at = @At("HEAD"))
	private void malady$makeRoom(GuiGraphics graphics, int mouseX, int mouseY, float delta, CallbackInfo info) {
		WearMenu.covered = recipeBookComponent.isVisible();
	}

	/** A click beside a slot does not throw away what one holds. */
	@Inject(method = "hasClickedOutside", at = @At("HEAD"), cancellable = true)
	private void malady$onPanel(double x, double y, int left, int top, CallbackInfoReturnable<Boolean> info) {
		if ((Object) this instanceof InventoryScreen && WearPanel.covers(x, y, left, top, WearMenu.ROWS)) {
			info.setReturnValue(false);
		}
	}
}
