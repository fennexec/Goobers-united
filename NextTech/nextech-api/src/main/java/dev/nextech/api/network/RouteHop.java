package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;

import java.util.Objects;

/**
 * One router on a route: where the route enters it and where it leaves it.
 *
 * @param router  the router's device id
 * @param ingress the router LAN group in the network the route comes from
 * @param egress  the router LAN group in the network the route goes to next
 */
public record RouteHop(DeviceId router, LanGroupRef ingress, LanGroupRef egress) {

	/**
	 * Validates the hop.
	 *
	 * @throws NullPointerException     if any component is null
	 * @throws IllegalArgumentException if the groups do not belong to the router
	 */
	public RouteHop {
		Objects.requireNonNull(router, "router");
		Objects.requireNonNull(ingress, "ingress");
		Objects.requireNonNull(egress, "egress");
		if (!ingress.router().equals(router) || !egress.router().equals(router)) {
			throw new IllegalArgumentException("Hop groups must belong to router " + router);
		}
	}
}
