package dev.nextech.core.device;

import dev.nextech.api.device.DeviceId;

import java.util.Optional;

/**
 * The registry's answer to a {@link HostReport}. The host must store {@link #record()}'s id.
 *
 * @param outcome   what happened
 * @param record    the record the host is now bound to
 * @param claimedId the id the host claimed, if any
 * @param previous  the record as it was before this reconciliation changed it (an orphan reclaimed
 *                  elsewhere), or {@code null}
 * @param ownershipNote why the record's ownership is what it is, when this reconciliation decided it
 *                  (created, repaired, made unknown), or {@code null}
 */
public record HostResolution(Outcome outcome, DeviceRecord record, Optional<DeviceId> claimedId, DeviceRecord previous,
							 String ownershipNote) {

	/**
	 * A resolution that changed no earlier record and decided no ownership.
	 *
	 * @param outcome   what happened
	 * @param record    the record
	 * @param claimedId the claimed id
	 */
	public HostResolution(Outcome outcome, DeviceRecord record, Optional<DeviceId> claimedId) {
		this(outcome, record, claimedId, null, null);
	}

	/** What the registry did. */
	public enum Outcome {
		/** The host was already bound and active. Nothing changed. */
		UNCHANGED,
		/** The record existed at this location and became active. */
		ACTIVATED,
		/** The host had no id; a new device was created. */
		CREATED,
		/** The host's id had no record; the record was rebuilt from the host. */
		REPAIRED,
		/** A stowed device was placed again with its ticket, here. */
		RESTORED,
		/** An orphaned record was reclaimed by a host at a different location. */
		RECLAIMED_ORPHAN,
		/** The claimed id belongs to a device elsewhere; the host got a new id. */
		DUPLICATE_REASSIGNED,
		/** The claimed id's record has another type; the host got a new id. */
		TYPE_MISMATCH_REASSIGNED
	}

	/**
	 * Returns whether the host must overwrite its stored id.
	 *
	 * @return {@code true} if the bound id differs from the claimed id
	 */
	public boolean idChanged() {
		return claimedId.map(id -> !id.equals(record.id())).orElse(true);
	}
}
