package dev.bellum.net;

import dev.bellum.Bellum;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * The trigger is pulled.
 *
 * @param way  where the barrel points
 * @param seen where those near the aim stand on the shooter's screen, which is a little behind
 */
public record FireC2S(Vec3 way, List<Seen> seen) implements CustomPacketPayload {
	public static final int MOST_SEEN = 4;

	public record Seen(int entity, Vec3 place) {
		static final StreamCodec<RegistryFriendlyByteBuf, Seen> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Seen::entity, Vec3.STREAM_CODEC, Seen::place, Seen::new);
	}

	public static final Type<FireC2S> TYPE = new Type<>(Bellum.id("fire"));
	public static final StreamCodec<RegistryFriendlyByteBuf, FireC2S> CODEC = StreamCodec.composite(Vec3.STREAM_CODEC, FireC2S::way,
			Seen.STREAM_CODEC.apply(ByteBufCodecs.list(MOST_SEEN)), FireC2S::seen, FireC2S::new);

	@Override
	public Type<FireC2S> type() {
		return TYPE;
	}
}
