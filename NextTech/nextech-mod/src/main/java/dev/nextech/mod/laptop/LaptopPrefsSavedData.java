package dev.nextech.mod.laptop;

import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.laptop.notify.LaptopPrefs;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Players' laptop preferences ({@code data/nextech_laptop_prefs.dat}, overworld, global): one small
 * entry per player who changed something; a player at the defaults has none. Schema version 1:
 * {@code {schema_version, players: [{player: "uuid", normal, important, dnd, important_in_dnd,
 * muted: ["app", ...]}]}}. Reading never throws: an entry that does not decode is skipped (that
 * player gets the defaults, logged), a missing flag takes its default, unknown keys are ignored.
 * At most {@link #MAX_PLAYERS} entries are kept. No notification or message is stored here.
 */
public final class LaptopPrefsSavedData extends SavedData {
	/** Data name. */
	public static final String NAME = "nextech_laptop_prefs";
	/** Schema version. */
	public static final int SCHEMA_VERSION = 1;
	/** Most players with saved preferences. */
	public static final int MAX_PLAYERS = 4096;

	/** The saved data type. */
	public static final SavedDataType<LaptopPrefsSavedData> TYPE = new SavedDataType<>(NAME,
			context -> new LaptopPrefsSavedData(new LinkedHashMap<>()),
			context -> CompoundTag.CODEC.xmap(LaptopPrefsSavedData::parse, LaptopPrefsSavedData::write),
			DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

	private final Map<UUID, LaptopPrefs> players;

	private LaptopPrefsSavedData(Map<UUID, LaptopPrefs> players) {
		this.players = players;
	}

	/**
	 * The server's preferences store.
	 *
	 * @param server the server
	 * @return the store
	 */
	public static LaptopPrefsSavedData get(MinecraftServer server) {
		return server.overworld().getDataStorage().computeIfAbsent(TYPE);
	}

	/**
	 * A player's preferences.
	 *
	 * @param player the player's id
	 * @return theirs, or the defaults
	 */
	public LaptopPrefs prefs(UUID player) {
		return players.getOrDefault(player, LaptopPrefs.DEFAULTS);
	}

	/**
	 * Saves a player's preferences (the defaults remove their entry).
	 *
	 * @param player the player's id
	 * @param prefs  the preferences
	 * @return false if they could not be kept (the store is full)
	 */
	public boolean put(UUID player, LaptopPrefs prefs) {
		if (prefs.isDefault()) {
			if (players.remove(player) != null) {
				setDirty();
			}
			return true;
		}
		if (!players.containsKey(player) && players.size() >= MAX_PLAYERS) {
			return false;
		}
		if (!prefs.equals(players.put(player, prefs))) {
			setDirty();
		}
		return true;
	}

	/** @return how many players have saved preferences */
	public int size() {
		return players.size();
	}

	/**
	 * Reads the data. Never throws.
	 *
	 * @param raw the compound
	 * @return the data
	 */
	public static LaptopPrefsSavedData parse(CompoundTag raw) {
		int version = raw.getIntOr("schema_version", SCHEMA_VERSION);
		if (version > SCHEMA_VERSION) {
			NexTechLog.DATA.error("{} has schema {} (this build: {}); loading best-effort", NAME, version, SCHEMA_VERSION);
		}
		Map<UUID, LaptopPrefs> players = new LinkedHashMap<>();
		int skipped = 0;
		for (Tag element : raw.getListOrEmpty("players")) {
			Optional<Map.Entry<UUID, LaptopPrefs>> entry = element instanceof CompoundTag c ? entry(c) : Optional.empty();
			if (entry.isEmpty() || players.size() >= MAX_PLAYERS) {
				skipped++;
				continue;
			}
			players.putIfAbsent(entry.get().getKey(), entry.get().getValue());
		}
		if (skipped > 0) {
			NexTechLog.DATA.warn("{}: {} preference entr{} could not be read; those players get the defaults", NAME, skipped,
					skipped == 1 ? "y" : "ies");
		}
		return new LaptopPrefsSavedData(players);
	}

	private static Optional<Map.Entry<UUID, LaptopPrefs>> entry(CompoundTag c) {
		try {
			UUID player = UUID.fromString(c.getStringOr("player", ""));
			LaptopPrefs d = LaptopPrefs.DEFAULTS;
			Set<String> muted = new HashSet<>();
			for (Tag t : c.getListOrEmpty("muted")) {
				if (t instanceof StringTag(String id)) {
					muted.add(id);
				}
			}
			LaptopPrefs prefs = new LaptopPrefs(c.getBooleanOr("normal", d.normalToasts()), c.getBooleanOr("important", d.importantToasts()),
					c.getBooleanOr("dnd", d.dnd()), c.getBooleanOr("important_in_dnd", d.importantInDnd()), muted);
			return Optional.of(Map.entry(player, prefs));
		} catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}

	/** @return the compound written to disk */
	public CompoundTag write() {
		CompoundTag out = new CompoundTag();
		out.putInt("schema_version", SCHEMA_VERSION);
		ListTag list = new ListTag();
		players.forEach((player, p) -> {
			CompoundTag c = new CompoundTag();
			c.putString("player", player.toString());
			c.putBoolean("normal", p.normalToasts());
			c.putBoolean("important", p.importantToasts());
			c.putBoolean("dnd", p.dnd());
			c.putBoolean("important_in_dnd", p.importantInDnd());
			ListTag muted = new ListTag();
			p.muted().stream().sorted().forEach(id -> muted.add(StringTag.valueOf(id)));
			c.put("muted", muted);
			list.add(c);
		});
		out.put("players", list);
		return out;
	}
}
