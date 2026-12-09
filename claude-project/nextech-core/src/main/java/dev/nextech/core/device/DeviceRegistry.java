package dev.nextech.core.device;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLifecycleEvent;
import dev.nextech.api.device.DeviceLifecycleEvent.RegistrationCause;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.device.OrphanReason;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The authoritative, world-level registry of device identities and locations.
 *
 * <p>This class decides <em>identity</em>: which host owns which {@link DeviceId}. It knows
 * nothing about Minecraft. The integration layer reports facts ("a host at L claims id X",
 * "chunk C unloaded", "the host at L was broken") and applies the answers.
 *
 * <h2>Rules</h2>
 * <ol>
 *   <li><b>Location is authoritative.</b> A record is bound to one location. A host that claims
 *       an id whose record is elsewhere and not orphaned is a copy, and gets a new id. This holds
 *       whether or not the original is loaded, so duplicates are resolved without loading
 *       (or force-loading) the original's chunk.</li>
 *   <li><b>One device per location.</b> If a host at L claims an id other than the record at L,
 *       the old occupant's host must be gone, so that record is orphaned with
 *       {@link OrphanReason#REPLACED}.</li>
 *   <li><b>Missing records are repaired</b> from the host that claims them.</li>
 *   <li><b>Nothing is deleted silently.</b> Records are deleted only by an explicit
 *       {@link #remove} (the block was broken) or {@link #purgeOrphans}. Hosts proven missing
 *       become {@link DeviceStatus#ORPHANED} and stay reclaimable.</li>
 *   <li><b>Unloading never deletes.</b> It only marks records {@link DeviceStatus#DORMANT}.</li>
 * </ol>
 *
 * <p>Not thread-safe; use from the server thread. Every state change is posted to the event
 * sink synchronously, in the order it happens.
 */
public final class DeviceRegistry {
	private static final Comparator<DeviceRecord> BY_ID = Comparator.comparing(DeviceRecord::id);

	private final Map<DeviceId, DeviceRecord> byId = new HashMap<>();
	/** Non-orphaned records only: at most one occupant per location. */
	private final Map<DeviceLocation, DeviceId> byLocation = new HashMap<>();
	/** All records, including orphans, grouped by chunk for load-time validation. */
	private final Map<ChunkKey, Set<DeviceId>> byChunk = new HashMap<>();

	private final Supplier<UUID> idSource;
	private final LongSupplier clock;
	private final Consumer<DeviceLifecycleEvent> events;

	/**
	 * Creates an empty registry.
	 *
	 * @param idSource source of new UUIDs (random in production, deterministic in tests)
	 * @param clock    current game time
	 * @param events   receives lifecycle events
	 */
	public DeviceRegistry(Supplier<UUID> idSource, LongSupplier clock, Consumer<DeviceLifecycleEvent> events) {
		this.idSource = Objects.requireNonNull(idSource, "idSource");
		this.clock = Objects.requireNonNull(clock, "clock");
		this.events = Objects.requireNonNull(events, "events");
	}

	// ------------------------------------------------------------------ queries

	/**
	 * Looks up a record.
	 *
	 * @param id the id
	 * @return the record
	 */
	public Optional<DeviceRecord> get(DeviceId id) {
		return Optional.ofNullable(byId.get(id));
	}

	/**
	 * Looks up the non-orphaned record occupying a location.
	 *
	 * @param location the location
	 * @return the record
	 */
	public Optional<DeviceRecord> getAt(DeviceLocation location) {
		DeviceId id = byLocation.get(location);
		return id == null ? Optional.empty() : Optional.of(byId.get(id));
	}

	/**
	 * Returns whether any record (including orphans) lies in a chunk.
	 *
	 * @param chunk the chunk
	 * @return {@code true} if the chunk has records
	 */
	public boolean hasRecordsIn(ChunkKey chunk) {
		Set<DeviceId> ids = byChunk.get(chunk);
		return ids != null && !ids.isEmpty();
	}

	/**
	 * Returns every record in a chunk, ordered by id.
	 *
	 * @param chunk the chunk
	 * @return a new list
	 */
	public List<DeviceRecord> recordsIn(ChunkKey chunk) {
		Set<DeviceId> ids = byChunk.getOrDefault(chunk, Set.of());
		List<DeviceRecord> result = new ArrayList<>(ids.size());
		for (DeviceId id : ids) {
			result.add(byId.get(id));
		}
		result.sort(BY_ID);
		return result;
	}

	/**
	 * Returns every record, ordered by id (deterministic, used for saving).
	 *
	 * @return a new list
	 */
	public List<DeviceRecord> snapshot() {
		List<DeviceRecord> result = new ArrayList<>(byId.values());
		result.sort(BY_ID);
		return result;
	}

	/**
	 * Returns the number of records.
	 *
	 * @return the record count
	 */
	public int size() {
		return byId.size();
	}

	/**
	 * Counts records with a status.
	 *
	 * @param status the status
	 * @return the count
	 */
	public int count(DeviceStatus status) {
		int n = 0;
		for (DeviceRecord record : byId.values()) {
			if (record.status() == status) {
				n++;
			}
		}
		return n;
	}

	// ------------------------------------------------------------------ host reconciliation

	/**
	 * Binds a loaded host to an identity. Calling it again for the same host has no effect.
	 *
	 * @param report what the host claims
	 * @return the id the host must store, and why
	 */
	public HostResolution reconcileHost(HostReport report) {
		Objects.requireNonNull(report, "report");
		DeviceId claimed = report.claimedId();
		Optional<DeviceId> claimedOpt = Optional.ofNullable(claimed);
		if (claimed == null) {
			return new HostResolution(HostResolution.Outcome.CREATED,
					create(newId(), report, RegistrationCause.NEW, null), claimedOpt);
		}

		DeviceRecord existing = byId.get(claimed);
		if (existing == null) {
			return new HostResolution(HostResolution.Outcome.REPAIRED,
					create(claimed, report, RegistrationCause.REPAIRED, claimed), claimedOpt);
		}
		if (!existing.typeId().equals(report.typeId())) {
			return new HostResolution(HostResolution.Outcome.TYPE_MISMATCH_REASSIGNED,
					create(newId(), report, RegistrationCause.TYPE_MISMATCH_REASSIGNED, claimed), claimedOpt);
		}
		if (existing.location().equals(report.location())) {
			if (existing.status() == DeviceStatus.ACTIVE) {
				return new HostResolution(HostResolution.Outcome.UNCHANGED, existing, claimedOpt);
			}
			occupy(report.location(), claimed);
			DeviceRecord activated = put(existing.withStatus(DeviceStatus.ACTIVE, clock.getAsLong()));
			events.accept(new DeviceLifecycleEvent.Activated(activated));
			return new HostResolution(HostResolution.Outcome.ACTIVATED, activated, claimedOpt);
		}
		if (existing.status() == DeviceStatus.ORPHANED) {
			// The original host was proven missing, so this host may take over the identity.
			DeviceLocation previous = existing.location();
			occupy(report.location(), claimed);
			unindex(existing);
			DeviceRecord moved = existing.withLocation(report.location(), clock.getAsLong())
					.withStatus(DeviceStatus.ACTIVE, clock.getAsLong());
			byId.put(claimed, moved);
			index(moved);
			events.accept(new DeviceLifecycleEvent.Relocated(moved, previous));
			events.accept(new DeviceLifecycleEvent.Activated(moved));
			return new HostResolution(HostResolution.Outcome.RECLAIMED_ORPHAN, moved, claimedOpt);
		}
		// Rule 1: the record lives elsewhere (loaded or not) – this host is a copy.
		return new HostResolution(HostResolution.Outcome.DUPLICATE_REASSIGNED,
				create(newId(), report, RegistrationCause.DUPLICATE_REASSIGNED, claimed), claimedOpt);
	}

	/**
	 * Marks a device dormant because its host's chunk unloaded.
	 *
	 * @param id       the id the host holds
	 * @param location the host location
	 * @return {@code true} if the record was active at that location and is now dormant
	 */
	public boolean markDormant(DeviceId id, DeviceLocation location) {
		DeviceRecord record = byId.get(id);
		if (record == null || record.status() != DeviceStatus.ACTIVE || !record.location().equals(location)) {
			return false;
		}
		DeviceRecord dormant = put(record.withStatus(DeviceStatus.DORMANT, clock.getAsLong()));
		events.accept(new DeviceLifecycleEvent.Deactivated(dormant));
		return true;
	}

	/**
	 * Deletes a device whose host was removed from the world (broken, exploded, replaced).
	 *
	 * @param id       the id the host holds
	 * @param location the host location
	 * @return {@code true} if a record at that location was deleted; a host whose id belongs
	 *         to a record elsewhere does not delete it
	 */
	public boolean remove(DeviceId id, DeviceLocation location) {
		DeviceRecord record = byId.get(id);
		if (record == null || !record.location().equals(location)) {
			return false;
		}
		delete(record);
		return true;
	}

	/**
	 * Orphans a record.
	 *
	 * @param id     the id
	 * @param reason why
	 * @return {@code true} if the record existed and was not already orphaned
	 */
	public boolean markOrphaned(DeviceId id, OrphanReason reason) {
		DeviceRecord record = byId.get(id);
		if (record == null || record.status() == DeviceStatus.ORPHANED) {
			return false;
		}
		byLocation.remove(record.location(), id);
		DeviceRecord orphan = put(record.orphaned(reason, clock.getAsLong()));
		events.accept(new DeviceLifecycleEvent.Orphaned(orphan, reason));
		return true;
	}

	/**
	 * Validates a chunk that just loaded. The caller reconciles every host in the chunk first,
	 * then passes the ids those hosts now hold. Non-orphaned records in the chunk without a
	 * host are orphaned with {@link OrphanReason#HOST_MISSING}.
	 *
	 * @param chunk   the chunk
	 * @param present ids held by the hosts in the chunk
	 * @return the records that were orphaned, ordered by id
	 */
	public List<DeviceRecord> reconcileChunk(ChunkKey chunk, Set<DeviceId> present) {
		List<DeviceRecord> orphaned = new ArrayList<>();
		for (DeviceRecord record : recordsIn(chunk)) {
			if (record.status() != DeviceStatus.ORPHANED && !present.contains(record.id())) {
				markOrphaned(record.id(), OrphanReason.HOST_MISSING);
				orphaned.add(byId.get(record.id()));
			}
		}
		return orphaned;
	}

	/**
	 * Moves a device on purpose (for example a future "pick up and place" tool). Works across
	 * dimensions.
	 *
	 * @param id     the id
	 * @param target the new location
	 * @return {@code true} if moved; {@code false} if the id is unknown or another device occupies the target
	 */
	public boolean relocate(DeviceId id, DeviceLocation target) {
		DeviceRecord record = byId.get(id);
		if (record == null) {
			return false;
		}
		DeviceId occupant = byLocation.get(target);
		if (occupant != null && !occupant.equals(id)) {
			return false;
		}
		DeviceLocation previous = record.location();
		if (previous.equals(target)) {
			return true;
		}
		unindex(record);
		DeviceRecord moved = record.withLocation(target, clock.getAsLong());
		index(moved);
		byId.put(id, moved);
		events.accept(new DeviceLifecycleEvent.Relocated(moved, previous));
		return true;
	}

	/**
	 * Deletes orphaned records that match a filter.
	 *
	 * @param filter which orphans to delete
	 * @return the deleted records, ordered by id
	 */
	public List<DeviceRecord> purgeOrphans(Predicate<DeviceRecord> filter) {
		List<DeviceRecord> purged = new ArrayList<>();
		for (DeviceRecord record : snapshot()) {
			if (record.status() == DeviceStatus.ORPHANED && filter.test(record)) {
				delete(record);
				purged.add(record);
			}
		}
		return purged;
	}

	// ------------------------------------------------------------------ persistence

	/**
	 * Loads persisted records into an empty registry. Records that were ACTIVE when saved become
	 * DORMANT, because no host is loaded yet. Conflicts are resolved deterministically in input
	 * order, and nothing is dropped silently:
	 * <ul>
	 *   <li>a second record with an already-loaded id is returned in {@link LoadReport#rejected()}
	 *       so the caller can quarantine it;</li>
	 *   <li>a second non-orphaned record at an occupied location is kept, but orphaned with
	 *       {@link OrphanReason#REGISTRY_CONFLICT}.</li>
	 * </ul>
	 * No events are posted during a restore.
	 *
	 * @param records the persisted records, in file order
	 * @return what was loaded
	 * @throws IllegalStateException if the registry is not empty
	 */
	public LoadReport restore(Collection<DeviceRecord> records) {
		if (!byId.isEmpty()) {
			throw new IllegalStateException("restore() requires an empty registry");
		}
		List<LoadReport.Rejected> rejected = new ArrayList<>();
		List<DeviceRecord> conflicted = new ArrayList<>();
		for (DeviceRecord record : records) {
			if (byId.containsKey(record.id())) {
				rejected.add(new LoadReport.Rejected(record, "duplicate device id " + record.id()));
				continue;
			}
			DeviceRecord loaded = record.status() == DeviceStatus.ACTIVE
					? record.withStatus(DeviceStatus.DORMANT, record.lastSeenAt())
					: record;
			if (loaded.status() != DeviceStatus.ORPHANED && byLocation.containsKey(loaded.location())) {
				loaded = loaded.orphaned(OrphanReason.REGISTRY_CONFLICT, loaded.lastSeenAt());
				conflicted.add(loaded);
			}
			byId.put(loaded.id(), loaded);
			index(loaded);
		}
		return new LoadReport(byId.size(), List.copyOf(conflicted), List.copyOf(rejected));
	}

	/**
	 * Result of {@link #restore}.
	 *
	 * @param loaded     number of records now in the registry
	 * @param conflicted records that were kept but orphaned because of a location conflict
	 * @param rejected   records that could not be loaded (the caller must preserve them)
	 */
	public record LoadReport(int loaded, List<DeviceRecord> conflicted, List<Rejected> rejected) {
		/**
		 * A record that was not loaded.
		 *
		 * @param record the record
		 * @param reason why
		 */
		public record Rejected(DeviceRecord record, String reason) {
		}
	}

	// ------------------------------------------------------------------ internals

	private DeviceRecord create(DeviceId id, HostReport report, RegistrationCause cause, DeviceId claimed) {
		long now = clock.getAsLong();
		occupy(report.location(), id);
		DeviceRecord record = new DeviceRecord(id, report.typeId(), report.location(), report.owner(),
				DeviceStatus.ACTIVE, null, now, now);
		byId.put(id, record);
		index(record);
		events.accept(new DeviceLifecycleEvent.Registered(record, cause, Optional.ofNullable(claimed)));
		events.accept(new DeviceLifecycleEvent.Activated(record));
		return record;
	}

	/** Rule 2: before {@code id} takes {@code location}, orphan any other occupant. */
	private void occupy(DeviceLocation location, DeviceId id) {
		DeviceId occupant = byLocation.get(location);
		if (occupant != null && !occupant.equals(id)) {
			markOrphaned(occupant, OrphanReason.REPLACED);
		}
	}

	private DeviceRecord put(DeviceRecord record) {
		byId.put(record.id(), record);
		if (record.status() != DeviceStatus.ORPHANED) {
			byLocation.put(record.location(), record.id());
		}
		return record;
	}

	private void index(DeviceRecord record) {
		if (record.status() != DeviceStatus.ORPHANED) {
			byLocation.put(record.location(), record.id());
		}
		byChunk.computeIfAbsent(ChunkKey.of(record.location()), k -> new LinkedHashSet<>()).add(record.id());
	}

	private void unindex(DeviceRecord record) {
		byLocation.remove(record.location(), record.id());
		ChunkKey chunk = ChunkKey.of(record.location());
		Set<DeviceId> ids = byChunk.get(chunk);
		if (ids != null) {
			ids.remove(record.id());
			if (ids.isEmpty()) {
				byChunk.remove(chunk);
			}
		}
	}

	private void delete(DeviceRecord record) {
		unindex(record);
		byId.remove(record.id());
		events.accept(new DeviceLifecycleEvent.Removed(record));
	}

	private DeviceId newId() {
		DeviceId id;
		do {
			id = new DeviceId(idSource.get());
		} while (byId.containsKey(id));
		return id;
	}
}
