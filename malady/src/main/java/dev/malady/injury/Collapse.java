package dev.malady.injury;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * A player lies unconscious.
 *
 * @param seconds  since the fall; counted, so that it stands still while the player is away
 * @param unseen   monsters take the player for dead
 * @param help     how far another player is with helping, 0 to {@link Trauma#HELP_NEEDED}
 */
public record Collapse(int seconds, boolean unseen, int help) {
	public static final Codec<Collapse> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.INT.fieldOf("seconds").forGetter(Collapse::seconds),
			Codec.BOOL.fieldOf("unseen").forGetter(Collapse::unseen),
			Codec.INT.optionalFieldOf("help", 0).forGetter(Collapse::help)
	).apply(instance, Collapse::new));

	public static final StreamCodec<ByteBuf, Collapse> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, Collapse::seconds, ByteBufCodecs.BOOL, Collapse::unseen, ByteBufCodecs.VAR_INT, Collapse::help, Collapse::new);
}
