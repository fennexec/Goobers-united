package dev.nextech.core.device;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.id.NamespacedId;

import java.util.Objects;
import java.util.UUID;

/**
 * Decides the ownership of a record that the registry repairs from its host (the host's id is
 * unknown to the registry), from the evidence outside the registry: the ownership snapshot, removal
 * tombstones and the host's placement claim (docs/BATTERY_BANKS.md §8.3 rule 5, §8.4).
 */
@FunctionalInterface
public interface OwnershipPolicy {
	/**
	 * The decision.
	 *
	 * @param state  the ownership state
	 * @param owner  the owner, non-null exactly for {@link OwnershipState#KNOWN_OWNER}
	 * @param reason why, for logs and conflict records
	 */
	record Decision(OwnershipState state, UUID owner, String reason) {
		/**
		 * Validates the decision.
		 *
		 * @throws IllegalArgumentException if the owner does not match the state
		 */
		public Decision {
			Objects.requireNonNull(state, "state");
			Objects.requireNonNull(reason, "reason");
			if ((state == OwnershipState.KNOWN_OWNER) != (owner != null)) {
				throw new IllegalArgumentException("owner must be set exactly for KNOWN_OWNER");
			}
		}

		/**
		 * An unknown decision.
		 *
		 * @param reason why
		 * @return the decision
		 */
		public static Decision unknown(String reason) {
			return new Decision(OwnershipState.OWNERSHIP_UNKNOWN, null, reason);
		}
	}

	/**
	 * Decides the ownership of a repaired record.
	 *
	 * @param id       the id the host holds
	 * @param typeId   the host's device type
	 * @param location where the host is
	 * @param claim    the host's placement claim, or {@code null}
	 * @param now      overworld game time
	 * @return the decision
	 */
	Decision repair(DeviceId id, NamespacedId typeId, DeviceLocation location, PlacementClaim claim, long now);

	/**
	 * The policy without any evidence outside the registry: only a placement claim that passes
	 * every check of §8.3 rule 5 (except the tombstone, which needs the store) is trusted.
	 */
	OwnershipPolicy CLAIM_ONLY = (id, typeId, location, claim, now) -> {
		if (claim == null) {
			return Decision.unknown("repaired without ownership evidence");
		}
		String untrusted = claim.untrustedReason(id, location, now);
		return untrusted == null
				? new Decision(OwnershipState.KNOWN_OWNER, claim.owner(), "repaired from the host's placement claim")
				: Decision.unknown("placement claim untrusted: " + untrusted);
	};
}
