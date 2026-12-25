package dev.malady.agility;

import dev.malady.Malady;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** From a client: it holds on to an edge, or not any more. */
public record HangPayload(Action action, float yaw, float top) implements CustomPacketPayload {
	public enum Action {
		CATCH, DROP, LEAP
	}

	public static final Type<HangPayload> TYPE = new Type<>(Malady.id("hang"));
	public static final StreamCodec<RegistryFriendlyByteBuf, HangPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT.map(i -> Action.values()[Math.floorMod(i, 3)], Action::ordinal), HangPayload::action, ByteBufCodecs.FLOAT, HangPayload::yaw, ByteBufCodecs.FLOAT, HangPayload::top,
			HangPayload::new);

	@Override
	public Type<HangPayload> type() {
		return TYPE;
	}
}
