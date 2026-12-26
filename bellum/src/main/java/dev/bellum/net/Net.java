package dev.bellum.net;

import dev.bellum.bench.BenchEntity;
import dev.bellum.gun.Aiming;
import dev.bellum.gun.Guns;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

public final class Net {
	private Net() {
	}

	public static void register() {
		PayloadTypeRegistry.playS2C().register(ShotS2C.TYPE, ShotS2C.CODEC);
		PayloadTypeRegistry.playS2C().register(ImpactS2C.TYPE, ImpactS2C.CODEC);
		PayloadTypeRegistry.playS2C().register(HandlingS2C.TYPE, HandlingS2C.CODEC);
		PayloadTypeRegistry.playS2C().register(BenchS2C.TYPE, BenchS2C.CODEC);
		PayloadTypeRegistry.playC2S().register(BenchC2S.TYPE, BenchC2S.CODEC);
		PayloadTypeRegistry.playC2S().register(FireC2S.TYPE, FireC2S.CODEC);
		PayloadTypeRegistry.playC2S().register(HandlingC2S.TYPE, HandlingC2S.CODEC);
		PayloadTypeRegistry.playC2S().register(AimC2S.TYPE, AimC2S.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(BenchC2S.TYPE, (payload, context) -> {
			if (context.player().level().isLoaded(payload.pos()) && context.player().level().getBlockEntity(payload.pos()) instanceof BenchEntity bench) {
				bench.hear(context.player(), payload);
			}
		});
		ServerPlayNetworking.registerGlobalReceiver(FireC2S.TYPE, (payload, context) -> Guns.fire(context.player(), payload.way(), payload.seen()));
		ServerPlayNetworking.registerGlobalReceiver(HandlingC2S.TYPE, (payload, context) -> Guns.begin(context.player(), payload.handling()));
		ServerPlayNetworking.registerGlobalReceiver(AimC2S.TYPE, (payload, context) -> Aiming.set(context.player(), payload.aims()));
	}
}
