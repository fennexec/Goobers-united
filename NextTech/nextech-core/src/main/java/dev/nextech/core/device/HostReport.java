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
 * @param owner     the real player who placed a fresh host through an item (the owner if a new record
 *                  is created), or {@code null}
 * @param claim     the placement claim the host holds (evidence at a repair, §8.3 rule 5), or {@code null}
 * @param ticket    the stow ticket the host was last placed with, or {@code null}
 */
public record HostReport(DeviceId claimedId, NamespacedId typeId, DeviceLocation location, UUID owner, PlacementClaim claim, UUID ticket) {
	/**
	 * A report without a stow ticket.
	 *
	 * @param claimedId the id stored in the host, or {@code null}
	 * @param typeId    the device type
	 * @param location  where the host is
	 * @param owner     the placing real player, or {@code null}
	 * @param claim     the placement claim, or {@code null}
	 */
	public HostReport(DeviceId claimedId, NamespacedId typeId, DeviceLocation location, UUID owner, PlacementClaim claim) {
		this(claimedId, typeId, location, owner, claim, null);
	}

	/**
	 * A report without a placement claim.
	 *
	 * @param claimedId the id stored in the host, or {@code null}
	 * @param typeId    the device type
	 * @param location  where the host is
	 * @param owner     the placing real player, or {@code null}
	 */
	public HostReport(DeviceId claimedId, NamespacedId typeId, DeviceLocation location, UUID owner) {
		this(claimedId, typeId, location, owner, null, null);
	}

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
