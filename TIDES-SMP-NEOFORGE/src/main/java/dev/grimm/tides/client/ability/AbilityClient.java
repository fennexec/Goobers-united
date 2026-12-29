package dev.grimm.tides.client.ability;

import com.google.gson.Gson;
import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.network.AbilityNumbersPayload;
import dev.grimm.tides.client.platform.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;

import java.util.List;
import java.util.function.Supplier;

public final class AbilityClient {

	private AbilityClient() {}

	public static void init(Supplier<List<KeyMapping>> abilityKeys) {
		AbilityHud.keys(abilityKeys);
		AbilityHud.load();
		ClientPlayNetworking.registerGlobalReceiver(AbilityNumbersPayload.TYPE, (payload, context) ->
		{
			TidesConfig sent = new Gson().fromJson(payload.json(), TidesConfig.class);
			AbilityHud.parryMax(sent.classes != null ? sent.classes.parryMax : 5);
			AbilityHud.resonanceMax(sent.resonance != null && sent.resonance.enabled ? sent.resonance.max : 0);
		});
	}
}
