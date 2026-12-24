package dev.malady.injury;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * One wound.
 *
 * @param severity 100 is the worst; it falls as the wound heals, and at 0 the wound is gone
 * @param bleeding blood lost now, % a minute
 */
public record Injury(InjuryType type, BodyPart part, float severity, float bleeding) {
	public static final Codec<Injury> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			InjuryType.CODEC.fieldOf("type").forGetter(Injury::type),
			BodyPart.CODEC.fieldOf("part").forGetter(Injury::part),
			Codec.floatRange(0, 100).fieldOf("severity").forGetter(Injury::severity),
			Codec.floatRange(0, 100).optionalFieldOf("bleeding", 0f).forGetter(Injury::bleeding)
	).apply(instance, Injury::new));

	public static final StreamCodec<ByteBuf, Injury> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.idMapper(i -> InjuryType.values()[Math.floorMod(i, InjuryType.values().length)], InjuryType::ordinal), Injury::type,
			ByteBufCodecs.idMapper(i -> BodyPart.values()[Math.floorMod(i, BodyPart.values().length)], BodyPart::ordinal), Injury::part,
			ByteBufCodecs.FLOAT, Injury::severity,
			ByteBufCodecs.FLOAT, Injury::bleeding,
			Injury::new);

	/** A fresh wound. */
	public static Injury fresh(InjuryType type, BodyPart part, float severity) {
		float kept = Math.clamp(severity, 5, 100);
		return new Injury(type, part, kept, type.bleeding() * kept / 100);
	}

	Injury worse(Injury more) {
		return new Injury(type, part, Math.min(100, severity + more.severity), Math.min(type.bleeding(), bleeding + more.bleeding));
	}

	Injury withBleeding(float amount) {
		return new Injury(type, part, severity, Math.max(0, amount));
	}

	/** After some minutes. */
	Injury later(float minutes, float healing, float clotting) {
		return new Injury(type, part, Math.max(0, severity - type.healing() * healing * minutes), Math.max(0, bleeding - type.clotting() * clotting * minutes));
	}
}
