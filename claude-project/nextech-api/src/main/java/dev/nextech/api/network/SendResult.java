package dev.nextech.api.network;

/** The immediate answer to a send request (docs/NETWORK_SYSTEM.md §7.2), in the order checked. */
public enum SendResult {
	/** The message is queued; it will get exactly one {@link DeliveryResult}. */
	ACCEPTED,
	/** The source device is not registered. */
	SOURCE_NOT_FOUND,
	/** The source or destination is a router: routers forward messages, they do not send or receive them. */
	NOT_AN_ENDPOINT,
	/** The source is offline or disabled. */
	SOURCE_UNAVAILABLE,
	/** The source has no assigned address. */
	SOURCE_NO_ADDRESS,
	/** The payload is larger than the engine's {@link MessageLimits#maxPayloadBytes()}. */
	MESSAGE_TOO_LARGE,
	/** The destination address can never be a device: not unicast, or a subnet's network or broadcast address. */
	INVALID_ADDRESS,
	/** The address is in no router subnet and no device in the sender's network uses it. */
	ADDRESS_UNMANAGED,
	/** The address is in a router subnet, but no online device currently uses it (free or only reserved). */
	ADDRESS_NOT_ASSIGNED,
	/** The destination device is not registered. */
	DESTINATION_NOT_FOUND,
	/** The destination is offline or disabled. */
	DESTINATION_UNAVAILABLE,
	/** The destination has no assigned address. */
	DESTINATION_NO_ADDRESS,
	/** The ends are in different networks and one of them has no address-assigning router. */
	UNMANAGED_NETWORK,
	/** No chain of available routers connects the two networks. */
	NO_ROUTE,
	/** The shortest route has more than {@link NetworkLimits#MAX_ROUTER_HOPS} routers. */
	HOP_LIMIT_EXCEEDED,
	/** An access rule or policy denies the message. */
	ACCESS_DENIED,
	/** The sender's outbox or the engine's queue is full. */
	QUEUE_FULL;

	/**
	 * Returns whether the message was queued.
	 *
	 * @return {@code true} for {@link #ACCEPTED}
	 */
	public boolean accepted() {
		return this == ACCEPTED;
	}
}
