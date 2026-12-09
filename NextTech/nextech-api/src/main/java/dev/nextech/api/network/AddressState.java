package dev.nextech.api.network;

/** Whether a device's address can currently be used. Only {@link #ASSIGNED} addresses send or receive. */
public enum AddressState {
	/**
	 * The device has its address in its current network. An offline device keeps its reservation
	 * and is reported as {@code ASSIGNED} with it.
	 */
	ASSIGNED,
	/**
	 * No usable address: automatic mode in a network without an address-assigning router, or the
	 * router's pool is full. A reservation in another network is kept meanwhile.
	 */
	UNASSIGNED,
	/** The static address is not a host address of the managing router's subnet. */
	INVALID,
	/**
	 * Another device already holds this static address in the same network (or reserves it in the
	 * managing router's subnet). It is retried whenever that changes.
	 */
	CONFLICT
}
