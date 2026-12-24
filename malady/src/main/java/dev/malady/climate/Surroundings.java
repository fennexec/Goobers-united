package dev.malady.climate;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What the weather is like for one player.
 *
 * @param air     temperature of the air, or of the water one is in, °C, with the warmth of fires near by
 * @param feels   what it feels like, with wind and sun, °C
 * @param wind    m/s, as much of it as gets here
 * @param drying  how fast wet clothes dry, % a second
 * @param open    how open it is to the wind, 0 to 1
 * @param room    blocks of air in the closed room one is in, or 0
 * @param comfort -1 far too cold for these clothes, 0 just right, 1 far too hot
 */
public record Surroundings(float air, float feels, float wind, float drying, float open, int room, float comfort) {
	public static final StreamCodec<ByteBuf, Surroundings> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.FLOAT, Surroundings::air,
			ByteBufCodecs.FLOAT, Surroundings::feels,
			ByteBufCodecs.FLOAT, Surroundings::wind,
			ByteBufCodecs.FLOAT, Surroundings::drying,
			ByteBufCodecs.FLOAT, Surroundings::open,
			ByteBufCodecs.VAR_INT, Surroundings::room,
			ByteBufCodecs.FLOAT, Surroundings::comfort,
			Surroundings::new);

	/** A mild day indoors. */
	public static final Surroundings MILD = new Surroundings(20, 20, 0, 0.3f, 1, 0, 0);

	Surroundings withComfort(float comfort) {
		return new Surroundings(air, feels, wind, drying, open, room, comfort);
	}

	/** "room" if it is closed, "sheltered" with some walls or a roof, or "outside". */
	public String shelter() {
		return room > 0 ? "room" : open < 0.7f ? "sheltered" : "outside";
	}
}
