package dev.bellum.net;

import dev.bellum.Bellum;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** One may work at this bench now. */
public record BenchS2C(BlockPos pos) implements CustomPacketPayload {
	public static final Type<BenchS2C> TYPE = new Type<>(Bellum.id("bench_open"));
	public static final StreamCodec<RegistryFriendlyByteBuf, BenchS2C> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, BenchS2C::pos, BenchS2C::new);

	@Override
	public Type<BenchS2C> type() {
		return TYPE;
	}
}
