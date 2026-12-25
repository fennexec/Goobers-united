package dev.grimm.tides.client.ability;

import com.google.gson.Gson;
import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.client.menu.AbilityGuide;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.network.AbilityNumbersPayload;
import dev.grimm.tides.network.BloodSightPayload;
import dev.grimm.tides.network.TotemRevealPayload;
import dev.grimm.tides.network.ViewKickPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;

import java.util.List;
import java.util.function.Supplier;

public final class AbilityClient {

	private AbilityClient() {}

	public static void init(Supplier<List<KeyMapping>> abilityKeys) {
		AbilityHud.keys(abilityKeys);
		AbilityHud.load();
		HudElementRegistry.addLast(TidesSMP.id("abilities"), AbilityHud::draw);
		ClientPlayNetworking.registerGlobalReceiver(BloodSightPayload.TYPE,
				(payload, context) -> BloodSight.show(payload.entities()));
		ClientPlayNetworking.registerGlobalReceiver(ViewKickPayload.TYPE, (payload, context) -> ViewKick.start());
		ClientPlayNetworking.registerGlobalReceiver(TotemRevealPayload.TYPE,
				(payload, context) -> context.player().displayItemActivation(payload.totem()));
		ClientPlayNetworking.registerGlobalReceiver(AbilityNumbersPayload.TYPE, (payload, context) ->
		{
			TidesConfig sent = new Gson().fromJson(payload.json(), TidesConfig.class);
			AbilityGuide.numbers(sent.abilities);
			AbilityHud.parryMax(sent.classes != null ? sent.classes.parryMax : 5);
			AbilityHud.resonanceMax(sent.resonance != null && sent.resonance.enabled ? sent.resonance.max : 0);
		});
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			BloodSight.tick(client);
			ViewKick.tick();
		});
	}
}
