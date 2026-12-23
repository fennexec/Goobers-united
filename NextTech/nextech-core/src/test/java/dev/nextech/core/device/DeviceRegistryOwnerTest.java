package dev.nextech.core.device;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.device.OrphanReason;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.device.HostResolution.Outcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ownership on every reconciliation path (docs/BATTERY_BANKS.md §8, phase 2). Phase 0 pinned the
 * old behaviour here; phase 2 changed it on purpose: repairs no longer silently lose the owner into
 * "ownerless", copies and orphans reclaimed elsewhere become {@link OwnershipState#OWNERSHIP_UNKNOWN},
 * and a created device without a player is {@link OwnershipState#KNOWN_UNOWNED}.
 */
class DeviceRegistryOwnerTest {
	static final NamespacedId OVERWORLD = NamespacedId.of("minecraft", "overworld");
	static final NamespacedId TYPE = NamespacedId.of("nextech", "battery");
	static final NamespacedId OTHER_TYPE = NamespacedId.of("addon", "other");
	static final UUID ALICE = new UUID(0, 1);
	static final UUID BOB = new UUID(0, 2);

	long nextUuid;
	long now = 1_000;
	DeviceRegistry registry;

	@BeforeEach
	void setUp() {
		registry = new DeviceRegistry(() -> new UUID(1, ++nextUuid), () -> now, e -> { });
	}

	static DeviceLocation at(int x) {
		return new DeviceLocation(OVERWORLD, x, 64, 0);
	}

	HostResolution report(DeviceId claimed, NamespacedId type, DeviceLocation where, UUID owner) {
		return registry.reconcileHost(new HostReport(claimed, type, where, owner));
	}

	DeviceId placedBy(UUID player, DeviceLocation where) {
		return report(null, TYPE, where, player).record().id();
	}

	@Test
	void createdByAPlayerIsKnownOwner() {
		HostResolution r = report(null, TYPE, at(0), ALICE);
		assertEquals(Outcome.CREATED, r.outcome());
		assertEquals(OwnershipState.KNOWN_OWNER, r.record().ownership());
		assertEquals(Optional.of(ALICE), r.record().owner());
	}

	@Test
	void createdWithoutAPlayerIsKnownUnowned() {
		HostResolution r = report(null, TYPE, at(0), null);
		assertEquals(OwnershipState.KNOWN_UNOWNED, r.record().ownership());
		assertEquals(Optional.empty(), r.record().owner());
	}

	@Test
	void reloadAndReactivationKeepTheRecordOwnership() {
		DeviceId id = placedBy(ALICE, at(0));
		assertEquals(Outcome.UNCHANGED, report(id, TYPE, at(0), null).outcome());
		registry.markDormant(id, at(0));
		HostResolution r = report(id, TYPE, at(0), BOB);
		assertEquals(Outcome.ACTIVATED, r.outcome());
		assertEquals(Optional.of(ALICE), r.record().owner(), "a reported owner never overrides an existing record");
		assertEquals(OwnershipState.KNOWN_OWNER, r.record().ownership());
	}

	@Test
	void orphanReclaimedAtTheSamePositionKeepsOwnership() {
		DeviceId id = placedBy(ALICE, at(0));
		registry.markOrphaned(id, OrphanReason.HOST_MISSING);
		HostResolution same = report(id, TYPE, at(0), null);
		assertEquals(Outcome.ACTIVATED, same.outcome());
		assertEquals(OwnershipState.KNOWN_OWNER, same.record().ownership());
		assertEquals(Optional.of(ALICE), same.record().owner());
	}

	@Test
	void orphanReclaimedElsewhereKeepsIdentityButOwnershipBecomesUnknown() {
		DeviceId id = placedBy(ALICE, at(0));
		registry.markOrphaned(id, OrphanReason.HOST_MISSING);
		HostResolution moved = report(id, TYPE, at(9), null);
		assertEquals(Outcome.RECLAIMED_ORPHAN, moved.outcome());
		assertEquals(id, moved.record().id(), "identity follows as before");
		assertEquals(at(9), moved.record().location());
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, moved.record().ownership(), "ownership does not follow");
		assertEquals(Optional.empty(), moved.record().owner());
		assertEquals(Optional.of(ALICE), moved.previous().owner(), "the previous record is handed over as evidence");
		// the original host reappearing at its old position is now a copy
		HostResolution original = report(id, TYPE, at(0), null);
		assertEquals(Outcome.DUPLICATE_REASSIGNED, original.outcome());
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, original.record().ownership());
		assertEquals(at(9), registry.get(id).orElseThrow().location(), "one live record per id");
	}

	@Test
	void relocationKeepsTheOwner() {
		DeviceId id = placedBy(ALICE, at(0));
		assertTrue(registry.relocate(id, at(5)), "relocated");
		assertEquals(at(5), registry.get(id).orElseThrow().location());
		assertEquals(Optional.of(ALICE), registry.get(id).orElseThrow().owner());
	}

	@Test
	void repairWithoutEvidenceIsUnknownNeverUnowned() {
		DeviceId lost = new DeviceId(new UUID(7, 7));
		HostResolution r = report(lost, TYPE, at(0), null);
		assertEquals(Outcome.REPAIRED, r.outcome());
		assertEquals(lost, r.record().id());
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, r.record().ownership());
		assertEquals(Optional.empty(), r.record().owner());
	}

	@Test
	void repairTrustsOnlyAClaimInsideTheStrictWindow() {
		DeviceId lost = new DeviceId(new UUID(7, 7));
		for (long age : new long[] {-1, 0, PlacementClaim.TRUST_WINDOW, PlacementClaim.TRUST_WINDOW + 1}) {
			setUp();
			now = 100_000;
			PlacementClaim claim = new PlacementClaim(ALICE, at(0), now - age, lost);
			HostResolution r = registry.reconcileHost(new HostReport(lost, TYPE, at(0), null, claim));
			boolean trusted = age >= 0 && age <= PlacementClaim.TRUST_WINDOW;
			assertEquals(trusted ? OwnershipState.KNOWN_OWNER : OwnershipState.OWNERSHIP_UNKNOWN, r.record().ownership(), "age " + age);
		}
	}

	@Test
	void repairRejectsAClaimForAnotherIdOrPosition() {
		DeviceId lost = new DeviceId(new UUID(7, 7));
		PlacementClaim otherPosition = new PlacementClaim(ALICE, at(3), now, lost);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN,
				registry.reconcileHost(new HostReport(lost, TYPE, at(0), null, otherPosition)).record().ownership());
		setUp();
		PlacementClaim otherId = new PlacementClaim(ALICE, at(0), now, new DeviceId(new UUID(8, 8)));
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN,
				registry.reconcileHost(new HostReport(lost, TYPE, at(0), null, otherId)).record().ownership());
		setUp();
		PlacementClaim unbound = new PlacementClaim(ALICE, at(0), now, null);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN,
				registry.reconcileHost(new HostReport(lost, TYPE, at(0), null, unbound)).record().ownership());
	}

	@Test
	void copiesWithAnIdHeldElsewhereBecomeUnknown() {
		DeviceId original = placedBy(ALICE, at(0));
		HostResolution cloned = report(original, TYPE, at(3), null);
		assertEquals(Outcome.DUPLICATE_REASSIGNED, cloned.outcome());
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, cloned.record().ownership(), "never KNOWN_UNOWNED");
		// even with a reported player: item placements never send a copied id (they get a fresh one)
		HostResolution placedCopy = report(original, TYPE, at(4), BOB);
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, placedCopy.record().ownership());
		assertEquals(Optional.of(ALICE), registry.get(original).orElseThrow().owner(), "the original keeps its owner");
	}

	@Test
	void typeMismatchBecomesUnknown() {
		DeviceId id = placedBy(ALICE, at(0));
		HostResolution r = report(id, OTHER_TYPE, at(0), null);
		assertEquals(Outcome.TYPE_MISMATCH_REASSIGNED, r.outcome());
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, r.record().ownership());
	}

	@Test
	void restoreKeepsOwnershipAndLegacyRecordsWithoutOwnerAreUnknown() {
		DeviceRecord a = new DeviceRecord(new DeviceId(new UUID(5, 1)), TYPE, at(0), ALICE, DeviceStatus.ACTIVE, null, 1, 2);
		DeviceRecord b = new DeviceRecord(new DeviceId(new UUID(5, 2)), TYPE, at(1), null, OwnershipState.KNOWN_UNOWNED,
				DeviceStatus.DORMANT, null, 1, 2);
		DeviceRecord legacy = new DeviceRecord(new DeviceId(new UUID(5, 3)), TYPE, at(2), null, DeviceStatus.DORMANT, null, 1, 2);
		registry.restore(List.of(a, b, legacy));
		assertEquals(OwnershipState.KNOWN_OWNER, registry.get(a.id()).orElseThrow().ownership());
		assertEquals(OwnershipState.KNOWN_UNOWNED, registry.get(b.id()).orElseThrow().ownership());
		assertEquals(OwnershipState.OWNERSHIP_UNKNOWN, registry.get(legacy.id()).orElseThrow().ownership(), "legacy ownerless: unknown");
	}

	@Test
	void setOwnershipChangesOnlyOwnership() {
		DeviceId id = placedBy(ALICE, at(0));
		DeviceRecord before = registry.get(id).orElseThrow();
		DeviceRecord after = registry.setOwnership(id, OwnershipState.OWNERSHIP_UNKNOWN, null).orElseThrow();
		assertEquals(before.location(), after.location());
		assertEquals(before.status(), after.status());
		assertEquals(Optional.empty(), after.owner());
		assertFalse(registry.setOwnership(new DeviceId(new UUID(9, 9)), OwnershipState.KNOWN_UNOWNED, null).isPresent());
	}

	@Test
	void recordsEnforceOwnerMatchesState() {
		DeviceId id = new DeviceId(new UUID(5, 1));
		assertThrows(IllegalArgumentException.class,
				() -> new DeviceRecord(id, TYPE, at(0), ALICE, OwnershipState.OWNERSHIP_UNKNOWN, DeviceStatus.ACTIVE, null, 1, 2));
		assertThrows(IllegalArgumentException.class,
				() -> new DeviceRecord(id, TYPE, at(0), null, OwnershipState.KNOWN_OWNER, DeviceStatus.ACTIVE, null, 1, 2));
	}

	@Test
	void claimWindowBoundaries() {
		PlacementClaim c = new PlacementClaim(ALICE, at(0), 1_000, null);
		assertFalse(c.withinWindow(999), "future-dated");
		assertTrue(c.withinWindow(1_000));
		assertTrue(c.withinWindow(1_000 + PlacementClaim.TRUST_WINDOW));
		assertFalse(c.withinWindow(1_000 + PlacementClaim.TRUST_WINDOW + 1));
		assertFalse(c.withinWindow(-1), "unavailable clock");
		assertThrows(IllegalArgumentException.class, () -> new PlacementClaim(ALICE, at(0), -1, null));
		assertNull(c.boundTo(new DeviceId(new UUID(1, 1))).untrustedReason(new DeviceId(new UUID(1, 1)), at(0), 1_000));
	}
}
