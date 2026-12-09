package dev.nextech.core.energy;

/** Outcome of {@link EnergyGrid#connect}. */
public enum ConnectResult {
	/** The connection was created. */
	CONNECTED,
	/** The nodes were already connected; nothing changed. */
	ALREADY_CONNECTED,
	/** The two connectors are not compatible (channel mismatch). */
	INCOMPATIBLE,
	/** One of the node ids is unknown. */
	UNKNOWN_NODE,
	/** A node cannot connect to itself. */
	SELF
}
