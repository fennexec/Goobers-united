package dev.nextech.mod.device;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.core.device.DeviceRegistry;
import dev.nextech.core.device.OwnershipPolicy;
import dev.nextech.core.device.OwnershipState;
import dev.nextech.core.device.PlacementClaim;
import dev.nextech.mod.device.persist.DeviceRecordNbt;
import dev.nextech.mod.device.persist.DeviceRegistrySavedData;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import dev.nextech.mod.device.state.OwnershipStore;
import dev.nextech.mod.device.state.OwnershipStore.EvidenceStatus;
import dev.nextech.mod.device.state.OwnershipStore.Origin;
import dev.nextech.mod.device.state.OwnershipStore.Reason;
import dev.nextech.mod.device.state.OwnershipStore.Snapshot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The ownership service without a world (docs/BATTERY_BANKS.md §8): the load-time evidence rules,
 * conflict recording with fallback and fail-closed NOT_RETAINED, simulated restarts from saved
 * files, read-back status and operator resolution.
 */
class OwnershipServiceTest {
	static final NamespacedId TYPE = NamespacedId.of("nextech", "battery");
	static final DeviceLocation AT = new DeviceLocation(NamespacedId.of("minecraft", "overworld"), 1, 64, 1);
	static final DeviceLocation ELSEWHERE = new DeviceLocation(NamespacedId.of("minecraft", "overworld"), 9, 64, 1);
	static final DeviceId A = new DeviceId(new UUID(1, 1));
	static final UUID ALICE = new UUID(0, 1);
	static final UUID BOB = new UUID(0, 2);
	static final UUID OP = new UUID(0, 99);

	/** One server's worth of state, built from saved files (a "restart" builds a new one). */
	static final class World {
		final DeviceRegistrySavedData r;
		final DeviceStateSavedData f;
		final OwnershipService service;
		final DeviceRegistry registry;
		long now = 10_000;

		World(CompoundTag rFile, CompoundTag fFile) {
			r = DeviceRegistrySavedData.parse(rFile, (reason, t) -> { });
			f = DeviceStateSavedData.parse(fFile);
			service = new OwnershipService(() -> now, f.ownership(), r);
			registry = new DeviceRegistry(() -> new UUID(5, 5), () -> now, e -> { }, service);
			service.attach(registry);
			r.attach(registry);
			service.consistencyPass();
		}

		DeviceRecord rec() {
			return registry.get(A).orElseThrow();
		}

		Optional<Snapshot> snap() {
			return f.ownership().snapshot(A);
		}
	}

	static CompoundTag rFile(DeviceRecord... records) {
		CompoundTag raw = new CompoundTag();
		raw.putInt("schema_version", DeviceRegistrySavedData.SCHEMA_VERSION);
		ListTag list = new ListTag();
		for (DeviceRecord rec : records) {
			list.add(DeviceRecordNbt.encode(rec, null));
		}
		raw.put("devices", list);
		return raw;
	}

	static CompoundTag fFile(Snapshot... snapshots) {
		DeviceStateSavedData f = DeviceStateSavedData.parse(new CompoundTag());
		for (Snapshot s : snapshots) {
			f.ownership().putSnapshot(s);
		}
		return f.write();
	}

	/** R's data compound as on disk with device A in a state. */
	static CompoundTag rDisk(OwnershipState state, UUID owner) {
		return rFile(record(state, owner, AT));
	}

	static DeviceRecord record(OwnershipState state, UUID owner, DeviceLocation at) {
		return new DeviceRecord(A, TYPE, at, owner, state, DeviceStatus.DORMANT, null, 1, 2);
	}

	static Snapshot snapshot(OwnershipState state, UUID owner, DeviceLocation at) {
		return Snapshot.of(A, state, owner, at, null, Origin.CREATED, 1);
	}

	@AfterEach
	void resetHooks() {
		OwnershipStore.failNextConflictWrite = false;
		OwnershipStore.failNextFallback = false;
	}

	// ------------------------------------------------------------------ consistency pass

	@Test
	void missingSnapshotIsBackfilledFromTheRegistryWithoutChangingIt() {
		World w = new World(rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT)), new CompoundTag());
		assertEquals(OwnershipState.KNOWN_OWNER, w.rec().ownership());
		assertTrue(w.snap().orElseThrow().sameOwnership(OwnershipState.KNOWN_OWNER, ALICE));
		assertEquals(Origin.RECOVERED, w.snap().orElseThrow().origin());
	}

	@Test
	void legacyOwnerlessRecordsBecomeUnknownNeverUnowned() {
		DeviceRecord legacy = new DeviceRecord(A, TYPE, AT, null, DeviceStatus.DORMANT, null, 1, 2);
		CompoundTag tag = DeviceRecordNbt.encode(legacy, null);
		tag.remove("owner_state"); // as written by schema 1
		CompoundTag raw = new CompoundTag();
		raw.putInt("schema_version", 1);
		ListTag list = new ListTag();
		list.add(tag);
		raw.put("devices", list);
		World w = new World(raw, new CompoundTag());
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.rec().ownership());
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.snap().orElseThrow().state(), "backfill writes unknown, never a known state");
	}

	@Test
	void explicitUnknownInTheRegistryAbsorbsAKnownSnapshotAfterRecordingIt() {
		World w = new World(rFile(record(OwnershipState.OWNERSHIP_UNKNOWN, null, AT)),
				fFile(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT)));
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.rec().ownership());
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.snap().orElseThrow().state());
		OwnershipStore.Entry e = w.f.ownership().openConflicts(A).get(0);
		assertEquals(Reason.UNKNOWN_PROPAGATED, e.reason());
		assertEquals(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT).encode(), e.fEvidence(), "the overwritten snapshot is evidence");
	}

	@Test
	void explicitUnknownInTheSnapshotAbsorbsAKnownRegistryAfterRecordingIt() {
		World w = new World(rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT)),
				fFile(snapshot(OwnershipState.OWNERSHIP_UNKNOWN, null, AT)));
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.rec().ownership());
		assertEquals(Optional.empty(), w.rec().owner());
		OwnershipStore.Entry e = w.f.ownership().openConflicts(A).get(0);
		assertEquals(Reason.UNKNOWN_PROPAGATED, e.reason());
		assertEquals(ALICE.toString(), ((CompoundTag) e.rEvidence()).getStringOr("owner", ""));
	}

	@Test
	void disagreementAndPositionMismatchFailClosed() {
		World w = new World(rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT)), fFile(snapshot(OwnershipState.KNOWN_OWNER, BOB, AT)));
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.rec().ownership());
		assertEquals(Reason.EVIDENCE_DISAGREES, w.f.ownership().openConflicts(A).get(0).reason());
		World p = new World(rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT)), fFile(snapshot(OwnershipState.KNOWN_OWNER, ALICE, ELSEWHERE)));
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, p.rec().ownership());
		assertEquals(Reason.POSITION_MISMATCH, p.f.ownership().openConflicts(A).get(0).reason());
		World u = new World(rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT)), fFile(snapshot(OwnershipState.KNOWN_UNOWNED, null, AT)));
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, u.rec().ownership(), "owner vs unowned disagree too");
	}

	@Test
	void agreeingEvidenceStaysKnownAndRepeatedLoadsAddNothing() {
		CompoundTag r = rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT));
		CompoundTag f = fFile(snapshot(OwnershipState.KNOWN_OWNER, BOB, AT));
		World w = new World(r, f);
		for (int i = 0; i < 5; i++) {
			w = new World(w.r.write(), w.f.write()); // save and restart, unchanged conflict
		}
		assertEquals(1, w.f.ownership().conflicts(A).size(), "an unchanged conflict is recorded once");
		World ok = new World(rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT)), fFile(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT)));
		assertEquals(OwnershipState.KNOWN_OWNER, ok.rec().ownership());
		assertTrue(ok.f.ownership().conflictDevices().isEmpty());
	}

	// ------------------------------------------------------------------ evidence outcomes (§8.7)

	@Test
	void fallbackKeepsThePreviousValuesInTheRecordsAndStillFailsClosed() {
		World w = new World(rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT)), fFile(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT)));
		CompoundTag before = w.snap().orElseThrow().encode();
		OwnershipStore.failNextConflictWrite = true;
		EvidenceStatus status = w.service.makeUnknown(A, AT, Reason.CONFIRMATION_MISMATCH, "test", before, null, null, null);
		assertEquals(EvidenceStatus.FALLBACK_RETAINED, status);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.rec().ownership());
		Snapshot after = w.snap().orElseThrow();
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, after.state());
		assertEquals(before, after.prior(), "previous snapshot byte-for-byte");
		CompoundTag extra = w.r.extra(A);
		assertEquals("KNOWN_OWNER", extra.getStringOr("prior_owner_state", ""));
		assertEquals(ALICE.toString(), extra.getStringOr("prior_owner", ""));
		assertTrue(w.service.hasFallbackEvidence(A));
		// a restart keeps both the unknown state and the fallback fields
		World again = new World(w.r.write(), w.f.write());
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, again.rec().ownership());
		assertEquals(before, again.snap().orElseThrow().prior());
		assertEquals(ALICE.toString(), again.r.extra(A).getStringOr("prior_owner", ""));
	}

	@Test
	void notRetainedStillSetsTheRegistryUnknownAndLeavesTheSnapshotUnchanged() {
		World w = new World(rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT)), fFile(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT)));
		CompoundTag snapBefore = w.snap().orElseThrow().encode();
		CompoundTag rBefore = w.r.write();
		OwnershipStore.failNextConflictWrite = true;
		OwnershipStore.failNextFallback = true;
		EvidenceStatus status = w.service.makeUnknown(A, AT, Reason.CONFIRMATION_MISMATCH, "test", snapBefore, null, null, null);
		assertEquals(EvidenceStatus.NOT_RETAINED, status);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.rec().ownership(), "fail closed even without evidence");
		assertEquals(snapBefore, w.snap().orElseThrow().encode(), "uncopied evidence is not overwritten");
		assertTrue(w.service.notRetained().contains(A));
		assertTrue(w.service.unknownPending(A));
		// the override ends only when R is read back unknown from disk
		w.service.readBackNow(Optional.empty(), Optional.of(rDisk(OwnershipState.KNOWN_OWNER, ALICE)), Map.of(), id -> null);
		assertTrue(w.service.notRetained().contains(A), "an older R on disk confirms nothing");
		// restart from the saved R: unknown is persisted, and absorbs the known snapshot on the next load
		World saved = new World(w.r.write(), w.f.write());
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, saved.rec().ownership());
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, saved.snap().orElseThrow().state());
		assertEquals(Reason.UNKNOWN_PROPAGATED, saved.f.ownership().openConflicts(A).get(0).reason(), "the old snapshot is recorded then");
		w.service.readBackNow(Optional.empty(), Optional.of(rDisk(OwnershipState.OWNERSHIP_UNKNOWN, null)), Map.of(), id -> null);
		assertFalse(w.service.notRetained().contains(A), "R confirmed unknown on disk");
		assertFalse(w.service.unknownPending(A));
		// crash before R was saved: the state before the event comes back (a rollback), never a new known owner
		World rolledBack = new World(rBefore, w.f.write());
		assertEquals(OwnershipState.KNOWN_OWNER, rolledBack.rec().ownership());
		assertEquals(Optional.of(ALICE), rolledBack.rec().owner(), "only the owner it had before the event");
	}

	@Test
	void notRetainedDisagreementIsDetectedAgainAfterARestartWithoutASave() {
		CompoundTag r = rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT));
		CompoundTag f = fFile(snapshot(OwnershipState.KNOWN_OWNER, BOB, AT));
		OwnershipStore.failNextConflictWrite = true;
		OwnershipStore.failNextFallback = true;
		World w = new World(r, f);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.rec().ownership());
		assertTrue(w.service.notRetained().contains(A));
		World restarted = new World(r, f); // nothing was saved
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, restarted.rec().ownership(), "re-detected from unchanged evidence");
		assertEquals(Reason.EVIDENCE_DISAGREES, restarted.f.ownership().openConflicts(A).get(0).reason());
	}

	// ------------------------------------------------------------------ repair policy

	@Test
	void repairUsesTheSnapshotOnlyAtItsPositionAndUnknownAbsorbs() {
		World w = new World(rFile(), fFile(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT)));
		assertEquals(OwnershipState.KNOWN_OWNER, w.service.repair(A, TYPE, AT, null, w.now).state());
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.service.repair(A, TYPE, ELSEWHERE, null, w.now).state());
		World u = new World(rFile(), fFile(snapshot(OwnershipState.OWNERSHIP_UNKNOWN, null, AT)));
		PlacementClaim trusted = new PlacementClaim(ALICE, AT, u.now, A);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, u.service.repair(A, TYPE, AT, trusted, u.now).state(),
				"explicit unknown is never overridden, not even by a trusted claim");
	}

	@Test
	void repairWithAClaimNeedsNoTombstoneAndAgreement() {
		World w = new World(rFile(), new CompoundTag());
		PlacementClaim claim = new PlacementClaim(ALICE, AT, w.now - 10, A);
		assertEquals(OwnershipPolicy.Decision.class, w.service.repair(A, TYPE, AT, claim, w.now).getClass());
		assertEquals(OwnershipState.KNOWN_OWNER, w.service.repair(A, TYPE, AT, claim, w.now).state());
		w.f.ownership().removed(A, w.now - 5);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.service.repair(A, TYPE, AT, claim, w.now).state(), "tombstone");
		World d = new World(rFile(), fFile(snapshot(OwnershipState.KNOWN_OWNER, BOB, AT)));
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, d.service.repair(A, TYPE, AT, claim, d.now).state(), "claim and snapshot disagree");
		World future = new World(rFile(), new CompoundTag());
		PlacementClaim ahead = new PlacementClaim(ALICE, AT, future.now + 1, A);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, future.service.repair(A, TYPE, AT, ahead, future.now).state(), "future-dated");
	}

	// ------------------------------------------------------------------ resolution

	@Test
	void resolutionNeedsUnknownAndInspectionAndKeepsAnAudit() {
		World w = new World(rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT)), fFile(snapshot(OwnershipState.KNOWN_OWNER, BOB, AT)));
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.rec().ownership());
		assertNotNull(w.service.resolve(A, OP, "op", OwnershipState.KNOWN_OWNER, ALICE, null), "refused before show");
		w.service.inspected(A, OP);
		assertNotNull(w.service.resolve(A, new UUID(0, 98), "other", OwnershipState.KNOWN_OWNER, ALICE, null), "another operator must inspect too");
		assertNull(w.service.resolve(A, OP, "op", OwnershipState.KNOWN_OWNER, ALICE, null));
		assertEquals(OwnershipState.KNOWN_OWNER, w.rec().ownership());
		assertEquals(Optional.of(ALICE), w.rec().owner());
		assertEquals(Origin.RESOLVED, w.snap().orElseThrow().origin());
		assertTrue(w.f.ownership().openConflicts(A).isEmpty());
		assertEquals("op", w.f.ownership().conflicts(A).get(0).resolution().getStringOr("operator_name", ""));
		assertNotNull(w.service.resolve(A, OP, "op", OwnershipState.KNOWN_UNOWNED, null, null), "a known state is never re-resolved");
		World restarted = new World(w.r.write(), w.f.write());
		assertEquals(OwnershipState.KNOWN_OWNER, restarted.rec().ownership(), "resolution survives a restart");
		assertTrue(restarted.f.ownership().openConflicts(A).isEmpty());
	}

	@Test
	void resolutionMovesFallbackEvidenceIntoTheHistory() {
		World w = new World(rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT)), fFile(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT)));
		OwnershipStore.failNextConflictWrite = true;
		w.service.makeUnknown(A, AT, Reason.CONFIRMATION_MISMATCH, "test", null, null, null, null);
		assertNotNull(w.service.resolve(A, OP, "op", OwnershipState.KNOWN_UNOWNED, null, null), "fallback evidence must be shown first");
		w.service.inspected(A, OP);
		assertNull(w.service.resolve(A, OP, "op", OwnershipState.KNOWN_UNOWNED, null, null));
		assertFalse(w.service.hasFallbackEvidence(A));
		assertFalse(w.f.ownership().conflicts(A).isEmpty(), "fallback evidence kept in resolved history");
		assertEquals(OwnershipState.KNOWN_UNOWNED, w.rec().ownership());
	}

	@Test
	void readBackMarksWhatIsOnDisk() {
		World w = new World(rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT)), fFile(snapshot(OwnershipState.KNOWN_OWNER, BOB, AT)));
		OwnershipStore store = w.f.ownership();
		int seq = store.openConflicts(A).get(0).seq();
		assertFalse(store.confirmedOnDisk(OwnershipStore.entryKey(A, seq)), "pending in memory");
		w.service.readBackNow(Optional.of(new CompoundTag()), Optional.empty(), Map.of(), id -> null);
		assertFalse(store.confirmedOnDisk(OwnershipStore.entryKey(A, seq)), "not in the file that was read back");
		w.service.readBackNow(Optional.of(w.f.write()), Optional.of(rDisk(OwnershipState.OWNERSHIP_UNKNOWN, null)), Map.of(), id -> null);
		assertTrue(store.confirmedOnDisk(OwnershipStore.entryKey(A, seq)));
		assertTrue(store.confirmedOnDisk(store.snapshotKey(A)));
		assertFalse(w.service.unknownPending(A));
	}

	// ------------------------------------------------------------------ asynchronous read-back (§16.4)

	/** A host whose claim the read-back may drop. */
	static final class FakeHost implements OwnershipService.ClaimHost {
		PlacementClaim claim;

		FakeHost(PlacementClaim claim) {
			this.claim = claim;
		}

		@Override
		public Optional<PlacementClaim> claim() {
			return Optional.ofNullable(claim);
		}

		@Override
		public void dropClaim() {
			claim = null;
		}
	}

	/** A world with A placed by Alice with a bound claim, its snapshot carrying the claim time. */
	static World claimed(PlacementClaim claim) {
		return new World(rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT)),
				fFile(Snapshot.of(A, OwnershipState.KNOWN_OWNER, ALICE, AT, claim.placedAt(), Origin.CREATED, 1)));
	}

	@Test
	void aMatchingOnDiskSnapshotConfirmsTheClaim() {
		PlacementClaim claim = new PlacementClaim(ALICE, AT, 500, A);
		World w = claimed(claim);
		FakeHost host = new FakeHost(claim);
		var request = w.service.prepareReadBack(Map.of(A, claim));
		var result = dev.nextech.mod.device.state.OwnershipReadBack.compute(request, Optional.of(w.f.write()), Optional.of(w.r.write()));
		assertTrue(w.service.applyReadBack(result, id -> host));
		assertTrue(host.claim().isEmpty(), "confirmed: dropped");
	}

	@Test
	void aFailedOrIncompleteReadConfirmsNothing() {
		PlacementClaim claim = new PlacementClaim(ALICE, AT, 500, A);
		World w = claimed(claim);
		FakeHost host = new FakeHost(claim);
		var request = w.service.prepareReadBack(Map.of(A, claim));
		assertTrue(w.service.applyReadBack(dev.nextech.mod.device.state.OwnershipReadBack.Result.nothing(request.generation()), id -> host));
		assertEquals(Optional.of(claim), host.claim(), "a failed read never confirms");
		var request2 = w.service.prepareReadBack(Map.of(A, claim));
		var absent = dev.nextech.mod.device.state.OwnershipReadBack.compute(request2, Optional.of(new CompoundTag()), Optional.empty());
		w.service.applyReadBack(absent, id -> host);
		assertEquals(Optional.of(claim), host.claim(), "a file without the snapshot confirms nothing");
		assertEquals(OwnershipState.KNOWN_OWNER, w.rec().ownership());
	}

	@Test
	void anOlderResultFinishingAfterANewerOneIsDiscarded() {
		PlacementClaim claim = new PlacementClaim(ALICE, AT, 500, A);
		World w = claimed(claim);
		FakeHost host = new FakeHost(claim);
		var older = w.service.prepareReadBack(Map.of(A, claim));
		var newer = w.service.prepareReadBack(Map.of(A, claim));
		var newerResult = dev.nextech.mod.device.state.OwnershipReadBack.compute(newer, Optional.of(new CompoundTag()), Optional.empty());
		var olderResult = dev.nextech.mod.device.state.OwnershipReadBack.compute(older, Optional.of(w.f.write()), Optional.empty());
		assertTrue(w.service.applyReadBack(newerResult, id -> host));
		assertFalse(w.service.applyReadBack(olderResult, id -> host), "overlapping saves: the older result is stale");
		assertEquals(Optional.of(claim), host.claim());
	}

	@Test
	void stateChangedWhileTheReadWasInFlightConfirmsNothing() {
		PlacementClaim claim = new PlacementClaim(ALICE, AT, 500, A);
		World w = claimed(claim);
		FakeHost host = new FakeHost(claim);
		var request = w.service.prepareReadBack(Map.of(A, claim));
		CompoundTag disk = w.f.write();
		// meanwhile the snapshot changes (for example an operator or a conflict)
		w.f.ownership().putSnapshot(Snapshot.of(A, OwnershipState.KNOWN_OWNER, ALICE, AT, 500L, Origin.RECOVERED, 2));
		w.service.applyReadBack(dev.nextech.mod.device.state.OwnershipReadBack.compute(request, Optional.of(disk), Optional.empty()), id -> host);
		assertEquals(Optional.of(claim), host.claim(), "version changed: not confirmed");
		// a mismatch computed for an older state is not applied either
		var request2 = w.service.prepareReadBack(Map.of(A, claim));
		CompoundTag wrong = fFile(Snapshot.of(A, OwnershipState.KNOWN_OWNER, BOB, AT, 500L, Origin.CREATED, 1));
		w.f.ownership().putSnapshot(Snapshot.of(A, OwnershipState.KNOWN_OWNER, ALICE, AT, 500L, Origin.CREATED, 3));
		w.service.applyReadBack(dev.nextech.mod.device.state.OwnershipReadBack.compute(request2, Optional.of(wrong), Optional.empty()), id -> host);
		assertEquals(OwnershipState.KNOWN_OWNER, w.rec().ownership(), "a stale mismatch never makes the device unknown");
		// the claim on the host changed while in flight
		var request3 = w.service.prepareReadBack(Map.of(A, claim));
		PlacementClaim other = new PlacementClaim(ALICE, AT, 501, A);
		host.claim = other;
		w.service.applyReadBack(dev.nextech.mod.device.state.OwnershipReadBack.compute(request3, Optional.of(w.f.write()), Optional.empty()), id -> host);
		assertEquals(Optional.of(other), host.claim(), "another claim: not confirmed");
		// the host is gone
		var request4 = w.service.prepareReadBack(Map.of(A, other));
		w.service.applyReadBack(dev.nextech.mod.device.state.OwnershipReadBack.compute(request4, Optional.of(w.f.write()), Optional.empty()), id -> null);
		assertEquals(Optional.of(other), host.claim());
	}

	@Test
	void aCurrentMismatchFailsClosed() {
		PlacementClaim claim = new PlacementClaim(ALICE, AT, 500, A);
		World w = claimed(claim);
		FakeHost host = new FakeHost(claim);
		// the snapshot in memory (and so the one written) disagrees with the claim, as a corrupted F would
		w.f.ownership().putSnapshot(Snapshot.of(A, OwnershipState.KNOWN_OWNER, BOB, AT, 500L, Origin.CREATED, 1));
		var request = w.service.prepareReadBack(Map.of(A, claim));
		w.service.applyReadBack(dev.nextech.mod.device.state.OwnershipReadBack.compute(request, Optional.of(w.f.write()), Optional.empty()), id -> host);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.rec().ownership());
		assertEquals(Optional.of(claim), host.claim(), "claim kept as evidence");
		assertEquals(Reason.CONFIRMATION_MISMATCH, w.f.ownership().openConflicts(A).get(0).reason());
	}

	// ------------------------------------------------------------------ case D (§16.3)

	@Test
	void aTrustedSnapshotRecoversDespiteAnExpiredOrFutureClaim() {
		World w = new World(rFile(), fFile(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT)));
		w.now = 500_000;
		PlacementClaim expired = new PlacementClaim(ALICE, AT, w.now - PlacementClaim.TRUST_WINDOW - 1, A);
		PlacementClaim future = new PlacementClaim(ALICE, AT, w.now + 10, A);
		assertEquals(OwnershipState.KNOWN_OWNER, w.service.repair(A, TYPE, AT, expired, w.now).state());
		assertEquals(OwnershipState.KNOWN_OWNER, w.service.repair(A, TYPE, AT, future, w.now).state());
		assertEquals(ALICE, w.service.repair(A, TYPE, AT, expired, w.now).owner());
	}

	@Test
	void anExpiredClaimAloneNeverRecovers() {
		World w = new World(rFile(), new CompoundTag());
		w.now = 500_000;
		PlacementClaim expired = new PlacementClaim(ALICE, AT, w.now - PlacementClaim.TRUST_WINDOW - 1, A);
		PlacementClaim future = new PlacementClaim(ALICE, AT, w.now + 1, A);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.service.repair(A, TYPE, AT, expired, w.now).state());
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.service.repair(A, TYPE, AT, future, w.now).state());
	}

	@Test
	void aContradictedSnapshotDoesNotRecover() {
		PlacementClaim expired = new PlacementClaim(ALICE, AT, 1, A);
		World tomb = new World(rFile(), fFile(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT)));
		tomb.f.ownership().removed(new DeviceId(new UUID(4, 4)), 1); // unrelated tombstone: no effect
		assertEquals(OwnershipState.KNOWN_OWNER, tomb.service.repair(A, TYPE, AT, expired, tomb.now).state());
		World t2 = new World(rFile(), new CompoundTag());
		t2.f.ownership().putSnapshot(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT));
		t2.f.ownership().removed(A, 5);
		t2.f.ownership().putSnapshot(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT)); // a snapshot next to a tombstone
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, t2.service.repair(A, TYPE, AT, null, t2.now).state(), "tombstone");
		World c = new World(rFile(), fFile(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT)));
		c.f.ownership().addConflict(A, AT, Reason.EVIDENCE_DISAGREES, "", null, null, null, 1);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, c.service.repair(A, TYPE, AT, null, c.now).state(), "open conflict");
		DeviceRecord occupant = new DeviceRecord(new DeviceId(new UUID(6, 6)), TYPE, AT, BOB, OwnershipState.KNOWN_OWNER, DeviceStatus.DORMANT, null, 1, 2);
		World d = new World(rFile(occupant), fFile(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT)));
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, d.service.repair(A, TYPE, AT, null, d.now).state(), "duplicate identity at the position");
		World trustedClaimToo = new World(rFile(), fFile(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT)));
		trustedClaimToo.f.ownership().addConflict(A, AT, Reason.EVIDENCE_DISAGREES, "", null, null, null, 1);
		PlacementClaim fresh = new PlacementClaim(ALICE, AT, trustedClaimToo.now, A);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, trustedClaimToo.service.repair(A, TYPE, AT, fresh, trustedClaimToo.now).state(),
				"a contradicted snapshot is not overridden by a trusted claim");
	}

	/**
	 * Crash case C followed by the next read-back: R survived, F was lost, the consistency pass rebuilt
	 * the snapshot from R (without a claim time), the host still holds its claim. The on-disk
	 * snapshot agrees on device, owner and position; it differs only in the claim time it cannot
	 * know. That is not a conflict: the device stays owned and the claim is dropped.
	 */
	@Test
	void aSnapshotBackfilledFromTheRegistryDoesNotTurnTheClaimIntoAConflict() {
		World w = new World(rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT)), new CompoundTag()); // F lost
		assertEquals(Origin.RECOVERED, w.snap().orElseThrow().origin());
		PlacementClaim claim = new PlacementClaim(ALICE, AT, 500, A);
		FakeHost host = new FakeHost(claim);
		var request = w.service.prepareReadBack(Map.of(A, claim));
		w.service.applyReadBack(dev.nextech.mod.device.state.OwnershipReadBack.compute(request, Optional.of(w.f.write()), Optional.of(w.r.write())),
				id -> host);
		assertEquals(OwnershipState.KNOWN_OWNER, w.rec().ownership(), "agreeing persisted provenance is not a conflict");
		assertTrue(host.claim().isEmpty(), "the claim adds nothing to agreeing persisted provenance: dropped");
		assertTrue(w.f.ownership().conflictDevices().isEmpty());
		// a backfilled snapshot that disagrees with the claim still fails closed
		World d = new World(rFile(record(OwnershipState.KNOWN_OWNER, BOB, AT)), new CompoundTag());
		FakeHost h2 = new FakeHost(claim);
		var r2 = d.service.prepareReadBack(Map.of(A, claim));
		d.service.applyReadBack(dev.nextech.mod.device.state.OwnershipReadBack.compute(r2, Optional.of(d.f.write()), Optional.empty()), id -> h2);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, d.rec().ownership());
	}

	// ------------------------------------------------------------------ cross-store precedence (§16.9)

	static dev.nextech.mod.device.state.OwnershipReadBack.Result readBack(World w, PlacementClaim claim, CompoundTag f, CompoundTag r) {
		var request = w.service.prepareReadBack(claim == null ? Map.of() : Map.of(A, claim));
		return dev.nextech.mod.device.state.OwnershipReadBack.compute(request, Optional.ofNullable(f), Optional.ofNullable(r));
	}

	@Test
	void anFMatchIsNotEnoughWhileROnDiskSaysUnknown() {
		PlacementClaim claim = new PlacementClaim(ALICE, AT, 500, A);
		World w = claimed(claim);
		FakeHost host = new FakeHost(claim);
		// F on disk: the valid known snapshot matching the claim; R on disk: explicit unknown for the device
		w.service.applyReadBack(readBack(w, claim, w.f.write(), rDisk(OwnershipState.OWNERSHIP_UNKNOWN, null)), id -> host);
		assertEquals(Optional.of(claim), host.claim(), "not confirmed: explicit unknown in R wins over F");
		// nor when R could not be read
		w.service.applyReadBack(readBack(w, claim, w.f.write(), null), id -> host);
		assertEquals(Optional.of(claim), host.claim(), "not confirmed without R");
		// a device unknown in memory stays unknown whatever the files say
		World u = new World(rFile(record(OwnershipState.OWNERSHIP_UNKNOWN, null, AT)), fFile(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT)));
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, u.rec().ownership());
		FakeHost h2 = new FakeHost(claim);
		CompoundTag knownF = fFile(Snapshot.of(A, OwnershipState.KNOWN_OWNER, ALICE, AT, 500L, Origin.CREATED, 1));
		u.service.applyReadBack(readBack(u, claim, knownF, rDisk(OwnershipState.KNOWN_OWNER, ALICE)), id -> h2);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, u.rec().ownership(), "explicit unknown wins; the read-back never makes a device known");
		assertEquals(Optional.of(claim), h2.claim(), "an unknown device's claim stays as evidence");
	}

	@Test
	void anExplicitUnknownInFOnDiskWithAKnownRStaysUnknown() {
		PlacementClaim claim = new PlacementClaim(ALICE, AT, 500, A);
		World u = new World(rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT)), fFile(snapshot(OwnershipState.OWNERSHIP_UNKNOWN, null, AT)));
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, u.rec().ownership(), "absorbed at load");
		FakeHost host = new FakeHost(claim);
		u.service.applyReadBack(readBack(u, claim, fFile(snapshot(OwnershipState.OWNERSHIP_UNKNOWN, null, AT)), rDisk(OwnershipState.KNOWN_OWNER, ALICE)),
				id -> host);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, u.rec().ownership());
		assertTrue(u.service.unknownPending(A), "R on disk still known: the unknown state is not yet durable in R");
	}

	@Test
	void anOlderFOnDiskNeverRevertsAnOperatorsResolution() {
		PlacementClaim claim = new PlacementClaim(ALICE, AT, 500, A);
		World w = new World(rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT)), fFile(snapshot(OwnershipState.KNOWN_OWNER, BOB, AT)));
		CompoundTag unknownOnDisk = w.f.write(); // the file as saved while the device was unknown
		w.service.inspected(A, OP);
		assertNull(w.service.resolve(A, OP, "op", OwnershipState.KNOWN_OWNER, ALICE, null)); // host not loaded: claim kept
		FakeHost host = new FakeHost(claim);
		w.service.applyReadBack(readBack(w, claim, unknownOnDisk, rDisk(OwnershipState.OWNERSHIP_UNKNOWN, null)), id -> host);
		assertEquals(OwnershipState.KNOWN_OWNER, w.rec().ownership(), "a stale file is no evidence: the resolution stands");
		assertEquals(Optional.of(claim), host.claim());
		// once the resolution is on disk, the claim is superseded
		w.service.applyReadBack(readBack(w, claim, w.f.write(), w.r.write()), id -> host);
		assertTrue(host.claim().isEmpty());
		assertEquals(OwnershipState.KNOWN_OWNER, w.rec().ownership());
	}

	@Test
	void aMixedReadCannotBypassATombstone() {
		World w = new World(rFile(), new CompoundTag());
		w.f.ownership().removed(A, w.now - 10);
		PlacementClaim claim = new PlacementClaim(ALICE, AT, w.now - 5, A);
		// older files that still know the device as Alice's
		CompoundTag oldF = fFile(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT));
		w.service.applyReadBack(readBack(w, claim, oldF, rDisk(OwnershipState.KNOWN_OWNER, ALICE)), id -> new FakeHost(claim));
		assertTrue(w.f.ownership().snapshot(A).isEmpty(), "a read-back never writes a snapshot");
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.service.repair(A, TYPE, AT, claim, w.now).state(), "the tombstone still decides");
	}

	@Test
	void aMixedReadCannotBypassAnOpenConflictOrDuplicateIdentity() {
		PlacementClaim claim = new PlacementClaim(ALICE, AT, 500, A);
		World w = new World(rFile(record(OwnershipState.KNOWN_OWNER, ALICE, AT)), fFile(snapshot(OwnershipState.KNOWN_OWNER, BOB, AT)));
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.rec().ownership());
		FakeHost host = new FakeHost(claim);
		CompoundTag agreeingF = fFile(Snapshot.of(A, OwnershipState.KNOWN_OWNER, ALICE, AT, 500L, Origin.CREATED, 1));
		w.service.applyReadBack(readBack(w, claim, agreeingF, rDisk(OwnershipState.KNOWN_OWNER, ALICE)), id -> host);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.rec().ownership());
		assertFalse(w.f.ownership().openConflicts(A).isEmpty(), "the open conflict stays open");
		assertEquals(Optional.of(claim), host.claim());
		DeviceRecord occupant = new DeviceRecord(new DeviceId(new UUID(6, 6)), TYPE, AT, BOB, OwnershipState.KNOWN_OWNER, DeviceStatus.DORMANT, null, 1, 2);
		World d = new World(rFile(occupant), fFile(snapshot(OwnershipState.KNOWN_OWNER, ALICE, AT)));
		d.service.applyReadBack(readBack(d, claim, agreeingF, rDisk(OwnershipState.KNOWN_OWNER, ALICE)), id -> new FakeHost(claim));
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, d.service.repair(A, TYPE, AT, null, d.now).state(), "duplicate identity still decides");
	}

	@Test
	void staleOrOverlappingResultsCannotReverseTheseOutcomes() {
		PlacementClaim claim = new PlacementClaim(ALICE, AT, 500, A);
		World w = claimed(claim);
		FakeHost host = new FakeHost(claim);
		var older = readBack(w, claim, w.f.write(), w.r.write()); // would confirm
		// meanwhile the device becomes unknown (a conflict), and a newer read-back is applied
		w.service.makeUnknown(A, AT, Reason.EVIDENCE_DISAGREES, "test", null, null, null, null);
		var newer = readBack(w, claim, w.f.write(), w.r.write());
		assertTrue(w.service.applyReadBack(newer, id -> host));
		assertFalse(w.service.applyReadBack(older, id -> host), "the older result is discarded");
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, w.rec().ownership());
		assertEquals(Optional.of(claim), host.claim(), "never confirmed for an unknown device");
		// a fresh read-back of a known device, applied out of order, cannot drop a claim either
		World k = claimed(claim);
		FakeHost h2 = new FakeHost(claim);
		var first = readBack(k, claim, k.f.write(), k.r.write());
		var second = readBack(k, claim, new CompoundTag(), null);
		k.service.applyReadBack(second, id -> h2);
		k.service.applyReadBack(first, id -> h2);
		assertEquals(Optional.of(claim), h2.claim(), "the confirming result arrived after a newer one: discarded");
	}
}
