package dev.nextech.mod.cable;

import dev.nextech.api.energy.EnergyCableType;
import dev.nextech.api.energy.EnergyConnector;
import dev.nextech.core.network.cable.CableLayer;
import dev.nextech.core.network.cable.CableSlots;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.content.energy.CableTier;
import dev.nextech.mod.content.energy.EnergyContent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the cable layers are: NexTech's own three, and in this world the kinds other mods registered
 * (docs/NETWORK_SYSTEM.md §17.16). The server keeps which addon layer is which kind in {@value #FILE}, written before the
 * first cell of a kind; a client is told when it joins. A layer whose mod is not installed has no type: its cells
 * stay stored and carry nothing.
 */
public final class CableTypes {
	/** The world's table, in its {@code data} folder. */
	public static final String FILE = "nextech_cable_types.txt";
	/** Its copy, always written first, so it is never older. */
	public static final String BACKUP = FILE + ".nextech-bak";

	/** Registered kinds by id, in order. */
	static final Map<String, EnergyCableType> TYPES = new LinkedHashMap<>();
	static final Map<String, Item> ITEMS = new ConcurrentHashMap<>();

	/** The kind of each layer id in the running world; {@code null}: none. Replaced as a whole. */
	private static volatile String[] kinds = new String[CableLayer.ID_SPACE];
	/** Server only: the stored table and its folder; {@code null} while none runs. */
	private static CableSlots slots = CableSlots.EMPTY;
	private static @Nullable Path folder;
	/** Why no new kind may be laid, or {@code null}. */
	private static @Nullable String problem;

	private CableTypes() {
	}

	// ------------------------------------------------------------------ registration

	/**
	 * Registers a kind (while plugins register).
	 *
	 * @param type the kind
	 * @throws IllegalArgumentException if its id is taken
	 */
	public static void register(EnergyCableType type) {
		if (type.id().namespace().equals("nextech") || TYPES.putIfAbsent(type.id().toString(), type) != null) {
			throw new IllegalArgumentException("energy cable " + type.id() + " is already registered");
		}
	}

	/**
	 * Names the item that lays a kind.
	 *
	 * @param type the kind
	 * @param item its item
	 */
	public static void item(EnergyCableType type, Item item) {
		if (ITEMS.putIfAbsent(type.id().toString(), item) != null) {
			throw new IllegalStateException("energy cable " + type.id() + " has an item already");
		}
	}

	// ------------------------------------------------------------------ the world's table

	/**
	 * Reads the world's table, before any of its chunks load.
	 *
	 * @param server the server
	 */
	public static void start(MinecraftServer server) {
		open(server.getWorldPath(LevelResource.ROOT).resolve("data"));
	}

	static void open(Path data) {
		folder = data;
		problem = null;
		boolean stored = Files.exists(data.resolve(FILE)) || Files.exists(data.resolve(BACKUP));
		Optional<CableSlots> main = read(data.resolve(FILE));
		Optional<CableSlots> read = main.or(() -> read(data.resolve(BACKUP)));
		if (stored && main.isEmpty() && read.isPresent()) {
			NexTechLog.MAIN.warn("{} is missing or damaged; its copy {} is used", FILE, BACKUP);
		}
		slots = read.orElse(CableSlots.EMPTY);
		if (stored && read.isEmpty()) {
			problem = "The list of cable kinds in this world is damaged (see the server log)";
			NexTechLog.MAIN.error("Neither {} nor {} in {} can be read. Cables of other mods carry nothing and none can be laid; the cables "
					+ "themselves are kept. Restore one of the files from a backup.", FILE, BACKUP, data);
			kinds = new String[CableLayer.ID_SPACE];
			return;
		}
		for (String kind : TYPES.keySet()) {
			if (!ITEMS.containsKey(kind)) {
				NexTechLog.MAIN.error("Energy cable {} has no item (HiddenCableItem): it cannot be laid", kind);
			}
		}
		SortedMap<Integer, String> layout = slots.layout(TYPES.keySet().stream().filter(ITEMS::containsKey).toList());
		String[] next = new String[CableLayer.ID_SPACE];
		layout.forEach((layer, kind) -> next[layer] = kind);
		kinds = next;
		slots.used().values().stream().filter(k -> !TYPES.containsKey(k)).forEach(k ->
				NexTechLog.MAIN.warn("Energy cable {} is not installed any more: its cables are kept and carry nothing", k));
		TYPES.keySet().stream().filter(k -> ITEMS.containsKey(k) && !layout.containsValue(k)).forEach(k ->
				NexTechLog.MAIN.warn("Energy cable {} cannot be laid: this world has its {} kinds of other mods' cables", k, EnergyCableType.MAX_PER_WORLD));
	}

	/** Forgets the world. */
	public static void stop() {
		folder = null;
		slots = CableSlots.EMPTY;
		problem = null;
		kinds = new String[CableLayer.ID_SPACE];
	}

	private static Optional<CableSlots> read(Path file) {
		try {
			return Files.size(file) > 4096 ? Optional.empty() : CableSlots.decode(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
		} catch (IOException e) {
			return Optional.empty();
		}
	}

	/**
	 * Makes sure a layer's kind is in the stored table, before a cell of it is stored.
	 *
	 * @param layer the layer
	 * @return {@code null}, or why no such cell may be stored
	 */
	static @Nullable String claim(CableLayer layer) {
		if (!layer.addon() || slots.used().containsKey(layer.id())) {
			return null;
		}
		String kind = kinds[layer.id()];
		if (problem != null || kind == null || folder == null) {
			return problem != null ? problem : "This kind of cable is not known here";
		}
		CableSlots next = slots.with(layer.id(), kind);
		try {
			Files.createDirectories(folder);
			write(folder.resolve(BACKUP), next.encode());
			write(folder.resolve(FILE), next.encode());
		} catch (IOException e) {
			NexTechLog.MAIN.error("Could not write {}: {} is not laid", FILE, kind, e);
			return "The list of cable kinds could not be written (see the server log)";
		}
		slots = next;
		return null;
	}

	/** Replaces a file so that a crash leaves the old or the new one, on disk when this returns. */
	private static void write(Path file, String text) throws IOException {
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try (FileChannel out = FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
			ByteBuffer bytes = ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8));
			while (bytes.hasRemaining()) {
				out.write(bytes);
			}
			out.force(true);
		}
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		try (FileChannel dir = FileChannel.open(file.getParent(), StandardOpenOption.READ)) {
			dir.force(true);
		} catch (IOException e) {
			// Windows cannot do this; the file itself is on disk
		}
	}

	/** @return the kind of each layer id, "" for none (for clients) */
	public static List<String> kinds() {
		return Arrays.stream(kinds).map(k -> k == null ? "" : k).toList();
	}

	/**
	 * Client: what the server said.
	 *
	 * @param told the kind of each layer id, "" for none
	 */
	public static void told(List<String> told) {
		String[] next = new String[CableLayer.ID_SPACE];
		for (int i = 0; i < Math.min(next.length, told.size()); i++) {
			next[i] = told.get(i).isEmpty() ? null : told.get(i);
		}
		kinds = next;
	}

	// ------------------------------------------------------------------ layers

	/**
	 * The addon kind a layer is in this world.
	 *
	 * @param layer the layer
	 * @return the kind; {@code null} for NexTech's own layers, unused ones and kinds whose mod is not installed
	 */
	public static @Nullable EnergyCableType type(CableLayer layer) {
		String kind = kinds[layer.id()];
		return kind == null ? null : TYPES.get(kind);
	}

	/**
	 * The layer a kind has in this world.
	 *
	 * @param kind the kind's id
	 * @return the layer, or {@code null} if it is not installed or has no room
	 */
	public static @Nullable CableLayer layer(String kind) {
		String[] now = kinds;
		for (int id = 0; id < now.length; id++) {
			if (kind.equals(now[id]) && TYPES.containsKey(kind)) {
				return CableLayer.byId(id);
			}
		}
		return null;
	}

	/**
	 * Whether a layer can be laid here: NexTech's own, or an installed kind.
	 *
	 * @param layer the layer
	 * @return whether it can
	 */
	public static boolean available(CableLayer layer) {
		return item(layer) != null;
	}

	/** @return the layers the cable tool can choose from, in order */
	public static List<CableLayer> choices() {
		return Arrays.stream(CableLayer.values()).filter(CableTypes::available).toList();
	}

	/**
	 * The item that lays a layer.
	 *
	 * @param layer the layer
	 * @return the item, or {@code null} if its mod is not installed
	 */
	public static @Nullable Item item(CableLayer layer) {
		return switch (layer) {
			case NETWORK -> NexTechContent.NETWORK_CABLE;
			case ENERGY_COPPER -> EnergyContent.COPPER_CABLE.asItem();
			case ENERGY_REINFORCED -> EnergyContent.REINFORCED_CABLE.asItem();
			default -> {
				EnergyCableType type = type(layer);
				yield type == null ? null : ITEMS.get(type.id().toString());
			}
		};
	}

	/**
	 * A new connector for a cell of an energy layer.
	 *
	 * @param layer the layer
	 * @return the connector, or {@code null} if its mod is not installed (the cell carries nothing)
	 */
	public static @Nullable EnergyConnector connector(CableLayer layer) {
		return switch (layer) {
			case NETWORK -> null;
			case ENERGY_COPPER -> CableTier.COPPER.connector();
			case ENERGY_REINFORCED -> CableTier.REINFORCED.connector();
			default -> {
				EnergyCableType type = type(layer);
				if (type == null) {
					yield null;
				}
				long capacity = type.capacity();
				yield () -> capacity;
			}
		};
	}

	/**
	 * What the cable tool stores for a layer; the same in every world.
	 *
	 * @param layer an available layer
	 * @return the text
	 */
	public static String key(CableLayer layer) {
		EnergyCableType type = type(layer);
		return type == null ? layer.key() : type.id().toString();
	}

	/**
	 * The layer of a stored text.
	 *
	 * @param key the text
	 * @return the layer, or {@code null}
	 */
	public static @Nullable CableLayer byKey(String key) {
		CableLayer own = CableLayer.byKey(key);
		return own != null ? own : layer(key);
	}

	/**
	 * A layer in words, such as {@code energy copper}.
	 *
	 * @param layer the layer
	 * @return the words
	 */
	public static String label(CableLayer layer) {
		if (!layer.addon()) {
			return layer.label();
		}
		EnergyCableType type = type(layer);
		String kind = kinds[layer.id()];
		return "energy " + (type != null ? type.name().toLowerCase(Locale.ROOT) : (kind == null ? "unknown" : kind) + " (its mod is not installed)");
	}

	/** @return the addon kinds of this world for operators, empty if there are none */
	public static Optional<String> describe() {
		List<String> parts = new ArrayList<>();
		for (CableLayer layer : CableLayer.values()) {
			String kind = kinds[layer.id()];
			if (kind != null) {
				parts.add(layer.id() + " " + kind + (TYPES.containsKey(kind) ? slots.used().containsKey(layer.id()) ? "" : " (not laid yet)" : " (NOT INSTALLED)"));
			}
		}
		return problem != null ? Optional.of(problem) : parts.isEmpty() ? Optional.empty() : Optional.of(String.join(", ", parts));
	}
}
