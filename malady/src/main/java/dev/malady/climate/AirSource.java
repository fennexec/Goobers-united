package dev.malady.climate;

/** A block entity that warms or cools the closed room it stands in, a little more every second. */
public interface AirSource {
	/** What it has given the room so far, in °C times blocks of air; below 0 if it cools. */
	float heat();
}
