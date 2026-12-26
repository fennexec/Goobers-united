package dev.nextech.mod.device.state;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.device.OwnershipState;
import dev.nextech.core.device.PlacementClaim;
import dev.nextech.mod.device.state.OwnershipStore.Origin;
import dev.nextech.mod.device.state.OwnershipStore.Reason;
import dev.nextech.mod.device.state.OwnershipStore.Snapshot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ownership sections of the device state file (docs/BATTERY_BANKS.md §8.3, §8.7). */
class OwnershipStoreTest {
	static final DeviceLocation AT = new DeviceLocation(NamespacedId.of("minecraft", "overworld"), 3, 64, -2);
	static final DeviceId A = new DeviceId(new UUID(1, 1));
	static final UUID ALICE = new UUID(0, 1);

	@AfterEach
	void resetHooks() {
		OwnershipStore.failNextConflictWrite = false;
		OwnershipStore.failNextFallback = false;
	}

	static CompoundTag tag(String k, String v) {
		CompoundTag t = new CompoundTag();
		t.putString(k, v);
		return t;
	}

	@Test
	void snapshotsTombstonesAndConflictsSurviveASaveAndLoad() {
		DeviceStateSavedData data = DeviceStateSavedData.parse(new CompoundTag());
		OwnershipStore s = data.ownership();
		s.putSnapshot(Snapshot.of(A, OwnershipState.KNOWN_OWNER, ALICE, AT, 500L, Origin.CREATED, 501));
		DeviceId b = new DeviceId(new UUID(1, 2));
		s.removed(b, 700);
		int seq = s.addConflict(A, AT, Reason.EVIDENCE_DISAGREES, "x", tag("f", "1"), tag("r", "2"), null, 800);
		CompoundTag written = data.write();
		assertEquals(DeviceStateSavedData.SCHEMA_VERSION, written.getIntOr("schema_version", -1));
		OwnershipStore r = DeviceStateSavedData.parse(written).ownership();
		assertEquals(s.snapshot(A), r.snapshot(A));
		assertTrue(r.tombstoned(b));
		assertEquals(1, r.openConflicts(A).size());
		assertEquals(seq, r.openConflicts(A).get(0).seq());
		assertEquals(tag("f", "1"), r.openConflicts(A).get(0).fEvidence());
	}

	@Test
	void schemaOneFilesLoadWithEmptyOwnershipSections() {
		CompoundTag v1 = new CompoundTag();
		v1.putInt("schema_version", 1);
		OwnershipStore s = DeviceStateSavedData.parse(v1).ownership();
		assertTrue(s.snapshotIds().isEmpty());
		assertTrue(s.conflictDevices().isEmpty());
	}

	@Test
	void malformedEntriesAreQuarantinedAndTreatedAsAbsent() {
		CompoundTag raw = new CompoundTag();
		ListTag prov = new ListTag();
		CompoundTag bad = Snapshot.of(A, OwnershipState.KNOWN_OWNER, ALICE, AT, null, Origin.CREATED, 1).encode();
		bad.remove("owner"); // KNOWN_OWNER without an owner
		prov.add(bad);
		raw.put("provenance", prov);
		ListTag con = new ListTag();
		CompoundTag record = new CompoundTag();
		record.putString("id", A.toString());
		record.putString("dim", "minecraft:overworld");
		record.putInt("x", 1);
		record.putInt("y", 1);
		record.putInt("z", 1);
		ListTag entries = new ListTag();
		entries.add(tag("reason", "NO_SUCH_REASON"));
		record.put("conflicts", entries);
		con.add(record);
		raw.put("ownership_conflicts", con);
		DeviceStateSavedData data = DeviceStateSavedData.parse(raw);
		assertTrue(data.ownership().snapshot(A).isEmpty(), "malformed = absent");
		assertTrue(data.ownership().snapshotMalformed(A));
		assertTrue(data.ownership().quarantinedConflictDevices().contains(A), "listed even though its record is gone");
		assertEquals(2, data.quarantineSize(), "raw data kept");
		assertThrows(IllegalStateException.class,
				() -> data.ownership().addConflict(A, AT, Reason.EVIDENCE_DISAGREES, "", null, null, null, 1),
				"never appends to a quarantined record");
	}

	@Test
	void identicalDetectionsAreDeduplicatedDistinctOnesAreNot() {
		OwnershipStore s = DeviceStateSavedData.parse(new CompoundTag()).ownership();
		int first = s.addConflict(A, AT, Reason.CLAIM_UNTRUSTED, "d", null, null, tag("claim", "1"), 10);
		for (int i = 0; i < 50; i++) {
			assertEquals(first, s.addConflict(A, AT, Reason.CLAIM_UNTRUSTED, "d", null, null, tag("claim", "1"), 11 + i));
		}
		assertEquals(1, s.openConflicts(A).size());
		assertEquals(51, s.openConflicts(A).get(0).seen());
		s.addConflict(A, AT, Reason.CLAIM_UNTRUSTED, "d", null, null, tag("claim", "2"), 70);
		s.addConflict(A, AT, Reason.EVIDENCE_DISAGREES, "d", null, null, tag("claim", "1"), 71);
		assertEquals(3, s.openConflicts(A).size(), "another claim or another reason is a new entry; nothing merged");
	}

	@Test
	void openEntriesAreNeverPrunedResolvedHistoryIsLimitedToEight() {
		OwnershipStore s = DeviceStateSavedData.parse(new CompoundTag()).ownership();
		for (int round = 0; round < 5; round++) {
			for (int i = 0; i < 3; i++) {
				s.addConflict(A, AT, Reason.EVIDENCE_DISAGREES, "r" + round, tag("i", round + "-" + i), null, null, round);
			}
			s.resolve(A, AT, tag("result", "KNOWN_UNOWNED"), null, round);
		}
		assertEquals(OwnershipStore.MAX_RESOLVED_PER_DEVICE, s.conflicts(A).size(), "15 resolved, 8 kept");
		for (int i = 0; i < 12; i++) {
			s.addConflict(A, AT, Reason.EVIDENCE_DISAGREES, "open", tag("o", "" + i), null, null, 100 + i);
		}
		assertEquals(12, s.openConflicts(A).size(), "open entries are never pruned, even above the warning level");
		assertEquals(OwnershipStore.MAX_RESOLVED_PER_DEVICE + 12, s.conflicts(A).size());
		// the oldest resolved went first
		assertEquals(8, s.conflicts(A).get(0).seq());
	}

	@Test
	void softDeviceCapPrunesOnlyResolvedOnlyDevices() {
		OwnershipStore s = DeviceStateSavedData.parse(new CompoundTag()).ownership();
		for (int i = 0; i < OwnershipStore.SOFT_DEVICE_CAP; i++) {
			DeviceId id = new DeviceId(new UUID(2, i));
			s.addConflict(id, AT, Reason.EVIDENCE_DISAGREES, "", null, null, null, i);
			s.resolve(id, AT, tag("result", "x"), null, i);
		}
		for (int i = 0; i < 10; i++) {
			s.addConflict(new DeviceId(new UUID(3, i)), AT, Reason.EVIDENCE_DISAGREES, "", null, null, null, 1_000_000 + i);
		}
		assertEquals(OwnershipStore.SOFT_DEVICE_CAP, s.conflictDevices().size());
		for (int i = 0; i < 10; i++) {
			assertEquals(1, s.openConflicts(new DeviceId(new UUID(3, i))).size(), "open never pruned");
		}
		assertTrue(s.conflicts(new DeviceId(new UUID(2, 0))).isEmpty(), "oldest resolved-only device pruned");
		// only open devices left to add: the soft cap is exceeded, nothing open is lost
		OwnershipStore t = DeviceStateSavedData.parse(new CompoundTag()).ownership();
		for (int i = 0; i < OwnershipStore.SOFT_DEVICE_CAP + 5; i++) {
			t.addConflict(new DeviceId(new UUID(4, i)), AT, Reason.EVIDENCE_DISAGREES, "", null, null, null, i);
		}
		assertEquals(OwnershipStore.SOFT_DEVICE_CAP + 5, t.conflictDevices().size(), "a soft cap, not a hard cap on open conflicts");
	}

	@Test
	void oversizedEvidenceGoesToTheQuarantineByReference() {
		DeviceStateSavedData data = DeviceStateSavedData.parse(new CompoundTag());
		CompoundTag big = new CompoundTag();
		big.putString("blob", "x".repeat(4000));
		data.ownership().addConflict(A, AT, Reason.EVIDENCE_DISAGREES, "", big, null, null, 1);
		CompoundTag stored = (CompoundTag) data.ownership().openConflicts(A).get(0).fEvidence();
		assertTrue(stored.getString("quarantine_ref").isPresent());
		assertEquals(1, data.quarantineSize());
	}

	@Test
	void forcedWriteFailureThrows() {
		OwnershipStore s = DeviceStateSavedData.parse(new CompoundTag()).ownership();
		OwnershipStore.failNextConflictWrite = true;
		assertThrows(IllegalStateException.class, () -> s.addConflict(A, AT, Reason.EVIDENCE_DISAGREES, "", null, null, null, 1));
		assertTrue(s.conflicts(A).isEmpty());
	}

	@Test
	void inspectionIsPerOperatorAndCoversEveryOpenEntry() {
		OwnershipStore s = DeviceStateSavedData.parse(new CompoundTag()).ownership();
		UUID op = new UUID(9, 9);
		s.addConflict(A, AT, Reason.EVIDENCE_DISAGREES, "", tag("a", "1"), null, null, 1);
		s.markInspected(A, op);
		assertTrue(s.allOpenInspected(A, op));
		s.addConflict(A, AT, Reason.EVIDENCE_DISAGREES, "", tag("a", "2"), null, null, 2);
		assertFalse(s.allOpenInspected(A, op), "an entry added after the last show needs another show");
		assertFalse(s.allOpenInspected(A, new UUID(9, 8)));
	}

	@Test
	void tombstonesArePrunedAfterTheTrustWindowNeverWithAnInvalidClock() {
		OwnershipStore s = DeviceStateSavedData.parse(new CompoundTag()).ownership();
		s.removed(A, 1_000);
		assertEquals(0, s.pruneTombstones(-1));
		assertEquals(0, s.pruneTombstones(1_000 + PlacementClaim.TRUST_WINDOW));
		assertTrue(s.tombstoned(A));
		assertEquals(1, s.pruneTombstones(1_001 + PlacementClaim.TRUST_WINDOW));
		assertFalse(s.tombstoned(A));
	}

	@Test
	void exactClaimMatchingComparesEveryField() {
		PlacementClaim claim = new PlacementClaim(ALICE, AT, 500, A);
		Snapshot exact = Snapshot.of(A, OwnershipState.KNOWN_OWNER, ALICE, AT, 500L, Origin.CREATED, 501);
		assertTrue(exact.matchesClaim(claim));
		assertFalse(Snapshot.of(A, OwnershipState.KNOWN_OWNER, new UUID(0, 2), AT, 500L, Origin.CREATED, 501).matchesClaim(claim));
		assertFalse(Snapshot.of(A, OwnershipState.KNOWN_OWNER, ALICE, AT, 499L, Origin.CREATED, 501).matchesClaim(claim));
		assertFalse(Snapshot.of(A, OwnershipState.KNOWN_OWNER, ALICE, new DeviceLocation(AT.dimension(), 4, 64, -2), 500L, Origin.CREATED, 501)
				.matchesClaim(claim));
		assertFalse(Snapshot.of(A, OwnershipState.KNOWN_OWNER, ALICE, AT, null, Origin.CREATED, 501).matchesClaim(claim));
		assertFalse(Snapshot.of(A, OwnershipState.OWNERSHIP_UNKNOWN, null, AT, 500L, Origin.UNKNOWN_SET, 501).matchesClaim(claim));
		assertFalse(exact.matchesClaim(new PlacementClaim(ALICE, AT, 500, null)), "an unbound claim never matches");
	}

	@Test
	void onDiskKeysFollowContent() {
		DeviceStateSavedData data = DeviceStateSavedData.parse(new CompoundTag());
		OwnershipStore s = data.ownership();
		s.putSnapshot(Snapshot.of(A, OwnershipState.KNOWN_OWNER, ALICE, AT, 500L, Origin.CREATED, 501));
		int seq = s.addConflict(A, AT, Reason.EVIDENCE_DISAGREES, "", null, null, null, 1);
		var keys = OwnershipStore.onDiskKeys(data.write());
		assertTrue(keys.contains(s.snapshotKey(A)));
		assertTrue(keys.contains(OwnershipStore.entryKey(A, seq)));
		s.putSnapshot(Snapshot.of(A, OwnershipState.OWNERSHIP_UNKNOWN, null, AT, null, Origin.UNKNOWN_SET, 502));
		assertFalse(keys.contains(s.snapshotKey(A)), "a changed snapshot is not confirmed by an older read-back");
		assertTrue(OwnershipStore.onDiskKeys(new CompoundTag()).isEmpty());
		ListTag garbage = new ListTag();
		garbage.add(StringTag.valueOf("x"));
		CompoundTag g = new CompoundTag();
		g.put("provenance", garbage);
		assertTrue(OwnershipStore.onDiskSnapshots(g).isEmpty());
	}

	@Test
	void everySaveIsInOrderAndHasTheLatest() {
		DeviceStateSavedData data = DeviceStateSavedData.parse(new CompoundTag());
		OwnershipStore s = data.ownership();
		for (int i : new int[] {5, 2, 9, 1}) {
			s.putSnapshot(Snapshot.of(new DeviceId(new UUID(1, i)), OwnershipState.KNOWN_OWNER, ALICE, AT, 500L, Origin.CREATED, i));
			s.removed(new DeviceId(new UUID(2, i)), i);
		}
		CompoundTag first = data.write();
		assertEquals(first, data.write(), "nothing changed");
		assertEquals(java.util.List.of(1L, 2L, 5L, 9L), first.getListOrEmpty("provenance").compoundStream().map(t -> t.getLongOr("at", 0)).toList());
		assertEquals(java.util.List.of(1L, 2L, 5L, 9L), first.getListOrEmpty("removed").compoundStream().map(t -> t.getLongOr("at", 0)).toList());
		s.putSnapshot(Snapshot.of(new DeviceId(new UUID(1, 2)), OwnershipState.OWNERSHIP_UNKNOWN, null, AT, null, Origin.UNKNOWN_SET, 77));
		s.removed(new DeviceId(new UUID(1, 5)), 78);
		assertEquals(java.util.List.of(1L, 77L, 9L), data.write().getListOrEmpty("provenance").compoundStream().map(t -> t.getLongOr("at", 0)).toList());
		assertEquals(first, DeviceStateSavedData.parse(first).write(), "and back");
	}
}
