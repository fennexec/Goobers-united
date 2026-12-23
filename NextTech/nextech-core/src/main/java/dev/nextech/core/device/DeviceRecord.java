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
 * @param ownerId      the owner; non-null exactly when {@code ownership} is {@link OwnershipState#KNOWN_OWNER}
 * @param ownership    the ownership provenance (docs/BATTERY_BANKS.md §8.1)
 * @param status       the lifecycle status
 * @param orphanCause  the orphan reason, non-null exactly when {@code status} is ORPHANED
 * @param createdAt    creation game time
 * @param lastSeenAt   game time of the last status change or confirmation
 * @param stowTicket   the ticket the carried item must present, non-null exactly when {@code status} is STOWED
 */
public record DeviceRecord(
		DeviceId id,
		NamespacedId typeId,
		DeviceLocation location,
		UUID ownerId,
		OwnershipState ownership,
		DeviceStatus status,
		OrphanReason orphanCause,
		long createdAt,
		long lastSeenAt,
		UUID stowTicket) implements DeviceInfo {

	/**
	 * Validates the record.
	 *
	 * @throws IllegalArgumentException if the orphan reason does not match the status, or the owner
	 *                                  does not match the ownership state
	 */
	public DeviceRecord {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(typeId, "typeId");
		Objects.requireNonNull(location, "location");
		Objects.requireNonNull(ownership, "ownership");
		Objects.requireNonNull(status, "status");
		if ((status == DeviceStatus.ORPHANED) != (orphanCause != null)) {
			throw new IllegalArgumentException("orphanReason must be set exactly when status is ORPHANED: " + status + "/" + orphanCause);
		}
		if ((status == DeviceStatus.STOWED) != (stowTicket != null)) {
			throw new IllegalArgumentException("a stow ticket must be set exactly when status is STOWED: " + status);
		}
		if ((ownership == OwnershipState.KNOWN_OWNER) != (ownerId != null)) {
			throw new IllegalArgumentException("an owner must be set exactly when ownership is KNOWN_OWNER: " + ownership + "/" + ownerId);
		}
	}

	/**
	 * A record that is not stowed.
	 *
	 * @param id          the identity
	 * @param typeId      the device type id
	 * @param location    the last known location
	 * @param ownerId     the owner, or {@code null}
	 * @param ownership   the ownership provenance
	 * @param status      the lifecycle status, not STOWED
	 * @param orphanCause the orphan reason
	 * @param createdAt   creation game time
	 * @param lastSeenAt  game time of the last status change
	 */
	public DeviceRecord(DeviceId id, NamespacedId typeId, DeviceLocation location, UUID ownerId, OwnershipState ownership, DeviceStatus status,
						OrphanReason orphanCause, long createdAt, long lastSeenAt) {
		this(id, typeId, location, ownerId, ownership, status, orphanCause, createdAt, lastSeenAt, null);
	}

	/**
	 * A record whose ownership follows from the owner field alone, as in records saved before
	 * ownership provenance: an owner means {@link OwnershipState#KNOWN_OWNER}, none means
	 * {@link OwnershipState#OWNERSHIP_UNKNOWN} (never assumed unowned, §8.9).
	 *
	 * @param id          the identity
	 * @param typeId      the device type id
	 * @param location    the last known location
	 * @param ownerId     the owner, or {@code null}
	 * @param status      the lifecycle status
	 * @param orphanCause the orphan reason
	 * @param createdAt   creation game time
	 * @param lastSeenAt  game time of the last status change
	 */
	public DeviceRecord(DeviceId id, NamespacedId typeId, DeviceLocation location, UUID ownerId, DeviceStatus status,
						OrphanReason orphanCause, long createdAt, long lastSeenAt) {
		this(id, typeId, location, ownerId, ownerId != null ? OwnershipState.KNOWN_OWNER : OwnershipState.OWNERSHIP_UNKNOWN,
				status, orphanCause, createdAt, lastSeenAt);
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
	 * @param newStatus the status (not ORPHANED or STOWED; use {@link #orphaned}, {@link #stowed})
	 * @param time      current game time
	 * @return the copy
	 */
	public DeviceRecord withStatus(DeviceStatus newStatus, long time) {
		return new DeviceRecord(id, typeId, location, ownerId, ownership, newStatus, null, createdAt, time);
	}

	/**
	 * Returns an orphaned copy.
	 *
	 * @param reason why
	 * @param time   current game time
	 * @return the copy
	 */
	public DeviceRecord orphaned(OrphanReason reason, long time) {
		return new DeviceRecord(id, typeId, location, ownerId, ownership, DeviceStatus.ORPHANED, Objects.requireNonNull(reason), createdAt, time);
	}

	/**
	 * Returns a stowed copy: carried as an item, last seen here.
	 *
	 * @param ticket what the item must present to place it
	 * @param time   current game time
	 * @return the copy
	 */
	public DeviceRecord stowed(UUID ticket, long time) {
		return new DeviceRecord(id, typeId, location, ownerId, ownership, DeviceStatus.STOWED, null, createdAt, time, Objects.requireNonNull(ticket));
	}

	/**
	 * Returns a copy at a new location, keeping status.
	 *
	 * @param newLocation the location
	 * @param time        current game time
	 * @return the copy
	 */
	public DeviceRecord withLocation(DeviceLocation newLocation, long time) {
		return new DeviceRecord(id, typeId, newLocation, ownerId, ownership, status, orphanCause, createdAt, time, stowTicket);
	}

	/**
	 * Returns a copy with other ownership, keeping everything else (including the time stamps).
	 *
	 * @param state the ownership state
	 * @param owner the owner, non-null exactly for {@link OwnershipState#KNOWN_OWNER}
	 * @return the copy
	 */
	public DeviceRecord withOwnership(OwnershipState state, UUID owner) {
		return new DeviceRecord(id, typeId, location, owner, state, status, orphanCause, createdAt, lastSeenAt, stowTicket);
	}
}
