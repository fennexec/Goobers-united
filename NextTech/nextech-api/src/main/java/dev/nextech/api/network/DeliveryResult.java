package dev.nextech.api.network;

/**
 * The final result of an accepted message (docs/NETWORK_SYSTEM.md §7.3). The checks of
 * {@link SendResult} are repeated at delivery, because the world may have changed.
 */
public enum DeliveryResult {
	/** The destination's handler received the message and returned normally. */
	DELIVERED,
	/** The destination has no handler for the channel. */
	NO_HANDLER,
	/** The handler threw; the exception is reported as a {@link MessageFault}. */
	HANDLER_FAILED,
	/** The message waited longer than {@link MessageLimits#expiryTicks()} and was dropped. */
	EXPIRED,
	/** The source is no longer registered as an endpoint or bridge. */
	SOURCE_NOT_FOUND,
	/** The source went offline or was disabled. */
	SOURCE_UNAVAILABLE,
	/** The source lost its address. */
	SOURCE_NO_ADDRESS,
	/** The destination is no longer registered as an endpoint or bridge. */
	DESTINATION_NOT_FOUND,
	/** The destination went offline or was disabled. */
	DESTINATION_UNAVAILABLE,
	/** The destination (sent to by id) lost its address. */
	DESTINATION_NO_ADDRESS,
	/** The destination (sent to by address) no longer uses that address. */
	ADDRESS_CHANGED,
	/** The ends are now in different networks and one of them is unmanaged. */
	UNMANAGED_NETWORK,
	/** The route broke. */
	NO_ROUTE,
	/** The only routes are now longer than {@link NetworkLimits#MAX_ROUTER_HOPS} routers. */
	HOP_LIMIT_EXCEEDED,
	/** An access rule or policy now denies the message. */
	ACCESS_DENIED;

	/**
	 * Returns whether the handler received the message.
	 *
	 * @return {@code true} for {@link #DELIVERED} and {@link #HANDLER_FAILED}
	 */
	public boolean reachedHandler() {
		return this == DELIVERED || this == HANDLER_FAILED;
	}
}
