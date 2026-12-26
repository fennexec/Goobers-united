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
 * <h2>Ownership (docs/BATTERY_BANKS.md §8)</h2>
 * Identity recovery never implies ownership recovery. A created record is
 * {@link OwnershipState#KNOWN_OWNER} when a real player placed it, otherwise
 * {@link OwnershipState#KNOWN_UNOWNED}; a repaired record gets what the {@link OwnershipPolicy}
 * decides; a copy given a new id, and an orphan reclaimed at another position, become
 * {@link OwnershipState#OWNERSHIP_UNKNOWN}. Activation and reclaim at the same position keep the
 * record's ownership.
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
	private final OwnershipPolicy ownershipPolicy;

	/**
	 * Creates an empty registry that trusts, at a repair, only a valid placement claim
	 * ({@link OwnershipPolicy#CLAIM_ONLY}).
	 *
	 * @param idSource source of new UUIDs (random in production, deterministic in tests)
	 * @param clock    current game time
	 * @param events   receives lifecycle events
	 */
	public DeviceRegistry(Supplier<UUID> idSource, LongSupplier clock, Consumer<DeviceLifecycleEvent> events) {
		this(idSource, clock, events, OwnershipPolicy.CLAIM_ONLY);
	}

	/**
	 * Creates an empty registry.
	 *
	 * @param idSource source of new UUIDs (random in production, deterministic in tests)
	 * @param clock    current game time
	 * @param events   receives lifecycle events
	 * @param ownershipPolicy decides the ownership of repaired records
	 */
	public DeviceRegistry(Supplier<UUID> idSource, LongSupplier clock, Consumer<DeviceLifecycleEvent> events,
						  OwnershipPolicy ownershipPolicy) {
		this.idSource = Objects.requireNonNull(idSource, "idSource");
		this.clock = Objects.requireNonNull(clock, "clock");
		this.events = Objects.requireNonNull(events, "events");
		this.ownershipPolicy = Objects.requireNonNull(ownershipPolicy, "ownershipPolicy");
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
		List<DeviceRecord> result = new ArrayList<>();
		forEachIn(chunk, result::add);
		result.sort(BY_ID);
		return result;
	}

	/**
	 * Gives all records in a chunk, in no particular order: for those who sort or count them anyway.
	 *
	 * @param chunk  the chunk
	 * @param action gets each record; must not change the registry
	 */
	public void forEachIn(ChunkKey chunk, java.util.function.Consumer<DeviceRecord> action) {
		for (DeviceId id : byChunk.getOrDefault(chunk, Set.of())) {
			action.accept(byId.get(id));
		}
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
			boolean player = report.owner() != null;
			OwnershipPolicy.Decision created = player
					? new OwnershipPolicy.Decision(OwnershipState.KNOWN_OWNER, report.owner(), "placed by a player")
					: new OwnershipPolicy.Decision(OwnershipState.KNOWN_UNOWNED, null, "created without a player");
			return new HostResolution(HostResolution.Outcome.CREATED,
					create(newId(), report, RegistrationCause.NEW, null, created), claimedOpt, null, created.reason());
		}

		DeviceRecord existing = byId.get(claimed);
		if (existing == null) {
			OwnershipPolicy.Decision repaired = ownershipPolicy.repair(claimed, report.typeId(), report.location(), report.claim(),
					clock.getAsLong());
			return new HostResolution(HostResolution.Outcome.REPAIRED,
					create(claimed, report, RegistrationCause.REPAIRED, claimed, repaired), claimedOpt, null, repaired.reason());
		}
		if (!existing.typeId().equals(report.typeId())) {
			OwnershipPolicy.Decision copy = OwnershipPolicy.Decision.unknown("copied identity of another device type: new id");
			return new HostResolution(HostResolution.Outcome.TYPE_MISMATCH_REASSIGNED,
					create(newId(), report, RegistrationCause.TYPE_MISMATCH_REASSIGNED, claimed, copy), claimedOpt, null, copy.reason());
		}
		if (existing.status() == DeviceStatus.STOWED && existing.stowTicket().equals(report.ticket())) {
			// Its item was placed here (or was, before a crash took the registry back): the device, its owner included, moves.
			occupy(report.location(), claimed);
			DeviceRecord moved = put(existing.withStatus(DeviceStatus.ACTIVE, clock.getAsLong()).withLocation(report.location(), clock.getAsLong()));
			index(moved);
			events.accept(new DeviceLifecycleEvent.Relocated(moved, existing.location()));
			events.accept(new DeviceLifecycleEvent.Activated(moved));
			return new HostResolution(HostResolution.Outcome.RESTORED, moved, claimedOpt, existing, "placed with its stow ticket");
		}
		if (existing.location().equals(report.location())) {
			if (existing.status() == DeviceStatus.STOWED) {
				// The block is back where it was picked up (a crash lost the pickup): it is the device, its item's ticket is void.
				occupy(report.location(), claimed);
				DeviceRecord back = put(existing.withStatus(DeviceStatus.ACTIVE, clock.getAsLong()));
				index(back);
				events.accept(new DeviceLifecycleEvent.Activated(back));
				return new HostResolution(HostResolution.Outcome.ACTIVATED, back, claimedOpt);
			}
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
			// Identity moves; ownership does not (B1): the reclaimed record becomes OWNERSHIP_UNKNOWN.
			DeviceRecord moved = existing.withLocation(report.location(), clock.getAsLong())
					.withStatus(DeviceStatus.ACTIVE, clock.getAsLong())
					.withOwnership(OwnershipState.OWNERSHIP_UNKNOWN, null);
			byId.put(claimed, moved);
			index(moved);
			events.accept(new DeviceLifecycleEvent.Relocated(moved, previous));
			events.accept(new DeviceLifecycleEvent.Activated(moved));
			return new HostResolution(HostResolution.Outcome.RECLAIMED_ORPHAN, moved, claimedOpt, existing,
					"orphan reclaimed at another position: ownership does not follow the identity");
		}
		// Rule 1: the record lives elsewhere (loaded or not) – this host is a copy.
		OwnershipPolicy.Decision copy = OwnershipPolicy.Decision.unknown("copied identity held elsewhere: new id");
		return new HostResolution(HostResolution.Outcome.DUPLICATE_REASSIGNED,
				create(newId(), report, RegistrationCause.DUPLICATE_REASSIGNED, claimed, copy), claimedOpt, null, copy.reason());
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
	 * Stows a device whose block was picked up: it keeps its id, type and owner, and leaves the world until a
	 * host presents the ticket.
	 *
	 * @param id       the id the host holds
	 * @param location the host location
	 * @param ticket   the new ticket (never used before)
	 * @return {@code true} if a record at that location was stowed
	 */
	public boolean stow(DeviceId id, DeviceLocation location, UUID ticket) {
		DeviceRecord record = byId.get(id);
		if (record == null || !record.location().equals(location) || record.status() == DeviceStatus.ORPHANED
				|| record.status() == DeviceStatus.STOWED) {
			return false;
		}
		unindex(record);
		DeviceRecord stowed = record.stowed(ticket, clock.getAsLong());
		byId.put(id, stowed);
		events.accept(new DeviceLifecycleEvent.Deactivated(stowed));
		return true;
	}

	/**
	 * Gives a stowed or orphaned device a new ticket (an operator recovers a lost item). Earlier tickets are void.
	 *
	 * @param id     the id
	 * @param ticket the new ticket
	 * @return the stowed record, or empty if the device is neither stowed nor orphaned
	 */
	public Optional<DeviceRecord> reissue(DeviceId id, UUID ticket) {
		DeviceRecord record = byId.get(id);
		if (record == null || record.status() != DeviceStatus.STOWED && record.status() != DeviceStatus.ORPHANED) {
			return Optional.empty();
		}
		unindex(record);
		DeviceRecord stowed = record.stowed(ticket, clock.getAsLong());
		byId.put(id, stowed);
		events.accept(new DeviceLifecycleEvent.Deactivated(stowed));
		return Optional.of(stowed);
	}

	/**
	 * Creates a device that is carried from the start (its item was never placed).
	 *
	 * @param typeId   its type
	 * @param location where it is created, for the record only
	 * @param owner    its owner, or {@code null} for none
	 * @param ticket   the ticket of its item
	 * @return the stowed record
	 */
	public DeviceRecord createStowed(dev.nextech.api.id.NamespacedId typeId, DeviceLocation location, UUID owner, UUID ticket) {
		long now = clock.getAsLong();
		DeviceRecord record = new DeviceRecord(newId(), typeId, location, owner, owner == null ? OwnershipState.KNOWN_UNOWNED : OwnershipState.KNOWN_OWNER,
				DeviceStatus.STOWED, null, now, now, ticket);
		byId.put(record.id(), record);
		events.accept(new DeviceLifecycleEvent.Deactivated(record));
		return record;
	}

	/**
	 * Whether a ticket places a device now.
	 *
	 * @param id     the device
	 * @param typeId the type of the host to be placed
	 * @param ticket the ticket
	 * @return whether it is stowed with exactly this ticket
	 */
	public boolean redeemable(DeviceId id, dev.nextech.api.id.NamespacedId typeId, UUID ticket) {
		DeviceRecord record = byId.get(id);
		return record != null && record.status() == DeviceStatus.STOWED && record.typeId().equals(typeId) && record.stowTicket().equals(ticket);
	}

	/**
	 * Deletes a stowed device.
	 *
	 * @param id the id
	 * @return {@code true} if it was stowed
	 */
	public boolean discardStowed(DeviceId id) {
		DeviceRecord record = byId.get(id);
		if (record == null || record.status() != DeviceStatus.STOWED) {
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
		if (record == null || record.status() == DeviceStatus.ORPHANED || record.status() == DeviceStatus.STOWED) {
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
		if (record == null || record.status() == DeviceStatus.STOWED) {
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

	/**
	 * Changes a record's ownership (an ownership conflict made it unknown, an operator resolved it,
	 * or missing ownership was recovered from agreeing evidence). Posts no lifecycle event; the
	 * caller persists the matching ownership evidence.
	 *
	 * @param id    the device
	 * @param state the new state
	 * @param owner the owner, non-null exactly for {@link OwnershipState#KNOWN_OWNER}
	 * @return the updated record, or empty if the id is unknown
	 */
	public Optional<DeviceRecord> setOwnership(DeviceId id, OwnershipState state, UUID owner) {
		DeviceRecord record = byId.get(id);
		if (record == null) {
			return Optional.empty();
		}
		DeviceRecord updated = record.withOwnership(state, owner);
		byId.put(id, updated);
		return Optional.of(updated);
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
			if (occupies(loaded) && byLocation.containsKey(loaded.location())) {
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

	private DeviceRecord create(DeviceId id, HostReport report, RegistrationCause cause, DeviceId claimed,
								OwnershipPolicy.Decision ownership) {
		long now = clock.getAsLong();
		occupy(report.location(), id);
		DeviceRecord record = new DeviceRecord(id, report.typeId(), report.location(), ownership.owner(), ownership.state(),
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

	private static boolean occupies(DeviceRecord record) {
		return record.status() != DeviceStatus.ORPHANED && record.status() != DeviceStatus.STOWED;
	}

	private DeviceRecord put(DeviceRecord record) {
		byId.put(record.id(), record);
		if (occupies(record)) {
			byLocation.put(record.location(), record.id());
		}
		return record;
	}

	private void index(DeviceRecord record) {
		if (record.status() == DeviceStatus.STOWED) {
			return; // nowhere in the world
		}
		if (occupies(record)) {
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
