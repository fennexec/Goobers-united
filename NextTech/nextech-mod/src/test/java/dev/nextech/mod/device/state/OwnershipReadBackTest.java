package dev.nextech.mod.device.state;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.device.OwnershipState;
import dev.nextech.core.device.PlacementClaim;
import dev.nextech.mod.device.state.OwnershipReadBack.ClaimItem;
import dev.nextech.mod.device.state.OwnershipReadBack.ClaimOutcome;
import dev.nextech.mod.device.state.OwnershipReadBack.Request;
import dev.nextech.mod.device.state.OwnershipStore.Origin;
import dev.nextech.mod.device.state.OwnershipStore.Snapshot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The pure part of the read-back (computed on the IO pool). */
class OwnershipReadBackTest {
	static final DeviceLocation AT = new DeviceLocation(NamespacedId.of("minecraft", "overworld"), 1, 64, 1);
	static final DeviceId A = new DeviceId(new UUID(1, 1));
	static final DeviceId B = new DeviceId(new UUID(1, 2));
	static final UUID ALICE = new UUID(0, 1);

	static CompoundTag f(Snapshot... snapshots) {
		DeviceStateSavedData data = DeviceStateSavedData.parse(new CompoundTag());
		for (Snapshot s : snapshots) {
			data.ownership().putSnapshot(s);
		}
		return data.write();
	}

	@Test
	void outcomesForMatchMismatchAbsentAndMalformed() {
		PlacementClaim claim = new PlacementClaim(ALICE, AT, 500, A);
		PlacementClaim claimB = new PlacementClaim(ALICE, AT, 500, B);
		Snapshot good = Snapshot.of(A, OwnershipState.KNOWN_OWNER, ALICE, AT, 500L, Origin.CREATED, 1);
		Snapshot other = Snapshot.of(A, OwnershipState.KNOWN_OWNER, ALICE, AT, 499L, Origin.CREATED, 1);
		Request req = new Request(1, List.of(new ClaimItem(A, claim, 0), new ClaimItem(B, claimB, 0)), Set.of(), Set.of(),
				Map.of(A, "snapshot:" + A + ":" + good.encode().hashCode()));
		var match = OwnershipReadBack.compute(req, Optional.of(f(good)), Optional.empty());
		assertEquals(ClaimOutcome.MATCH, match.claims().stream().filter(c -> c.item().id().equals(A)).findFirst().orElseThrow().outcome());
		assertEquals(ClaimOutcome.ABSENT, match.claims().stream().filter(c -> c.item().id().equals(B)).findFirst().orElseThrow().outcome());
		assertEquals(ClaimOutcome.STALE, OwnershipReadBack.compute(req, Optional.of(f(other)), Optional.empty()).claims().get(0).outcome(),
				"a file that is not the requested snapshot is no evidence");
		Request reqOther = new Request(1, List.of(new ClaimItem(A, claim, 0)), Set.of(), Set.of(),
				Map.of(A, "snapshot:" + A + ":" + other.encode().hashCode()));
		var mismatch = OwnershipReadBack.compute(reqOther, Optional.of(f(other)), Optional.empty());
		assertEquals(ClaimOutcome.MISMATCH, mismatch.claims().get(0).outcome(), "the requested snapshot itself differs from the claim");
		CompoundTag malformed = new CompoundTag();
		ListTag list = new ListTag();
		CompoundTag bad = new CompoundTag();
		bad.putString("id", A.toString());
		list.add(bad);
		malformed.put("provenance", list);
		assertEquals(ClaimOutcome.ABSENT, OwnershipReadBack.compute(req, Optional.of(malformed), Optional.empty()).claims().get(0).outcome(),
				"malformed on disk confirms nothing");
	}

	@Test
	void unreadFilesConfirmNothing() {
		Request req = new Request(4, List.of(new ClaimItem(A, new PlacementClaim(ALICE, AT, 500, A), 0)), Set.of(A),
				Set.of(OwnershipStore.entryKey(A, 1)), Map.of(A, "snapshot:" + A + ":0"));
		var r = OwnershipReadBack.compute(req, Optional.empty(), Optional.empty());
		assertFalse(r.fRead());
		assertFalse(r.rRead());
		assertTrue(r.claims().isEmpty());
		assertTrue(r.unknownOnDisk().isEmpty());
		assertTrue(r.confirmedKeys().isEmpty());
		assertEquals(4, r.generation());
	}

	@Test
	void onlyPendingItemsAreIndexedAndConfirmed() {
		DeviceStateSavedData data = DeviceStateSavedData.parse(new CompoundTag());
		data.ownership().putSnapshot(Snapshot.of(A, OwnershipState.OWNERSHIP_UNKNOWN, null, AT, null, Origin.UNKNOWN_SET, 1));
		data.ownership().putSnapshot(Snapshot.of(B, OwnershipState.KNOWN_OWNER, ALICE, AT, null, Origin.CREATED, 1));
		int seq = data.ownership().addConflict(A, AT, OwnershipStore.Reason.EVIDENCE_DISAGREES, "", null, null, null, 1);
		Request req = new Request(2, List.of(), Set.of(A), Set.of(OwnershipStore.entryKey(A, seq)), Map.of(A, data.ownership().snapshotKey(A)));
		CompoundTag r = new CompoundTag();
		ListTag devices = new ListTag();
		CompoundTag entry = new CompoundTag();
		entry.putString("id", A.toString());
		entry.putString("owner_state", "OWNERSHIP_UNKNOWN");
		devices.add(entry);
		r.put("devices", devices);
		var result = OwnershipReadBack.compute(req, Optional.of(data.write()), Optional.of(r));
		assertEquals(Set.of(A), result.unknownOnDisk());
		assertEquals(Set.of(OwnershipStore.entryKey(A, seq), data.ownership().snapshotKey(A)), result.confirmedKeys(),
				"B is not pending and is not indexed");
	}

	@Test
	void theRStateOfEachClaimedDeviceIsReported() {
		PlacementClaim claim = new PlacementClaim(ALICE, AT, 500, A);
		Snapshot good = Snapshot.of(A, OwnershipState.KNOWN_OWNER, ALICE, AT, 500L, Origin.CREATED, 1);
		Request req = new Request(1, List.of(new ClaimItem(A, claim, 0)), Set.of(), Set.of(), Map.of(A, "snapshot:" + A + ":" + good.encode().hashCode()));
		CompoundTag r = new CompoundTag();
		ListTag devices = new ListTag();
		CompoundTag entry = new CompoundTag();
		entry.putString("id", A.toString());
		entry.putString("owner_state", "OWNERSHIP_UNKNOWN");
		devices.add(entry);
		r.put("devices", devices);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, OwnershipReadBack.compute(req, Optional.of(f(good)), Optional.of(r)).claims().get(0).rOnDisk());
		entry.putString("owner_state", "NOT_A_STATE");
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, OwnershipReadBack.compute(req, Optional.of(f(good)), Optional.of(r)).claims().get(0).rOnDisk(),
				"malformed R state is never known");
		assertNull(OwnershipReadBack.compute(req, Optional.of(f(good)), Optional.of(new CompoundTag())).claims().get(0).rOnDisk(), "no entry");
	}
}
