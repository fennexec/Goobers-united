package dev.malady.hunting;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.malady.anatomy.Organ;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ExtraCodecs;
import org.joml.Vector3f;

import java.util.List;

/**
 * One way through an animal, kept to be looked at later.
 *
 * @param in     where it went in, in the pixels of {@link dev.malady.anatomy.Anatomy}, on the body as it stands
 * @param out    where it ended or came out
 * @param organs what lay on it
 * @param far    from how many blocks away
 */
public record Shot(Vector3f in, Vector3f out, List<Organ> organs, float far) {
	static final Codec<Shot> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			ExtraCodecs.VECTOR3F.fieldOf("in").forGetter(Shot::in),
			ExtraCodecs.VECTOR3F.fieldOf("out").forGetter(Shot::out),
			Organ.CODEC.listOf().fieldOf("organs").forGetter(Shot::organs),
			Codec.FLOAT.fieldOf("far").forGetter(Shot::far)
	).apply(instance, Shot::new));
	static final StreamCodec<RegistryFriendlyByteBuf, Shot> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.VECTOR3F, Shot::in, ByteBufCodecs.VECTOR3F, Shot::out,
			ByteBufCodecs.VAR_INT.map(i -> Organ.values()[Math.floorMod(i, Organ.values().length)], Organ::ordinal).apply(ByteBufCodecs.list(32)), Shot::organs,
			ByteBufCodecs.FLOAT, Shot::far, Shot::new);
}
