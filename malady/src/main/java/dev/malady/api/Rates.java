package dev.malady.api;

/** How a body works in this second, to be changed in {@link HealthEvents#RATES}. */
public interface Rates {
	float get(Rate rate);

	/** Several mods may do so; the factors multiply. */
	void multiply(Rate rate, float factor);

	/** Raises the temperature, in °C. Unlike heat, medicine and shade do nothing about it. The most of all together is 4. */
	void fever(float degrees);

	/** Pain that comes from no wound, on the scale of 0 to 100. Painkillers help. */
	void ache(float pain);
}
