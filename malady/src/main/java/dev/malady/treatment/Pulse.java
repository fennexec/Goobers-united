package dev.malady.treatment;

import dev.malady.Malady;
import dev.malady.anatomy.Organ;
import dev.malady.body.Vitals;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Dressing;
import dev.malady.injury.Injuries;
import dev.malady.injury.Trauma;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;

import java.util.Locale;

/**
 * What fingers at a wrist feel, told to the client of who feels it.
 *
 * @param patient entity id
 * @param beats   a minute, about; 0 if nobody could tell
 */
public record Pulse(int patient, int beats, Reads reads) implements CustomPacketPayload {
	/** What the beat tells. */
	public enum Reads {
		/** Nothing is felt below a tourniquet. */
		NONE,
		/** The fingers were never still. */
		UNSURE,
		/** The heart itself is hurt. */
		STUMBLES,
		/** Blood is lost where nobody sees it. */
		INSIDE,
		/** Much blood is gone. */
		THIN,
		HOT, COLD,
		/** From pain, thirst or running. */
		FAST,
		CALM;

		public Component text() {
			return Component.translatable("malady.pulse." + name().toLowerCase(Locale.ROOT));
		}
	}

	public static final Type<Pulse> TYPE = new Type<>(Malady.id("pulse"));
	public static final StreamCodec<ByteBuf, Pulse> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Pulse::patient, ByteBufCodecs.VAR_INT, Pulse::beats,
			ByteBufCodecs.VAR_INT.map(i -> Reads.values()[Math.floorMod(i, Reads.values().length)], Reads::ordinal), Pulse::reads, Pulse::new);

	/** Whoever feels worse than this only knows that there is a pulse. In a hurry one does better. */
	private static final float UNSURE = 0.4f;
	/** From here on one tells blood that is lost inside from other losses. */
	private static final float CAREFUL = 0.6f;
	private static final float GOOD = 0.8f;

	@Override
	public Type<Pulse> type() {
		return TYPE;
	}

	public Component text() {
		return beats == 0 ? reads.text() : Component.translatable("malady.pulse.about", beats, reads.text());
	}

	/** Whether no blood comes to a hand. */
	public static boolean tied(Injuries injuries, BodyPart arm) {
		return injuries.list().stream().anyMatch(injury -> injury.part() == arm && injury.care().dressing() == Dressing.TOURNIQUET);
	}

	/** The wrist to feel: one's own on the side of the weaker hand, and one that is not tied off if there is any. */
	public static BodyPart arm(Player patient) {
		BodyPart arm = patient.getMainArm() == HumanoidArm.RIGHT ? BodyPart.LEFT_ARM : BodyPart.RIGHT_ARM;
		BodyPart other = arm == BodyPart.LEFT_ARM ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM;
		Injuries injuries = Trauma.injuries(patient);
		return tied(injuries, arm) && !tied(injuries, other) ? other : arm;
	}

	/** @param well how well it was done, 0 to 1 */
	static Pulse feel(Player patient, BodyPart arm, float well) {
		return feel(patient.getId(), Vitals.of(patient), Trauma.injuries(patient), arm, well);
	}

	private static Pulse feel(int patient, Vitals vitals, Injuries injuries, BodyPart arm, float well) {
		if (tied(injuries, arm)) {
			return new Pulse(patient, 0, Reads.NONE);
		}
		if (well < UNSURE) {
			return new Pulse(patient, 0, Reads.UNSURE);
		}
		int step = well >= GOOD ? 5 : well >= CAREFUL ? 10 : 20;
		return new Pulse(patient, Math.max(step, Math.round(vitals.pulse() / (float) step) * step), reads(vitals, injuries, well >= CAREFUL));
	}

	private static Reads reads(Vitals vitals, Injuries injuries, boolean careful) {
		if (injuries.list().stream().anyMatch(injury -> injury.type().organ() == Organ.HEART)) {
			return Reads.STUMBLES;
		}
		if (careful && vitals.blood() < 90 && injuries.bleedingInside() > 1) {
			return Reads.INSIDE;
		}
		return vitals.blood() < 80 ? Reads.THIN : vitals.temperature() >= 38.3f ? Reads.HOT : vitals.temperature() < 35 ? Reads.COLD : vitals.pulse() > 105 ? Reads.FAST : Reads.CALM;
	}
}
