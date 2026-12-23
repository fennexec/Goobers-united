package dev.nextech.mod.device.state;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.data.MigrationChain;
import dev.nextech.core.data.MigrationException;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.persist.DataFiles;
import dev.nextech.mod.persist.Quarantine;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * World-level store of individual device state and configuration, keyed by {@link DeviceId}
 * ({@code data/nextech_device_state.dat}, global). Kept separate from the identity registry
 * and out of block-entity NBT.
 *
 * <p>Entries are kept raw until first accessed with their {@link DeviceStateSpec}. Entries
 * that cannot be decoded, or whose type has no spec, stay raw and are written back unchanged.
 */
public final class DeviceStateSavedData extends SavedData {
	/** Data name. */
	public static final String NAME = "nextech_device_state";
	/** Store schema version (2: ownership sections {@code provenance}, {@code removed}, {@code ownership_conflicts}). */
	public static final int SCHEMA_VERSION = 2;

	/** The saved data type. */
	public static final SavedDataType<DeviceStateSavedData> TYPE = new SavedDataType<>(NAME,
			context -> recoverOrEmpty(context.levelOrThrow().getServer()),
			context -> CompoundTag.CODEC.xmap(DeviceStateSavedData::parse, DeviceStateSavedData::write),
			DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

	private final Map<DeviceId, Entry> entries;
	private final Quarantine quarantine;
	private final OwnershipStore ownership;
	private final BatteryClaims claims;

	private DeviceStateSavedData(Map<DeviceId, Entry> entries, Quarantine quarantine) {
		this(entries, quarantine, new Quarantine(NAME + " claims", new ListTag()));
	}

	private DeviceStateSavedData(Map<DeviceId, Entry> entries, Quarantine quarantine, Quarantine claimsQuarantine) {
		this.entries = entries;
		this.quarantine = quarantine;
		this.ownership = new OwnershipStore(quarantine, this::setDirty);
		this.claims = new BatteryClaims(claimsQuarantine, this::setDirty);
	}

	/**
	 * Returns the charged-battery claims kept in this file (docs/BATTERY_BANKS.md §3.2).
	 *
	 * @return the claims
	 */
	public BatteryClaims claims() {
		return claims;
	}

	/**
	 * Returns the ownership provenance kept in this file (docs/BATTERY_BANKS.md §8).
	 *
	 * @return the store
	 */
	public OwnershipStore ownership() {
		return ownership;
	}

	/** One stored state: raw form plus a decoded cache. */
	private static final class Entry {
		final NamespacedId type;
		int version;
		Tag raw;
		Object decoded;

		Entry(NamespacedId type, int version, Tag raw) {
			this.type = type;
			this.version = version;
			this.raw = raw;
		}
	}

	private static DeviceStateSavedData recoverOrEmpty(MinecraftServer server) {
		if (DataFiles.exists(server, NAME)) {
			DataFiles.preserveUnreadable(server, NAME);
			return DataFiles.readKnownGood(server, NAME).map(tag -> {
				NexTechLog.DATA.warn("Recovered {} from its last-known-good copy", NAME);
				DeviceStateSavedData data = parse(tag);
				data.setDirty();
				return data;
			}).orElseGet(() -> {
				NexTechLog.DATA.error("No readable copy of {}; device state starts empty (devices use defaults)", NAME);
				return new DeviceStateSavedData(new HashMap<>(), new Quarantine(NAME, new ListTag()));
			});
		}
		return new DeviceStateSavedData(new HashMap<>(), new Quarantine(NAME, new ListTag()));
	}

	/**
	 * Parses the {@code data} compound. Never throws; invalid entries are quarantined.
	 *
	 * @param raw the compound
	 * @return the parsed store
	 */
	public static DeviceStateSavedData parse(CompoundTag raw) {
		Quarantine quarantine = new Quarantine(NAME, raw.getListOrEmpty("quarantine"));
		int version = raw.getIntOr("schema_version", SCHEMA_VERSION);
		if (version > SCHEMA_VERSION) {
			NexTechLog.DATA.error("{} has store schema {} (this build: {}); loading best-effort", NAME, version, SCHEMA_VERSION);
		} else if (version < SCHEMA_VERSION) {
			NexTechLog.DATA.info("{} has store schema {}; ownership sections start empty and are filled from the registry", NAME, version);
		}
		Map<DeviceId, Entry> entries = new HashMap<>();
		for (Tag element : raw.getListOrEmpty("states")) {
			try {
				CompoundTag tag = element.asCompound().orElseThrow(() -> new IllegalArgumentException("not a compound"));
				DeviceId id = new DeviceId(UUID.fromString(tag.getString("id").orElseThrow(() -> new IllegalArgumentException("missing id"))));
				NamespacedId type = NamespacedId.parse(tag.getString("type").orElseThrow(() -> new IllegalArgumentException("missing type")));
				int entryVersion = tag.getInt("version").orElseThrow(() -> new IllegalArgumentException("missing version"));
				Tag data = tag.get("data");
				if (data == null) {
					throw new IllegalArgumentException("missing data");
				}
				if (entries.putIfAbsent(id, new Entry(type, entryVersion, data.copy())) != null) {
					quarantine.add("duplicate state entry for " + id, tag);
				}
			} catch (RuntimeException e) {
				quarantine.add("invalid state entry: " + e.getMessage(), element);
			}
		}
		DeviceStateSavedData data = new DeviceStateSavedData(entries, quarantine,
				new Quarantine(NAME + " claims", raw.getListOrEmpty("claims_quarantine")));
		data.ownership.read(raw);
		data.claims.read(raw);
		return data;
	}

	/**
	 * Serializes the store.
	 *
	 * @return the {@code data} compound
	 */
	public CompoundTag write() {
		CompoundTag tag = new CompoundTag();
		tag.putInt("schema_version", SCHEMA_VERSION);
		ListTag states = new ListTag();
		List<Map.Entry<DeviceId, Entry>> sorted = new ArrayList<>(entries.entrySet());
		sorted.sort(Map.Entry.comparingByKey(Comparator.naturalOrder()));
		for (Map.Entry<DeviceId, Entry> e : sorted) {
			CompoundTag entry = new CompoundTag();
			entry.putString("id", e.getKey().toString());
			entry.putString("type", e.getValue().type.toString());
			entry.putInt("version", e.getValue().version);
			entry.put("data", e.getValue().raw.copy());
			states.add(entry);
		}
		tag.put("states", states);
		ownership.write(tag);
		claims.write(tag);
		tag.put("quarantine", quarantine.toTag());
		return tag;
	}

	/**
	 * Returns a device's state, decoding and migrating it on first access.
	 *
	 * @param id   the device
	 * @param spec the state spec of the device's type
	 * @param <S>  the state type
	 * @return the stored state, or the spec's default if none is stored or it cannot be decoded
	 */
	public <S> S get(DeviceId id, DeviceStateSpec<S> spec) {
		Entry entry = entries.get(id);
		if (entry == null) {
			return spec.defaults().get();
		}
		if (!entry.type.equals(spec.deviceType())) {
			NexTechLog.DATA.warn("State of {} has type {} but {} was requested; using defaults without touching the stored entry",
					id, entry.type, spec.deviceType());
			return spec.defaults().get();
		}
		if (entry.decoded != null) {
			return cast(entry.decoded);
		}
		try {
			MigrationChain.Result<Tag> migrated = spec.migrations().migrate(entry.raw.copy(), entry.version);
			DataResult<S> result = spec.codec().parse(NbtOps.INSTANCE, migrated.data());
			S value = result.getOrThrow(message -> new IllegalArgumentException("decode failed: " + message));
			if (migrated.migrated()) {
				entry.raw = migrated.data();
				entry.version = spec.version();
				setDirty();
			}
			entry.decoded = value;
			return value;
		} catch (MigrationException | RuntimeException e) {
			// Keep the raw entry untouched (it will be written back) and use defaults for now.
			NexTechLog.DATA.error("Could not decode state of device {} ({}); using defaults, stored data kept", id, e.getMessage());
			return spec.defaults().get();
		}
	}

	/**
	 * Stores a device's state. If an undecodable entry exists for the device it is quarantined first.
	 *
	 * @param id    the device
	 * @param spec  the state spec
	 * @param value the new state
	 * @param <S>   the state type
	 */
	public <S> void put(DeviceId id, DeviceStateSpec<S> spec, S value) {
		Entry existing = entries.get(id);
		if (existing != null && existing.decoded == null && existing.type.equals(spec.deviceType())) {
			get(id, spec); // decodes (and caches) the entry if it is valid
		}
		if (existing != null && existing.decoded == null) {
			quarantine.add("overwritten undecodable state of " + id + " (type " + existing.type + ", v" + existing.version + ")", existing.raw);
		}
		Tag encoded = spec.codec().encodeStart(NbtOps.INSTANCE, value)
				.getOrThrow(message -> new IllegalStateException("Cannot encode state of " + id + ": " + message));
		Entry entry = new Entry(spec.deviceType(), spec.version(), encoded);
		entry.decoded = value;
		entries.put(id, entry);
		setDirty();
	}

	/**
	 * Whether anything was ever stored for a device.
	 *
	 * @param id the device
	 * @return whether it has a stored state
	 */
	public boolean has(DeviceId id) {
		return entries.containsKey(id);
	}

	/**
	 * Deletes a device's state (the device was removed).
	 *
	 * @param id the device
	 */
	public void remove(DeviceId id) {
		claims.forgetReclaim(id);
		if (entries.remove(id) != null) {
			setDirty();
		}
	}

	/**
	 * The devices of a type that have a stored state, whether or not they are loaded or registered
	 * (operator listings).
	 *
	 * @param type the device type
	 * @return their ids, ordered
	 */
	public List<DeviceId> idsOfType(NamespacedId type) {
		return entries.entrySet().stream().filter(e -> e.getValue().type.equals(type)).map(Map.Entry::getKey).sorted().toList();
	}

	/**
	 * Returns the number of stored entries.
	 *
	 * @return the count
	 */
	public int size() {
		return entries.size();
	}

	/**
	 * Returns the number of quarantined entries.
	 *
	 * @return the count
	 */
	public int quarantineSize() {
		return quarantine.size();
	}

	@SuppressWarnings("unchecked")
	private static <S> S cast(Object value) {
		return (S) value;
	}
}
