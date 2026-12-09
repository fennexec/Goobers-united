package dev.nextech.api.network;

import java.util.List;
import java.util.Objects;

/**
 * The result of a route query: a status and, for {@link RouteStatus#ROUTED}, the routers in order
 * from the source's network to the destination's.
 *
 * <p>Routes are computed automatically. Among the routes through the fewest routers, the engine
 * picks the one whose sequence of (router {@code DeviceId}, egress LAN group) is lexicographically
 * smallest, so the same topology always gives the same route.
 *
 * @param status the outcome
 * @param hops   the routers on the route; empty unless {@code status} is {@code ROUTED}
 */
public record RouteInfo(RouteStatus status, List<RouteHop> hops) {

	/**
	 * Validates the result and copies the hop list.
	 *
	 * @throws NullPointerException     if any component is null
	 * @throws IllegalArgumentException if hops are given for a status other than {@code ROUTED}, or missing for it
	 */
	public RouteInfo {
		Objects.requireNonNull(status, "status");
		hops = List.copyOf(hops);
		if ((status == RouteStatus.ROUTED) == hops.isEmpty()) {
			throw new IllegalArgumentException("Hops are required for ROUTED and only for ROUTED");
		}
	}

	/**
	 * Returns a result without hops.
	 *
	 * @param status any status except {@code ROUTED}
	 * @return the result
	 */
	public static RouteInfo of(RouteStatus status) {
		return new RouteInfo(status, List.of());
	}

	/**
	 * Whether the destination network is reachable.
	 *
	 * @return {@code true} for {@code DIRECT} and {@code ROUTED}
	 */
	public boolean reachable() {
		return status == RouteStatus.DIRECT || status == RouteStatus.ROUTED;
	}

	/**
	 * Returns the number of routers on the route.
	 *
	 * @return 0 for a direct or unreachable destination
	 */
	public int routerCount() {
		return hops.size();
	}
}
