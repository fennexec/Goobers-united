package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Read-only view of one network device, as the engine sees it now.
 *
 * <p>For a {@link NetworkRole#ROUTER} the per-group addresses are in {@link #lanGroups()}, and
 * {@code mode}, {@code staticAddress}, {@code address}, {@code state} and {@code gateway} describe no
 * single address ({@code AUTOMATIC}, empty, empty, {@code UNASSIGNED}, empty).
 *
 * @param id            the permanent device id (the identity; never the address)
 * @param role          the role
 * @param online        whether the device is currently available
 * @param enabled       whether the device is enabled (a disabled device takes part in no network)
 * @param mode          how the address is obtained
 * @param staticAddress the configured static address, in {@link AddressMode#STATIC} mode
 * @param address       the address, if {@code state} is {@link AddressState#ASSIGNED}
 * @param state         whether the address is usable
 * @param gateway       the router LAN group whose subnet the address (or the conflicting or invalid
 *                      static address) is judged against, if any
 * @param lanGroups     the router's LAN groups in group order; empty for other roles
 * @param interfaces    the device's interfaces in index order
 */
public record NetworkDeviceInfo(DeviceId id, NetworkRole role, boolean online, boolean enabled, AddressMode mode, Optional<Ipv4Address> staticAddress,
		Optional<Ipv4Address> address, AddressState state, Optional<LanGroupRef> gateway, List<LanGroupInfo> lanGroups,
		List<InterfaceInfo> interfaces) {

	/**
	 * Validates the view and copies the group list.
	 *
	 * @throws NullPointerException if any component is null
	 */
	public NetworkDeviceInfo {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(role, "role");
		Objects.requireNonNull(mode, "mode");
		Objects.requireNonNull(staticAddress, "staticAddress");
		Objects.requireNonNull(address, "address");
		Objects.requireNonNull(state, "state");
		Objects.requireNonNull(gateway, "gateway");
		lanGroups = List.copyOf(lanGroups);
		interfaces = List.copyOf(interfaces);
	}
}
