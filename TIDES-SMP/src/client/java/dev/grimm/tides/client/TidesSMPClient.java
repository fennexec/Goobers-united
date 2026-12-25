package dev.grimm.tides.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.client.block.ShrineRenderer;
import dev.grimm.tides.content.TidesBlocks;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import dev.grimm.tides.client.ability.AbilityClient;
import dev.grimm.tides.client.ability.AbilityHud;
import java.util.ArrayList;
import java.util.List;
import dev.grimm.tides.client.menu.EquipmentScreen;
import dev.grimm.tides.client.menu.TotemThemes;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.server.packs.PackType;
import dev.grimm.tides.client.render.TotemManifestationLayer;
import dev.grimm.tides.client.vfx.VfxClient;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.network.TidesNetworking;
import dev.grimm.tides.patron.AbilitySlot;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.core.WritableRegistry;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public class TidesSMPClient implements ClientModInitializer {

	@Override
	@SuppressWarnings("unchecked")
	public void onInitializeClient() {
		ResourceLoader.get(PackType.CLIENT_RESOURCES)
				.registerReloadListener(TidesSMP.id("totem_themes"), new TotemThemes());
		MenuScreens.register((WritableRegistry<MenuScreens.ScreenConstructor<?, ?>>) BuiltInClientRegistries.MENU_SCREEN,
				EquipmentMenu.TYPE, EquipmentScreen::new);

		LivingEntityRenderLayerRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
			if (renderer instanceof AvatarRenderer<?> avatar) {
				helper.register(new TotemManifestationLayer(avatar));
			}
		});

		VfxClient.init();

		BlockEntityRenderers.register((WritableRegistry<BlockEntityRendererProvider<?, ?>>)
				BuiltInClientRegistries.BLOCK_ENTITY_RENDERER, TidesBlocks.SHRINE_ENTITY, ShrineRenderer::new);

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
		KeyMapping mapping = KeyMappingHelper.registerKeyMapping(
				new KeyMapping(name, InputConstants.Type.KEYBOARD, code, category));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (mapping.consumeClick()) {
				toggle.run();
				if (client.player != null) {
					client.player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable(message.get()));
				}
			}
		});
	}

	/** A key that sends one request to the server per press. */
	private static KeyMapping key(String name, int code, KeyMapping.Category category, CustomPacketPayload request) {
		KeyMapping mapping = KeyMappingHelper.registerKeyMapping(
				new KeyMapping(name, InputConstants.Type.KEYBOARD, code, category));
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
