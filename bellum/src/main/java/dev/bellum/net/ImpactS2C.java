package dev.bellum.net;

import dev.bellum.Bellum;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.util.ByIdMap;
import net.minecraft.world.phys.Vec3;

/**
 * A bullet has met something.
 *
 * @param out   away from the surface
 * @param state the id of the block, 0 for a body
 */
public record ImpactS2C(Kind kind, Vec3 place, Vec3 out, BlockPos pos, int state) implements CustomPacketPayload {
	public enum Kind {
		HIT, EXIT, RICOCHET, FLESH, SPLASH,
		/** Held by what someone wears. */
		ARMOR;

		static final StreamCodec<ByteBuf, Kind> STREAM_CODEC = ByteBufCodecs.idMapper(ByIdMap.continuous(Kind::ordinal, values(), ByIdMap.OutOfBoundsStrategy.ZERO), Kind::ordinal);
	}

	public static final Type<ImpactS2C> TYPE = new Type<>(Bellum.id("impact"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ImpactS2C> CODEC = StreamCodec.composite(Kind.STREAM_CODEC, ImpactS2C::kind, Vec3.STREAM_CODEC, ImpactS2C::place,
			Vec3.STREAM_CODEC, ImpactS2C::out, BlockPos.STREAM_CODEC, ImpactS2C::pos, ByteBufCodecs.VAR_INT, ImpactS2C::state, ImpactS2C::new);

	@Override
	public Type<ImpactS2C> type() {
		return TYPE;
	}
}
