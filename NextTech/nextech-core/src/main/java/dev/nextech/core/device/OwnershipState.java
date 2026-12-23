package dev.nextech.core.device;

/**
 * Ownership provenance of a device record (docs/BATTERY_BANKS.md §8.1). Internal to NexTech: the
 * public {@code DeviceInfo.owner()} reports an owner only for {@link #KNOWN_OWNER}.
 */
public enum OwnershipState {
	/** Owned by the player in the record's owner field. */
	KNOWN_OWNER,
	/** Deliberately unowned: created without a real player and without copied identity. */
	KNOWN_UNOWNED,
	/**
	 * The owner was lost or cannot be established. Explicit and absorbing: no automatic rule
	 * changes it; only an operator's resolution does.
	 */
	OWNERSHIP_UNKNOWN
}
