package dev.grimm.tides.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.client.ability.AbilityClient;
import dev.grimm.tides.client.ability.AbilityHud;
import java.util.ArrayList;
import java.util.List;
import dev.grimm.tides.client.menu.EquipmentScreen;
import dev.grimm.tides.client.menu.PatronThemes;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.server.packs.PackType;
import dev.grimm.tides.client.vfx.VfxClient;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.network.TidesNetworking;
import dev.grimm.tides.patron.AbilitySlot;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public class TidesSMPClient implements ClientModInitializer {

	@Override
	public void onInitializeClient() {
		ResourceLoader.get(PackType.CLIENT_RESOURCES)
				.registerReloader(TidesSMP.id("patron_themes"), new PatronThemes());
		MenuScreens.register(EquipmentMenu.TYPE, EquipmentScreen::new);

		VfxClient.init();

		KeyMapping.Category category = KeyMapping.Category.register(TidesSMP.id("keys"));
		key("key.tides.equipment", InputConstants.KEY_G, category, new TidesNetworking.OpenEquipment());
		List<KeyMapping> abilityKeys = new ArrayList<>();
		abilityKeys.add(key("key.tides.utility", InputConstants.KEY_R, category, new TidesNetworking.UseAbility(AbilitySlot.UTILITY)));
		abilityKeys.add(key("key.tides.active", InputConstants.KEY_V, category, new TidesNetworking.UseAbility(AbilitySlot.ACTIVE)));
		AbilityClient.init(() -> abilityKeys);
		key("key.tides.capture", InputConstants.KEY_C, category, new TidesNetworking.Capture());
		// Client-only keys for how the ability display looks.
		hudKey("key.tides.hud_charge_place", InputConstants.KEY_Y, category, AbilityHud::toggleChargePlace,
				() -> AbilityHud.chargesAtCrosshair() ? "hud.tides.mode.charges_crosshair" : "hud.tides.mode.charges_slot");
		hudKey("key.tides.hud_hide", InputConstants.KEY_U, category, AbilityHud::toggleHidden,
				() -> AbilityHud.hidden() ? "hud.tides.mode.hidden" : "hud.tides.mode.shown");
		hudKey("key.tides.hud_charges_only", InputConstants.KEY_I, category, AbilityHud::toggleChargesOnly,
				() -> AbilityHud.chargesOnly() ? "hud.tides.mode.charges_only" : "hud.tides.mode.full");
	}

	/** A key that changes the display on this client only, and says what it is now. */
	private static void hudKey(String name, int code, KeyMapping.Category category, Runnable toggle,
			java.util.function.Supplier<String> message) {
		KeyMapping mapping = KeyBindingHelper.registerKeyBinding(
				new KeyMapping(name, InputConstants.Type.KEYSYM, code, category));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (mapping.consumeClick()) {
				toggle.run();
				if (client.player != null) {
					client.player.displayClientMessage(net.minecraft.network.chat.Component.translatable(message.get()), true);
				}
			}
		});
	}

	/** A key that sends one request to the server per press. */
	private static KeyMapping key(String name, int code, KeyMapping.Category category, CustomPacketPayload request) {
		KeyMapping mapping = KeyBindingHelper.registerKeyBinding(
				new KeyMapping(name, InputConstants.Type.KEYSYM, code, category));
		boolean[] wasDown = {false};
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (mapping.consumeClick()) {
				if (client.player != null) {
					ClientPlayNetworking.send(request);
				}
			}
			// Tell the server when an ability key is let go: some abilities differ when held.
			boolean down = mapping.isDown();
			if (wasDown[0] && !down && client.player != null && request instanceof TidesNetworking.UseAbility use) {
				ClientPlayNetworking.send(new TidesNetworking.ReleaseAbility(use.slot()));
			}
			wasDown[0] = down;
		});
		return mapping;
	}
}
