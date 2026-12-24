package dev.malady.device;

import java.util.List;

/** A device that aims at a temperature. */
public interface Thermostat {
	List<String> LEVELS = List.of("low", "medium", "high");

	/** °C it aims at. */
	int target();

	/** °C it measures. */
	float air();
}
