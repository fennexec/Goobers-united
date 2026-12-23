package dev.nextech.mod.device.persist;

import com.mojang.serialization.Codec;
import dev.nextech.api.device.DeviceId;
import dev.nextech.core.data.Migration;
import dev.nextech.core.data.MigrationChain;
import dev.nextech.core.data.MigrationException;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.core.device.DeviceRegistry;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.persist.DataFiles;
import dev.nextech.mod.persist.Quarantine;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * Persists the world-level {@link DeviceRegistry} in {@code data/nextech_devices.dat} of the
 * overworld (global for all dimensions). See {@code docs/DATA_SYSTEM.md}.
 *
 * <p>The vanilla codec is a pass-through for any compound, so vanilla never discards the file.
 * All validation happens here, and invalid entries are quarantined instead of dropped.
 */
public final class DeviceRegistrySavedData extends SavedData {
	/** Data name and file name (without {@code .dat}). */
	public static final String NAME = "nextech_devices";
	/** Schema version written by this build (2: ownership state, docs/BATTERY_BANKS.md §8.3). */
	public static final int SCHEMA_VERSION = 2;
	/**
	 * Migration steps. 1 → 2 changes nothing in the file: entries without {@code owner_state} are
	 * read as {@code KNOWN_OWNER} (owner present) or {@code OWNERSHIP_UNKNOWN} (§8.9) and written
	 * with it at the next save.
	 */
	static final MigrationChain<CompoundTag> MIGRATIONS = MigrationChain.<CompoundTag>builder(NAME, SCHEMA_VERSION)
			.add(new Migration<>(1, "ownership state (BATTERY_BANKS §8.9): derived when read", tag -> tag)).build();

	/** The saved data type. The constructor branch also handles files vanilla could not decode. */
	public static final SavedDataType<DeviceRegistrySavedData> TYPE = new SavedDataType<>(NAME,
			context -> recoverOrEmpty(context.levelOrThrow().getServer()),
			context -> codec(context.levelOrThrow().getServer()),
			// DSL.remainder type: no vanilla data fixer ever rewrites it, but a non-null value is required.
			DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

	private final List<DeviceRecord> loaded;
	private final Map<DeviceId, CompoundTag> extras;
	private final Quarantine quarantine;
	private Supplier<List<DeviceRecord>> source;

	private DeviceRegistrySavedData(List<DeviceRecord> loaded, Map<DeviceId, CompoundTag> extras, Quarantine quarantine) {
		this.loaded = loaded;
		this.extras = extras;
		this.quarantine = quarantine;
	}

	private static DeviceRegistrySavedData empty() {
		return new DeviceRegistrySavedData(new ArrayList<>(), new HashMap<>(), new Quarantine(NAME, new ListTag()));
	}

	private static Codec<DeviceRegistrySavedData> codec(MinecraftServer server) {
		return CompoundTag.CODEC.xmap(tag -> parse(tag, backups(server)), DeviceRegistrySavedData::write);
	}

	/**
	 * Called by vanilla when no instance could be loaded. If a file exists, vanilla failed to read
	 * it: preserve it and try the last-known-good copy before starting empty.
	 */
	private static DeviceRegistrySavedData recoverOrEmpty(MinecraftServer server) {
		if (!DataFiles.exists(server, NAME)) {
			return empty();
		}
		DataFiles.preserveUnreadable(server, NAME);
		return DataFiles.readKnownGood(server, NAME)
				.map(tag -> {
					NexTechLog.DATA.warn("Recovered {} from its last-known-good copy", NAME);
					DeviceRegistrySavedData data = parse(tag, backups(server));
					data.setDirty();
					return data;
				})
				.orElseGet(() -> {
					NexTechLog.DATA.error("No readable copy of {} exists; starting with an empty device registry. "
							+ "Devices will be re-registered (REPAIRED) as their chunks load.", NAME);
					return empty();
				});
	}

	private static BiConsumer<String, CompoundTag> backups(MinecraftServer server) {
		return (reason, tag) -> DataFiles.backupTag(server, NAME, reason, tag);
	}

	/**
	 * Parses the {@code data} compound. Never throws; invalid content is quarantined.
	 *
	 * @param raw    the compound
	 * @param backup receives {@code (reason, originalTag)} whenever the original must be backed up
	 *               (before migration, or when written by a newer schema)
	 * @return the parsed data
	 */
	public static DeviceRegistrySavedData parse(CompoundTag raw, BiConsumer<String, CompoundTag> backup) {
		Quarantine quarantine = new Quarantine(NAME, raw.getListOrEmpty("quarantine"));
		int version = raw.getIntOr("schema_version", -1);
		CompoundTag data = raw;
		if (version < 0) {
			NexTechLog.DATA.warn("{} has no schema_version; assuming {}", NAME, SCHEMA_VERSION);
			version = SCHEMA_VERSION;
		}
		if (version > SCHEMA_VERSION) {
			NexTechLog.DATA.error("{} was written by a newer NexTech (schema {} > {}). Loading best-effort; unknown fields are kept.",
					NAME, version, SCHEMA_VERSION);
			backup.accept("future-v" + version, raw);
		} else if (version < SCHEMA_VERSION) {
			backup.accept("pre-migration-v" + version, raw);
			try {
				MigrationChain.Result<CompoundTag> result = MIGRATIONS.migrate(raw.copy(), version);
				data = result.data();
				NexTechLog.DATA.info("Migrated {} from schema {} to {} ({} steps)", NAME, version, SCHEMA_VERSION, result.applied().size());
			} catch (MigrationException e) {
				NexTechLog.DATA.error("Could not migrate {}; the whole file is quarantined and the registry starts empty", NAME, e);
				quarantine.add("migration failed: " + e.getMessage(), raw);
				DeviceRegistrySavedData failed = new DeviceRegistrySavedData(new ArrayList<>(), new HashMap<>(), quarantine);
				failed.setDirty();
				return failed;
			}
		}

		List<DeviceRecord> records = new ArrayList<>();
		Map<DeviceId, CompoundTag> extras = new HashMap<>();
		ListTag devices = data.getListOrEmpty("devices");
		for (Tag element : devices) {
			if (!(element instanceof CompoundTag entry)) {
				quarantine.add("device entry is not a compound", element);
				continue;
			}
			try {
				DeviceRecordNbt.Decoded decoded = DeviceRecordNbt.decode(entry);
				records.add(decoded.record());
				if (!decoded.extra().isEmpty()) {
					extras.put(decoded.record().id(), decoded.extra());
				}
			} catch (RuntimeException e) {
				quarantine.add("invalid device entry: " + e.getMessage(), entry);
			}
		}
		DeviceRegistrySavedData result = new DeviceRegistrySavedData(records, extras, quarantine);
		if (version != SCHEMA_VERSION) {
			result.setDirty();
		}
		NexTechLog.DATA.info("Loaded {} device records ({} quarantined entries on file)", records.size(), quarantine.size());
		return result;
	}

	/**
	 * Serializes the current state (the attached registry, or the loaded records before attaching).
	 *
	 * @return the {@code data} compound
	 */
	public CompoundTag write() {
		CompoundTag tag = new CompoundTag();
		tag.putInt("schema_version", SCHEMA_VERSION);
		ListTag devices = new ListTag();
		List<DeviceRecord> records = source != null ? source.get() : loaded;
		for (DeviceRecord record : records) {
			devices.add(DeviceRecordNbt.encode(record, extras.get(record.id())));
		}
		tag.put("devices", devices);
		tag.put("quarantine", quarantine.toTag());
		return tag;
	}

	/**
	 * Loads the persisted records into an empty registry and binds the registry as the source for
	 * future saves. Rejected records are quarantined.
	 *
	 * @param registry the empty registry
	 * @return the load report
	 */
	public DeviceRegistry.LoadReport attach(DeviceRegistry registry) {
		DeviceRegistry.LoadReport report = registry.restore(loaded);
		for (DeviceRegistry.LoadReport.Rejected rejected : report.rejected()) {
			quarantine.add(rejected.reason(), DeviceRecordNbt.encode(rejected.record(), extras.get(rejected.record().id())));
		}
		for (DeviceRecord conflicted : report.conflicted()) {
			NexTechLog.DATA.warn("Device {} at {} conflicts with another record at the same location; kept as ORPHANED",
					conflicted.id(), conflicted.location());
		}
		if (!report.rejected().isEmpty() || !report.conflicted().isEmpty()) {
			setDirty();
		}
		loaded.clear();
		source = registry::snapshot;
		return report;
	}

	/**
	 * Returns a copy of the preserved extra keys of a record (the ownership fallback fields live there).
	 *
	 * @param id the device
	 * @return a copy, empty if none
	 */
	public CompoundTag extra(DeviceId id) {
		CompoundTag extra = extras.get(id);
		return extra == null ? new CompoundTag() : extra.copy();
	}

	/**
	 * Replaces the preserved extra keys of a record and marks the file dirty.
	 *
	 * @param id    the device
	 * @param extra the keys; empty removes them
	 */
	public void putExtra(DeviceId id, CompoundTag extra) {
		if (extra.isEmpty()) {
			extras.remove(id);
		} else {
			extras.put(id, extra.copy());
		}
		setDirty();
	}

	/**
	 * Reads the ownership state of every well-formed entry of a registry {@code data} compound (a
	 * read-back from disk). Malformed entries are skipped.
	 *
	 * @param data the compound
	 * @return the state per device
	 */
	public static Map<DeviceId, dev.nextech.core.device.OwnershipState> ownershipOnDisk(CompoundTag data) {
		Map<DeviceId, dev.nextech.core.device.OwnershipState> result = new HashMap<>();
		for (Tag element : data.getListOrEmpty("devices")) {
			if (element instanceof CompoundTag entry) {
				try {
					DeviceRecord record = DeviceRecordNbt.decode(entry).record();
					result.put(record.id(), record.ownership());
				} catch (RuntimeException ignored) {
					// malformed: confirms nothing
				}
			}
		}
		return result;
	}

	/**
	 * Forgets preserved unknown keys of a deleted record.
	 *
	 * @param id the id
	 */
	public void forget(DeviceId id) {
		extras.remove(id);
	}

	/**
	 * Returns the number of records parsed and not yet attached.
	 *
	 * @return the count
	 */
	public int pendingRecordCount() {
		return loaded.size();
	}

	/**
	 * Returns the number of quarantined entries.
	 *
	 * @return the count
	 */
	public int quarantineSize() {
		return quarantine.size();
	}
}
