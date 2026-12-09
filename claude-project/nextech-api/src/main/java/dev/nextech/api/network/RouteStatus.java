package dev.nextech.api.network;

/** The outcome of a route query. Only {@link #DIRECT} and {@link #ROUTED} mean the destination network is reachable. */
public enum RouteStatus {
	/** Source and destination are in the same network: no router is needed. */
	DIRECT,
	/** The destination network is reached through one or more routers. */
	ROUTED,
	/** The source is not a registered endpoint or bridge. */
	SOURCE_NOT_FOUND,
	/** The source is offline or disabled. */
	SOURCE_UNAVAILABLE,
	/** The source's network has no address-managing router, so it can only reach its own network. */
	SOURCE_UNMANAGED,
	/** The destination is not a registered endpoint or bridge, or the address is in no router subnet. */
	DESTINATION_NOT_FOUND,
	/** The destination device, or the router owning the destination subnet, is offline or disabled. */
	DESTINATION_UNAVAILABLE,
	/** The destination's network has no address-managing router, so it cannot be reached from outside. */
	DESTINATION_UNMANAGED,
	/** No chain of available routers connects the two networks. */
	NO_ROUTE,
	/** The shortest route needs more than {@link NetworkLimits#MAX_ROUTER_HOPS} routers. */
	HOP_LIMIT_EXCEEDED
}
