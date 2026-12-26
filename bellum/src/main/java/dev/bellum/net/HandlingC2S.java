package dev.bellum.net;

import dev.bellum.Bellum;
import dev.bellum.gun.Handling;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record HandlingC2S(Handling handling) implements CustomPacketPayload {
	public static final Type<HandlingC2S> TYPE = new Type<>(Bellum.id("handle"));
	public static final StreamCodec<RegistryFriendlyByteBuf, HandlingC2S> CODEC = StreamCodec.composite(Handling.STREAM_CODEC, HandlingC2S::handling, HandlingC2S::new);

	@Override
	public Type<HandlingC2S> type() {
		return TYPE;
	}
}
