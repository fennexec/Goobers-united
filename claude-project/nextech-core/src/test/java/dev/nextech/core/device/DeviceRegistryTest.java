package dev.nextech.core.device;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLifecycleEvent;
import dev.nextech.api.device.DeviceLifecycleEvent.RegistrationCause;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.device.OrphanReason;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.device.HostResolution.Outcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeviceRegistryTest {
	static final NamespacedId OVERWORLD = NamespacedId.of("minecraft", "overworld");
	static final NamespacedId NETHER = NamespacedId.of("minecraft", "the_nether");
	static final NamespacedId TYPE = NamespacedId.of("nextech", "diagnostic_device");
	static final NamespacedId OTHER_TYPE = NamespacedId.of("addon", "other");
	static final UUID OWNER = new UUID(0, 42);

	final List<DeviceLifecycleEvent> events = new ArrayList<>();
	long time;
	long nextUuid;
	DeviceRegistry registry;

	@BeforeEach
	void setUp() {
		registry = new DeviceRegistry(() -> new UUID(1, ++nextUuid), () -> time, events::add);
	}

	static DeviceLocation at(int x, int y, int z) {
		return new DeviceLocation(OVERWORLD, x, y, z);
	}

	HostResolution place(DeviceLocation location) {
		return registry.reconcileHost(new HostReport(null, TYPE, location, OWNER));
	}

	HostResolution load(DeviceId claimed, DeviceLocation location) {
		return registry.reconcileHost(new HostReport(claimed, TYPE, location, null));
	}

	@Test
	void newHostGetsFreshActiveIdentity() {
		time = 5;
		HostResolution r = place(at(1, 64, 1));
		assertEquals(Outcome.CREATED, r.outcome());
		assertTrue(r.idChanged());
		assertEquals(DeviceStatus.ACTIVE, r.record().status());
		assertEquals(Optional.of(OWNER), r.record().owner());
		assertEquals(5, r.record().createdAt());
		assertEquals(2, events.size());
		DeviceLifecycleEvent.Registered reg = assertInstanceOf(DeviceLifecycleEvent.Registered.class, events.get(0));
		assertEquals(RegistrationCause.NEW, reg.cause());
		assertInstanceOf(DeviceLifecycleEvent.Activated.class, events.get(1));
	}

	@Test
	void reconcilingSameHostTwiceIsIdempotent() {
		DeviceId id = place(at(0, 0, 0)).record().id();
		events.clear();
		HostResolution again = load(id, at(0, 0, 0));
		assertEquals(Outcome.UNCHANGED, again.outcome());
		assertFalse(again.idChanged());
		assertTrue(events.isEmpty());
		assertEquals(1, registry.size());
	}

	@Test
	void chunkUnloadMakesDormantAndReloadRestoresSameIdentity() {
		DeviceId id = place(at(0, 0, 0)).record().id();
		assertTrue(registry.markDormant(id, at(0, 0, 0)));
		assertEquals(DeviceStatus.DORMANT, registry.get(id).orElseThrow().status());
		assertEquals(1, registry.size(), "unloading must never delete a device");

		HostResolution reload = load(id, at(0, 0, 0));
		assertEquals(Outcome.ACTIVATED, reload.outcome());
		assertEquals(id, reload.record().id());
		assertEquals(DeviceStatus.ACTIVE, reload.record().status());
	}

	@Test
	void markDormantIgnoresMismatchedLocation() {
		DeviceId id = place(at(0, 0, 0)).record().id();
		assertFalse(registry.markDormant(id, at(9, 9, 9)));
		assertEquals(DeviceStatus.ACTIVE, registry.get(id).orElseThrow().status());
	}

	@Test
	void copyOfLoadedDeviceGetsNewIdentity() {
		DeviceId original = place(at(0, 0, 0)).record().id();
		HostResolution copy = load(original, at(5, 0, 0));
		assertEquals(Outcome.DUPLICATE_REASSIGNED, copy.outcome());
		assertNotEquals(original, copy.record().id());
		assertTrue(copy.idChanged());
		assertEquals(at(0, 0, 0), registry.get(original).orElseThrow().location());
		assertEquals(DeviceStatus.ACTIVE, registry.get(original).orElseThrow().status());
	}

	@Test
	void copyOfUnloadedDeviceGetsNewIdentityWithoutLoadingOriginal() {
		DeviceId original = place(at(0, 0, 0)).record().id();
		registry.markDormant(original, at(0, 0, 0));
		HostResolution copy = load(original, at(1000, 0, 1000));
		assertEquals(Outcome.DUPLICATE_REASSIGNED, copy.outcome());
		assertNotEquals(original, copy.record().id());
		DeviceRecord kept = registry.get(original).orElseThrow();
		assertEquals(DeviceStatus.DORMANT, kept.status());
		assertEquals(at(0, 0, 0), kept.location());
		// the original still reactivates normally later
		assertEquals(Outcome.ACTIVATED, load(original, at(0, 0, 0)).outcome());
	}

	@Test
	void missingRecordIsRepairedFromHost() {
		DeviceId lost = new DeviceId(new UUID(7, 7));
		HostResolution r = load(lost, at(3, 3, 3));
		assertEquals(Outcome.REPAIRED, r.outcome());
		assertEquals(lost, r.record().id());
		assertFalse(r.idChanged());
		DeviceLifecycleEvent.Registered reg = assertInstanceOf(DeviceLifecycleEvent.Registered.class, events.get(0));
		assertEquals(RegistrationCause.REPAIRED, reg.cause());
		assertEquals(Optional.of(lost), reg.claimedId());
	}

	@Test
	void typeMismatchGetsNewIdentity() {
		DeviceId id = place(at(0, 0, 0)).record().id();
		HostResolution r = registry.reconcileHost(new HostReport(id, OTHER_TYPE, at(0, 0, 0), null));
		assertEquals(Outcome.TYPE_MISMATCH_REASSIGNED, r.outcome());
		assertNotEquals(id, r.record().id());
		// the new device took the location, so the old record is orphaned as replaced
		assertEquals(DeviceStatus.ORPHANED, registry.get(id).orElseThrow().status());
		assertEquals(Optional.of(OrphanReason.REPLACED), registry.get(id).orElseThrow().orphanReason());
	}

	@Test
	void replacementAtSameLocationOrphansPreviousOccupant() {
		DeviceId old = place(at(0, 0, 0)).record().id();
		DeviceId fresh = place(at(0, 0, 0)).record().id();
		assertNotEquals(old, fresh);
		assertEquals(fresh, registry.getAt(at(0, 0, 0)).orElseThrow().id());
		assertEquals(OrphanReason.REPLACED, registry.get(old).orElseThrow().orphanReason().orElseThrow());
	}

	@Test
	void chunkValidationOrphansOnlyMissingHostsInThatChunk() {
		DeviceId a = place(at(0, 0, 0)).record().id();
		DeviceId b = place(at(1, 0, 0)).record().id();
		DeviceId elsewhere = place(at(100, 0, 100)).record().id();
		List<DeviceRecord> orphaned = registry.reconcileChunk(ChunkKey.of(at(0, 0, 0)), Set.of(a));
		assertEquals(List.of(b), orphaned.stream().map(DeviceRecord::id).toList());
		assertEquals(DeviceStatus.ORPHANED, registry.get(b).orElseThrow().status());
		assertEquals(DeviceStatus.ACTIVE, registry.get(a).orElseThrow().status());
		assertEquals(DeviceStatus.ACTIVE, registry.get(elsewhere).orElseThrow().status());
		assertTrue(registry.getAt(at(1, 0, 0)).isEmpty());
		assertEquals(3, registry.size(), "orphans are kept, not deleted");
	}

	@Test
	void orphanReclaimedAtSameLocationReactivates() {
		DeviceId id = place(at(0, 0, 0)).record().id();
		registry.markOrphaned(id, OrphanReason.HOST_MISSING);
		HostResolution r = load(id, at(0, 0, 0));
		assertEquals(Outcome.ACTIVATED, r.outcome());
		assertTrue(r.record().orphanReason().isEmpty());
	}

	@Test
	void orphanReclaimedElsewhereRelocatesAndReindexesChunk() {
		DeviceId id = place(at(0, 0, 0)).record().id();
		registry.markOrphaned(id, OrphanReason.HOST_MISSING);
		events.clear();
		HostResolution r = load(id, at(500, 70, 500));
		assertEquals(Outcome.RECLAIMED_ORPHAN, r.outcome());
		assertEquals(id, r.record().id());
		assertFalse(registry.hasRecordsIn(ChunkKey.of(at(0, 0, 0))));
		assertEquals(List.of(id), registry.recordsIn(ChunkKey.of(at(500, 70, 500))).stream().map(DeviceRecord::id).toList());
		assertInstanceOf(DeviceLifecycleEvent.Relocated.class, events.get(0));
	}

	@Test
	void removalRequiresMatchingLocationSoCopiesCannotDeleteOriginal() {
		DeviceId id = place(at(0, 0, 0)).record().id();
		assertFalse(registry.remove(id, at(5, 0, 0)));
		assertTrue(registry.get(id).isPresent());
		assertTrue(registry.remove(id, at(0, 0, 0)));
		assertTrue(registry.get(id).isEmpty());
		assertTrue(registry.getAt(at(0, 0, 0)).isEmpty());
		assertFalse(registry.hasRecordsIn(ChunkKey.of(at(0, 0, 0))));
		assertInstanceOf(DeviceLifecycleEvent.Removed.class, events.get(events.size() - 1));
	}

	@Test
	void relocateSupportsDimensionChangeAndRejectsOccupiedTarget() {
		DeviceId id = place(at(0, 0, 0)).record().id();
		DeviceId blocker = place(at(8, 0, 8)).record().id();
		assertFalse(registry.relocate(id, at(8, 0, 8)));
		DeviceLocation nether = new DeviceLocation(NETHER, 0, 0, 0);
		assertTrue(registry.relocate(id, nether));
		assertEquals(nether, registry.get(id).orElseThrow().location());
		assertEquals(id, registry.getAt(nether).orElseThrow().id());
		assertTrue(registry.getAt(at(0, 0, 0)).isEmpty());
		assertEquals(blocker, registry.getAt(at(8, 0, 8)).orElseThrow().id());
		assertEquals(Outcome.UNCHANGED, load(id, nether).outcome());
	}

	@Test
	void purgeOnlyDeletesMatchingOrphans() {
		DeviceId a = place(at(0, 0, 0)).record().id();
		DeviceId b = place(at(1, 0, 0)).record().id();
		place(at(2, 0, 0));
		registry.markOrphaned(a, OrphanReason.HOST_MISSING);
		registry.markOrphaned(b, OrphanReason.HOST_LOST);
		List<DeviceRecord> purged = registry.purgeOrphans(r -> r.orphanCause() == OrphanReason.HOST_MISSING);
		assertEquals(List.of(a), purged.stream().map(DeviceRecord::id).toList());
		assertEquals(2, registry.size());
	}

	@Test
	void restoreMakesActiveDormantAndResolvesConflictsWithoutDropping() {
		DeviceRecord a = new DeviceRecord(new DeviceId(new UUID(2, 1)), TYPE, at(0, 0, 0), null, DeviceStatus.ACTIVE, null, 0, 10);
		DeviceRecord sameId = new DeviceRecord(a.id(), TYPE, at(9, 0, 0), null, DeviceStatus.DORMANT, null, 0, 10);
		DeviceRecord sameLoc = new DeviceRecord(new DeviceId(new UUID(2, 2)), TYPE, at(0, 0, 0), null, DeviceStatus.DORMANT, null, 0, 10);
		DeviceRecord orphan = new DeviceRecord(new DeviceId(new UUID(2, 3)), TYPE, at(0, 0, 0), null, DeviceStatus.ORPHANED, OrphanReason.HOST_MISSING, 0, 10);

		DeviceRegistry.LoadReport report = registry.restore(List.of(a, sameId, sameLoc, orphan));
		assertEquals(3, report.loaded());
		assertEquals(1, report.rejected().size());
		assertEquals(sameId, report.rejected().get(0).record());
		assertEquals(List.of(sameLoc.id()), report.conflicted().stream().map(DeviceRecord::id).toList());
		assertEquals(DeviceStatus.DORMANT, registry.get(a.id()).orElseThrow().status());
		assertEquals(OrphanReason.REGISTRY_CONFLICT, registry.get(sameLoc.id()).orElseThrow().orphanCause());
		assertEquals(a.id(), registry.getAt(at(0, 0, 0)).orElseThrow().id());
		assertTrue(events.isEmpty(), "restore posts no events");
		assertThrows(IllegalStateException.class, () -> registry.restore(List.of()));
	}

	@Test
	void snapshotIsSortedById() {
		for (int i = 0; i < 20; i++) {
			place(at(i * 3, 0, 0));
		}
		List<DeviceRecord> snap = registry.snapshot();
		for (int i = 1; i < snap.size(); i++) {
			assertTrue(snap.get(i - 1).id().compareTo(snap.get(i).id()) < 0);
		}
	}

	@Test
	void generatedIdsNeverCollideWithExistingRecords() {
		UUID fixed = new UUID(9, 9);
		int[] calls = {0};
		DeviceRegistry r = new DeviceRegistry(() -> calls[0]++ < 2 ? fixed : new UUID(9, 10), () -> 0, e -> { });
		DeviceId first = r.reconcileHost(new HostReport(null, TYPE, at(0, 0, 0), null)).record().id();
		DeviceId second = r.reconcileHost(new HostReport(null, TYPE, at(1, 0, 0), null)).record().id();
		assertEquals(fixed, first.uuid());
		assertNotEquals(first, second);
	}
}
