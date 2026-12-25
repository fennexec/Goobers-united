package dev.malady.agility;

import dev.malady.Malady;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** From a client: it goes over something now. */
public record MovePayload(Move move) implements CustomPacketPayload {
	public static final Type<MovePayload> TYPE = new Type<>(Malady.id("move"));
	public static final StreamCodec<RegistryFriendlyByteBuf, MovePayload> CODEC = Move.CODEC.map(MovePayload::new, MovePayload::move);

	@Override
	public Type<MovePayload> type() {
		return TYPE;
	}
}
