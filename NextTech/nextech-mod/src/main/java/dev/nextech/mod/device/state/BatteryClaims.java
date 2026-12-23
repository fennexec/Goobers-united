package dev.nextech.mod.device.state;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.mod.persist.Quarantine;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Charged-battery claims (docs/BATTERY_BANKS.md §3.2), kept in the device state file F next to the
 * device states, so that taking a cell's energy into a claim and redeeming it into another cell are
 * each one change of one file. An {@link State#ISSUED} claim holds the energy; a
 * {@link State#REDEEMED} claim is a tombstone (its values are kept for the audit trail and count as
 * zero). Tombstones are kept indefinitely. Malformed entries go to {@code claims_quarantine} with
 * their raw tag; they are never dropped. Not thread-safe; server thread.
 */
public final class BatteryClaims {
	/** Schema of the {@code claims} section: 2 adds {@code reclaimed} (absent in older data: none). */
	public static final int SCHEMA_VERSION = 2;

	/** A claim's state. */
	public enum State {
		/** Holds the energy; can be redeemed once. */
		ISSUED,
		/** Redeemed: a tombstone naming the destination. */
		REDEEMED
	}

	/**
	 * One claim.
	 *
	 * @param id               the claim id (the item carries only this)
	 * @param state            ISSUED or REDEEMED
	 * @param stored           FE taken from the source
	 * @param remainder        charge remainder taken from the source (micro-FE)
	 * @param mode             the source's mode
	 * @param type             the device type
	 * @param source           the source device
	 * @param sourceLocation   where it was
	 * @param sourceOwner      its owner, or null (informational)
	 * @param issuedAt         overworld game time
	 * @param redeemedBy       the destination device, or null
	 * @param redeemedLocation where the destination was, or null
	 * @param redeemedAt       overworld game time, or null
	 */
	public record Claim(UUID id, State state, long stored, long remainder, StorageMode mode, NamespacedId type, DeviceId source,
						DeviceLocation sourceLocation, UUID sourceOwner, long issuedAt, DeviceId redeemedBy, DeviceLocation redeemedLocation,
						Long redeemedAt) {
		/**
		 * Validates.
		 *
		 * @throws IllegalArgumentException if values are inconsistent
		 */
		public Claim {
			Objects.requireNonNull(id, "id");
			Objects.requireNonNull(state, "state");
			Objects.requireNonNull(mode, "mode");
			Objects.requireNonNull(type, "type");
			Objects.requireNonNull(source, "source");
			Objects.requireNonNull(sourceLocation, "sourceLocation");
			if (stored < 0 || remainder < 0 || remainder >= dev.nextech.api.energy.EnergyUnits.PPM) {
				throw new IllegalArgumentException("stored or remainder out of range");
			}
			if ((state == State.REDEEMED) != (redeemedBy != null && redeemedLocation != null && redeemedAt != null)) {
				throw new IllegalArgumentException("redemption fields must be set exactly for REDEEMED");
			}
		}

		CompoundTag encode() {
			CompoundTag t = new CompoundTag();
			t.putString("id", id.toString());
			t.putString("state", state.name());
			t.putLong("stored", stored);
			t.putLong("remainder", remainder);
			t.putString("mode", mode.name());
			t.putString("type", type.toString());
			t.putString("source", source.toString());
			putLocation(t, "source_", sourceLocation);
			if (sourceOwner != null) {
				t.putString("source_owner", sourceOwner.toString());
			}
			t.putLong("issued_at", issuedAt);
			if (redeemedBy != null) {
				t.putString("redeemed_by", redeemedBy.toString());
				putLocation(t, "redeemed_", redeemedLocation);
				t.putLong("redeemed_at", redeemedAt);
			}
			return t;
		}

		static Claim decode(CompoundTag t) {
			UUID id = UUID.fromString(str(t, "id"));
			State state = State.valueOf(str(t, "state"));
			long stored = t.getLong("stored").orElseThrow(() -> bad("stored"));
			long remainder = t.getLongOr("remainder", 0L);
			StorageMode mode = StorageMode.valueOf(str(t, "mode"));
			NamespacedId type = NamespacedId.parse(str(t, "type"));
			DeviceId source = DeviceId.parse(str(t, "source"));
			DeviceLocation sourceLocation = location(t, "source_");
			UUID owner = t.contains("source_owner") ? UUID.fromString(str(t, "source_owner")) : null;
			long issuedAt = t.getLong("issued_at").orElseThrow(() -> bad("issued_at"));
			DeviceId by = t.contains("redeemed_by") ? DeviceId.parse(str(t, "redeemed_by")) : null;
			DeviceLocation at = by != null ? location(t, "redeemed_") : null;
			Long when = by != null ? t.getLong("redeemed_at").orElseThrow(() -> bad("redeemed_at")) : null;
			return new Claim(id, state, stored, remainder, mode, type, source, sourceLocation, owner, issuedAt, by, at, when);
		}
	}

	private final Map<UUID, Claim> claims = new HashMap<>();
	/** {@code reclaimedInto} markers (§10.3): a device whose stranded energy an operator moved into a claim. */
	private final Map<DeviceId, UUID> reclaimed = new HashMap<>();
	private final Quarantine quarantine;
	private final Runnable dirty;

	BatteryClaims(Quarantine quarantine, Runnable dirty) {
		this.quarantine = quarantine;
		this.dirty = dirty;
	}

	/**
	 * @param id a claim id
	 * @return the claim
	 */
	public Optional<Claim> get(UUID id) {
		return Optional.ofNullable(claims.get(id));
	}

	/** @return every claim */
	public Collection<Claim> all() {
		return Collections.unmodifiableCollection(claims.values());
	}

	/**
	 * Records a new ISSUED claim.
	 *
	 * @param claim the claim (state ISSUED, id not used before)
	 * @throws IllegalStateException if the id exists already
	 */
	public void issue(Claim claim) {
		if (claim.state() != State.ISSUED || claims.containsKey(claim.id())) {
			throw new IllegalStateException("cannot issue claim " + claim.id());
		}
		claims.put(claim.id(), claim);
		dirty.run();
	}

	/**
	 * Marks an ISSUED claim redeemed (the energy is now in the destination's state).
	 *
	 * @param id       the claim
	 * @param by       the destination device
	 * @param location its position
	 * @param at       overworld game time
	 * @return the tombstone
	 * @throws IllegalStateException if the claim is not ISSUED
	 */
	public Claim redeem(UUID id, DeviceId by, DeviceLocation location, long at) {
		Claim c = claims.get(id);
		if (c == null || c.state() != State.ISSUED) {
			throw new IllegalStateException("claim " + id + " is not ISSUED");
		}
		Claim done = new Claim(c.id(), State.REDEEMED, c.stored(), c.remainder(), c.mode(), c.type(), c.source(), c.sourceLocation(),
				c.sourceOwner(), c.issuedAt(), by, location, at);
		claims.put(id, done);
		dirty.run();
		return done;
	}

	/**
	 * Deletes a claim (operator purge). Deleting an ISSUED claim destroys its energy; the caller logs it.
	 *
	 * @param id the claim
	 * @return the deleted claim
	 */
	public Optional<Claim> purge(UUID id) {
		Claim c = claims.remove(id);
		if (c != null) {
			dirty.run();
		}
		return Optional.ofNullable(c);
	}

	/**
	 * Creates an ISSUED claim from a quarantined entry with values an operator read from its raw data
	 * (§3.3, an operator assertion). The entry stays in the quarantine, marked with the claim it became,
	 * and cannot be restored twice. The claim keeps the entry's id if it has a usable one, so items
	 * that carry it can redeem it; otherwise it gets a new id.
	 *
	 * @param index  the quarantine entry, from 0
	 * @param stored FE
	 * @param mode   mode
	 * @param source fallback provenance when the raw entry has none
	 * @param now    overworld game time
	 * @return the new claim
	 * @throws IllegalArgumentException if there is no such entry, it was restored before, or the values are invalid
	 */
	public Claim restore(int index, long stored, StorageMode mode, DeviceLocation source, long now) {
		if (index < 0 || index >= quarantine.size()) {
			throw new IllegalArgumentException("no quarantined claim #" + (index + 1));
		}
		CompoundTag entry = quarantine.entry(index);
		if (entry.contains("restored_as")) {
			throw new IllegalArgumentException("quarantined claim #" + (index + 1) + " was restored as " + entry.getStringOr("restored_as", "?"));
		}
		CompoundTag raw = entry.getCompoundOrEmpty("data");
		UUID id;
		try {
			id = UUID.fromString(raw.getStringOr("id", ""));
		} catch (IllegalArgumentException e) {
			id = UUID.randomUUID();
		}
		if (claims.containsKey(id)) {
			id = UUID.randomUUID();
		}
		DeviceId sourceId;
		try {
			sourceId = DeviceId.parse(raw.getStringOr("source", ""));
		} catch (IllegalArgumentException e) {
			sourceId = new DeviceId(new UUID(0, 0));
		}
		Claim claim = new Claim(id, State.ISSUED, stored, 0, mode, NamespacedId.of("nextech", "battery"), sourceId,
				source, null, now, null, null, null);
		claims.put(id, claim);
		quarantine.annotate(index, "restored_as", id.toString());
		dirty.run();
		return claim;
	}

	/**
	 * Returns a quarantined entry.
	 *
	 * @param index the entry, from 0
	 * @return {@code {reason, time, data}}, plus {@code restored_as} once restored
	 */
	public CompoundTag quarantined(int index) {
		return quarantine.entry(index);
	}

	/**
	 * Issues a claim for a device's stranded energy and marks the device (§10.3). The caller empties the
	 * device's stored state in the same step.
	 *
	 * @param claim the ISSUED claim, its source the device
	 * @throws IllegalStateException if the claim cannot be issued or the device is marked already
	 */
	public void issueReclaim(Claim claim) {
		if (reclaimed.containsKey(claim.source())) {
			throw new IllegalStateException(claim.source() + " was reclaimed into " + reclaimed.get(claim.source()));
		}
		issue(claim);
		reclaimed.put(claim.source(), claim.id());
	}

	/**
	 * @param device a device
	 * @return the claim an operator moved its energy into, if its marker stands
	 */
	public Optional<UUID> reclaimedInto(DeviceId device) {
		return Optional.ofNullable(reclaimed.get(device));
	}

	/**
	 * Drops a device's marker: it holds energy of its own again, or its state is gone.
	 *
	 * @param device the device
	 */
	public void forgetReclaim(DeviceId device) {
		if (reclaimed.remove(device) != null) {
			dirty.run();
		}
	}

	/** @return the number of entries in the claims quarantine */
	public int quarantineSize() {
		return quarantine.size();
	}

	void write(CompoundTag into) {
		into.putInt("claims_schema", SCHEMA_VERSION);
		ListTag list = new ListTag();
		claims.values().stream().sorted(Comparator.comparing(Claim::id)).forEach(c -> list.add(c.encode()));
		into.put("claims", list);
		ListTag marks = new ListTag();
		reclaimed.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
			CompoundTag t = new CompoundTag();
			t.putString("device", e.getKey().toString());
			t.putString("claim", e.getValue().toString());
			marks.add(t);
		});
		into.put("reclaimed", marks);
		into.put("claims_quarantine", quarantine.toTag());
	}

	void read(CompoundTag raw) {
		for (Tag t : raw.getListOrEmpty("claims")) {
			try {
				CompoundTag c = t.asCompound().orElseThrow(() -> bad("claim"));
				Claim claim = Claim.decode(c);
				if (claims.putIfAbsent(claim.id(), claim) != null) {
					quarantine.add("duplicate battery claim " + claim.id(), c);
				}
			} catch (RuntimeException e) {
				quarantine.add("invalid battery claim: " + e.getMessage(), t);
			}
		}
		for (Tag t : raw.getListOrEmpty("reclaimed")) {
			try {
				CompoundTag c = t.asCompound().orElseThrow(() -> bad("reclaimed"));
				reclaimed.put(DeviceId.parse(str(c, "device")), UUID.fromString(str(c, "claim")));
			} catch (RuntimeException e) {
				quarantine.add("invalid reclaim marker: " + e.getMessage(), t);
			}
		}
	}

	private static void putLocation(CompoundTag t, String prefix, DeviceLocation l) {
		t.putString(prefix + "dim", l.dimension().toString());
		t.putInt(prefix + "x", l.x());
		t.putInt(prefix + "y", l.y());
		t.putInt(prefix + "z", l.z());
	}

	private static DeviceLocation location(CompoundTag t, String prefix) {
		return new DeviceLocation(NamespacedId.parse(str(t, prefix + "dim")), t.getInt(prefix + "x").orElseThrow(() -> bad(prefix + "x")),
				t.getInt(prefix + "y").orElseThrow(() -> bad(prefix + "y")), t.getInt(prefix + "z").orElseThrow(() -> bad(prefix + "z")));
	}

	private static String str(CompoundTag t, String key) {
		return t.getString(key).orElseThrow(() -> bad(key));
	}

	private static IllegalArgumentException bad(String key) {
		return new IllegalArgumentException("missing or invalid '" + key + "'");
	}
}
