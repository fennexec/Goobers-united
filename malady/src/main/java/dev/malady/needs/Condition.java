package dev.malady.needs;

import dev.malady.body.Body;
import dev.malady.body.BodyStat;

/** What is wrong with a body, as shown by the icons. Worked out from the body on either side; nothing of it is saved. */
public enum Condition {
	THIRSTY("thirsty", BodyStat.HYDRATION, false, 50, 25, 10),
	HUNGRY("hungry", BodyStat.NUTRITION, false, 50, 25, 10),
	TIRED("tired", BodyStat.FATIGUE, true, 60, 80, 95),
	WINDED("winded", BodyStat.STAMINA, false, 25, 12, 3),
	LOW_PROTEIN("low_protein", BodyStat.PROTEIN, false, 25, 10, 0),
	LOW_VITAMINS("low_vitamins", BodyStat.VITAMINS, false, 25, 10, 0),
	LOW_CARBOHYDRATES("low_carbohydrates", BodyStat.CARBOHYDRATES, false, 25, 10, 0);

	private final String id;
	private final BodyStat stat;
	private final boolean highIsBad;
	private final float[] limits;

	Condition(String id, BodyStat stat, boolean highIsBad, float... limits) {
		this.id = id;
		this.stat = stat;
		this.highIsBad = highIsBad;
		this.limits = limits;
	}

	public String id() {
		return id;
	}

	/** 0 if all is well, up to 3 for the worst. */
	public int severity(Body body) {
		float value = body.get(stat);
		int severity = 0;
		for (float limit : limits) {
			if (highIsBad ? value > limit : value < limit) {
				severity++;
			}
		}
		return severity;
	}
}
