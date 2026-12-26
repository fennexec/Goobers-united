package dev.malady.hunting;

import dev.malady.treatment.Treatment;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.List;

/**
 * What one sees of a hurt pet.
 *
 * @param blood % that is left
 * @param needs what helps it, the most urgent first; empty if it only has to rest
 */
public record PetHurt(int blood, List<Treatment> needs) {
	static final StreamCodec<ByteBuf, PetHurt> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, PetHurt::blood,
			ByteBufCodecs.VAR_INT.map(i -> Treatment.values()[Math.floorMod(i, Treatment.values().length)], Treatment::ordinal).apply(ByteBufCodecs.list(16)), PetHurt::needs, PetHurt::new);
}
