package dev.nextech.mod.device;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.core.device.OwnershipState;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Owner-based matching (docs/BATTERY_BANKS.md §8.8): unknown never matches; absent owners prove nothing. */
class OwnerKeyTest {
	static final DeviceLocation AT = new DeviceLocation(NamespacedId.of("minecraft", "overworld"), 0, 64, 0);
	static final UUID ALICE = new UUID(0, 1);
	static final UUID BOB = new UUID(0, 2);
	static int next;

	static DeviceRecord rec(OwnershipState state, UUID owner) {
		return new DeviceRecord(new DeviceId(new UUID(3, ++next)), NamespacedId.of("nextech", "router"), AT, owner, state, DeviceStatus.ACTIVE, null, 1, 1);
	}

	@Test
	void knownOwnersMatchOnlyTheSameOwner() {
		OwnerKey alice = OwnerKey.of(rec(OwnershipState.KNOWN_OWNER, ALICE));
		assertTrue(alice.matches(rec(OwnershipState.KNOWN_OWNER, ALICE)));
		assertFalse(alice.matches(rec(OwnershipState.KNOWN_OWNER, BOB)));
		assertFalse(alice.matches(rec(OwnershipState.KNOWN_UNOWNED, null)));
		assertFalse(alice.matches(rec(OwnershipState.OWNERSHIP_UNKNOWN, null)));
	}

	@Test
	void knownUnownedMatchesOnlyKnownUnowned() {
		OwnerKey unowned = OwnerKey.of(rec(OwnershipState.KNOWN_UNOWNED, null));
		assertTrue(unowned.matches(rec(OwnershipState.KNOWN_UNOWNED, null)));
		assertFalse(unowned.matches(rec(OwnershipState.OWNERSHIP_UNKNOWN, null)), "absent owners are not shared ownership");
		assertFalse(unowned.matches(rec(OwnershipState.KNOWN_OWNER, ALICE)));
	}

	@Test
	void unknownMatchesNothingNotEvenUnknown() {
		OwnerKey unknown = OwnerKey.of(rec(OwnershipState.OWNERSHIP_UNKNOWN, null));
		for (OwnershipState s : OwnershipState.values()) {
			assertFalse(unknown.matches(rec(s, s == OwnershipState.KNOWN_OWNER ? ALICE : null)), s.name());
		}
		assertFalse(OwnerKey.UNKNOWN.matches(OwnerKey.UNKNOWN));
	}

	@Test
	void foreignDeviceInfoWithoutOwnerIsUnknownNeverUnowned() {
		dev.nextech.api.device.DeviceInfo foreign = new dev.nextech.api.device.DeviceInfo() {
			@Override
			public DeviceId id() {
				return new DeviceId(new UUID(9, 9));
			}

			@Override
			public NamespacedId typeId() {
				return NamespacedId.of("addon", "x");
			}

			@Override
			public DeviceLocation location() {
				return AT;
			}

			@Override
			public java.util.Optional<UUID> owner() {
				return java.util.Optional.empty();
			}

			@Override
			public DeviceStatus status() {
				return DeviceStatus.ACTIVE;
			}

			@Override
			public java.util.Optional<dev.nextech.api.device.OrphanReason> orphanReason() {
				return java.util.Optional.empty();
			}

			@Override
			public long createdAt() {
				return 0;
			}

			@Override
			public long lastSeenAt() {
				return 0;
			}
		};
		assertEquals(OwnerKey.UNKNOWN, OwnerKey.of(foreign));
		assertThrows(IllegalArgumentException.class, () -> new OwnerKey(OwnershipState.KNOWN_UNOWNED, ALICE));
	}
}
