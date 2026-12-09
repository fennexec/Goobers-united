package dev.nextech.api.network;

import java.util.Objects;
import java.util.Optional;

/**
 * Read-only view of one router LAN group.
 *
 * @param ref     the group
 * @param mode    subnet or transit
 * @param subnet  the subnet, if the group is in {@link LanGroupMode#SUBNET} mode and has one
 * @param address the router's own address in the group (the subnet's first host), if any
 * @param automaticSubnet whether the subnet was allocated automatically rather than configured
 */
public record LanGroupInfo(LanGroupRef ref, LanGroupMode mode, Optional<Ipv4Subnet> subnet, Optional<Ipv4Address> address,
		boolean automaticSubnet) {

	/**
	 * Validates the view.
	 *
	 * @throws NullPointerException if any component is null
	 */
	public LanGroupInfo {
		Objects.requireNonNull(ref, "ref");
		Objects.requireNonNull(mode, "mode");
		Objects.requireNonNull(subnet, "subnet");
		Objects.requireNonNull(address, "address");
	}
}
