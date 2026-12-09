package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;

/**
 * Decides whether a wireless client is within reach of an access point. The network engine never
 * computes distance: it asks this callback when a client associates, when either device comes
 * online, and when told that a device's coverage changed. Without a callback everything is in
 * range. In M5 the world integration implements it (for example: same dimension and within the
 * access point's range in blocks).
 *
 * <p>An exception counts as "not in range".
 */
@FunctionalInterface
public interface WirelessCoverage {
	/**
	 * Whether the client device can reach the access-point device.
	 *
	 * @param client      the client's device id
	 * @param accessPoint the access point's device id
	 * @return {@code true} if in range
	 */
	boolean inRange(DeviceId client, DeviceId accessPoint);
}
