package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;

import java.util.Optional;

/**
 * Read-only access to the running server's network (M5.2, docs/NETWORK_SYSTEM.md §17.8), from
 * {@link dev.nextech.api.NexTechServices#network()}. Sending goes through a device's own
 * {@link NetworkEndpoint}; configuration requests come with permissions in a later milestone.
 *
 * <p>Call on the server thread only ({@link IllegalStateException} otherwise). Obtain it per use: a
 * service kept after its server stopped throws {@link IllegalStateException}.
 */
public interface NetworkService {
	/**
	 * Returns a network device's state.
	 *
	 * @param id the device
	 * @return the state, or empty if the device is not a registered network device
	 */
	Optional<NetworkDeviceInfo> device(DeviceId id);

	/**
	 * Returns whether a network device is online.
	 *
	 * @param id the device
	 * @return {@code true} if registered and online
	 */
	boolean isOnline(DeviceId id);

	/**
	 * Returns the network a device is in.
	 *
	 * @param id the device
	 * @return the network, or empty if the device is in none
	 */
	Optional<NetworkInfo> networkOf(DeviceId id);

	/**
	 * Returns the route between two devices.
	 *
	 * @param from the starting device
	 * @param to   the destination device
	 * @return the route or why there is none
	 */
	RouteInfo route(DeviceId from, DeviceId to);

	/**
	 * Returns the route from a device to an address.
	 *
	 * @param from the starting device
	 * @param to   the destination address
	 * @return the route or why there is none
	 */
	RouteInfo route(DeviceId from, Ipv4Address to);

	/**
	 * Returns the message limits of this server's network.
	 *
	 * @return the limits
	 */
	MessageLimits messageLimits();
}
