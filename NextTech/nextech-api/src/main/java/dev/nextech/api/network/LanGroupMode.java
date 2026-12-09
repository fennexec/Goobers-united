package dev.nextech.api.network;

/** How a router LAN group takes part in addressing. */
public enum LanGroupMode {
	/**
	 * The group has a subnet. The router's address in it is the subnet's first host, and the
	 * router's address manager assigns automatic addresses to devices in that network.
	 */
	SUBNET,
	/** The group only links routers to each other. It has no subnet and no address. */
	TRANSIT
}
