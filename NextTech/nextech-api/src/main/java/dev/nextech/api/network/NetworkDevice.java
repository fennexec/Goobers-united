package dev.nextech.api.network;

import java.util.List;

/**
 * Capability ({@link dev.nextech.api.capability.NexTechCapabilities#NETWORK_DEVICE}): the device
 * takes part in the NexTech network. This is how any mod's device becomes a network device; the
 * network never checks a device's class (docs/NETWORK_SYSTEM.md §11, §17).
 *
 * <p>The network reads the declaration in its own tick phase, on the server thread, each time the
 * device's host is bound (it becomes active, or is bound again with fresh capabilities). A device
 * is registered with the network the first time; afterwards its stored configuration is compared
 * with the declaration, and compatible configuration is kept when the declaration changes
 * (docs/NETWORK_SYSTEM.md §17.2 M5-Q5).
 *
 * <p>Contract:
 * <ul>
 *   <li>Both methods are cheap, have no side effects, and return the same values for the lifetime
 *       of this capability object. They are called on the server thread only.</li>
 *   <li>The position of an interface in {@link #interfaces()} is its permanent index. Keep the
 *       order stable across versions of the device: configuration is matched by index, kind and
 *       LAN group.</li>
 *   <li>The device must not store network configuration (addresses, connections) itself. The
 *       network keeps it, keyed by the device's {@code DeviceId}, so a copied block never inherits
 *       it.</li>
 *   <li>A method that throws or returns an invalid declaration keeps the device off the network
 *       (fail closed); its stored configuration is left as it was.</li>
 * </ul>
 */
public interface NetworkDevice {
	/**
	 * Returns the device's role.
	 *
	 * @return the role, never {@code null}
	 */
	NetworkRole role();

	/**
	 * Returns the device's interfaces in index order.
	 *
	 * @return 1 to {@link NetworkLimits#MAX_INTERFACES} interfaces; LAN groups other than 0 only for
	 *         {@link NetworkRole#ROUTER}
	 */
	List<InterfaceSpec> interfaces();
}
