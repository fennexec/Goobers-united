package dev.nextech.core.device;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.device.OrphanReason;
import dev.nextech.api.id.NamespacedId;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Immutable registry record of one device. The registry replaces records instead of mutating them.
 *
 * @param id           the identity
 * @param typeId       the device type id
 * @param location     the last known location
 * @param ownerId      the owner, or {@code null}
 * @param status       the lifecycle status
 * @param orphanCause  the orphan reason, non-null exactly when {@code status} is ORPHANED
 * @param createdAt    creation game time
 * @param lastSeenAt   game time of the last status change or confirmation
 */
public record DeviceRecord(
		DeviceId id,
		NamespacedId typeId,
		DeviceLocation location,
		UUID ownerId,
		DeviceStatus status,
		OrphanReason orphanCause,
		long createdAt,
		long lastSeenAt) implements DeviceInfo {

	/**
	 * Validates the record.
	 *
	 * @throws IllegalArgumentException if the orphan reason does not match the status
	 */
	public DeviceRecord {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(typeId, "typeId");
		Objects.requireNonNull(location, "location");
		Objects.requireNonNull(status, "status");
		if ((status == DeviceStatus.ORPHANED) != (orphanCause != null)) {
			throw new IllegalArgumentException("orphanReason must be set exactly when status is ORPHANED: " + status + "/" + orphanCause);
		}
	}

	@Override
	public Optional<UUID> owner() {
		return Optional.ofNullable(ownerId);
	}

	@Override
	public Optional<OrphanReason> orphanReason() {
		return Optional.ofNullable(orphanCause);
	}

	/**
	 * Returns a copy with a new status.
	 *
	 * @param newStatus the status (not ORPHANED; use {@link #orphaned})
	 * @param time      current game time
	 * @return the copy
	 */
	public DeviceRecord withStatus(DeviceStatus newStatus, long time) {
		return new DeviceRecord(id, typeId, location, ownerId, newStatus, null, createdAt, time);
	}

	/**
	 * Returns an orphaned copy.
	 *
	 * @param reason why
	 * @param time   current game time
	 * @return the copy
	 */
	public DeviceRecord orphaned(OrphanReason reason, long time) {
		return new DeviceRecord(id, typeId, location, ownerId, DeviceStatus.ORPHANED, Objects.requireNonNull(reason), createdAt, time);
	}

	/**
	 * Returns a copy at a new location, keeping status.
	 *
	 * @param newLocation the location
	 * @param time        current game time
	 * @return the copy
	 */
	public DeviceRecord withLocation(DeviceLocation newLocation, long time) {
		return new DeviceRecord(id, typeId, newLocation, ownerId, status, orphanCause, createdAt, time);
	}
}
