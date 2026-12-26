package dev.malady.hunting;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.List;

/**
 * What a dead animal tells to whoever looks at it.
 *
 * @param died    in game time
 * @param ran     how many blocks it got after the first shot
 * @param lived   and for how many seconds
 * @param meat    the part of its meat that is good, 0 to 1
 * @param hide    whether the hide is worth taking
 */
public record Carcass(List<Shot> shots, long died, float ran, int lived, float meat, boolean hide) {
	/** For so long it lies there, in ticks. */
	public static final int KEEPS = 6000;

	static final Codec<Carcass> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Shot.CODEC.listOf().fieldOf("shots").forGetter(Carcass::shots),
			Codec.LONG.fieldOf("died").forGetter(Carcass::died),
			Codec.FLOAT.fieldOf("ran").forGetter(Carcass::ran),
			Codec.INT.fieldOf("lived").forGetter(Carcass::lived),
			Codec.FLOAT.fieldOf("meat").forGetter(Carcass::meat),
			Codec.BOOL.fieldOf("hide").forGetter(Carcass::hide)
	).apply(instance, Carcass::new));
	static final StreamCodec<RegistryFriendlyByteBuf, Carcass> STREAM_CODEC = StreamCodec.composite(
			Shot.STREAM_CODEC.apply(ByteBufCodecs.list(16)), Carcass::shots, ByteBufCodecs.VAR_LONG, Carcass::died, ByteBufCodecs.FLOAT, Carcass::ran,
			ByteBufCodecs.VAR_INT, Carcass::lived, ByteBufCodecs.FLOAT, Carcass::meat, ByteBufCodecs.BOOL, Carcass::hide, Carcass::new);

	/** Killed with one good shot. */
	public boolean clean() {
		return shots.size() == 1 && meat >= 1 && hide;
	}
}
