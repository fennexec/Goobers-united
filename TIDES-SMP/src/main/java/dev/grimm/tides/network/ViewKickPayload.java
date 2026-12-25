package dev.grimm.tides.network;

import dev.grimm.tides.TidesSMP;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server to client: a brief widening of the view after a dash. */
public record ViewKickPayload() implements CustomPacketPayload {
	public static final Type<ViewKickPayload> TYPE = new Type<>(TidesSMP.id("view_kick"));
	public static final StreamCodec<ByteBuf, ViewKickPayload> CODEC = StreamCodec.unit(new ViewKickPayload());

	@Override
	public Type<ViewKickPayload> type() {
		return TYPE;
	}
}
