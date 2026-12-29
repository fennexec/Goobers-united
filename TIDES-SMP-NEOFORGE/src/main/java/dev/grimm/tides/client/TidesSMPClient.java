package dev.grimm.tides.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.client.ability.AbilityClient;
import dev.grimm.tides.client.ability.AbilityHud;
import dev.grimm.tides.client.menu.EquipmentScreen;
import dev.grimm.tides.client.menu.PatronThemes;
import dev.grimm.tides.client.platform.ClientPlayNetworking;
import dev.grimm.tides.client.platform.ClientTickEvents;
import dev.grimm.tides.client.vfx.VfxClient;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.network.TidesNetworking;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.abilities.Farsight;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Everything only the game client needs: keys, the HUD, the menu screen and the effects. */
@Mod(value = TidesSMP.MOD_ID, dist = Dist.CLIENT)
public class TidesSMPClient {

	private static final String CATEGORY = "key.category.tides.keys";

	private final List<KeyMapping> keys = new ArrayList<>();

	public TidesSMPClient(IEventBus modBus, ModContainer container) {
		modBus.addListener(RegisterClientReloadListenersEvent.class, event -> {
			event.registerReloadListener(new PatronThemes());
			VfxClient.reloadListeners(event);
		});
		modBus.addListener(RegisterMenuScreensEvent.class, event -> event.register(EquipmentMenu.TYPE, EquipmentScreen::new));
		modBus.addListener(RegisterGuiLayersEvent.class, event ->
				event.registerAboveAll(TidesSMP.id("abilities"), (graphics, delta) -> AbilityHud.draw(graphics)));
		modBus.addListener(FMLClientSetupEvent.class, event -> event.enqueueWork(TidesSMPClient::quickBowPull));
		VfxClient.init(modBus);

		key("key.tides.equipment", InputConstants.KEY_G, new TidesNetworking.OpenEquipment());
		List<KeyMapping> abilityKeys = new ArrayList<>();
		abilityKeys.add(key("key.tides.utility", InputConstants.KEY_R, new TidesNetworking.UseAbility(AbilitySlot.UTILITY)));
		abilityKeys.add(key("key.tides.active", InputConstants.KEY_V, new TidesNetworking.UseAbility(AbilitySlot.ACTIVE)));
		AbilityClient.init(() -> abilityKeys);
		key("key.tides.capture", InputConstants.KEY_C, new TidesNetworking.Capture());
		// Client-only keys for how the ability display looks.
		hudKey("key.tides.hud_charge_place", InputConstants.KEY_Y, AbilityHud::toggleChargePlace,
				() -> AbilityHud.chargesAtCrosshair() ? "hud.tides.mode.charges_crosshair" : "hud.tides.mode.charges_slot");
		hudKey("key.tides.hud_hide", InputConstants.KEY_U, AbilityHud::toggleHidden,
				() -> AbilityHud.hidden() ? "hud.tides.mode.hidden" : "hud.tides.mode.shown");
		hudKey("key.tides.hud_charges_only", InputConstants.KEY_I, AbilityHud::toggleChargesOnly,
				() -> AbilityHud.chargesOnly() ? "hud.tides.mode.charges_only" : "hud.tides.mode.full");
		modBus.addListener(RegisterKeyMappingsEvent.class, event -> keys.forEach(event::register));
	}

	/** The pull animation of a Farsight's bow matches its quicker draw (the vanilla rule, sped up). */
	private static void quickBowPull() {
		ItemProperties.register(Items.BOW, ResourceLocation.withDefaultNamespace("pull"), (stack, level, entity, seed) ->
				entity == null || entity.getUseItem() != stack ? 0.0F
						: (float) ((stack.getUseDuration(entity) - entity.getUseItemRemainingTicks())
								* Math.max(1, Farsight.drawSpeed(entity)) / 20.0F));
	}

	/** A key that changes the display on this client only, and says what it is now. */
	private void hudKey(String name, int code, Runnable toggle, Supplier<String> message) {
		KeyMapping mapping = new KeyMapping(name, InputConstants.Type.KEYSYM, code, CATEGORY);
		keys.add(mapping);
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (mapping.consumeClick()) {
				toggle.run();
				if (client.player != null) {
					client.player.displayClientMessage(Component.translatable(message.get()), true);
				}
			}
		});
	}

	/** A key that sends one request to the server per press. */
	private KeyMapping key(String name, int code, CustomPacketPayload request) {
		KeyMapping mapping = new KeyMapping(name, InputConstants.Type.KEYSYM, code, CATEGORY);
		keys.add(mapping);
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
