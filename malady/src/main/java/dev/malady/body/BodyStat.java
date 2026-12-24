package dev.malady.body;

/** What a body keeps track of. Worlds are saved with the ids: never rename one. */
public enum BodyStat {
	/** Blood, % of a healthy amount. */
	BLOOD("blood", 0, 100, 100),
	/** What a body can still bear, %. Every blow, poison, thirst and drowning cost some; without any it collapses. */
	VITALITY("vitality", 0, 100, 100),
	/** Pain that is not felt for now. */
	PAIN_RELIEF("pain_relief", 0, 100, 0),
	/** Medicine against infections, still in the blood, %. */
	ANTIBIOTICS("antibiotics", 0, 100, 0),
	/** Water, %. */
	HYDRATION("hydration", 0, 100, 100),
	/** Food energy, %. */
	NUTRITION("nutrition", 0, 100, 100),
	/** What sprinting and fighting use up, %. */
	STAMINA("stamina", 0, 100, 100),
	/** By how much an illness raises the temperature, °C, and pain that comes from no wound. Worked out anew each second, see {@link BodyRates}. */
	FEVER("fever", 0, 4, 0),
	ACHE("ache", 0, 100, 0),
	/** Need for sleep, %: 0 is well rested. */
	FATIGUE("fatigue", 0, 100, 0),
	/** Core temperature, always °C; only the display knows Fahrenheit. */
	TEMPERATURE("temperature", 20, 45, 37),
	/** Water in the clothes, %. */
	WETNESS("wetness", 0, 100, 0),
	/** Reserves from the diet, %. They start in the middle, so that a new player has time before a poor diet shows. */
	PROTEIN("protein", 0, 100, 60),
	VITAMINS("vitamins", 0, 100, 60),
	CARBOHYDRATES("carbohydrates", 0, 100, 60);

	private final String id;
	private final float min;
	private final float max;
	private final float initial;

	BodyStat(String id, float min, float max, float initial) {
		this.id = id;
		this.min = min;
		this.max = max;
		this.initial = initial;
	}

	public String id() {
		return id;
	}

	public float min() {
		return min;
	}

	public float max() {
		return max;
	}

	/** Its value in a new, healthy body. */
	public float initial() {
		return initial;
	}

	float clamp(float value) {
		return Float.isNaN(value) ? initial : Math.clamp(value, min, max);
	}
}
