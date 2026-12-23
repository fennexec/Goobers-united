package dev.nextech.mod.device.persist;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.core.device.OwnershipState;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Battery banks phase 0 (docs/BATTERY_BANKS.md §8, §11): the owner field of a saved registry record.
 * Pins current behaviour; it does not change it.
 */
class DeviceRecordOwnerNbtTest {
	static final DeviceLocation AT = new DeviceLocation(NamespacedId.of("minecraft", "overworld"), 1, 64, 1);
	static final NamespacedId TYPE = NamespacedId.of("nextech", "battery");

	static DeviceRecord record(UUID owner) {
		return new DeviceRecord(new DeviceId(new UUID(9, 1)), TYPE, AT, owner, DeviceStatus.DORMANT, null, 10, 20);
	}

	@Test
	void ownerRoundTrips() {
		UUID owner = new UUID(3, 4);
		CompoundTag tag = DeviceRecordNbt.encode(record(owner), null);
		assertEquals(owner.toString(), tag.getStringOr(DeviceRecordNbt.OWNER, ""));
		assertEquals(Optional.of(owner), DeviceRecordNbt.decode(tag).record().owner());
	}

	@Test
	void ownerlessRecordWritesNoOwnerAndReadsBackOwnerless() {
		CompoundTag tag = DeviceRecordNbt.encode(record(null), null);
		assertFalse(tag.contains(DeviceRecordNbt.OWNER));
		assertEquals(Optional.empty(), DeviceRecordNbt.decode(tag).record().owner());
	}

	@Test
	void ownershipStateRoundTripsForEveryState() {
		for (OwnershipState state : OwnershipState.values()) {
			UUID owner = state == OwnershipState.KNOWN_OWNER ? new UUID(3, 4) : null;
			DeviceRecord r = new DeviceRecord(new DeviceId(new UUID(9, 1)), TYPE, AT, owner, state, DeviceStatus.DORMANT, null, 10, 20);
			CompoundTag tag = DeviceRecordNbt.encode(r, null);
			assertEquals(state.name(), tag.getStringOr("owner_state", ""));
			assertEquals(r, DeviceRecordNbt.decode(tag).record());
		}
	}

	@Test
	void schemaOneEntriesDeriveOwnershipNeverUnowned() {
		CompoundTag owned = DeviceRecordNbt.encode(record(new UUID(3, 4)), null);
		owned.remove("owner_state");
		assertEquals(OwnershipState.KNOWN_OWNER, DeviceRecordNbt.decode(owned).record().ownership());
		CompoundTag ownerless = DeviceRecordNbt.encode(record(null), null);
		ownerless.remove("owner_state");
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, DeviceRecordNbt.decode(ownerless).record().ownership());
	}

	@Test
	void inconsistentOrUnknownOwnershipStateRejectsTheEntry() {
		CompoundTag tag = DeviceRecordNbt.encode(record(new UUID(3, 4)), null);
		tag.putString("owner_state", "KNOWN_UNOWNED");
		assertThrows(IllegalArgumentException.class, () -> DeviceRecordNbt.decode(tag), "an owner with KNOWN_UNOWNED");
		CompoundTag bogus = DeviceRecordNbt.encode(record(null), null);
		bogus.putString("owner_state", "PROBABLY_ALICE");
		assertThrows(IllegalArgumentException.class, () -> DeviceRecordNbt.decode(bogus));
	}

	@Test
	void fallbackFieldsAreKeptAsExtraKeysAndNeverReadAsOwnership() {
		CompoundTag tag = DeviceRecordNbt.encode(record(null), null);
		tag.putString("prior_owner", new UUID(3, 4).toString());
		tag.putString("prior_owner_state", "KNOWN_OWNER");
		DeviceRecordNbt.Decoded decoded = DeviceRecordNbt.decode(tag);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, decoded.record().ownership());
		assertEquals(Optional.empty(), decoded.record().owner());
		assertEquals(new UUID(3, 4).toString(), decoded.extra().getStringOr("prior_owner", ""));
	}

	@Test
	void malformedOwnerRejectsTheWholeEntry() {
		// the entry is then quarantined by the saved data; its host later repairs a record without an owner
		CompoundTag tag = DeviceRecordNbt.encode(record(new UUID(3, 4)), null);
		tag.putString(DeviceRecordNbt.OWNER, "not-a-uuid");
		IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> DeviceRecordNbt.decode(tag));
		assertTrue(e.getMessage().contains(DeviceRecordNbt.OWNER), e.getMessage());
	}
}
