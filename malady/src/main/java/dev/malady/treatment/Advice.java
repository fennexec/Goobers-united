package dev.malady.treatment;

import dev.malady.injury.Dressing;
import dev.malady.injury.Injury;

import java.util.function.Predicate;

/** What to do first for an injury of an organ. */
public final class Advice {
	private static final Treatment[] ORDER = {Treatment.CLAMP, Treatment.RINSE, Treatment.SEW, Treatment.CLOSE, Treatment.LISTEN, Treatment.PRESS, Treatment.TOURNIQUET, Treatment.PACK, Treatment.SEAL, Treatment.RELIEVE, Treatment.SPLINT, Treatment.OPEN};
	/** With that much air in the chest a needle comes before all else. */
	private static final float URGENT = 45;
	/** The blood has clotted. */
	private static final float CLOSED = 1;
	/** Longer a limb should not be tied off. */
	private static final float LATE = 80;

	private Advice() {
	}

	/** @return the best thing to do now, or null */
	public static Treatment inside(Injury injury, Predicate<Treatment> possible) {
		if (injury.care().dressing() == Dressing.TOURNIQUET) {
			return injury.bleeding() < CLOSED || injury.care().strain() > LATE ? Treatment.LOOSEN : null;
		}
		if (injury.care().strain() >= URGENT && Treatment.RELIEVE.applies(injury) && possible.test(Treatment.RELIEVE)) {
			return Treatment.RELIEVE;
		}
		for (Treatment treatment : ORDER) {
			boolean needed = treatment != Treatment.TOURNIQUET || injury.bleeding() > CLOSED; // nothing heals below it; then gauze is better
			if (needed && treatment.applies(injury) && possible.test(treatment)) {
				return treatment;
			}
		}
		return null;
	}
}
