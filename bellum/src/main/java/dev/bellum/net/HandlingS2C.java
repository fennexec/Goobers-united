package dev.bellum.net;

import dev.bellum.Bellum;
import dev.bellum.gun.Handling;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Someone begins to do something with their gun. Everything after that follows from the time. @param pace how many times as long it takes, see {@link dev.bellum.gun.Grip#pace} */
public record HandlingS2C(int player, Handling handling, float pace) implements CustomPacketPayload {
	public static final Type<HandlingS2C> TYPE = new Type<>(Bellum.id("handling"));
	public static final StreamCodec<RegistryFriendlyByteBuf, HandlingS2C> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, HandlingS2C::player, Handling.STREAM_CODEC, HandlingS2C::handling, ByteBufCodecs.FLOAT, HandlingS2C::pace, HandlingS2C::new);

	@Override
	public Type<HandlingS2C> type() {
		return TYPE;
	}
}
