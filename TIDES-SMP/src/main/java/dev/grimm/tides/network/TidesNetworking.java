package dev.grimm.tides.network;

import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.patron.AbilitySlot;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

import java.util.Locale;

/** Client requests. They carry intent only; the server decides what happens. */
public final class TidesNetworking {

	public record OpenEquipment() implements CustomPacketPayload {
		public static final Type<OpenEquipment> TYPE = new Type<>(TidesSMP.id("open_equipment"));
		static final StreamCodec<ByteBuf, OpenEquipment> CODEC = StreamCodec.unit(new OpenEquipment());

		@Override
		public Type<OpenEquipment> type() {
			return TYPE;
		}
	}

	public record UseAbility(AbilitySlot slot) implements CustomPacketPayload {
		public static final Type<UseAbility> TYPE = new Type<>(TidesSMP.id("use_ability"));
		static final StreamCodec<ByteBuf, UseAbility> CODEC = ByteBufCodecs.BOOL.map(
				active -> new UseAbility(active ? AbilitySlot.ACTIVE : AbilitySlot.UTILITY),
				payload -> payload.slot() == AbilitySlot.ACTIVE);

		@Override
		public Type<UseAbility> type() {
			return TYPE;
		}
	}

	/** The Wraith's capture key: mark the creature being looked at. */
	public record Capture() implements CustomPacketPayload {
		public static final Type<Capture> TYPE = new Type<>(TidesSMP.id("capture"));
		static final StreamCodec<ByteBuf, Capture> CODEC = StreamCodec.unit(new Capture());

		@Override
		public Type<Capture> type() {
			return TYPE;
		}
	}

	/** The key of an ability was let go (for abilities that differ when held). */
	public record ReleaseAbility(AbilitySlot slot) implements CustomPacketPayload {
		public static final Type<ReleaseAbility> TYPE = new Type<>(TidesSMP.id("release_ability"));
		static final StreamCodec<ByteBuf, ReleaseAbility> CODEC = ByteBufCodecs.BOOL.map(
				active -> new ReleaseAbility(active ? AbilitySlot.ACTIVE : AbilitySlot.UTILITY),
				payload -> payload.slot() == AbilitySlot.ACTIVE);

		@Override
		public Type<ReleaseAbility> type() {
			return TYPE;
		}
	}

	private TidesNetworking() {}

	public static void init() {
		PayloadTypeRegistry.clientboundPlay().register(BloodSightPayload.TYPE, BloodSightPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ViewKickPayload.TYPE, ViewKickPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(AbilityNumbersPayload.TYPE, AbilityNumbersPayload.CODEC);
		ServerPlayConnectionEvents.JOIN.register((listener, sender, server) -> {
			if (ServerPlayNetworking.canSend(listener.player, AbilityNumbersPayload.TYPE)) {
				sender.sendPacket(new AbilityNumbersPayload(new com.google.gson.Gson().toJson(TidesConfig.get())));
			}
		});
		PayloadTypeRegistry.clientboundPlay().register(TotemRevealPayload.TYPE, TotemRevealPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(OpenEquipment.TYPE, OpenEquipment.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(UseAbility.TYPE, UseAbility.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ReleaseAbility.TYPE, ReleaseAbility.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(Capture.TYPE, Capture.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(OpenEquipment.TYPE, (payload, context) -> {
			if (!context.player().isSpectator()) {
				EquipmentMenu.open(context.player());
			}
		});
		ServerPlayNetworking.registerGlobalReceiver(Capture.TYPE,
				(payload, context) -> dev.grimm.tides.patron.abilities.Wraith.capture(context.player()));
		ServerPlayNetworking.registerGlobalReceiver(ReleaseAbility.TYPE,
				(payload, context) -> AbilityService.release(context.player(), payload.slot()));
		ServerPlayNetworking.registerGlobalReceiver(UseAbility.TYPE,
				(payload, context) -> useAbility(context.player(), payload.slot()));
	}

	/** Use an ability and tell the player why if nothing happened. */
	public static AbilityService.Result useAbility(ServerPlayer player, AbilitySlot slot) {
		AbilityService.Result result = AbilityService.activate(player, slot);
		if (result != AbilityService.Result.SUCCESS) {
			player.sendOverlayMessage(Component.translatable(
					"message.tides.ability." + result.name().toLowerCase(Locale.ROOT)));
		}
		return result;
	}
}
