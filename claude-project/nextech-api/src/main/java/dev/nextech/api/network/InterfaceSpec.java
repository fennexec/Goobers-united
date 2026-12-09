package dev.nextech.api.network;

import java.util.Objects;

/**
 * Declares one interface of a network device.
 *
 * @param kind     the interface kind
 * @param lanGroup the router LAN group the interface belongs to, 0 to
 *                 {@link NetworkLimits#MAX_LAN_GROUPS} − 1. Only routers may use groups other than 0.
 */
public record InterfaceSpec(InterfaceKind kind, int lanGroup) {

	/**
	 * Validates the specification.
	 *
	 * @throws NullPointerException     if {@code kind} is null
	 * @throws IllegalArgumentException if the LAN group is out of range
	 */
	public InterfaceSpec {
		Objects.requireNonNull(kind, "kind");
		if (lanGroup < 0 || lanGroup >= NetworkLimits.MAX_LAN_GROUPS) {
			throw new IllegalArgumentException("LAN group out of range: " + lanGroup);
		}
	}

	/**
	 * Returns a wired interface in LAN group 0.
	 *
	 * @return the specification
	 */
	public static InterfaceSpec wired() {
		return new InterfaceSpec(InterfaceKind.WIRED, 0);
	}

	/**
	 * Returns a wired router interface in a LAN group.
	 *
	 * @param lanGroup the group
	 * @return the specification
	 */
	public static InterfaceSpec wired(int lanGroup) {
		return new InterfaceSpec(InterfaceKind.WIRED, lanGroup);
	}

	/**
	 * Returns a wireless client interface in LAN group 0.
	 *
	 * @return the specification
	 */
	public static InterfaceSpec wirelessClient() {
		return new InterfaceSpec(InterfaceKind.WIRELESS_CLIENT, 0);
	}

	/**
	 * Returns a wireless access-point interface in LAN group 0.
	 *
	 * @return the specification
	 */
	public static InterfaceSpec accessPoint() {
		return new InterfaceSpec(InterfaceKind.WIRELESS_AP, 0);
	}

	/**
	 * Returns a wireless access-point router interface in a LAN group.
	 *
	 * @param lanGroup the group
	 * @return the specification
	 */
	public static InterfaceSpec accessPoint(int lanGroup) {
		return new InterfaceSpec(InterfaceKind.WIRELESS_AP, lanGroup);
	}
}
