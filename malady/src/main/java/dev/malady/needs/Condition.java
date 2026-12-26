package dev.malady.needs;

import dev.malady.body.Body;
import dev.malady.body.BodyStat;
import dev.malady.climate.Climate;
import dev.malady.injury.Injuries;

/** What is wrong with a body, as shown by the icons. Worked out from the body on either side; nothing of it is saved. */
public enum Condition {
	BLEEDING("bleeding", (body, injuries) -> injuries.bleedingOutside(), true, 0, 5, 15),
	BLOOD_LOSS("blood_loss", BodyStat.BLOOD, false, 85, 70, 55),
	HURT("hurt", BodyStat.VITALITY, false, 70, 45, 20),
	/** Only that something is wrong: what it is has to be found out. */
	HURT_INSIDE("hurt_inside", (body, injuries) -> injuries.bleedingInside() + injuries.pressed() / 10, true, 0.3f, 4, 8),
	PAIN("pain", (body, injuries) -> injuries.pain() + body.get(BodyStat.ACHE) - body.get(BodyStat.PAIN_RELIEF), true, 12, 35, 60),
	INFECTED("infected", (body, injuries) -> injuries.infection(), true, 25, 50, 85),
	BROKEN_BONE("broken_bone", (body, injuries) -> injuries.broken(), true, 0, 30, 70),
	THIRSTY("thirsty", BodyStat.HYDRATION, false, 50, 25, 10),
	HUNGRY("hungry", BodyStat.NUTRITION, false, 50, 25, 10),
	TIRED("tired", BodyStat.FATIGUE, true, 60, 80, 95),
	WINDED("winded", BodyStat.STAMINA, false, 25, 12, 3),
	/** Later than the shivering: at 36.3 °C. */
	COLD("cold", BodyStat.TEMPERATURE, false, 36.3f, 35, 33),
	/** Without the part that is fever, which has its own icon. */
	HOT("hot", (body, injuries) -> body.get(BodyStat.TEMPERATURE) - Climate.fever(body, injuries.infection()), true, 37.8f, 39, 40.2f),
	WET("wet", BodyStat.WETNESS, true, 25, 55, 85),
	LOW_PROTEIN("low_protein", BodyStat.PROTEIN, false, 25, 10, 0),
	LOW_VITAMINS("low_vitamins", BodyStat.VITAMINS, false, 25, 10, 0),
	LOW_CARBOHYDRATES("low_carbohydrates", BodyStat.CARBOHYDRATES, false, 25, 10, 0);

	private final String id;
	private final Value value;
	private final boolean highIsBad;
	private final float[] limits;

	private interface Value {
		float of(Body body, Injuries injuries);
	}

	Condition(String id, BodyStat stat, boolean highIsBad, float... limits) {
		this(id, (body, injuries) -> body.get(stat), highIsBad, limits);
	}

	Condition(String id, Value value, boolean highIsBad, float... limits) {
		this.id = id;
		this.value = value;
		this.highIsBad = highIsBad;
		this.limits = limits;
	}

	public String id() {
		return id;
	}

	/** Whether it is an injury rather than a need. */
	public boolean injury() {
		return ordinal() < THIRSTY.ordinal();
	}

	/** Of a body without injuries. */
	public int severity(Body body) {
		return severity(body, Injuries.NONE);
	}

	/** 0 if all is well, up to 3 for the worst. */
	public int severity(Body body, Injuries injuries) {
		float value = this.value.of(body, injuries);
		int severity = 0;
		for (float limit : limits) {
			if (highIsBad ? value > limit : value < limit) {
				severity++;
			}
		}
		return severity;
	}

	/** How bad it is without steps: 0 where the first level begins, 1 from where the last one does. */
	public float intensity(Body body, Injuries injuries) {
		float first = limits[0];
		return Math.clamp((value.of(body, injuries) - first) / (limits[limits.length - 1] - first), 0f, 1f);
	}
}
