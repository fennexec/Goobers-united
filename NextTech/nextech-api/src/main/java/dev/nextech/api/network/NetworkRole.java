package dev.nextech.api.network;

/**
 * What a network device does in the simulated network. The role is generic: it says nothing
 * about the kind of machine, so any mod's device can take any role.
 */
public enum NetworkRole {
	/** Sends and receives messages: computers, servers, cameras, lights and other devices. One address. */
	ENDPOINT,
	/** Joins everything connected to it into one network: switches, access points. One address. */
	BRIDGE,
	/**
	 * Joins different networks and forwards messages between them. Has LAN groups, each with its
	 * own address and, in {@link LanGroupMode#SUBNET} mode, its own subnet and address manager.
	 */
	ROUTER
}
