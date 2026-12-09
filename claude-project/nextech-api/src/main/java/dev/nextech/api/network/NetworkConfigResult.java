package dev.nextech.api.network;

/**
 * Result of a network configuration request. Every rejected request leaves the configuration
 * exactly as it was.
 */
public enum NetworkConfigResult {
	/** Applied. */
	OK,
	/** The device id is not registered with the network engine. */
	UNKNOWN_DEVICE,
	/** The device id is already registered; nothing was changed. */
	ALREADY_REGISTERED,
	/** A limit is reached: {@link NetworkLimits#MAX_DEVICES} devices, {@link NetworkLimits#MAX_HANDLERS_PER_DEVICE} handlers or {@link NetworkLimits#MAX_ACCESS_POLICIES} policies. */
	LIMIT_REACHED,
	/** The request does not apply to this device's role (router settings on an endpoint, or the reverse). */
	WRONG_ROLE,
	/** The device is in {@link AddressMode#STATIC} mode, but the request needs automatic mode. */
	NOT_AUTOMATIC,
	/** The address cannot be given to a device (reserved range, or the network/broadcast address of its subnet). */
	INVALID_ADDRESS,
	/** Another device (online or offline) already holds or reserves the address in that subnet. */
	ADDRESS_IN_USE,
	/** The subnet is outside the allowed prefix lengths or lies in a reserved range. */
	INVALID_SUBNET,
	/** The subnet overlaps another router's subnet somewhere in the world. */
	SUBNET_IN_USE,
	/** No automatic router subnet is left in the default private ranges. */
	SUBNETS_EXHAUSTED,
	/** The interface list is empty, longer than {@link NetworkLimits#MAX_INTERFACES}, or uses LAN groups on a non-router. */
	INVALID_INTERFACES,
	/** The device has no interface with that index. */
	UNKNOWN_INTERFACE,
	/** The interface kinds cannot be linked this way (a cable needs two wired interfaces; association needs a client and an access point). */
	INCOMPATIBLE_INTERFACES,
	/** Both interfaces belong to the same device. */
	SAME_DEVICE,
	/** A wired interface already has a cable. */
	ALREADY_CONNECTED,
	/** The interface has no cable or association to change or remove. */
	NOT_CONNECTED,
	/** The access point hosts no wireless network, or it is disabled. */
	NO_WIRELESS_NETWORK,
	/** The key does not match the wireless network's key. */
	WRONG_KEY,
	/** The client is out of the access point's range ({@link WirelessCoverage}). */
	OUT_OF_RANGE,
	/** The access point already has {@link NetworkLimits#MAX_ACCESS_POINT_CLIENTS} clients. */
	ACCESS_POINT_FULL,
	/** The device already has a handler for that channel (M4.4). */
	CHANNEL_IN_USE,
	/** The device has no handler for that channel (M4.4). */
	NOT_LISTENING,
	/** An access policy with that id is already added (M4.4). */
	POLICY_IN_USE,
	/** No access policy has that id (M4.4). */
	UNKNOWN_POLICY
}
