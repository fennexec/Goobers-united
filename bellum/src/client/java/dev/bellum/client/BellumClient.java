package dev.bellum.client;

import dev.bellum.Bellum;
import dev.bellum.client.bench.BenchClient;
import dev.bellum.client.effect.Effects;
import dev.bellum.client.gun.GunClient;
import dev.bellum.client.gun.HandlingClient;
import dev.bellum.client.model.GunLooks;
import dev.bellum.client.model.HeldModel;
import dev.bellum.client.model.Models;
import dev.bellum.net.HandlingS2C;
import dev.bellum.net.ImpactS2C;
import dev.bellum.net.ShotS2C;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.renderer.item.properties.conditional.ConditionalItemModelProperties;
import net.minecraft.client.renderer.special.SpecialModelRenderers;
import net.minecraft.world.entity.player.Player;

public final class BellumClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		SpecialModelRenderers.ID_MAPPER.put(Bellum.id("geo"), HeldModel.Unbaked.CODEC);
		ConditionalItemModelProperties.ID_MAPPER.put(Bellum.id("gun"), GunLooks.CODEC);
		Models.register();
		GunClient.register();
		BenchClient.register();
		ClientPlayNetworking.registerGlobalReceiver(ShotS2C.TYPE, (payload, context) -> Effects.othersShot(payload));
		ClientPlayNetworking.registerGlobalReceiver(ImpactS2C.TYPE, (payload, context) -> Effects.impact(payload));
		ClientPlayNetworking.registerGlobalReceiver(HandlingS2C.TYPE, (payload, context) -> {
			if (context.player().level().getEntity(payload.player()) instanceof Player player) {
				HandlingClient.begin(player, payload.handling(), payload.pace());
			}
		});
	}
}
