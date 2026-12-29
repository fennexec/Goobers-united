package dev.grimm.tides.ally;

import com.mojang.serialization.Codec;
import com.mojang.serialization.Dynamic;
import dev.grimm.tides.TidesSMP;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.saveddata.SavedData;
import dev.grimm.tides.platform.SavedDataType;
import dev.grimm.tides.platform.DataStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * All ally data of one world, saved to {@code <world>/data/tides/allies.dat}.
 *
 * <p>Format (version 1): {@code alliances} is a list of {@code {first, second}} and
 * {@code requests} a list of {@code {sender, target}}, all UUID strings. Each alliance is stored
 * once, so a loaded alliance is always mutual. The optional {@code players} list of {@code {id, name}}
 * holds the last known name of each player who has joined, for looking up offline players.</p>
 *
 * <p>Loading never fails on bad content: invalid entries are skipped and {@link #isDamaged()}
 * is set so that the original file can be backed up.</p>
 */
public class AllyStorage extends SavedData {

	static final int VERSION = 1;

	private static final Logger LOGGER = LoggerFactory.getLogger(AllyStorage.class);

	static final Codec<AllyStorage> CODEC = Codec.PASSTHROUGH.xmap(AllyStorage::decode, AllyStorage::encode);

	/** The null data fix type is supported by Fabric API (object builder module). */
	public static final SavedDataType<AllyStorage> TYPE = new SavedDataType<>(
			ResourceLocation.fromNamespaceAndPath(TidesSMP.MOD_ID, "allies"), AllyStorage::new, CODEC, null);

	@Override
	public net.minecraft.nbt.CompoundTag save(net.minecraft.nbt.CompoundTag tag,
			net.minecraft.core.HolderLookup.Provider registries) {
		return TYPE.save(this, tag, registries);
	}

	private final Map<UUID, AllyManager> playerManagers = new ConcurrentHashMap<>();
	private final Map<UUID, String> names = new ConcurrentHashMap<>();
	private boolean damaged;

	public AllyStorage() {}

	/**
	 * Load the ally data, creating it if there is none. If the file is unreadable or partly invalid,
	 * it is first copied next to itself, because the next save overwrites it.
	 *
	 * @param dataStorage the world's saved data storage
	 * @param dataFolder the folder that storage writes to
	 */
	public static AllyStorage load(DataStorage dataStorage, Path dataFolder) {
		Path file = dataFolder.resolve(TYPE.fileName() + ".dat");
		boolean existed = Files.exists(file);
		AllyStorage loaded = dataStorage.get(TYPE);
		if (existed && (loaded == null || loaded.damaged)) {
			backUp(file);
			if (loaded != null) {
				loaded.setDirty();
			}
		}
		if (loaded == null) {
			loaded = dataStorage.computeIfAbsent(TYPE);
		}
		LOGGER.info("Loaded ally data ({} known players)", loaded.names.size());
		return loaded;
	}

	private static void backUp(Path file) {
		Path backup = file.resolveSibling(file.getFileName() + ".damaged-" + System.currentTimeMillis());
		try {
			Files.copy(file, backup);
			LOGGER.error("Ally data was damaged or unreadable. The original is kept at {}", backup);
		} catch (IOException e) {
			LOGGER.error("Ally data was damaged and could not be backed up to {}", backup, e);
		}
	}

	/**
	 * Get the ally manager for a specific player UUID.
	 * Creates a new manager if one doesn't exist.
	 */
	public AllyManager getPlayerManager(UUID playerId) {
		return playerManagers.computeIfAbsent(playerId, k -> new AllyManager());
	}

	/** Last known player names. UUIDs remain the identity; names are only for lookup and display. */
	Map<UUID, String> names() {
		return names;
	}

	/** True if anything in the loaded data had to be discarded. */
	boolean isDamaged() {
		return damaged;
	}

	private static AllyStorage decode(Dynamic<?> data) {
		AllyStorage storage = new AllyStorage();
		int version = data.get("version").asInt(-1);
		if (version != VERSION) {
			storage.damaged = true;
			if (version != -1) {
				LOGGER.error("Unsupported ally data version {}, not loading it", version);
				return storage;
			}
		}

		// Absent in data written before names were recorded.
		data.get("players").asStreamOpt().result().ifPresent(players -> players.forEach(entry -> {
			UUID id = storage.uuid(entry, "id");
			String name = entry.get("name").asString("");
			if (id == null || name.isEmpty()) {
				storage.damaged = true;
			} else {
				storage.names.put(id, name);
			}
		}));

		// Alliances first, so that requests between allies can be recognised as stale.
		for (Dynamic<?> entry : storage.entries(data, "alliances")) {
			UUID first = storage.uuid(entry, "first");
			UUID second = storage.uuid(entry, "second");
			if (first == null || second == null || first.equals(second)) {
				storage.damaged = true;
				continue;
			}
			storage.getPlayerManager(first).addAlly(second);
			storage.getPlayerManager(second).addAlly(first);
		}

		AllyService service = new AllyService(storage, () -> {});
		for (Dynamic<?> entry : storage.entries(data, "requests")) {
			UUID sender = storage.uuid(entry, "sender");
			UUID target = storage.uuid(entry, "target");
			// The service applies the same rules as for a new request.
			if (sender == null || target == null
					|| service.addRequest(sender, target) != AllyService.Result.SUCCESS) {
				storage.damaged = true;
			}
		}

		if (storage.damaged) {
			LOGGER.warn("Some ally data was invalid and has been skipped");
		}
		// Reading is not a change.
		storage.setDirty(false);
		return storage;
	}

	private List<? extends Dynamic<?>> entries(Dynamic<?> data, String key) {
		var list = data.get(key).asStreamOpt().result();
		if (list.isEmpty()) {
			damaged = true;
			return List.of();
		}
		return list.get().toList();
	}

	private UUID uuid(Dynamic<?> entry, String key) {
		return entry.get(key).read(UUIDUtil.STRING_CODEC).result().orElse(null);
	}

	private static Dynamic<?> encode(AllyStorage storage) {
		ListTag alliances = new ListTag();
		ListTag requests = new ListTag();
		storage.playerManagers.forEach((player, manager) -> {
			for (UUID ally : manager.getAllies()) {
				// Both players list each other; write the pair once.
				if (player.compareTo(ally) < 0) {
					alliances.add(pair("first", player, "second", ally));
				}
			}
			for (AllyRequest request : manager.getOutgoingRequests()) {
				requests.add(pair("sender", request.getRequester(), "target", request.getTarget()));
			}
		});

		ListTag players = new ListTag();
		storage.names.forEach((id, name) -> {
			CompoundTag tag = new CompoundTag();
			tag.putString("id", id.toString());
			tag.putString("name", name);
			players.add(tag);
		});

		CompoundTag root = new CompoundTag();
		root.putInt("version", VERSION);
		root.put("alliances", alliances);
		root.put("requests", requests);
		root.put("players", players);
		return new Dynamic<>(NbtOps.INSTANCE, root);
	}

	private static CompoundTag pair(String firstKey, UUID first, String secondKey, UUID second) {
		CompoundTag tag = new CompoundTag();
		tag.putString(firstKey, first.toString());
		tag.putString(secondKey, second.toString());
		return tag;
	}
}
