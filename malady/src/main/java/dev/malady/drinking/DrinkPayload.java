package dev.malady.drinking;

import dev.malady.Malady;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.Optional;

/** From a client: it wants to drink from this water, or, without a place, to stop after this sip. */
public record DrinkPayload(Optional<BlockPos> water) implements CustomPacketPayload {
	public static final Type<DrinkPayload> TYPE = new Type<>(Malady.id("drink"));
	public static final StreamCodec<ByteBuf, DrinkPayload> CODEC = StreamCodec.composite(ByteBufCodecs.optional(BlockPos.STREAM_CODEC), DrinkPayload::water, DrinkPayload::new);

	@Override
	public Type<DrinkPayload> type() {
		return TYPE;
	}
}
