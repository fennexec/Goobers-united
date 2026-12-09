package dev.nextech.api.network;

/** The kind of a network interface, which decides what it can be linked to. */
public enum InterfaceKind {
	/** A port for one cable: connects to exactly one other {@code WIRED} interface. */
	WIRED,
	/** Joins one wireless network by associating with a {@link #WIRELESS_AP} interface. */
	WIRELESS_CLIENT,
	/**
	 * Hosts a wireless network ({@link WirelessNetworkConfig}) that up to
	 * {@link NetworkLimits#MAX_ACCESS_POINT_CLIENTS} clients can associate with.
	 */
	WIRELESS_AP
}
