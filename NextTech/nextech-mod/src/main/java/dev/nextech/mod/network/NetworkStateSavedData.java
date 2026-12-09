package dev.nextech.mod.network;

import com.mojang.serialization.Codec;
import dev.nextech.core.data.Migration;
import dev.nextech.core.data.MigrationChain;
import dev.nextech.core.data.MigrationException;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.NetworkSnapshot;
import dev.nextech.core.network.RestoreReport;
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
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Persists the network engine's configuration in {@code data/nextech_network.dat} of the overworld:
 * one global file for every dimension, keyed by {@link dev.nextech.api.device.DeviceId}
 * (docs/NETWORK_SYSTEM.md §9.2). It follows every convention of the device registry file
 * ({@code DeviceRegistrySavedData}, docs/DATA_SYSTEM.md):
 * <ul>
 *   <li>a pass-through vanilla codec, so vanilla never discards the file;</li>
 *   <li>a schema version and a migration chain; the original is backed up before a migration;</li>
 *   <li>a file from a newer NexTech is backed up and loaded best-effort, keeping unknown keys;</li>
 *   <li>invalid entries and values are quarantined in the same file, never dropped;</li>
 *   <li>an unreadable file is preserved and the last-known-good copy is used.</li>
 * </ul>
 * Only configuration is stored ({@link NetworkSnapshot}); nothing about queued messages.
 */
public final class NetworkStateSavedData extends SavedData {
	/** Data name and file name (without {@code .dat}). */
	public static final String NAME = "nextech_network";
	/**
	 * Schema version written by this build. Version 1 is the first network schema (M4.5); version 2
	 * (M5.1) adds {@code quarantined_settings}.
	 */
	public static final int SCHEMA_VERSION = 2;
	/** Migration steps. */
	static final MigrationChain<CompoundTag> MIGRATIONS = MigrationChain.<CompoundTag>builder(NAME, SCHEMA_VERSION)
			.add(new Migration<>(1, "add quarantined_settings (M5.1)", tag -> {
				if (!tag.contains(NetworkStateNbt.QUARANTINED_SETTINGS)) {
					tag.put(NetworkStateNbt.QUARANTINED_SETTINGS, new ListTag());
				}
				return tag;
			}))
			.build();

	/** The saved data type. The constructor branch also handles files vanilla could not decode. */
	public static final SavedDataType<NetworkStateSavedData> TYPE = new SavedDataType<>(NAME,
			context -> recoverOrEmpty(context.levelOrThrow().getServer()),
			context -> codec(context.levelOrThrow().getServer()),
			// DSL.remainder type: no vanilla data fixer ever rewrites it, but a non-null value is required.
			DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

	private final NetworkSnapshot loaded;
	private final NetworkStateNbt.Extras extras;
	private final Quarantine quarantine;
	private final QuarantinedSettingsStore settings;
	private Supplier<NetworkSnapshot> source;
	/** The configuration the file holds: what was last written, or what was restored from it. */
	private NetworkSnapshot written;
	private LongSupplier clock = () -> 0;

	private NetworkStateSavedData(NetworkSnapshot loaded, NetworkStateNbt.Extras extras, Quarantine quarantine) {
		this.loaded = loaded;
		this.extras = extras;
		this.quarantine = quarantine;
		this.settings = new QuarantinedSettingsStore(() -> clock.getAsLong(), this::setDirty);
	}

	/**
	 * Returns data with no network configuration (a new world, or no readable copy).
	 *
	 * @return the data
	 */
	public static NetworkStateSavedData empty() {
		return new NetworkStateSavedData(NetworkSnapshot.EMPTY, new NetworkStateNbt.Extras(), new Quarantine(NAME, new ListTag()));
	}

	private static Codec<NetworkStateSavedData> codec(MinecraftServer server) {
		return CompoundTag.CODEC.xmap(tag -> parse(tag, backups(server)), NetworkStateSavedData::write);
	}

	private static NetworkStateSavedData recoverOrEmpty(MinecraftServer server) {
		if (!DataFiles.exists(server, NAME)) {
			return empty();
		}
		DataFiles.preserveUnreadable(server, NAME);
		return DataFiles.readKnownGood(server, NAME)
				.map(tag -> {
					NexTechLog.DATA.warn("Recovered {} from its last-known-good copy", NAME);
					NetworkStateSavedData data = parse(tag, backups(server));
					data.setDirty();
					return data;
				})
				.orElseGet(() -> {
					NexTechLog.DATA.error("No readable copy of {} exists; starting with no network configuration. "
							+ "The unreadable file was preserved in nextech/backups.", NAME);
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
	 * @return the parsed data
	 */
	public static NetworkStateSavedData parse(CompoundTag raw, BiConsumer<String, CompoundTag> backup) {
		return parse(raw, backup, MIGRATIONS);
	}

	/** {@link #parse(CompoundTag, BiConsumer)} with a given migration chain (tests). */
	static NetworkStateSavedData parse(CompoundTag raw, BiConsumer<String, CompoundTag> backup, MigrationChain<CompoundTag> migrations) {
		int current = migrations.currentVersion();
		Quarantine quarantine = new Quarantine(NAME, raw.getListOrEmpty(NetworkStateNbt.QUARANTINE));
		int version = raw.getIntOr(NetworkStateNbt.SCHEMA_VERSION, -1);
		CompoundTag data = raw;
		if (version < 0) {
			NexTechLog.DATA.warn("{} has no schema_version; assuming {}", NAME, current);
			version = current;
		}
		if (version > current) {
			NexTechLog.DATA.error("{} was written by a newer NexTech (schema {} > {}). Loading best-effort; unknown fields are kept.",
					NAME, version, current);
			backup.accept("future-v" + version, raw);
		} else if (version < current) {
			backup.accept("pre-migration-v" + version, raw);
			try {
				MigrationChain.Result<CompoundTag> result = migrations.migrate(raw.copy(), version);
				data = result.data();
				NexTechLog.DATA.info("Migrated {} from schema {} to {} ({} steps)", NAME, version, current, result.applied().size());
			} catch (MigrationException e) {
				NexTechLog.DATA.error("Could not migrate {}; the whole content is quarantined and the network starts empty", NAME, e);
				quarantine.add("migration failed: " + e.getMessage(), raw);
				NetworkStateSavedData failed = new NetworkStateSavedData(NetworkSnapshot.EMPTY, new NetworkStateNbt.Extras(), quarantine);
				failed.setDirty();
				return failed;
			}
		}

		NetworkStateNbt.Extras extras = new NetworkStateNbt.Extras();
		extras.keep(NetworkStateNbt.Extras.top(), data, NetworkStateNbt.TOP_KEYS);
		List<NetworkSnapshot.DeviceEntry> devices = new ArrayList<>();
		for (Tag element : data.getListOrEmpty(NetworkStateNbt.DEVICES)) {
			try {
				devices.add(NetworkStateNbt.decodeDevice(compound(element), extras, quarantine::add));
			} catch (RuntimeException e) {
				quarantine.add("invalid network device entry: " + e.getMessage(), element);
			}
		}
		List<NetworkSnapshot.WiredEntry> wired = new ArrayList<>();
		for (Tag element : data.getListOrEmpty(NetworkStateNbt.WIRED)) {
			try {
				wired.add(NetworkStateNbt.decodeWired(compound(element), extras));
			} catch (RuntimeException e) {
				quarantine.add("invalid cable entry: " + e.getMessage(), element);
			}
		}
		List<NetworkSnapshot.AssociationEntry> associations = new ArrayList<>();
		for (Tag element : data.getListOrEmpty(NetworkStateNbt.ASSOCIATIONS)) {
			try {
				associations.add(NetworkStateNbt.decodeAssociation(compound(element), extras));
			} catch (RuntimeException e) {
				quarantine.add("invalid association entry: " + e.getMessage(), element);
			}
		}
		long nextSequence = data.getLongOr(NetworkStateNbt.NEXT_SEQUENCE, 1);
		NetworkStateSavedData result = new NetworkStateSavedData(new NetworkSnapshot(nextSequence, devices, wired, associations), extras, quarantine);
		int malformedBefore = quarantine.size();
		result.settings.load(data.getListOrEmpty(NetworkStateNbt.QUARANTINED_SETTINGS), quarantine::add);
		if (quarantine.size() != malformedBefore) {
			result.setDirty();
		}
		if (version != current) {
			result.setDirty();
		}
		NexTechLog.DATA.info("Loaded network configuration: {} devices, {} cables, {} associations ({} quarantined entries, {} quarantined settings on file)",
				devices.size(), wired.size(), associations.size(), quarantine.size(), result.settings.size());
		return result;
	}

	private static CompoundTag compound(Tag element) {
		if (element instanceof CompoundTag tag) {
			return tag;
		}
		throw new IllegalArgumentException("entry is not a compound");
	}

	/**
	 * Serializes the current configuration (the attached engine's, or the loaded one before attaching).
	 *
	 * @return the {@code data} compound
	 */
	public CompoundTag write() {
		NetworkSnapshot snapshot = source != null ? source.get() : loaded;
		written = snapshot;
		CompoundTag tag = extras.start(NetworkStateNbt.Extras.top());
		tag.putInt(NetworkStateNbt.SCHEMA_VERSION, SCHEMA_VERSION);
		tag.putLong(NetworkStateNbt.NEXT_SEQUENCE, snapshot.nextSequence());
		ListTag devices = new ListTag();
		for (NetworkSnapshot.DeviceEntry entry : snapshot.devices()) {
			devices.add(NetworkStateNbt.encodeDevice(entry, extras));
		}
		tag.put(NetworkStateNbt.DEVICES, devices);
		ListTag wired = new ListTag();
		for (NetworkSnapshot.WiredEntry entry : snapshot.wired()) {
			wired.add(NetworkStateNbt.encodeWired(entry, extras));
		}
		tag.put(NetworkStateNbt.WIRED, wired);
		ListTag associations = new ListTag();
		for (NetworkSnapshot.AssociationEntry entry : snapshot.associations()) {
			associations.add(NetworkStateNbt.encodeAssociation(entry, extras));
		}
		tag.put(NetworkStateNbt.ASSOCIATIONS, associations);
		tag.put(NetworkStateNbt.QUARANTINE, quarantine.toTag());
		tag.put(NetworkStateNbt.QUARANTINED_SETTINGS, settings.toTag());
		return tag;
	}

	/**
	 * Restores the loaded configuration into an empty engine and binds the engine as the source for
	 * future saves. Whatever the engine rejected or repaired is quarantined with its original value.
	 *
	 * @param engine the empty engine
	 * @return the restore report
	 */
	public RestoreReport attach(NetworkEngine engine) {
		RestoreReport report = engine.restore(loaded);
		for (RestoreReport.Issue issue : report.issues()) {
			quarantine.add(issue.action().name().toLowerCase(java.util.Locale.ROOT) + ": " + issue.reason(),
					NetworkStateNbt.encodeOriginal(issue.device(), issue.original(), extras));
		}
		if (!report.issues().isEmpty()) {
			setDirty();
		}
		source = engine::snapshot;
		written = engine.snapshot();
		return report;
	}

	/**
	 * Marks the data dirty if the attached engine's configuration differs from what the file holds
	 * (M5.1). Called before each save, so the file is rewritten only when its content would change:
	 * runtime changes (devices going online or offline, a failed and rolled back reconfiguration)
	 * leave it alone. Settings set aside by reconfigurations mark it dirty directly.
	 *
	 * @return {@code true} if the configuration differs
	 */
	public boolean markDirtyIfContentChanged() {
		if (source == null) {
			return false;
		}
		NetworkSnapshot now = source.get();
		if (now.equals(written)) {
			return false;
		}
		setDirty();
		return true;
	}

	/**
	 * Returns the configuration parsed from the file (before {@link #attach}).
	 *
	 * @return the snapshot
	 */
	public NetworkSnapshot loaded() {
		return loaded;
	}

	/**
	 * Returns the number of quarantined entries.
	 *
	 * @return the count
	 */
	public int quarantineSize() {
		return quarantine.size();
	}

	/**
	 * Returns the store of settings set aside by reconfigurations (M5.1).
	 *
	 * @return the store
	 */
	public QuarantinedSettingsStore settings() {
		return settings;
	}

	/**
	 * Sets where entries of {@link #settings()} get their game time.
	 *
	 * @param clock the game time
	 */
	public void clock(LongSupplier clock) {
		this.clock = java.util.Objects.requireNonNull(clock, "clock");
	}

	/**
	 * Returns the number of entries whose unknown keys are kept.
	 *
	 * @return the count
	 */
	public int extrasSize() {
		return extras.size();
	}
}
