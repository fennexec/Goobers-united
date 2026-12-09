package dev.nextech.core.energy;

/** What a node in an {@link EnergyGrid} is. */
public enum NodeKind {
	/** Carries energy (cable, distribution block). Limited by its connector's transfer capacity. */
	CONNECTOR,
	/** A connector that can be opened by hand. An open switch carries nothing. */
	SWITCH,
	/** A connector that opens itself when its load stays at or above a threshold, and is reset by hand. */
	BREAKER,
	/** A device with producer, consumer and/or storage endpoints. Devices never pass energy through themselves. */
	DEVICE;

	/**
	 * Whether the node passes energy between its neighbours.
	 *
	 * @return {@code true} for connectors, switches and breakers
	 */
	public boolean conducts() {
		return this != DEVICE;
	}
}
