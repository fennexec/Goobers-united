package dev.nextech.api.device;

import java.util.Optional;

/**
 * Events the device registry posts on the server thread, in the order the changes happened.
 * Subscribe through {@link dev.nextech.api.NexTechServices#events()}.
 */
public sealed interface DeviceLifecycleEvent {

	/**
	 * Returns the device the event is about, as it is after the change.
	 *
	 * @return the device
	 */
	DeviceInfo device();

	/** Why a record was created. */
	enum RegistrationCause {
		/** A new device was placed. */
		NEW,
		/** A host claimed an id that had no record, and the record was rebuilt from the host. */
		REPAIRED,
		/** A host claimed an id that belongs to a device elsewhere, so it got a new id. */
		DUPLICATE_REASSIGNED,
		/** A host claimed an id whose record has a different device type, so it got a new id. */
		TYPE_MISMATCH_REASSIGNED
	}

	/**
	 * A record was created.
	 *
	 * @param device    the new record
	 * @param cause     why
	 * @param claimedId the id the host claimed, for the reassignment causes and for {@code REPAIRED}
	 */
	record Registered(DeviceInfo device, RegistrationCause cause, Optional<DeviceId> claimedId)
			implements DeviceLifecycleEvent {
	}

	/**
	 * A device became {@link DeviceStatus#ACTIVE}.
	 *
	 * @param device the device
	 */
	record Activated(DeviceInfo device) implements DeviceLifecycleEvent {
	}

	/**
	 * A device became {@link DeviceStatus#DORMANT} because its chunk unloaded.
	 *
	 * @param device the device
	 */
	record Deactivated(DeviceInfo device) implements DeviceLifecycleEvent {
	}

	/**
	 * A device became {@link DeviceStatus#ORPHANED}.
	 *
	 * @param device the device
	 * @param reason why
	 */
	record Orphaned(DeviceInfo device, OrphanReason reason) implements DeviceLifecycleEvent {
	}

	/**
	 * A device's recorded location changed (an explicit move, or an orphan reclaimed elsewhere).
	 *
	 * @param device   the device, at its new location
	 * @param previous the old location
	 */
	record Relocated(DeviceInfo device, DeviceLocation previous) implements DeviceLifecycleEvent {
	}

	/**
	 * A record was deleted (the device was broken, or an orphan was purged).
	 *
	 * @param device the record as it was just before deletion
	 */
	record Removed(DeviceInfo device) implements DeviceLifecycleEvent {
	}
}
