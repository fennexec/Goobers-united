package dev.malady.agility;

import dev.malady.Malady;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** From a client: it runs through a door. */
public record BargePayload(BlockPos door) implements CustomPacketPayload {
	public static final Type<BargePayload> TYPE = new Type<>(Malady.id("barge"));
	public static final StreamCodec<RegistryFriendlyByteBuf, BargePayload> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, BargePayload::door, BargePayload::new);

	@Override
	public Type<BargePayload> type() {
		return TYPE;
	}
}
