package dev.malady.treatment;

import dev.malady.Malady;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** From a client: the treatment by hand is done, and how well, 0 to 1. Below 0 the player gave up. */
public record TreatResultPayload(float well) implements CustomPacketPayload {
	public static final Type<TreatResultPayload> TYPE = new Type<>(Malady.id("treat_result"));
	public static final StreamCodec<ByteBuf, TreatResultPayload> CODEC = StreamCodec.composite(ByteBufCodecs.FLOAT, TreatResultPayload::well, TreatResultPayload::new);

	@Override
	public Type<TreatResultPayload> type() {
		return TYPE;
	}
}
