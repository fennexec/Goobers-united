package dev.malady.injury;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.malady.anatomy.Organ;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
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
	/** With something overlooked in it a wound gets no better than this. */
	private static final float NEVER_HEALS = 10;
	/** Air beside a hole in the lung, a minute, at severity 60. */
	private static final float AIR = 12;
	/** From here on the lung is pressed together. */
	public static final float PRESSED = 50;
	/** A limb without blood: after eight minutes it begins to die. */
	private static final float BLOODLESS = 12;
	private static final float DIES = 4;
	/** Pressed or tied off, blood clots so many times as fast. */
	private static final float STILL = 4;
	/** How much it hurts to lie there with an open body, beside all else. */
	private static final float OPENED = 25;
	/** Germs in it, a minute. */
	private static final float EXPOSED = 14;
	/** How fast that infects it at least, however clean it is; three of it the body copes with. */
	private static final float OVERLOOKED = 6;

	public static final Codec<Injury> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			InjuryType.CODEC.fieldOf("type").forGetter(Injury::type),
			BodyPart.CODEC.fieldOf("part").forGetter(Injury::part),
			Codec.floatRange(0, 100).fieldOf("severity").forGetter(Injury::severity),
			Codec.floatRange(0, 100).optionalFieldOf("bleeding", 0f).forGetter(Injury::bleeding),
			Care.CODEC.optionalFieldOf("care", Care.NONE).forGetter(Injury::care)
	).apply(instance, Injury::new));

	public static final StreamCodec<ByteBuf, Injury> STREAM_CODEC = StreamCodec.composite(
			InjuryType.STREAM_CODEC, Injury::type,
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

	/** With so many of something still in it. */
	public Injury lodged(ForeignBody body, int count) {
		return withCare(care.withStuck(Lodged.of(body, count)));
	}

	/** Whether it is clear by now that something was overlooked in it: it festers, or it just does not heal. */
	public boolean leftInside() {
		return hides() && (infected() || severity <= NEVER_HEALS + 5);
	}

	private boolean hides() {
		return open() && care.stuck().missed() > 0;
	}

	Injury worse(Injury more) {
		return new Injury(type, part, Math.min(100, severity + more.severity), Math.min(type.bleeding(), bleeding + more.bleeding), care.reopened().withStuck(care.stuck().and(more.care.stuck())));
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

	/** Whether one knows what it is, rather than only that something is wrong inside. */
	public boolean known() {
		return !type.hidden() || care.found();
	}

	/** What it is called by those who do not know more. */
	public Component title() {
		return known() ? type.title() : Component.translatable("malady.injury.inside");
	}

	/** How much of the breath it takes, 0 to 1. */
	float breathless() {
		return type.organ() != Organ.LEFT_LUNG ? 0 : Math.min(0.9f, severity / 200 + care.strain() / 150);
	}

	/** Whether germs can get in from outside. */
	public boolean open() {
		return type.organ() == null && type.germs() > 0;
	}

	public boolean infected() {
		return care.infection() >= 25;
	}

	float pain() {
		return (care.opened() ? OPENED : 0) + type.pain() * severity / 100 * (care.closed() ? 0.6f : 1) + care.stuck().pain() + care.infection() / 4;
	}

	float impairment() {
		boolean bone = type.bone();
		return type.impairment() * (bone ? Math.max(0.4f, severity / 100) * (care.closed() ? 0.6f : 1) : severity / 100);
	}

	/** How much faster it heals by what was done for it. */
	private float careFactor() {
		if (care.lodged()) {
			return 0;
		}
		float closed = !care.closed() ? 1 : switch (type.closing()) {
			case SPLINT -> 2.5f + 3 * care.closedWell();
			case BURN_SALVE, WARMTH -> 1.5f + 1.2f * care.closedWell();
			default -> 1.2f + care.closedWell();
		};
		float dressed = !care.dressed() || care.dirty() ? 1 : type.bone() ? 2.5f : 1.5f;
		return (hides() ? 0.5f : 1) * closed * dressed * (1 - care.infection() / 100);
	}

	/** After some time. */
	Injury later(Healing with) {
		if (type.organ() != null) {
			return laterInside(with);
		}
		float left = severity - type.healing() * with.healing * careFactor() * with.minutes;
		if (hides()) {
			left = Math.max(left, Math.min(severity, NEVER_HEALS));
		}
		float bleeds = bleeding - type.clotting() * with.clotting * (care.dressed() ? 1.5f : 1) * with.minutes;
		float dirt = care.dressed() ? care.dirt() + (DIRT_PER_MINUTE + flow()) * with.minutes : 0;
		float infection = 0;
		if (open()) {
			float exposed = (care.dressed() ? care.dirty() ? 1.2f : 0.3f : 1)
					* (care.cleaned() == 2 ? 0.15f : care.cleaned() == 1 ? 0.4f : care.closed() ? 1.5f : 1) // dirt sewn in is worse
					* (care.lodged() ? 1.5f : 1);
			float defence = (care.infection() < SPREADING ? IMMUNITY : 0) + (with.antibiotics ? ANTIBIOTICS : 0);
			float spreading = care.infection() < SPREADING ? 0 : 3;
			infection = care.infection() + (((hides() ? Math.max(OVERLOOKED, type.germs() * exposed) : type.germs() * exposed) + spreading) * with.germs - defence) * with.minutes;
		}
		return new Injury(type, part, Math.max(0, left), Math.max(0, bleeds),
				new Care(care.stuck(), care.cleaned(), care.closed(), care.dressing(), dirt, infection, care.closedWell(), care.dressedWell()));
	}

	private Injury laterInside(Healing with) {
		boolean tied = care.dressing() == Dressing.TOURNIQUET;
		float cared = tied ? 0 : type.bone() ? careFactor() : (care.opened() ? 0 : care.closed() ? 2.2f + 2 * care.closedWell() : care.dressed() ? 1.3f + 0.7f * care.dressedWell() : 1) * (1 - care.infection() / 100);
		float left = severity - type.healing() * with.healing * cared * with.minutes;
		float strain = 0;
		if (tied) {
			strain = care.strain() + BLOODLESS * with.minutes;
			if (strain >= 100) {
				left = Math.min(100, severity + DIES * with.minutes);
			}
		} else if (type.organ() == Organ.LEFT_LUNG) {
			float gets = care.opened() ? 0 : care.closed() ? 0.5f * (1 - care.closedWell()) - 0.5f : care.dressing() == Dressing.SEAL ? 0.4f * (1 - care.dressedWell()) - 0.3f : 1; // through a good one it finds its way out
			strain = care.strain() + AIR * gets * severity / 60 * with.minutes;
		}
		float bleeds = bleeding - type.clotting() * with.clotting * (care.closed() || care.dressed() && care.dressing() != Dressing.SEAL ? STILL : 1) * with.minutes;
		float infection = care.infection();
		if (type.germs() > 0 || care.opened() || infection > 0) {
			float exposed = !care.opened() ? 0 : EXPOSED * (care.cleaned() > 0 ? 0.6f : 1) * (care.dressed() ? 0.5f : 1);
			float spills = exposed + type.germs() * severity / 60 * (care.closed() ? 0.4f * (1 - care.closedWell()) : care.dressed() ? 0.35f + 0.3f * (1 - care.dressedWell()) : 1);
			float defence = (infection < SPREADING ? IMMUNITY : 0) + (with.antibiotics ? ANTIBIOTICS : 0);
			infection += ((spills + (infection < SPREADING ? 0 : 3)) * with.germs - defence) * with.minutes;
		}
		// What is bad enough cannot be overlooked
		boolean found = care.found() || strain >= PRESSED || infection >= SPREADING;
		return new Injury(type, part, Math.max(0, left), Math.max(0, bleeds), care.withInfection(infection).withStrain(strain).withFound(found));
	}
}
