package dev.nextech.mod.device;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.core.device.DeviceRegistry;
import dev.nextech.core.device.HostResolution;
import dev.nextech.core.device.OwnershipPolicy;
import dev.nextech.core.device.OwnershipState;
import dev.nextech.core.device.PlacementClaim;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.device.persist.DeviceRegistrySavedData;
import dev.nextech.mod.device.state.OwnershipStore;
import dev.nextech.mod.device.state.OwnershipStore.EvidenceStatus;
import dev.nextech.mod.device.state.OwnershipStore.Origin;
import dev.nextech.mod.device.state.OwnershipStore.Reason;
import dev.nextech.mod.device.state.OwnershipStore.Snapshot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Ownership provenance for every persistent device type (docs/BATTERY_BANKS.md §8): the repair
 * policy, the ownership follow-up of every reconciliation, the load-time consistency pass, the
 * read-back confirmation of placement claims, conflict recording with its fallback, and operator
 * resolution. Internal: nothing here is part of {@code nextech-api}.
 *
 * <p>Fail-closed rule: whenever ownership must become {@code OWNERSHIP_UNKNOWN}, the registry
 * record (R) is set unknown even if no evidence could be retained; evidence is copied before any
 * source is overwritten, and a source whose evidence could not be copied is left unchanged. No path
 * here turns an unknown record known except {@link #resolve}.
 *
 * <p>Not thread-safe; server thread.
 */
public final class OwnershipService implements OwnershipPolicy {
	private final LongSupplier clock;
	private final OwnershipStore store;
	private final DeviceRegistrySavedData registryData;
	private DeviceRegistry registry;

	/** Evidence the repair policy found, applied by {@link #afterReconcile} right after. */
	private final Map<DeviceId, PendingConflict> pendingRepairs = new HashMap<>();
	/** Devices made unknown with NOT_RETAINED evidence, until R is read back unknown from disk. */
	private final Set<DeviceId> notRetained = new LinkedHashSet<>();
	/** Devices whose unknown state is in memory but not yet confirmed on disk in R. */
	private final Set<DeviceId> rUnknownPending = new LinkedHashSet<>();
	/** Operators who inspected a device's fallback or not-retained evidence (session only). */
	private final Map<DeviceId, Set<UUID>> inspectedFallback = new HashMap<>();
	/** Number of the last read-back request; results of older requests are discarded. */
	private long readBackGeneration;
	private long lastAppliedGeneration;

	/** The server-thread view of a host for claim confirmation. */
	public interface ClaimHost {
		/** @return the claim the host holds now */
		Optional<PlacementClaim> claim();

		/** Drops the claim (confirmed or superseded). */
		void dropClaim();
	}

	private record PendingConflict(Reason reason, String detail, Tag f, Tag claim) {
	}

	/**
	 * Creates the service.
	 *
	 * @param clock        overworld game time ({@code < 0} when unavailable)
	 * @param store        the ownership store in F
	 * @param registryData the registry file R (for fallback fields)
	 */
	public OwnershipService(LongSupplier clock, OwnershipStore store, DeviceRegistrySavedData registryData) {
		this.clock = clock;
		this.store = store;
		this.registryData = registryData;
	}

	/**
	 * Attaches the registry (created with this service as its policy).
	 *
	 * @param registry the registry
	 */
	public void attach(DeviceRegistry registry) {
		this.registry = registry;
	}

	/** @return the ownership store */
	public OwnershipStore store() {
		return store;
	}

	private long now() {
		try {
			return clock.getAsLong();
		} catch (RuntimeException e) {
			return -1;
		}
	}

	// ------------------------------------------------------------------ repair policy (§8.3 rule 5, §8.4)

	/**
	 * Decides a repaired record's ownership (§8.3 rule 5, §8.4, case D of §16.3).
	 *
	 * <p>Two kinds of evidence, never confused:
	 * <ul>
	 *   <li>the persisted F snapshot: trusted if it decodes, names this device, is at exactly the
	 *       host's dimension and position, and nothing contradicts it: not explicit unknown, no removal
	 *       tombstone, no open ownership conflict for the device, and no other record holding the
	 *       host's position (duplicate identity);</li>
	 *   <li>the host's placement claim: trusted only inside the strict window
	 *       {@code 0 <= now - placed_at <= 72,000} (and for this id and position, without a tombstone).
	 *       An expired or future-dated claim contributes no evidence and never authorizes recovery;
	 *       it is kept as evidence when nothing else can recover the owner.</li>
	 * </ul>
	 * A trusted snapshot recovers ownership even when the claim has expired; a trusted claim that
	 * disagrees with it makes the device unknown; without a trusted snapshot only a trusted claim
	 * recovers ownership; otherwise the device is unknown.
	 */
	@Override
	public Decision repair(DeviceId id, NamespacedId typeId, DeviceLocation location, PlacementClaim claim, long now) {
		Snapshot f = store.snapshot(id).orElse(null);
		if (f != null && f.state() == OwnershipState.OWNERSHIP_UNKNOWN) {
			return Decision.unknown("explicit OWNERSHIP_UNKNOWN in the ownership snapshot");
		}
		Tag claimTag = claim == null ? null : PlacementClaimNbt.encode(claim);
		boolean tombstone = store.tombstoned(id);
		if (f != null && !f.location().equals(location)) {
			pendingRepairs.put(id, new PendingConflict(Reason.POSITION_MISMATCH,
					"snapshot at " + f.location() + ", host at " + location, f.encode(), claimTag));
			return Decision.unknown("ownership snapshot is for another position");
		}
		String contradiction = null;
		if (f != null) {
			if (tombstone) {
				contradiction = "a removal tombstone exists for the device";
			} else if (!store.openConflicts(id).isEmpty()) {
				contradiction = "the device has an open ownership conflict";
			} else if (registry != null && registry.getAt(location).filter(other -> !other.id().equals(id)).isPresent()) {
				contradiction = "another record holds the host's position (duplicate identity)";
			}
		}
		Snapshot trustedF = f != null && contradiction == null ? f : null;
		String claimProblem = claim == null ? "no claim" : tombstone ? "a removal tombstone exists for the device" : claim.untrustedReason(id, location, now);
		PlacementClaim trustedClaim = claim != null && claimProblem == null ? claim : null;
		if (trustedF != null && trustedClaim != null && !trustedF.sameOwnership(OwnershipState.KNOWN_OWNER, trustedClaim.owner())) {
			pendingRepairs.put(id, new PendingConflict(Reason.EVIDENCE_DISAGREES, "snapshot and placement claim disagree", f.encode(), claimTag));
			return Decision.unknown("ownership snapshot and placement claim disagree");
		}
		if (trustedF != null) {
			return new Decision(trustedF.state(), trustedF.owner(), "recovered from the persisted ownership snapshot"
					+ (claim != null && trustedClaim == null ? " (placement claim not trusted: " + claimProblem + "; it contributes nothing)" : ""));
		}
		if (trustedClaim != null && contradiction == null) {
			return new Decision(OwnershipState.KNOWN_OWNER, trustedClaim.owner(), "recovered from a trusted placement claim");
		}
		if (contradiction != null) {
			pendingRepairs.put(id, new PendingConflict(Reason.EVIDENCE_DISAGREES, "snapshot contradicted: " + contradiction, f.encode(), claimTag));
			return Decision.unknown("ownership snapshot contradicted: " + contradiction);
		}
		if (claim != null) {
			pendingRepairs.put(id, new PendingConflict(Reason.CLAIM_UNTRUSTED, claimProblem, null, claimTag));
			return Decision.unknown("placement claim untrusted: " + claimProblem);
		}
		return Decision.unknown("repaired without ownership evidence");
	}

	// ------------------------------------------------------------------ after a reconciliation

	/** Notes the ownership of a device created without a block (carried from the start). */
	void recordCreated(DeviceRecord record) {
		store.putSnapshot(Snapshot.of(record.id(), record.ownership(), record.ownerId(), record.location(), null, Origin.CREATED, now()));
	}

	/**
	 * Applies the ownership consequences of a reconciliation to F, R and the host.
	 *
	 * @param host       the host
	 * @param resolution the registry's answer
	 */
	void afterReconcile(DeviceHostBlockEntity host, HostResolution resolution) {
		DeviceRecord rec = resolution.record();
		DeviceId id = rec.id();
		long now = now();
		switch (resolution.outcome()) {
			case CREATED -> {
				PlacementClaim claim = host.placementClaim().orElse(null);
				Long placedAt = null;
				if (claim != null && claim.id() == null && rec.ownership() == OwnershipState.KNOWN_OWNER && claim.owner().equals(rec.ownerId())) {
					host.bindPlacementClaim(id);
					placedAt = claim.placedAt();
				} else if (claim != null) {
					host.dropPlacementClaim(); // a copied claim never belongs to a new identity
				}
				store.putSnapshot(Snapshot.of(id, rec.ownership(), rec.ownerId(), rec.location(), placedAt, Origin.CREATED, now));
			}
			case REPAIRED -> {
				PendingConflict pending = pendingRepairs.remove(id);
				if (rec.ownership() == OwnershipState.OWNERSHIP_UNKNOWN) {
					Snapshot f = store.snapshot(id).orElse(null);
					if (pending != null) {
						makeUnknown(id, rec.location(), pending.reason(), pending.detail(), pending.f(), null, pending.claim(), null);
					} else if (f == null || f.state() != OwnershipState.OWNERSHIP_UNKNOWN) {
						store.putSnapshot(Snapshot.of(id, OwnershipState.OWNERSHIP_UNKNOWN, null, rec.location(), null, Origin.UNKNOWN_SET, now));
					}
					rUnknownPending.add(id);
				} else if (store.snapshot(id).isEmpty()) {
					PlacementClaim claim = host.placementClaim().orElse(null);
					Long placedAt = claim != null && claim.owner().equals(rec.ownerId()) ? claim.placedAt() : null;
					store.putSnapshot(Snapshot.of(id, rec.ownership(), rec.ownerId(), rec.location(), placedAt, Origin.RECOVERED, now));
				}
			}
			case RESTORED -> {
				// a carried device stays its owner's, whoever places it; one known to have none becomes the placer's
				PlacementClaim claim = host.placementClaim().orElse(null);
				Long placedAt = null;
				if (claim != null && claim.id() == null && rec.ownership() == OwnershipState.KNOWN_UNOWNED) {
					rec = registry.setOwnership(id, OwnershipState.KNOWN_OWNER, claim.owner()).orElse(rec);
					registryData.setDirty();
					host.bindPlacementClaim(id);
					placedAt = claim.placedAt();
				} else if (claim != null) {
					host.dropPlacementClaim();
				}
				store.putSnapshot(Snapshot.of(id, rec.ownership(), rec.ownerId(), rec.location(), placedAt, Origin.RECOVERED, now));
			}
			case RECLAIMED_ORPHAN -> {
				DeviceRecord before = resolution.previous();
				Tag f = store.snapshot(id).map(Snapshot::encode).orElse(null);
				makeUnknown(id, rec.location(), Reason.RECLAIMED_ELSEWHERE,
						"identity reclaimed from " + (before == null ? "?" : before.location()) + " at " + rec.location(),
						f, before == null ? null : rEvidence(before), host.placementClaim().map(PlacementClaimNbt::encode).orElse(null), before);
			}
			case DUPLICATE_REASSIGNED, TYPE_MISMATCH_REASSIGNED -> {
				Tag claim = host.placementClaim().map(PlacementClaimNbt::encode).orElse(host.malformedPlacementClaim().orElse(null));
				if (claim != null) {
					makeUnknown(id, rec.location(), Reason.COPY_REASSIGNED, "copied block data with an id held elsewhere: new id " + id,
							null, null, claim, null);
					host.dropPlacementClaim();
				} else {
					store.putSnapshot(Snapshot.of(id, OwnershipState.OWNERSHIP_UNKNOWN, null, rec.location(), null, Origin.UNKNOWN_SET, now));
				}
				rUnknownPending.add(id);
			}
			case ACTIVATED, UNCHANGED -> {
				// claims are confirmed by the next read-back (§8.3 rule 3), never at bind
			}
		}
	}

	// ------------------------------------------------------------------ unknown with evidence (§8.7)

	/**
	 * Makes a device {@code OWNERSHIP_UNKNOWN} after recording the evidence, with the fallback and
	 * the fail-closed path of §8.7. R is always set unknown.
	 *
	 * @param id       the device
	 * @param location its position
	 * @param reason   why
	 * @param detail   detail text
	 * @param f        F evidence (the snapshot being replaced) or null
	 * @param r        R evidence or null
	 * @param claim    claim evidence or null
	 * @param previous the R record before the change (for the fallback), or null to read it now
	 * @return the evidence outcome
	 */
	EvidenceStatus makeUnknown(DeviceId id, DeviceLocation location, Reason reason, String detail, Tag f, Tag r, Tag claim,
							   DeviceRecord previous) {
		long now = now();
		DeviceRecord before = previous != null ? previous : registry.get(id).orElse(null);
		EvidenceStatus status;
		try {
			store.addConflict(id, location, reason, detail, f, r, claim, now);
			status = EvidenceStatus.RECORDED;
		} catch (RuntimeException e) {
			NexTechLog.DATA.error("Ownership conflict of device {} ({}) could not be recorded: {}; trying the fallback fields", id, reason, e.getMessage());
			try {
				fallback(id, location, reason, f, claim, before, now);
				status = EvidenceStatus.FALLBACK_RETAINED;
			} catch (RuntimeException e2) {
				status = EvidenceStatus.NOT_RETAINED;
				notRetained.add(id);
				NexTechLog.DATA.error("Ownership evidence of device {} NOT retained ({}): {}. Evidence follows in this log only: reason={} detail={} f={} r={} claim={} previous={}",
						id, reason, e2.getMessage(), reason, detail, f, r, claim, before == null ? null : rEvidence(before));
			}
		}
		// Fail closed: R always becomes unknown.
		registry.setOwnership(id, OwnershipState.OWNERSHIP_UNKNOWN, null);
		registryData.setDirty();
		rUnknownPending.add(id);
		if (status == EvidenceStatus.RECORDED) {
			Snapshot current = store.snapshot(id).orElse(null);
			if (current == null || current.state() != OwnershipState.OWNERSHIP_UNKNOWN || !current.location().equals(location)) {
				store.putSnapshot(Snapshot.of(id, OwnershipState.OWNERSHIP_UNKNOWN, null, location, null, Origin.UNKNOWN_SET, now));
			}
		}
		// NOT_RETAINED: F's snapshot (uncopied evidence) is left unchanged; R's explicit unknown absorbs it.
		return status;
	}

	private void fallback(DeviceId id, DeviceLocation location, Reason reason, Tag f, Tag claim, DeviceRecord before, long now) {
		if (OwnershipStore.failNextFallback) {
			OwnershipStore.failNextFallback = false;
			throw new IllegalStateException("forced fallback failure (test hook)");
		}
		Snapshot current = store.snapshot(id).orElse(null);
		if (current != null && current.evidenceStatus() != null) {
			throw new IllegalStateException("fallback fields already hold earlier evidence");
		}
		CompoundTag extra = registryData.extra(id);
		if (extra.contains("evidence_status")) {
			throw new IllegalStateException("registry fallback fields already hold earlier evidence");
		}
		// Copy first ...
		Tag prior = current != null ? current.encode() : f;
		if (before != null) {
			extra.putString("prior_owner_state", before.ownership().name());
			before.owner().ifPresent(o -> extra.putString("prior_owner", o.toString()));
		}
		extra.putString("evidence_status", EvidenceStatus.FALLBACK_RETAINED.name() + ": " + reason);
		registryData.putExtra(id, extra);
		// ... then overwrite.
		store.putSnapshot(new Snapshot(id, OwnershipState.OWNERSHIP_UNKNOWN, null, location, null, Origin.UNKNOWN_SET, now,
				prior == null ? null : prior.copy(), claim == null ? null : claim.copy(), EvidenceStatus.FALLBACK_RETAINED.name() + ": " + reason));
	}

	static CompoundTag rEvidence(DeviceRecord r) {
		CompoundTag tag = new CompoundTag();
		tag.putString("owner_state", r.ownership().name());
		r.owner().ifPresent(o -> tag.putString("owner", o.toString()));
		tag.putString("dim", r.location().dimension().toString());
		tag.putInt("x", r.location().x());
		tag.putInt("y", r.location().y());
		tag.putInt("z", r.location().z());
		tag.putString("status", r.status().name());
		return tag;
	}

	// ------------------------------------------------------------------ consistency pass (§8.4)

	/**
	 * Applies the evidence rules to every registry record against its F snapshot, at load.
	 *
	 * @return the number of records made unknown by this pass
	 */
	int consistencyPass() {
		int changed = 0;
		long now = now();
		for (DeviceRecord r : registry.snapshot()) {
			Snapshot s = store.snapshot(r.id()).orElse(null);
			if (s == null) {
				store.putSnapshot(Snapshot.of(r.id(), r.ownership(), r.ownerId(), r.location(), null, Origin.RECOVERED, now));
				continue;
			}
			boolean rUnknown = r.ownership() == OwnershipState.OWNERSHIP_UNKNOWN;
			boolean fUnknown = s.state() == OwnershipState.OWNERSHIP_UNKNOWN;
			if (rUnknown && fUnknown) {
				continue;
			}
			if (rUnknown) {
				makeUnknown(r.id(), s.location(), Reason.UNKNOWN_PROPAGATED, "registry holds explicit unknown; snapshot held a known value",
						s.encode(), null, null, r);
				changed++;
			} else if (fUnknown) {
				// F already unknown (and keeps its own fields); record R's known value, then clear it.
				EvidenceStatus status;
				try {
					store.addConflict(r.id(), r.location(), Reason.UNKNOWN_PROPAGATED, "snapshot holds explicit unknown; registry held a known value",
							null, rEvidence(r), null, now);
					status = EvidenceStatus.RECORDED;
				} catch (RuntimeException e) {
					status = EvidenceStatus.NOT_RETAINED;
					notRetained.add(r.id());
					NexTechLog.DATA.error("Ownership evidence of device {} NOT retained: {}; registry held {}", r.id(), e.getMessage(), rEvidence(r));
				}
				registry.setOwnership(r.id(), OwnershipState.OWNERSHIP_UNKNOWN, null);
				registryData.setDirty();
				rUnknownPending.add(r.id());
				NexTechLog.DATA.warn("Device {} ownership made unknown (explicit unknown in its snapshot); evidence {}", r.id(), status);
				changed++;
			} else if (!s.sameOwnership(r.ownership(), r.ownerId())) {
				makeUnknown(r.id(), r.location(), Reason.EVIDENCE_DISAGREES, "registry and snapshot disagree", s.encode(), rEvidence(r), null, r);
				changed++;
			} else if (!s.location().equals(r.location())) {
				makeUnknown(r.id(), r.location(), Reason.POSITION_MISMATCH, "snapshot at " + s.location() + ", registry at " + r.location(),
						s.encode(), rEvidence(r), null, r);
				changed++;
			}
		}
		if (changed > 0) {
			NexTechLog.DATA.warn("Ownership consistency pass: {} device(s) made OWNERSHIP_UNKNOWN; see /nextech device ownership list conflicts", changed);
		}
		return changed;
	}

	// ------------------------------------------------------------------ removal

	/**
	 * A device was removed: tombstone, snapshot and conflicts (§8.3 rule 4).
	 *
	 * @param id the device
	 */
	void removed(DeviceId id) {
		long now = now();
		if (now >= 0) {
			store.removed(id, now);
		} else {
			store.removed(id, 0);
		}
		notRetained.remove(id);
		rUnknownPending.remove(id);
		inspectedFallback.remove(id);
	}

	// ------------------------------------------------------------------ read-back confirmation (§8.3 rule 3, §16.4)

	/**
	 * Builds the read-back request on the server thread: only pending work (claims of live hosts
	 * whose ownership is known, pending unknown states, unconfirmed conflict entries), copied into an
	 * immutable request with a new generation number and the store's version of each claimed device.
	 * Also prunes tombstones.
	 *
	 * @param liveClaims the bound claims of loaded hosts, by device
	 * @return the request
	 */
	public dev.nextech.mod.device.state.OwnershipReadBack.Request prepareReadBack(Map<DeviceId, PlacementClaim> liveClaims) {
		store.pruneTombstones(now());
		java.util.List<dev.nextech.mod.device.state.OwnershipReadBack.ClaimItem> claims = new java.util.ArrayList<>();
		Map<DeviceId, String> snapshotKeys = new HashMap<>();
		liveClaims.forEach((id, claim) -> registry.get(id).ifPresent(rec -> {
			if (claim.id() != null && claim.id().equals(id) && rec.ownership() != OwnershipState.OWNERSHIP_UNKNOWN) {
				claims.add(new dev.nextech.mod.device.state.OwnershipReadBack.ClaimItem(id, claim, store.version(id)));
				snapshotKeys.put(id, store.snapshotKey(id));
			}
		}));
		Set<DeviceId> pending = new LinkedHashSet<>(rUnknownPending);
		pending.addAll(notRetained);
		for (DeviceId id : pending) {
			snapshotKeys.put(id, store.snapshotKey(id));
		}
		for (DeviceId id : store.conflictDevices()) {
			snapshotKeys.putIfAbsent(id, store.snapshotKey(id));
		}
		return new dev.nextech.mod.device.state.OwnershipReadBack.Request(++readBackGeneration, claims, pending, store.unconfirmedEntryKeys(),
				snapshotKeys);
	}

	/**
	 * Applies a read-back result on the server thread. A result older than the last applied one is
	 * discarded; a claim result is applied only if the host still holds the same claim and the
	 * device's ownership evidence has not changed since the request (store version); a failed read
	 * confirms nothing.
	 *
	 * @param result the result
	 * @param hosts  the current loaded host of a device, or null
	 * @return whether the result was applied (false: stale)
	 */
	public boolean applyReadBack(dev.nextech.mod.device.state.OwnershipReadBack.Result result,
								 java.util.function.Function<DeviceId, ClaimHost> hosts) {
		if (result.generation() <= lastAppliedGeneration) {
			return false; // an older read-back finished after a newer one
		}
		lastAppliedGeneration = result.generation();
		if (result.fRead()) {
			store.markConfirmed(result.confirmedKeys());
			for (dev.nextech.mod.device.state.OwnershipReadBack.ClaimResult c : result.claims()) {
				DeviceId id = c.item().id();
				ClaimHost host = hosts.apply(id);
				DeviceRecord rec = registry.get(id).orElse(null);
				if (host == null || rec == null || !host.claim().equals(Optional.of(c.item().claim()))
						|| store.version(id) != c.item().snapshotVersion() || rec.ownership() == OwnershipState.OWNERSHIP_UNKNOWN) {
					continue; // changed while the read was in flight: confirms nothing
				}
				switch (c.outcome()) {
					case MATCH -> {
						// explicit unknown in either store wins: an F match is not enough while R on disk says unknown
						// (or R could not be read to tell)
						if (result.rRead() && c.rOnDisk() != OwnershipState.OWNERSHIP_UNKNOWN) {
							host.dropClaim();
						}
					}
					case STALE -> {
						// the file is not the snapshot in memory (not yet rewritten): no evidence either way
					}
					case MISMATCH -> {
						Snapshot disk = Snapshot.decode(c.diskSnapshot());
						PlacementClaim claim = c.item().claim();
						boolean backfilledAgreement = disk.origin() == Origin.RECOVERED && disk.placedAt() == null
								&& disk.id().equals(claim.id()) && disk.location().equals(claim.location())
								&& disk.sameOwnership(OwnershipState.KNOWN_OWNER, claim.owner()) && disk.sameOwnership(rec.ownership(), rec.ownerId());
						if (disk.origin() == Origin.RESOLVED && disk.sameOwnership(rec.ownership(), rec.ownerId())) {
							host.dropClaim(); // superseded by an operator's resolution
						} else if (backfilledAgreement) {
							// rebuilt from R (it cannot know the claim time) and agreeing on device, owner and position:
							// persisted provenance agrees, the claim adds nothing (BATTERY_BANKS §16.7)
							host.dropClaim();
						} else {
							makeUnknown(id, rec.location(), Reason.CONFIRMATION_MISMATCH, "on-disk snapshot does not match the placement claim",
									c.diskSnapshot(), rEvidence(rec), PlacementClaimNbt.encode(c.item().claim()), rec);
						}
					}
					case ABSENT -> {
						// not on disk (yet): stays pending
					}
				}
			}
		}
		if (result.rRead()) {
			for (DeviceId id : result.unknownOnDisk()) {
				if (registry.get(id).map(r -> r.ownership() == OwnershipState.OWNERSHIP_UNKNOWN).orElse(false)) {
					rUnknownPending.remove(id);
					notRetained.remove(id);
				}
			}
			rUnknownPending.removeIf(id -> registry.get(id).isEmpty());
		}
		return true;
	}

	/**
	 * A complete read-back on the calling thread (tests and the crash harness): prepare, compute,
	 * apply.
	 *
	 * @param f          F's data compound as on disk, or empty
	 * @param r          R's data compound as on disk, or empty
	 * @param liveClaims the bound claims of loaded hosts
	 * @param hosts      host lookup
	 */
	void readBackNow(Optional<CompoundTag> f, Optional<CompoundTag> r, Map<DeviceId, PlacementClaim> liveClaims,
					 java.util.function.Function<DeviceId, ClaimHost> hosts) {
		applyReadBack(dev.nextech.mod.device.state.OwnershipReadBack.compute(prepareReadBack(liveClaims), f, r), hosts);
	}

	// ------------------------------------------------------------------ operator resolution (§8.6)

	/**
	 * Marks everything an operator must inspect for a device as inspected.
	 *
	 * @param id       the device
	 * @param operator the operator
	 */
	public void inspected(DeviceId id, UUID operator) {
		store.markInspected(id, operator);
		if (hasFallbackEvidence(id) || notRetained.contains(id)) {
			inspectedFallback.computeIfAbsent(id, k -> new HashSet<>()).add(operator);
		}
	}

	/**
	 * @param id the device
	 * @return whether fallback fields exist in R or F
	 */
	public boolean hasFallbackEvidence(DeviceId id) {
		return store.snapshot(id).map(s -> s.evidenceStatus() != null).orElse(false) || registryData.extra(id).contains("evidence_status");
	}

	/**
	 * @param id the device
	 * @return the evidence status of the device's last unknown transition, for display
	 */
	public String evidenceStatus(DeviceId id) {
		if (notRetained.contains(id)) {
			return "NOT_RETAINED (evidence only in the server log; registry unknown "
					+ (rUnknownPending.contains(id) ? "in memory, not yet confirmed on disk" : "confirmed on disk") + ")";
		}
		if (hasFallbackEvidence(id)) {
			return "FALLBACK_RETAINED (evidence in the record fields; snapshot "
					+ (store.confirmedOnDisk(store.snapshotKey(id)) ? "confirmed on disk" : "pending in memory") + ")";
		}
		if (!store.openConflicts(id).isEmpty()) {
			return "RECORDED";
		}
		return "none";
	}

	/**
	 * @param id the device
	 * @return whether the device's unknown state is not yet confirmed on disk in R
	 */
	public boolean unknownPending(DeviceId id) {
		return rUnknownPending.contains(id);
	}

	/** @return devices with NOT_RETAINED evidence this session */
	public Set<DeviceId> notRetained() {
		return Set.copyOf(notRetained);
	}

	/**
	 * Resolves an unknown device (§8.6). The caller has checked level 2.
	 *
	 * @param id           the device
	 * @param operator     the operator's UUID
	 * @param operatorName the operator's name
	 * @param state        KNOWN_OWNER or KNOWN_UNOWNED
	 * @param owner        the owner for KNOWN_OWNER
	 * @param liveHost     the device's loaded host, or null
	 * @return null on success, otherwise why it was refused
	 */
	public String resolve(DeviceId id, UUID operator, String operatorName, OwnershipState state, UUID owner, DeviceHostBlockEntity liveHost) {
		DeviceRecord rec = registry.get(id).orElse(null);
		if (rec == null) {
			return "no such device";
		}
		if (rec.ownership() != OwnershipState.OWNERSHIP_UNKNOWN) {
			return "ownership is " + rec.ownership() + "; only OWNERSHIP_UNKNOWN can be resolved";
		}
		if (state == OwnershipState.OWNERSHIP_UNKNOWN || (state == OwnershipState.KNOWN_OWNER) != (owner != null)) {
			return "invalid resolution";
		}
		boolean fallbackPending = (hasFallbackEvidence(id) || notRetained.contains(id))
				&& !inspectedFallback.getOrDefault(id, Set.of()).contains(operator);
		if (!store.allOpenInspected(id, operator) || fallbackPending) {
			return "inspect the conflict first: /nextech device ownership show " + id;
		}
		long now = now();
		CompoundTag audit = new CompoundTag();
		audit.putString("operator", operator.toString());
		audit.putString("operator_name", operatorName);
		audit.putLong("at", now);
		audit.putString("result", state.name());
		if (owner != null) {
			audit.putString("owner", owner.toString());
		}
		if (liveHost != null) {
			liveHost.placementClaim().ifPresent(c -> audit.put("superseded_claim", PlacementClaimNbt.encode(c)));
		}
		CompoundTag fallback = null;
		Snapshot current = store.snapshot(id).orElse(null);
		CompoundTag extra = registryData.extra(id);
		if ((current != null && current.evidenceStatus() != null) || extra.contains("evidence_status")) {
			fallback = new CompoundTag();
			if (current != null && current.prior() != null) {
				fallback.put("f", current.prior().copy());
			}
			if (current != null && current.priorClaim() != null) {
				fallback.put("claim", current.priorClaim().copy());
			}
			CompoundTag r = new CompoundTag();
			for (String k : new String[] {"prior_owner_state", "prior_owner", "evidence_status"}) {
				extra.getString(k).ifPresent(v -> r.putString(k, v));
			}
			fallback.put("r", r);
		}
		boolean moved = store.resolve(id, rec.location(), audit, fallback, now);
		registry.setOwnership(id, state, owner);
		Tag prior = null;
		Tag priorClaim = null;
		String status = null;
		if (fallback != null && moved) {
			extra.remove("prior_owner_state");
			extra.remove("prior_owner");
			extra.remove("evidence_status");
		} else if (fallback != null) {
			prior = current == null ? null : current.prior();
			priorClaim = current == null ? null : current.priorClaim();
			status = (current == null || current.evidenceStatus() == null ? "FALLBACK_RETAINED" : current.evidenceStatus()) + "; resolved";
			extra.putString("evidence_status", extra.getStringOr("evidence_status", "FALLBACK_RETAINED") + "; resolved");
		}
		registryData.putExtra(id, extra);
		store.putSnapshot(new Snapshot(id, state, owner, rec.location(), null, Origin.RESOLVED, now, prior, priorClaim, status));
		if (liveHost != null) {
			liveHost.dropPlacementClaim();
		}
		notRetained.remove(id);
		inspectedFallback.remove(id);
		NexTechLog.DATA.info("Ownership of device {} resolved to {}{} by {} ({})", id, state, owner == null ? "" : " " + owner, operatorName, operator);
		return null;
	}
}
