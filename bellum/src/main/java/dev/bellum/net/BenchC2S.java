package dev.bellum.net;

import dev.bellum.Bellum;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.util.ByIdMap;

/**
 * What someone does at a bench.
 *
 * @param act   which piece of work it is about
 * @param value percent: how far it is, or how well it was done; to begin, MAKE or CLEAN
 */
public record BenchC2S(BlockPos pos, What what, int act, int value) implements CustomPacketPayload {
	public static final int MAKE = 0;
	public static final int CLEAN = 1;

	public enum What {
		BEGIN, PROGRESS, DONE, LEAVE;

		static final StreamCodec<ByteBuf, What> STREAM_CODEC = ByteBufCodecs.idMapper(ByIdMap.continuous(What::ordinal, values(), ByIdMap.OutOfBoundsStrategy.ZERO), What::ordinal);
	}

	public static final Type<BenchC2S> TYPE = new Type<>(Bellum.id("bench"));
	public static final StreamCodec<RegistryFriendlyByteBuf, BenchC2S> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, BenchC2S::pos, What.STREAM_CODEC, BenchC2S::what,
			ByteBufCodecs.VAR_INT, BenchC2S::act, ByteBufCodecs.VAR_INT, BenchC2S::value, BenchC2S::new);

	@Override
	public Type<BenchC2S> type() {
		return TYPE;
	}
}
