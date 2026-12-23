package dev.nextech.mod.device.persist;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.device.OrphanReason;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.core.device.OwnershipState;
import net.minecraft.nbt.CompoundTag;

import java.util.Set;
import java.util.UUID;

/**
 * NBT form of a {@link DeviceRecord} (schema version 2: {@code owner_state}, docs/BATTERY_BANKS.md
 * §8.3). Strict on read: any invalid field rejects the whole entry so it can be quarantined. Keys
 * this version does not know are returned separately so they can be written back unchanged; the
 * ownership fallback fields ({@code prior_owner_state}, {@code prior_owner}, {@code evidence_status},
 * §8.7) are such keys and are never read as ownership.
 *
 * <p>An entry without {@code owner_state} (schema 1) is {@code KNOWN_OWNER} with an owner and
 * {@code OWNERSHIP_UNKNOWN} without one, never unowned (§8.9).
 */
public final class DeviceRecordNbt {
	static final String ID = "id";
	static final String TYPE = "type";
	static final String DIM = "dim";
	static final String X = "x";
	static final String Y = "y";
	static final String Z = "z";
	static final String OWNER = "owner";
	static final String OWNER_STATE = "owner_state";
	static final String STATUS = "status";
	static final String ORPHAN_REASON = "orphan_reason";
	static final String CREATED = "created";
	static final String LAST_SEEN = "last_seen";
	static final String STOW_TICKET = "stow_ticket";
	private static final Set<String> KNOWN = Set.of(ID, TYPE, DIM, X, Y, Z, OWNER, OWNER_STATE, STATUS, ORPHAN_REASON,
			CREATED, LAST_SEEN, STOW_TICKET);

	private DeviceRecordNbt() {
	}

	/**
	 * A decoded entry.
	 *
	 * @param record the record
	 * @param extra  unknown keys (possibly empty), to be preserved
	 */
	public record Decoded(DeviceRecord record, CompoundTag extra) {
	}

	/**
	 * Decodes an entry.
	 *
	 * @param tag the entry
	 * @return the record and unknown keys
	 * @throws IllegalArgumentException with a human-readable reason if the entry is invalid
	 */
	public static Decoded decode(CompoundTag tag) {
		DeviceId id = new DeviceId(uuid(tag, ID));
		NamespacedId type = NamespacedId.parse(string(tag, TYPE));
		NamespacedId dim = NamespacedId.parse(string(tag, DIM));
		DeviceLocation location = new DeviceLocation(dim, integer(tag, X), integer(tag, Y), integer(tag, Z));
		UUID owner = tag.contains(OWNER) ? uuid(tag, OWNER) : null;
		DeviceStatus status = enumValue(DeviceStatus.class, string(tag, STATUS));
		OrphanReason reason = tag.contains(ORPHAN_REASON) ? enumValue(OrphanReason.class, string(tag, ORPHAN_REASON)) : null;
		long created = tag.getLong(CREATED).orElseThrow(() -> new IllegalArgumentException("missing or invalid '" + CREATED + "'"));
		long lastSeen = tag.getLongOr(LAST_SEEN, created);
		UUID ticket = tag.contains(STOW_TICKET) ? uuid(tag, STOW_TICKET) : null;
		DeviceRecord record = tag.contains(OWNER_STATE)
				? new DeviceRecord(id, type, location, owner, enumValue(OwnershipState.class, string(tag, OWNER_STATE)), status, reason, created, lastSeen, ticket)
				: new DeviceRecord(id, type, location, owner, status, reason, created, lastSeen);

		CompoundTag extra = new CompoundTag();
		for (String key : tag.keySet()) {
			if (!KNOWN.contains(key)) {
				extra.put(key, tag.get(key).copy());
			}
		}
		return new Decoded(record, extra);
	}

	/**
	 * Encodes a record, merging previously preserved unknown keys.
	 *
	 * @param record the record
	 * @param extra  unknown keys to write back, or {@code null}
	 * @return the entry
	 */
	public static CompoundTag encode(DeviceRecord record, CompoundTag extra) {
		CompoundTag tag = extra == null ? new CompoundTag() : extra.copy();
		tag.putString(ID, record.id().toString());
		tag.putString(TYPE, record.typeId().toString());
		tag.putString(DIM, record.location().dimension().toString());
		tag.putInt(X, record.location().x());
		tag.putInt(Y, record.location().y());
		tag.putInt(Z, record.location().z());
		record.owner().ifPresent(owner -> tag.putString(OWNER, owner.toString()));
		tag.putString(OWNER_STATE, record.ownership().name());
		tag.putString(STATUS, record.status().name());
		record.orphanReason().ifPresent(reason -> tag.putString(ORPHAN_REASON, reason.name()));
		tag.putLong(CREATED, record.createdAt());
		tag.putLong(LAST_SEEN, record.lastSeenAt());
		if (record.stowTicket() != null) {
			tag.putString(STOW_TICKET, record.stowTicket().toString());
		}
		return tag;
	}

	private static String string(CompoundTag tag, String key) {
		return tag.getString(key).orElseThrow(() -> new IllegalArgumentException("missing or invalid '" + key + "'"));
	}

	private static int integer(CompoundTag tag, String key) {
		return tag.getInt(key).orElseThrow(() -> new IllegalArgumentException("missing or invalid '" + key + "'"));
	}

	private static UUID uuid(CompoundTag tag, String key) {
		String text = string(tag, key);
		try {
			return UUID.fromString(text);
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException("'" + key + "' is not a UUID: " + text, e);
		}
	}

	private static <E extends Enum<E>> E enumValue(Class<E> type, String text) {
		try {
			return Enum.valueOf(type, text);
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException("unknown " + type.getSimpleName() + " '" + text + "'", e);
		}
	}
}
