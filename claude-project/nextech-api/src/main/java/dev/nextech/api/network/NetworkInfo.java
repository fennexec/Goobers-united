package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Read-only view of one network: everything that can currently talk directly (a connected set of
 * active links, joined inside bridges and inside router LAN groups).
 *
 * <p>Networks have no permanent identity; compare membership instead.
 *
 * @param devices     the endpoints and bridges in the network, sorted by id
 * @param routerGroups the router LAN groups in the network, sorted
 * @param gateway     the router LAN group that manages addresses: the lowest group in the network
 *                    that has a subnet; empty for an unmanaged network
 * @param subnet      the gateway's subnet
 */
public record NetworkInfo(List<DeviceId> devices, List<LanGroupRef> routerGroups, Optional<LanGroupRef> gateway,
		Optional<Ipv4Subnet> subnet) {

	/**
	 * Validates the view and copies the lists.
	 *
	 * @throws NullPointerException if any component is null
	 */
	public NetworkInfo {
		devices = List.copyOf(devices);
		routerGroups = List.copyOf(routerGroups);
		Objects.requireNonNull(gateway, "gateway");
		Objects.requireNonNull(subnet, "subnet");
	}

	/**
	 * Whether a router LAN group with a subnet manages this network.
	 *
	 * @return {@code true} if managed
	 */
	public boolean managed() {
		return gateway.isPresent();
	}
}
