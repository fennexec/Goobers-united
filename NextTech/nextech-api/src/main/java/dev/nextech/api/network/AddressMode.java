package dev.nextech.api.network;

/** How an endpoint or bridge gets its IPv4 address. */
public enum AddressMode {
	/** Assigned by the address manager of the router that serves the device's network (default). */
	AUTOMATIC,
	/** Set by a player, an application or an admin, and validated by the engine. */
	STATIC
}
