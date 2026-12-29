package dev.grimm.tides.ability;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * A player's running ability state, as game times. Not saved: logging out or dying ends it.
 *
 * @param primedUntil until when the active ability is Primed by a utility used before it, or 0
 */
public record Windows(long primedUntil) {

	public static final Windows NONE = new Windows(0);

	public static final StreamCodec<ByteBuf, Windows> STREAM_CODEC =
			StreamCodec.composite(ByteBufCodecs.VAR_LONG, Windows::primedUntil, Windows::new);

	public Windows primed(long until) {
		return new Windows(until);
	}
}
