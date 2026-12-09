package dev.nextech.core.device;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.id.NamespacedId;

import java.util.Objects;
import java.util.UUID;

/**
 * What a loaded host block entity tells the registry about itself.
 *
 * @param claimedId the id stored in the host, or {@code null} for a freshly placed host
 * @param typeId    the device type of the host
 * @param location  where the host is
 * @param owner     the owner to use if a new record must be created, or {@code null}
 */
public record HostReport(DeviceId claimedId, NamespacedId typeId, DeviceLocation location, UUID owner) {
	/**
	 * Validates the report.
	 *
	 * @throws NullPointerException if type or location is null
	 */
	public HostReport {
		Objects.requireNonNull(typeId, "typeId");
		Objects.requireNonNull(location, "location");
	}
}
