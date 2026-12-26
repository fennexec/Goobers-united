package dev.nextech.mod.device.state;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.device.OwnershipState;
import dev.nextech.core.device.PlacementClaim;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.persist.Quarantine;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Ownership provenance kept in the device state file F ({@code nextech_device_state}), next to the
 * device states (docs/BATTERY_BANKS.md §8.3, §8.7): the primary ownership snapshot of every device,
 * removal tombstones, and ownership conflict records with their evidence.
 *
 * <p>Everything here is in-memory saved data until a save writes it; durability on disk is
 * established only by the read-back in {@code BEFORE_SAVE} ({@link #markConfirmed}). Malformed
 * entries are moved to the file's quarantine and treated as absent. Not thread-safe; server thread.
 */
public final class OwnershipStore {
	/** Encoded size above which an evidence part is moved to the quarantine and referenced. */
	public static final int MAX_EVIDENCE_BYTES = 1024;
	/** Resolved entries kept per device (open entries are never pruned). */
	public static final int MAX_RESOLVED_PER_DEVICE = 8;
	/** Open entries per device above which a warning is logged (never a limit). */
	public static final int OPEN_WARNING = 8;
	/** Soft cap on devices holding only resolved history. */
	public static final int SOFT_DEVICE_CAP = 65_536;

	/** Test hooks (GameTests and unit tests): force the next conflict write or fallback to fail. */
	public static volatile boolean failNextConflictWrite;
	/** See {@link #failNextConflictWrite}. */
	public static volatile boolean failNextFallback;

	/** Where a provenance snapshot came from. */
	public enum Origin {
		/** Written when the device was created. */
		CREATED,
		/** Written from other agreeing evidence (backfill, repair). */
		RECOVERED,
		/** Written when ownership became unknown. */
		UNKNOWN_SET,
		/** Written by an operator's resolution. */
		RESOLVED
	}

	/** Why a conflict was recorded (§8.5, §8.7). */
	public enum Reason {
		EVIDENCE_DISAGREES, POSITION_MISMATCH, CONFIRMATION_MISMATCH, RECLAIMED_ELSEWHERE, CLAIM_UNTRUSTED, COPY_REASSIGNED,
		UNKNOWN_PROPAGATED
	}

	/** Evidence retention outcome of a transition to unknown (§8.7). */
	public enum EvidenceStatus {
		/** Evidence is in a conflict entry. */
		RECORDED,
		/** The conflict entry could not be written; evidence is in the fallback fields of R and F. */
		FALLBACK_RETAINED,
		/** Neither could be written; only the server log holds the evidence. */
		NOT_RETAINED
	}

	/**
	 * The ownership snapshot of one device.
	 *
	 * @param id             the device
	 * @param state          ownership state
	 * @param owner          the owner, non-null exactly for KNOWN_OWNER
	 * @param location       the position it describes
	 * @param placedAt       the placement claim's time for player-created devices, or null
	 * @param origin         where it came from
	 * @param at             overworld game time it was written
	 * @param prior          fallback: the previous snapshot tag, or null
	 * @param priorClaim     fallback: the host's claim tag, or null
	 * @param evidenceStatus fallback: the evidence outcome, or null
	 */
	public record Snapshot(DeviceId id, OwnershipState state, UUID owner, DeviceLocation location, Long placedAt, Origin origin, long at,
						   Tag prior, Tag priorClaim, String evidenceStatus) {
		/**
		 * Validates.
		 *
		 * @throws IllegalArgumentException if the owner does not match the state
		 */
		public Snapshot {
			Objects.requireNonNull(id, "id");
			Objects.requireNonNull(state, "state");
			Objects.requireNonNull(location, "location");
			Objects.requireNonNull(origin, "origin");
			if ((state == OwnershipState.KNOWN_OWNER) != (owner != null)) {
				throw new IllegalArgumentException("owner must be set exactly for KNOWN_OWNER");
			}
		}

		/**
		 * A snapshot without fallback fields.
		 *
		 * @param id       the device
		 * @param state    state
		 * @param owner    owner or null
		 * @param location position
		 * @param placedAt claim time or null
		 * @param origin   origin
		 * @param at       write time
		 * @return the snapshot
		 */
		public static Snapshot of(DeviceId id, OwnershipState state, UUID owner, DeviceLocation location, Long placedAt, Origin origin, long at) {
			return new Snapshot(id, state, owner, location, placedAt, origin, at, null, null, null);
		}

		/** @return whether this snapshot names the same ownership as another (state and owner) */
		public boolean sameOwnership(OwnershipState otherState, UUID otherOwner) {
			return state == otherState && Objects.equals(owner, otherOwner);
		}

		/**
		 * Whether it matches a placement claim exactly (§8.3 rule 3): id, KNOWN_OWNER, owner, position, time.
		 *
		 * @param claim the claim
		 * @return whether every field matches
		 */
		public boolean matchesClaim(PlacementClaim claim) {
			return claim.id() != null && id.equals(claim.id()) && state == OwnershipState.KNOWN_OWNER && owner.equals(claim.owner())
					&& location.equals(claim.location()) && placedAt != null && placedAt == claim.placedAt();
		}

		/** @return the tag */
		public CompoundTag encode() {
			CompoundTag tag = new CompoundTag();
			tag.putString("id", id.toString());
			tag.putString("state", state.name());
			if (owner != null) {
				tag.putString("owner", owner.toString());
			}
			putLocation(tag, location);
			if (placedAt != null) {
				tag.putLong("placed_at", placedAt);
			}
			tag.putString("origin", origin.name());
			tag.putLong("at", at);
			if (prior != null) {
				tag.put("prior", prior.copy());
			}
			if (priorClaim != null) {
				tag.put("prior_claim", priorClaim.copy());
			}
			if (evidenceStatus != null) {
				tag.putString("evidence_status", evidenceStatus);
			}
			return tag;
		}

		/**
		 * Decodes strictly.
		 *
		 * @param tag the tag
		 * @return the snapshot
		 * @throws IllegalArgumentException if anything is missing or invalid
		 */
		public static Snapshot decode(CompoundTag tag) {
			DeviceId id = new DeviceId(UUID.fromString(str(tag, "id")));
			OwnershipState state = OwnershipState.valueOf(str(tag, "state"));
			UUID owner = tag.contains("owner") ? UUID.fromString(str(tag, "owner")) : null;
			DeviceLocation location = OwnershipStore.location(tag);
			Long placedAt = tag.contains("placed_at") ? tag.getLong("placed_at").orElseThrow(() -> bad("placed_at")) : null;
			if (placedAt != null && placedAt < 0) {
				throw bad("placed_at");
			}
			Origin origin = Origin.valueOf(str(tag, "origin"));
			long at = tag.getLong("at").orElseThrow(() -> bad("at"));
			return new Snapshot(id, state, owner, location, placedAt, origin, at, tag.get("prior"), tag.get("prior_claim"),
					tag.getString("evidence_status").orElse(null));
		}
	}

	/** One recorded conflict. Evidence parts are kept verbatim and never overwritten. */
	public static final class Entry {
		final int seq;
		final Reason reason;
		final long detectedAt;
		long lastSeenAt;
		int seen;
		final String detail;
		final Tag fEvidence;
		final Tag rEvidence;
		final Tag claim;
		boolean open;
		final List<UUID> inspectedBy;
		CompoundTag resolution;

		Entry(int seq, Reason reason, long detectedAt, long lastSeenAt, int seen, String detail, Tag fEvidence, Tag rEvidence, Tag claim,
			  boolean open, List<UUID> inspectedBy, CompoundTag resolution) {
			this.seq = seq;
			this.reason = reason;
			this.detectedAt = detectedAt;
			this.lastSeenAt = lastSeenAt;
			this.seen = seen;
			this.detail = detail;
			this.fEvidence = fEvidence;
			this.rEvidence = rEvidence;
			this.claim = claim;
			this.open = open;
			this.inspectedBy = new ArrayList<>(inspectedBy);
			this.resolution = resolution;
		}

		/** @return the sequence number within the device */
		public int seq() {
			return seq;
		}

		/** @return the reason */
		public Reason reason() {
			return reason;
		}

		/** @return whether it is open */
		public boolean open() {
			return open;
		}

		/** @return how often it was detected */
		public int seen() {
			return seen;
		}

		/** @return detection time */
		public long detectedAt() {
			return detectedAt;
		}

		/** @return the detail text */
		public String detail() {
			return detail;
		}

		/** @return F evidence, or null */
		public Tag fEvidence() {
			return fEvidence;
		}

		/** @return R evidence, or null */
		public Tag rEvidence() {
			return rEvidence;
		}

		/** @return claim evidence, or null */
		public Tag claim() {
			return claim;
		}

		/** @return the operators who inspected it */
		public List<UUID> inspectedBy() {
			return List.copyOf(inspectedBy);
		}

		/** @return the resolution audit, or null */
		public CompoundTag resolution() {
			return resolution == null ? null : resolution.copy();
		}

		boolean sameDetection(Reason r, Tag f, Tag rr, Tag c) {
			return reason == r && Objects.equals(fEvidence, f) && Objects.equals(rEvidence, rr) && Objects.equals(claim, c);
		}

		CompoundTag encode() {
			CompoundTag tag = new CompoundTag();
			tag.putInt("seq", seq);
			tag.putString("reason", reason.name());
			tag.putLong("detected_at", detectedAt);
			tag.putLong("last_seen_at", lastSeenAt);
			tag.putInt("seen", seen);
			tag.putString("detail", detail);
			if (fEvidence != null) {
				tag.put("f_evidence", fEvidence.copy());
			}
			if (rEvidence != null) {
				tag.put("r_evidence", rEvidence.copy());
			}
			if (claim != null) {
				tag.put("claim", claim.copy());
			}
			tag.putString("status", open ? "OPEN" : "RESOLVED");
			ListTag inspected = new ListTag();
			inspectedBy.forEach(u -> inspected.add(StringTag.valueOf(u.toString())));
			tag.put("inspected_by", inspected);
			if (resolution != null) {
				tag.put("resolution", resolution.copy());
			}
			return tag;
		}

		static Entry decode(CompoundTag tag) {
			int seq = tag.getInt("seq").orElseThrow(() -> bad("seq"));
			Reason reason = Reason.valueOf(str(tag, "reason"));
			long detected = tag.getLong("detected_at").orElseThrow(() -> bad("detected_at"));
			long lastSeen = tag.getLongOr("last_seen_at", detected);
			int seen = tag.getIntOr("seen", 1);
			String detail = tag.getStringOr("detail", "");
			String status = str(tag, "status");
			if (!status.equals("OPEN") && !status.equals("RESOLVED")) {
				throw bad("status");
			}
			List<UUID> inspected = new ArrayList<>();
			for (Tag t : tag.getListOrEmpty("inspected_by")) {
				inspected.add(UUID.fromString(t.asString().orElseThrow(() -> bad("inspected_by"))));
			}
			return new Entry(seq, reason, detected, lastSeen, seen, detail, tag.get("f_evidence"), tag.get("r_evidence"), tag.get("claim"),
					status.equals("OPEN"), inspected, tag.getCompound("resolution").orElse(null));
		}
	}

	/** The conflict records of one device. */
	static final class DeviceConflicts {
		DeviceLocation location;
		final List<Entry> entries = new ArrayList<>();
		int nextSeq = 1;
		long lastChange;
	}

	/** A snapshot with what is written for it, kept from save to save: nearly all stay the same. */
	private static final class Held {
		private final Snapshot snapshot;
		private CompoundTag written;

		private Held(Snapshot snapshot) {
			this.snapshot = snapshot;
		}

		/** Only for the file; vanilla copies it before another thread gets it. */
		private CompoundTag written() {
			if (written == null) {
				written = snapshot.encode();
			}
			return written;
		}
	}

	private final Quarantine quarantine;
	private final Runnable dirty;
	/** Both in the order they are written in: an autosave writes them all in one tick, and must not have to sort them. */
	private final Map<DeviceId, Held> snapshots = new TreeMap<>();
	private final Map<DeviceId, Long> removed = new TreeMap<>();
	private final Map<DeviceId, DeviceConflicts> conflicts = new HashMap<>();
	private final Set<DeviceId> malformedSnapshots = new HashSet<>();
	private final Set<DeviceId> quarantinedConflicts = new LinkedHashSet<>();
	private final Set<String> confirmed = new HashSet<>();
	/** Per-device change counter: read-back results captured at an older version are stale. */
	private final Map<DeviceId, Long> versions = new HashMap<>();

	OwnershipStore(Quarantine quarantine, Runnable dirty) {
		this.quarantine = quarantine;
		this.dirty = dirty;
	}

	// ------------------------------------------------------------------ snapshots

	/**
	 * Returns a device's snapshot.
	 *
	 * @param id the device
	 * @return the snapshot, empty if none (or malformed: see {@link #snapshotMalformed})
	 */
	public Optional<Snapshot> snapshot(DeviceId id) {
		return Optional.ofNullable(snapshots.get(id)).map(h -> h.snapshot);
	}

	/**
	 * @param id the device
	 * @return whether its stored snapshot was malformed and quarantined at load
	 */
	public boolean snapshotMalformed(DeviceId id) {
		return malformedSnapshots.contains(id);
	}

	/**
	 * Writes a device's snapshot (replacing a previous one; callers copy evidence first).
	 *
	 * @param snapshot the snapshot
	 */
	public void putSnapshot(Snapshot snapshot) {
		snapshots.put(snapshot.id(), new Held(snapshot));
		malformedSnapshots.remove(snapshot.id());
		bump(snapshot.id());
		dirty.run();
	}

	/** @return every device with a snapshot */
	public Set<DeviceId> snapshotIds() {
		return Collections.unmodifiableSet(snapshots.keySet());
	}

	// ------------------------------------------------------------------ tombstones

	/**
	 * A device was removed: records a tombstone and deletes its snapshot and conflict records.
	 *
	 * @param id  the device
	 * @param now overworld game time
	 */
	public void removed(DeviceId id, long now) {
		snapshots.remove(id);
		conflicts.remove(id);
		malformedSnapshots.remove(id);
		removed.put(id, now);
		bump(id);
		dirty.run();
	}

	/**
	 * @param id the device
	 * @return whether a removal tombstone exists
	 */
	public boolean tombstoned(DeviceId id) {
		return removed.containsKey(id);
	}

	/**
	 * Prunes tombstones older than the trust window. Nothing is pruned with an invalid clock.
	 *
	 * @param now overworld game time
	 * @return the number pruned
	 */
	public int pruneTombstones(long now) {
		if (now < 0) {
			return 0;
		}
		int before = removed.size();
		removed.values().removeIf(at -> now - at > PlacementClaim.TRUST_WINDOW);
		if (removed.size() != before) {
			dirty.run();
		}
		return before - removed.size();
	}

	// ------------------------------------------------------------------ conflicts

	/**
	 * Records a conflict (§8.7), or updates an identical open one. Oversized evidence parts go to the
	 * quarantine and are referenced. Open entries are never pruned, merged or overwritten.
	 *
	 * @param id       the device
	 * @param location its position
	 * @param reason   why
	 * @param detail   a short text (cut to 256 characters)
	 * @param f        F evidence or null
	 * @param r        R evidence or null
	 * @param claim    claim evidence or null
	 * @param now      overworld game time
	 * @return the entry's sequence number
	 * @throws IllegalStateException if the entry cannot be recorded
	 */
	public int addConflict(DeviceId id, DeviceLocation location, Reason reason, String detail, Tag f, Tag r, Tag claim, long now) {
		if (failNextConflictWrite) {
			failNextConflictWrite = false;
			throw new IllegalStateException("forced conflict-write failure (test hook)");
		}
		if (quarantinedConflicts.contains(id)) {
			throw new IllegalStateException("the device's conflict record is quarantined (malformed); not appending to it");
		}
		DeviceConflicts dc = conflicts.computeIfAbsent(id, k -> new DeviceConflicts());
		dc.location = location;
		Tag fe = bounded(id, dc.nextSeq, "f", f);
		Tag re = bounded(id, dc.nextSeq, "r", r);
		Tag ce = bounded(id, dc.nextSeq, "claim", claim);
		for (Entry e : dc.entries) {
			if (e.open && e.sameDetection(reason, fe, re, ce)) {
				e.lastSeenAt = now;
				e.seen = e.seen == Integer.MAX_VALUE ? e.seen : e.seen + 1;
				dc.lastChange = now;
				bump(id);
				dirty.run();
				return e.seq;
			}
		}
		String text = detail == null ? "" : detail.length() > 256 ? detail.substring(0, 256) : detail;
		Entry entry = new Entry(dc.nextSeq++, reason, now, now, 1, text, fe, re, ce, true, List.of(), null);
		dc.entries.add(entry);
		dc.lastChange = now;
		long open = dc.entries.stream().filter(Entry::open).count();
		if (open > OPEN_WARNING) {
			NexTechLog.DATA.warn("Device {} has {} open ownership conflicts", id, open);
		}
		pruneResolved(dc);
		pruneDevices();
		bump(id);
		dirty.run();
		return entry.seq;
	}

	private Tag bounded(DeviceId id, int seq, String part, Tag tag) {
		if (tag == null) {
			return null;
		}
		if (encodedSize(tag) <= MAX_EVIDENCE_BYTES) {
			return tag.copy();
		}
		String ref = "ownership evidence " + id + " #" + seq + " " + part;
		quarantine.add(ref, tag);
		CompoundTag reference = new CompoundTag();
		reference.putString("quarantine_ref", ref);
		return reference;
	}

	/**
	 * The size of a tag's binary NBT encoding (what is written to the file).
	 *
	 * @param tag the tag
	 * @return its encoded size in bytes
	 */
	static int encodedSize(Tag tag) {
		int[] count = {0};
		java.io.OutputStream counter = new java.io.OutputStream() {
			@Override
			public void write(int b) {
				count[0]++;
			}

			@Override
			public void write(byte[] b, int off, int len) {
				count[0] += len;
			}
		};
		try {
			tag.write(new java.io.DataOutputStream(counter));
		} catch (java.io.IOException e) {
			throw new IllegalStateException("cannot measure evidence", e);
		}
		return count[0];
	}

	private static void pruneResolved(DeviceConflicts dc) {
		List<Entry> resolved = new ArrayList<>(dc.entries.stream().filter(e -> !e.open).toList());
		int excess = resolved.size() - MAX_RESOLVED_PER_DEVICE;
		for (int i = 0; i < excess; i++) {
			dc.entries.remove(resolved.get(i)); // oldest first: entries are kept in order of seq
		}
	}

	private void pruneDevices() {
		if (conflicts.size() <= SOFT_DEVICE_CAP) {
			return;
		}
		List<Map.Entry<DeviceId, DeviceConflicts>> resolvedOnly = new ArrayList<>(conflicts.entrySet().stream()
				.filter(e -> e.getValue().entries.stream().noneMatch(Entry::open)).toList());
		resolvedOnly.sort(Comparator.comparingLong(e -> e.getValue().lastChange));
		for (Map.Entry<DeviceId, DeviceConflicts> e : resolvedOnly) {
			if (conflicts.size() <= SOFT_DEVICE_CAP) {
				break;
			}
			conflicts.remove(e.getKey());
		}
		if (conflicts.size() > SOFT_DEVICE_CAP) {
			NexTechLog.DATA.warn("{} devices hold ownership conflict records (soft cap {}); devices with open conflicts are never pruned",
					conflicts.size(), SOFT_DEVICE_CAP);
		}
	}

	/**
	 * @param id the device
	 * @return its conflict entries, oldest first
	 */
	public List<Entry> conflicts(DeviceId id) {
		DeviceConflicts dc = conflicts.get(id);
		return dc == null ? List.of() : List.copyOf(dc.entries);
	}

	/**
	 * @param id the device
	 * @return its open conflict entries
	 */
	public List<Entry> openConflicts(DeviceId id) {
		return conflicts(id).stream().filter(Entry::open).toList();
	}

	/** @return devices with at least one conflict record */
	public Set<DeviceId> conflictDevices() {
		return Collections.unmodifiableSet(conflicts.keySet());
	}

	/** @return devices whose conflict record was malformed and quarantined */
	public Set<DeviceId> quarantinedConflictDevices() {
		return Collections.unmodifiableSet(quarantinedConflicts);
	}

	/**
	 * Marks every open entry of a device as inspected by an operator.
	 *
	 * @param id       the device
	 * @param operator the operator
	 */
	public void markInspected(DeviceId id, UUID operator) {
		DeviceConflicts dc = conflicts.get(id);
		if (dc == null) {
			return;
		}
		boolean changed = false;
		for (Entry e : dc.entries) {
			if (e.open && !e.inspectedBy.contains(operator)) {
				e.inspectedBy.add(operator);
				changed = true;
			}
		}
		if (changed) {
			dirty.run();
		}
	}

	/**
	 * @param id       the device
	 * @param operator the operator
	 * @return whether every open entry was inspected by the operator
	 */
	public boolean allOpenInspected(DeviceId id, UUID operator) {
		return openConflicts(id).stream().allMatch(e -> e.inspectedBy.contains(operator));
	}

	/**
	 * Closes every open entry with one audit, and moves a snapshot's fallback fields into a resolved
	 * entry when the conflict record is usable (otherwise the caller keeps them marked resolved).
	 *
	 * @param id       the device
	 * @param location its position
	 * @param audit    the resolution audit
	 * @param fallback fallback evidence to keep in the resolved history, or null
	 * @param now      overworld game time
	 * @return whether the fallback evidence was moved into the conflict record
	 */
	public boolean resolve(DeviceId id, DeviceLocation location, CompoundTag audit, CompoundTag fallback, long now) {
		boolean moved = false;
		if (fallback != null && !quarantinedConflicts.contains(id)) {
			DeviceConflicts dc = conflicts.computeIfAbsent(id, k -> new DeviceConflicts());
			dc.location = location;
			dc.entries.add(new Entry(dc.nextSeq++, Reason.EVIDENCE_DISAGREES, now, now, 1, "fallback evidence (conflict was not recorded)",
					fallback.get("f"), fallback.get("r"), fallback.get("claim"), true, List.of(), null));
			moved = true;
		}
		DeviceConflicts dc = conflicts.get(id);
		if (dc != null) {
			for (Entry e : dc.entries) {
				if (e.open) {
					e.open = false;
					e.resolution = audit.copy();
				}
			}
			dc.lastChange = now;
			pruneResolved(dc);
		}
		dirty.run();
		return moved;
	}

	// ------------------------------------------------------------------ durability status

	/**
	 * Adds items a read-back found on disk (keys from {@link #onDiskKeys} or {@link OwnershipReadBack}).
	 * Snapshot keys are content-addressed, so a snapshot changed since the read is never confirmed.
	 *
	 * @param keys the keys found on disk
	 */
	public void markConfirmed(Set<String> keys) {
		confirmed.addAll(keys);
	}

	private void bump(DeviceId id) {
		versions.merge(id, 1L, Long::sum);
	}

	/**
	 * @param id the device
	 * @return its change counter (0 if never changed in this session)
	 */
	public long version(DeviceId id) {
		return versions.getOrDefault(id, 0L);
	}

	/**
	 * Keys of conflict entries not yet confirmed on disk, for the next read-back.
	 *
	 * @return the keys
	 */
	public Set<String> unconfirmedEntryKeys() {
		Set<String> keys = new HashSet<>();
		conflicts.forEach((id, dc) -> dc.entries.forEach(e -> {
			String k = entryKey(id, e.seq);
			if (!confirmed.contains(k)) {
				keys.add(k);
			}
		}));
		return keys;
	}

	/**
	 * @param key a snapshot or entry key
	 * @return whether the last read-back found it on disk unchanged
	 */
	public boolean confirmedOnDisk(String key) {
		return confirmed.contains(key);
	}

	/**
	 * @param id the device
	 * @return the key of its snapshot (content-addressed)
	 */
	public String snapshotKey(DeviceId id) {
		Snapshot s = snapshot(id).orElse(null);
		return s == null ? "snapshot:" + id + ":none" : "snapshot:" + id + ":" + s.encode().hashCode();
	}

	/**
	 * @param id  the device
	 * @param seq the entry
	 * @return the entry's key
	 */
	public static String entryKey(DeviceId id, int seq) {
		return "entry:" + id + "#" + seq;
	}

	/**
	 * Computes the keys of everything a read-back found in a file's {@code data} compound.
	 *
	 * @param data the decoded on-disk data compound of F
	 * @return snapshot keys (by content) and conflict entry keys
	 */
	public static Set<String> onDiskKeys(CompoundTag data) {
		Set<String> keys = new HashSet<>();
		for (Tag t : data.getListOrEmpty("provenance")) {
			t.asCompound().ifPresent(c -> c.getString("id").ifPresent(id -> keys.add("snapshot:" + id + ":" + c.hashCode())));
		}
		for (Tag t : data.getListOrEmpty("ownership_conflicts")) {
			t.asCompound().ifPresent(c -> c.getString("id").ifPresent(id -> {
				for (Tag e : c.getListOrEmpty("conflicts")) {
					e.asCompound().flatMap(x -> x.getInt("seq")).ifPresent(seq -> keys.add("entry:" + id + "#" + seq));
				}
			}));
		}
		return keys;
	}

	/**
	 * Reads the snapshots a read-back found on disk (malformed ones are skipped).
	 *
	 * @param data the decoded on-disk data compound of F
	 * @return the snapshots by device
	 */
	public static Map<DeviceId, Snapshot> onDiskSnapshots(CompoundTag data) {
		Map<DeviceId, Snapshot> result = new HashMap<>();
		for (Tag t : data.getListOrEmpty("provenance")) {
			t.asCompound().ifPresent(c -> {
				try {
					Snapshot s = Snapshot.decode(c);
					result.put(s.id(), s);
				} catch (RuntimeException ignored) {
					// malformed on disk: confirms nothing
				}
			});
		}
		return result;
	}

	// ------------------------------------------------------------------ persistence

	void write(CompoundTag into) {
		ListTag prov = new ListTag();
		snapshots.values().forEach(h -> prov.add(h.written()));
		into.put("provenance", prov);
		ListTag rem = new ListTag();
		removed.forEach((id, at) -> {
			CompoundTag t = new CompoundTag();
			t.putString("id", id.toString());
			t.putLong("at", at);
			rem.add(t);
		});
		into.put("removed", rem);
		ListTag con = new ListTag();
		conflicts.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
			CompoundTag t = new CompoundTag();
			t.putString("id", e.getKey().toString());
			putLocation(t, e.getValue().location);
			t.putInt("next_seq", e.getValue().nextSeq);
			t.putLong("last_change", e.getValue().lastChange);
			ListTag entries = new ListTag();
			e.getValue().entries.forEach(x -> entries.add(x.encode()));
			t.put("conflicts", entries);
			con.add(t);
		});
		into.put("ownership_conflicts", con);
	}

	void read(CompoundTag raw) {
		for (Tag t : raw.getListOrEmpty("provenance")) {
			try {
				CompoundTag c = t.asCompound().orElseThrow(() -> bad("provenance entry"));
				Snapshot s = Snapshot.decode(c);
				if (snapshots.putIfAbsent(s.id(), new Held(s)) != null) {
					quarantine.add("duplicate ownership snapshot for " + s.id(), c);
				}
			} catch (RuntimeException e) {
				quarantine.add("invalid ownership snapshot: " + e.getMessage(), t);
				t.asCompound().flatMap(c -> c.getString("id")).ifPresent(id -> {
					try {
						malformedSnapshots.add(new DeviceId(UUID.fromString(id)));
					} catch (RuntimeException ignored) {
						// no usable id
					}
				});
			}
		}
		for (Tag t : raw.getListOrEmpty("removed")) {
			try {
				CompoundTag c = t.asCompound().orElseThrow(() -> bad("removed entry"));
				removed.put(new DeviceId(UUID.fromString(str(c, "id"))), c.getLong("at").orElseThrow(() -> bad("at")));
			} catch (RuntimeException e) {
				quarantine.add("invalid removal tombstone: " + e.getMessage(), t);
			}
		}
		for (Tag t : raw.getListOrEmpty("ownership_conflicts")) {
			DeviceId id = null;
			try {
				CompoundTag c = t.asCompound().orElseThrow(() -> bad("conflict record"));
				id = new DeviceId(UUID.fromString(str(c, "id")));
				DeviceConflicts dc = new DeviceConflicts();
				dc.location = location(c);
				dc.nextSeq = c.getIntOr("next_seq", 1);
				dc.lastChange = c.getLongOr("last_change", 0L);
				for (Tag e : c.getListOrEmpty("conflicts")) {
					Entry entry = Entry.decode(e.asCompound().orElseThrow(() -> bad("conflict entry")));
					dc.entries.add(entry);
					dc.nextSeq = Math.max(dc.nextSeq, entry.seq + 1);
				}
				conflicts.put(id, dc);
			} catch (RuntimeException e) {
				quarantine.add("invalid ownership conflict record: " + e.getMessage(), t);
				if (id != null) {
					quarantinedConflicts.add(id);
				}
			}
		}
	}

	// ------------------------------------------------------------------ helpers

	static void putLocation(CompoundTag tag, DeviceLocation location) {
		tag.putString("dim", location.dimension().toString());
		tag.putInt("x", location.x());
		tag.putInt("y", location.y());
		tag.putInt("z", location.z());
	}

	static DeviceLocation location(CompoundTag tag) {
		return new DeviceLocation(NamespacedId.parse(str(tag, "dim")), tag.getInt("x").orElseThrow(() -> bad("x")),
				tag.getInt("y").orElseThrow(() -> bad("y")), tag.getInt("z").orElseThrow(() -> bad("z")));
	}

	static String str(CompoundTag tag, String key) {
		return tag.getString(key).orElseThrow(() -> bad(key));
	}

	static IllegalArgumentException bad(String key) {
		return new IllegalArgumentException("missing or invalid '" + key + "'");
	}
}
