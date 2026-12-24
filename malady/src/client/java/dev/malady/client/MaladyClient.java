package dev.malady.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudStatusBarHeightRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

/** The "client" entrypoint. */
public final class MaladyClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		// No hearts, armor or hunger. Emptied and without height, not removed: others may still place their elements next to them.
		HudElementRegistry.replaceElement(VanillaHudElements.HEALTH_BAR, bar -> (graphics, delta) -> { });
		HudElementRegistry.replaceElement(VanillaHudElements.ARMOR_BAR, bar -> (graphics, delta) -> { });
		HudElementRegistry.replaceElement(VanillaHudElements.FOOD_BAR, bar -> (graphics, delta) -> { });
		HudStatusBarHeightRegistry.addLeft(VanillaHudElements.HEALTH_BAR, player -> 0);
		HudStatusBarHeightRegistry.addLeft(VanillaHudElements.ARMOR_BAR, player -> 0);
		HudStatusBarHeightRegistry.addRight(VanillaHudElements.FOOD_BAR, player -> 0);
	}
}
