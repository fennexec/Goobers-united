package dev.malady.client;

import dev.malady.client.agility.AgilityClient;
import dev.malady.client.anatomy.AnatomyView;
import dev.malady.client.hud.QuietHotbar;
import dev.malady.Malady;
import dev.malady.client.animation.Holding;
import dev.malady.client.climate.ClimateClient;
import dev.malady.client.device.DeviceClient;
import dev.malady.client.dressing.DressingLayer;
import dev.malady.client.hearth.HearthClient;
import dev.malady.client.hunting.HuntingClient;
import dev.malady.client.herbs.HerbClient;
import dev.malady.client.wear.WearClient;
import dev.malady.client.hud.ConditionHud;
import dev.malady.client.hud.NutritionTooltip;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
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

		HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Malady.id("conditions"), ConditionHud::render);
		ItemTooltipCallback.EVENT.register(NutritionTooltip::add);
		ClientTickEvents.END_CLIENT_TICK.register(DrinkingClient::tick);
		ClientTickEvents.END_CLIENT_TICK.register(TraumaClient::tick);
		AnatomyView.register();
		AgilityClient.register();
		QuietHotbar.register();
		ClimateClient.register();
		DeviceClient.register();
		HearthClient.register();
		HerbClient.register();
		DressingLayer.register();
		WearClient.register();
		Holding.register();
		PillClient.register();
		ClientTickEvents.END_CLIENT_TICK.register(PillClient::tick);
		ClientTickEvents.END_CLIENT_TICK.register(Holding::tick);
		TreatingClient.register();
		ClientTickEvents.END_CLIENT_TICK.register(TreatingClient::tick);
		HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Malady.id("treating"), TreatingClient::renderProgress);
		HuntingClient.register();
	}
}
