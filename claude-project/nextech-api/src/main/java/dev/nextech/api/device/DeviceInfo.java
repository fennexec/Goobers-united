package dev.nextech.api.device;

import dev.nextech.api.id.NamespacedId;

import java.util.Optional;
import java.util.UUID;

/** A read-only view of one device's registry record. */
public interface DeviceInfo {
	/**
	 * Returns the persistent identity.
	 *
	 * @return the device id
	 */
	DeviceId id();

	/**
	 * Returns the device type id.
	 *
	 * @return the id of the {@link DeviceType}; the type may not be registered if the mod
	 *         providing it was removed
	 */
	NamespacedId typeId();

	/**
	 * Returns the last known location of the host.
	 *
	 * @return the location
	 */
	DeviceLocation location();

	/**
	 * Returns the owning player, if any.
	 *
	 * @return the owner's UUID, or empty for unowned (for example world-generated) devices
	 */
	Optional<UUID> owner();

	/**
	 * Returns the lifecycle status.
	 *
	 * @return the status
	 */
	DeviceStatus status();

	/**
	 * Returns why the device is orphaned.
	 *
	 * @return the reason, present only when {@link #status()} is {@link DeviceStatus#ORPHANED}
	 */
	Optional<OrphanReason> orphanReason();

	/**
	 * Returns the server game time when the record was created.
	 *
	 * @return game time in ticks
	 */
	long createdAt();

	/**
	 * Returns the server game time of the record's last status change or confirmation.
	 *
	 * @return game time in ticks
	 */
	long lastSeenAt();
}
