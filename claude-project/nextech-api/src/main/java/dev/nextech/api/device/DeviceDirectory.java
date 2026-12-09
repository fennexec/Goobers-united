package dev.nextech.api.device;

import dev.nextech.api.capability.CapabilityKey;

import java.util.Collection;
import java.util.Optional;

/**
 * Read access to the world-level device registry of the running server.
 *
 * <p>Must be called on the server thread. Not available on a client without an integrated server.
 */
public interface DeviceDirectory {

	/**
	 * Looks up a device record.
	 *
	 * @param id the device id
	 * @return the record, or empty if the id is unknown
	 */
	Optional<DeviceInfo> find(DeviceId id);

	/**
	 * Looks up the device whose host is at a location.
	 *
	 * @param location the location
	 * @return the record of the device occupying the location; orphaned records are not returned
	 */
	Optional<DeviceInfo> findAt(DeviceLocation location);

	/**
	 * Looks up a capability of a loaded device.
	 *
	 * @param id  the device id
	 * @param key the capability key
	 * @param <T> the capability type
	 * @return the capability, or empty if the device is unknown, not {@link DeviceStatus#ACTIVE},
	 *         or does not expose the capability
	 */
	<T> Optional<T> capability(DeviceId id, CapabilityKey<T> key);

	/**
	 * Returns every record.
	 *
	 * @return an unmodifiable snapshot, ordered by id
	 */
	Collection<DeviceInfo> all();
}
