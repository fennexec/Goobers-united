package dev.grimm.tides.network;

import dev.grimm.tides.platform.ServerPlayConnectionEvents;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.patron.AbilitySlot;
import io.netty.buffer.ByteBuf;
import dev.grimm.tides.platform.PayloadTypeRegistry;
import dev.grimm.tides.platform.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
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

	/** In the abilities menu: put this known ability in its slot, or take it out if it is there. */
	public record ChooseAbility(ResourceLocation ability) implements CustomPacketPayload {
		public static final Type<ChooseAbility> TYPE = new Type<>(TidesSMP.id("choose_ability"));
		static final StreamCodec<ByteBuf, ChooseAbility> CODEC = ResourceLocation.STREAM_CODEC.map(ChooseAbility::new,
				ChooseAbility::ability);

		@Override
		public Type<ChooseAbility> type() {
			return TYPE;
		}
	}

	/** The capture key, part of Call the Fallen: mark the creature being looked at. */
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
		PayloadTypeRegistry.clientboundPlay().register(AbilityNumbersPayload.TYPE, AbilityNumbersPayload.CODEC);
		ServerPlayConnectionEvents.JOIN.register((listener, sender, server) -> {
			if (ServerPlayNetworking.canSend(listener.player, AbilityNumbersPayload.TYPE)) {
				ServerPlayNetworking.send(listener.player, new AbilityNumbersPayload(new com.google.gson.Gson().toJson(TidesConfig.get())));
			}
		});
		PayloadTypeRegistry.serverboundPlay().register(OpenEquipment.TYPE, OpenEquipment.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(UseAbility.TYPE, UseAbility.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ReleaseAbility.TYPE, ReleaseAbility.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(Capture.TYPE, Capture.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ChooseAbility.TYPE, ChooseAbility.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(OpenEquipment.TYPE, (payload, context) -> {
			if (!context.player().isSpectator()) {
				EquipmentMenu.open(context.player());
			}
		});
		ServerPlayNetworking.registerGlobalReceiver(ChooseAbility.TYPE, (payload, context) -> {
			// Only from the open menu, which closes itself in combat.
			if (context.player().containerMenu instanceof EquipmentMenu) {
				var choice = dev.grimm.tides.ability.LoadoutService.choose(context.player(), payload.ability());
				if (choice == dev.grimm.tides.ability.LoadoutService.Choice.IN_COMBAT) {
					EquipmentMenu.refuseInCombat(context.player());
				}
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
		// NOT_READY already told the player why (the gauge is empty).
		if (result != AbilityService.Result.SUCCESS && result != AbilityService.Result.NOT_READY) {
			player.displayClientMessage(Component.translatable(
					"message.tides.ability." + result.name().toLowerCase(Locale.ROOT)), true);
		}
		return result;
	}
}
