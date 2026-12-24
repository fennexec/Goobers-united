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
 * @param bleeding blood lost now if nothing covered it, % a minute; see {@link #flow()}
 * @param care     what was done for it
 */
public record Injury(InjuryType type, BodyPart part, float severity, float bleeding, Care care) {
	private static final float DIRT_PER_MINUTE = 5;
	/** What a healthy body does against an infection, a minute. */
	private static final float IMMUNITY = 3;
	private static final float ANTIBIOTICS = 18;
	/** From here on an infection does not go away without help. */
	public static final float SPREADING = 50;

	public static final Codec<Injury> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			InjuryType.CODEC.fieldOf("type").forGetter(Injury::type),
			BodyPart.CODEC.fieldOf("part").forGetter(Injury::part),
			Codec.floatRange(0, 100).fieldOf("severity").forGetter(Injury::severity),
			Codec.floatRange(0, 100).optionalFieldOf("bleeding", 0f).forGetter(Injury::bleeding),
			Care.CODEC.optionalFieldOf("care", Care.NONE).forGetter(Injury::care)
	).apply(instance, Injury::new));

	public static final StreamCodec<ByteBuf, Injury> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.idMapper(i -> InjuryType.values()[Math.floorMod(i, InjuryType.values().length)], InjuryType::ordinal), Injury::type,
			ByteBufCodecs.idMapper(i -> BodyPart.values()[Math.floorMod(i, BodyPart.values().length)], BodyPart::ordinal), Injury::part,
			ByteBufCodecs.FLOAT, Injury::severity,
			ByteBufCodecs.FLOAT, Injury::bleeding,
			Care.STREAM_CODEC, Injury::care,
			Injury::new);

	/** How well a body heals. The factors are 1 for a healthy one that stands around. */
	record Healing(float minutes, float healing, float clotting, float germs, boolean antibiotics) {
	}

	/** A fresh wound. */
	public static Injury fresh(InjuryType type, BodyPart part, float severity) {
		float kept = Math.clamp(severity, 5, 100);
		return new Injury(type, part, kept, type.bleeding() * kept / 100, Care.NONE);
	}

	/** With an arrow or the like still in it. */
	public Injury lodged() {
		return withCare(care.withLodged(true));
	}

	Injury worse(Injury more) {
		return new Injury(type, part, Math.min(100, severity + more.severity), Math.min(type.bleeding(), bleeding + more.bleeding), care.reopened());
	}

	public Injury withBleeding(float amount) {
		return new Injury(type, part, severity, Math.clamp(amount, 0, 100), care);
	}

	public Injury withCare(Care care) {
		return new Injury(type, part, severity, bleeding, care);
	}

	/** Blood really lost now, % a minute. */
	public float flow() {
		float through = care.dressing().flow();
		through += (1 - through) * 0.4f * (1 - care.dressedWell()) * (care.dressed() ? 1 : 0);
		return bleeding * through * (care.lodged() ? 0.5f : 1);
	}

	/** Whether germs can get in. */
	public boolean open() {
		return type.germs() > 0;
	}

	public boolean infected() {
		return care.infection() >= 25;
	}

	float pain() {
		return type.pain() * severity / 100 * (care.closed() ? 0.6f : 1) + (care.lodged() ? 10 : 0) + care.infection() / 4;
	}

	float impairment() {
		boolean bone = type == InjuryType.BROKEN_BONE;
		return type.impairment() * (bone ? Math.max(0.4f, severity / 100) * (care.closed() ? 0.6f : 1) : severity / 100);
	}

	/** How much faster it heals by what was done for it. */
	private float careFactor() {
		if (care.lodged()) {
			return 0;
		}
		float closed = !care.closed() ? 1 : switch (type) {
			case BROKEN_BONE -> 2.5f + 3 * care.closedWell();
			case BURN, FROSTBITE -> 1.5f + 1.2f * care.closedWell();
			default -> 1.2f + care.closedWell();
		};
		float dressed = !care.dressed() || care.dirty() ? 1 : type == InjuryType.BROKEN_BONE ? 2.5f : 1.5f;
		return closed * dressed * (1 - care.infection() / 100);
	}

	/** After some time. */
	Injury later(Healing with) {
		float left = severity - type.healing() * with.healing * careFactor() * with.minutes;
		float bleeds = bleeding - type.clotting() * with.clotting * (care.dressed() ? 1.5f : 1) * with.minutes;
		float dirt = care.dressed() ? care.dirt() + (DIRT_PER_MINUTE + flow()) * with.minutes : 0;
		float infection = 0;
		if (open()) {
			float exposed = (care.dressed() ? care.dirty() ? 1.2f : 0.3f : 1)
					* (care.cleaned() == 2 ? 0.15f : care.cleaned() == 1 ? 0.4f : care.closed() ? 1.5f : 1) // dirt sewn in is worse
					* (care.lodged() ? 1.5f : 1);
			float defence = (care.infection() < SPREADING ? IMMUNITY : 0) + (with.antibiotics ? ANTIBIOTICS : 0);
			float spreading = care.infection() < SPREADING ? 0 : 3;
			infection = care.infection() + ((type.germs() * exposed + spreading) * with.germs - defence) * with.minutes;
		}
		return new Injury(type, part, Math.max(0, left), Math.max(0, bleeds),
				new Care(care.lodged(), care.cleaned(), care.closed(), care.dressing(), dirt, infection, care.closedWell(), care.dressedWell()));
	}
}
