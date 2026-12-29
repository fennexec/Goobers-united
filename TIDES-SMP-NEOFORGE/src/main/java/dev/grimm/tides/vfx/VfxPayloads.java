package dev.grimm.tides.vfx;

import dev.grimm.tides.TidesSMP;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** Server to client: one message starts an effect; clients animate it themselves. */
public final class VfxPayloads {

	/**
	 * Entity IDs let clients follow moving entities; the positions are used when an entity is not
	 * known to a client or has gone.
	 */
	/** A position, exactly. */
	static final StreamCodec<ByteBuf, Vec3> VEC3 = StreamCodec.composite(
			ByteBufCodecs.DOUBLE, Vec3::x, ByteBufCodecs.DOUBLE, Vec3::y, ByteBufCodecs.DOUBLE, Vec3::z, Vec3::new);

	public record Play(int instance, ResourceLocation effect, int sourceId, Vec3 sourcePos, int targetId, Vec3 targetPos)
			implements CustomPacketPayload {
		public static final Type<Play> TYPE = new Type<>(TidesSMP.id("vfx_play"));
		public static final StreamCodec<ByteBuf, Play> CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_INT, Play::instance,
				ResourceLocation.STREAM_CODEC, Play::effect,
				ByteBufCodecs.VAR_INT, Play::sourceId,
				VEC3, Play::sourcePos,
				ByteBufCodecs.VAR_INT, Play::targetId,
				VEC3, Play::targetPos,
				Play::new);

		@Override
		public Type<Play> type() {
			return TYPE;
		}
	}

	public record Stop(int instance) implements CustomPacketPayload {
		public static final Type<Stop> TYPE = new Type<>(TidesSMP.id("vfx_stop"));
		public static final StreamCodec<ByteBuf, Stop> CODEC = ByteBufCodecs.VAR_INT.map(Stop::new, Stop::instance);

		@Override
		public Type<Stop> type() {
			return TYPE;
		}
	}

	private VfxPayloads() {}
}
