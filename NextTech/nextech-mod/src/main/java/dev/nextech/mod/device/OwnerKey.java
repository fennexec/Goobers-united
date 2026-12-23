package dev.nextech.mod.device;

import dev.nextech.api.device.DeviceInfo;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.core.device.OwnershipState;

import java.util.Objects;
import java.util.UUID;

/**
 * Ownership as a matching key (docs/BATTERY_BANKS.md §8.2, §8.8): two devices "belong together" only
 * if both are {@link OwnershipState#KNOWN_OWNER} with the same owner, or both are
 * {@link OwnershipState#KNOWN_UNOWNED}. {@link OwnershipState#OWNERSHIP_UNKNOWN} never matches
 * anything, not even another unknown device; an absent owner is never proof of shared ownership.
 *
 * @param state the ownership state
 * @param owner the owner, non-null exactly for KNOWN_OWNER
 */
public record OwnerKey(OwnershipState state, UUID owner) {
	/** The key of a device whose ownership cannot be established. Matches nothing. */
	public static final OwnerKey UNKNOWN = new OwnerKey(OwnershipState.OWNERSHIP_UNKNOWN, null);

	/**
	 * Validates.
	 *
	 * @throws IllegalArgumentException if the owner does not match the state
	 */
	public OwnerKey {
		Objects.requireNonNull(state, "state");
		if ((state == OwnershipState.KNOWN_OWNER) != (owner != null)) {
			throw new IllegalArgumentException("owner must be set exactly for KNOWN_OWNER");
		}
	}

	/**
	 * The key of a device. A {@link DeviceInfo} that is not a registry record (none exist in NexTech
	 * today) is KNOWN_OWNER with an owner and UNKNOWN without one: absence never becomes "unowned".
	 *
	 * @param info the device
	 * @return its key
	 */
	public static OwnerKey of(DeviceInfo info) {
		if (info instanceof DeviceRecord r) {
			return new OwnerKey(r.ownership(), r.ownerId());
		}
		return info.owner().map(o -> new OwnerKey(OwnershipState.KNOWN_OWNER, o)).orElse(UNKNOWN);
	}

	/**
	 * Whether another device shares this ownership.
	 *
	 * @param other the other device
	 * @return {@code false} whenever either side is unknown
	 */
	public boolean matches(DeviceInfo other) {
		return matches(of(other));
	}

	/**
	 * Whether another key shares this ownership.
	 *
	 * @param other the other key
	 * @return {@code false} whenever either side is unknown
	 */
	public boolean matches(OwnerKey other) {
		return state != OwnershipState.OWNERSHIP_UNKNOWN && equals(other);
	}
}
