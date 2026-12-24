package dev.malady.api;

/** How fast or how strong something goes in a body. 1 is usual; the game rules and the difficulty change it first, then {@link HealthEvents#RATES}. */
public enum Rate {
	/** Water used up. */
	THIRST,
	/** Food and the reserves from the diet used up. */
	HUNGER,
	/** Getting tired while awake. */
	TIRING,
	/** Stamina that running, fighting and mining cost. */
	EXHAUSTION,
	/** The most stamina a body has. */
	BREATH,
	/** Healing of wounds, and getting back blood and vitality. */
	HEALING,
	/** How fast open wounds get infected. */
	INFECTION,
	/** How much fresh wounds bleed. */
	BLEEDING,
	/** What blows, falls and all other damage do. */
	DAMAGE,
	/** What cold and heat do. */
	EXPOSURE
}
