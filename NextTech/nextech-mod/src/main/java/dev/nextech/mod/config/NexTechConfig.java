package dev.nextech.mod.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.nextech.core.config.ConfigSpec;
import dev.nextech.core.config.ConfigValue;
import dev.nextech.mod.NexTechLog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * NexTech's common (server-side) configuration, stored as flat JSON in {@code config/nextech.json}.
 *
 * <p>Invalid values fall back to defaults with a warning. Unknown keys are preserved. A file
 * that cannot be parsed is renamed to {@code nextech.json.broken-<time>} and never overwritten.
 */
public final class NexTechConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final ConfigSpec.Builder BUILDER = ConfigSpec.builder(1);

	/** Log every device activation and deactivation, not only identity changes. */
	public static final ConfigValue<Boolean> LOG_LIFECYCLE = BUILDER.add(ConfigValue.bool("debug.logLifecycle", false,
			"Log every device activation/deactivation (identity changes are always logged)."));
	/** Maximum number of pending hosts reconciled per tick. */
	public static final ConfigValue<Integer> RECONCILE_BUDGET = BUILDER.add(ConfigValue.intRange("devices.reconcileBudgetPerTick", 512, 16, 65536,
			"Maximum number of newly loaded device hosts bound to the registry per server tick; the rest wait for the next tick."));
	/** Number of active devices checked for silent removal per tick. */
	public static final ConfigValue<Integer> LIVENESS_CHECKS = BUILDER.add(ConfigValue.intRange("devices.livenessChecksPerTick", 32, 0, 4096,
			"Active devices verified per tick to catch hosts removed without notification (0 disables the sweep)."));

	/** Network admissions per tick (M5.1). */
	public static final ConfigValue<Integer> NETWORK_ADMISSION_BUDGET = BUILDER.add(ConfigValue.intRange("network.admissionBudgetPerTick", 256, 1, 4096,
			"Maximum number of devices admitted to the network (registered, checked or reconfigured) per server tick; the rest wait for the next tick. "
					+ "Never more than 4096, whatever is set."));
	/** Message handler registrations per tick (M5.2). */
	public static final ConfigValue<Integer> NETWORK_HANDLER_INSTALL_BUDGET = BUILDER.add(ConfigValue.intRange("network.handlerInstallBudgetPerTick", 256, 64, 4096,
			"Maximum number of message handlers installed per server tick (a device without handlers counts as one); a device never gets only part "
					+ "of its handlers, the rest wait for the next tick. Between 64 and 4096, whatever is set."));

	/** Cable tracing work per tick (M5.3). */
	public static final ConfigValue<Integer> NETWORK_CABLE_BUDGET = BUILDER.add(ConfigValue.intRange("network.cableTraceBudgetPerTick", 4096, 1100, 32768,
			"Work units spent per server tick per dimension on tracing network cables and applying the links they prove; "
					+ "the rest waits for the next tick. Between 1100 and 32768, whatever is set."));

	/** Hard transfer limit of NexTech's breaker block, FE/t. */
	public static final ConfigValue<Integer> BREAKER_CAPACITY = BUILDER.add(ConfigValue.intRange("energy.breakerCapacity", 1024, 1, 1_000_000_000,
			"Hard transfer limit of the breaker block in FE/t. It never passes more than this. Read when a breaker joins the grid."));
	/** Breaker overload threshold, FE/t. */
	public static final ConfigValue<Integer> BREAKER_TRIP_THRESHOLD = BUILDER.add(ConfigValue.intRange("energy.breakerTripThreshold", 512, 1, 1_000_000_000,
			"A breaker load at or above this many FE/t counts as overload. Read when a breaker joins the grid."));
	/** Consecutive overloaded ticks before a breaker trips. */
	public static final ConfigValue<Integer> BREAKER_TRIP_TICKS = BUILDER.add(ConfigValue.intRange("energy.breakerTripTicks", 20, 1, 72_000,
			"Consecutive overloaded ticks before a breaker trips (20 ticks = 1 second). Read when a breaker joins the grid."));
	/** Automatic breaker reset delay; 0 disables it. */
	public static final ConfigValue<Integer> BREAKER_AUTO_RESET_TICKS = BUILDER.add(ConfigValue.intRange("energy.breakerAutoResetTicks", 0, 0, 1_728_000,
			"Game ticks after an OVERLOAD trip before a breaker closes by itself; 0 (default) disables automatic reset. Manual trips never reset automatically."));

	/** Whether parts of machines are fastened by hand. */
	public static final ConfigValue<Boolean> ASSEMBLY_GAMES = BUILDER.add(ConfigValue.bool("machines.fastenByHand", true,
			"Players tighten bolts and connect pipes and wires after putting a part into a machine. If false, every part holds at once."));

	/** The spec. */
	public static final ConfigSpec SPEC = BUILDER.build();

	private static volatile ConfigSpec.Snapshot current = SPEC.load(Map.of());

	private NexTechConfig() {
	}

	/**
	 * Returns a value from the loaded config.
	 *
	 * @param value the entry
	 * @param <T>   the value type
	 * @return the value
	 */
	public static <T> T get(ConfigValue<T> value) {
		return current.get(value);
	}

	/**
	 * Loads the file (creating it with defaults if missing) and rewrites it with all known keys.
	 *
	 * @param file the config file
	 */
	public static void load(Path file) {
		Map<String, Object> raw = new LinkedHashMap<>();
		if (Files.exists(file)) {
			try {
				JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
				if (!root.isJsonObject()) {
					throw new IllegalStateException("top level is not a JSON object");
				}
				for (Map.Entry<String, JsonElement> e : root.getAsJsonObject().entrySet()) {
					if (!e.getKey().startsWith("_")) { // "_schema_version" and "_comment.*" are written by us
						raw.put(e.getKey(), toJava(e.getValue()));
					}
				}
			} catch (IOException | RuntimeException e) {
				Path broken = file.resolveSibling(file.getFileName() + ".broken-" + System.currentTimeMillis());
				NexTechLog.MAIN.error("Could not read {} ({}); moving it to {} and using defaults", file, e.toString(), broken);
				try {
					Files.move(file, broken, StandardCopyOption.REPLACE_EXISTING);
				} catch (IOException moveError) {
					NexTechLog.MAIN.error("Could not move broken config; leaving it untouched and not rewriting it", moveError);
					current = SPEC.load(Map.of());
					return;
				}
				raw.clear();
			}
		}
		ConfigSpec.Snapshot snapshot = SPEC.load(raw);
		snapshot.problems().forEach(p -> NexTechLog.MAIN.warn("Config: {}", p));
		if (!snapshot.unknown().isEmpty()) {
			NexTechLog.MAIN.warn("Config: unknown keys {} were kept but are not used", snapshot.unknown().keySet());
		}
		current = snapshot;
		write(file, snapshot, raw);
	}

	private static void write(Path file, ConfigSpec.Snapshot snapshot, Map<String, Object> raw) {
		JsonObject out = new JsonObject();
		out.addProperty("_schema_version", SPEC.version());
		for (ConfigValue<?> value : SPEC.values()) {
			out.addProperty("_comment." + value.key(), value.comment() + " (" + value.constraint() + ", default " + value.defaultValue() + ")");
			Object v = raw.containsKey(value.key()) && value.accept(raw.get(value.key())).isEmpty()
					? raw.get(value.key()) // keep the user's invalid value visible instead of silently replacing it
					: snapshot.get(value);
			out.add(value.key(), toJson(v));
		}
		for (Map.Entry<String, Object> e : snapshot.unknown().entrySet()) {
			out.add(e.getKey(), toJson(e.getValue()));
		}
		try {
			Files.createDirectories(file.getParent());
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(tmp, GSON.toJson(out) + "\n", StandardCharsets.UTF_8);
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException e) {
			NexTechLog.MAIN.error("Could not write config {}", file, e);
		}
	}

	private static Object toJava(JsonElement element) {
		if (element.isJsonPrimitive()) {
			JsonPrimitive p = element.getAsJsonPrimitive();
			if (p.isBoolean()) {
				return p.getAsBoolean();
			}
			if (p.isNumber()) {
				return p.getAsDouble();
			}
			return p.getAsString();
		}
		return element; // objects/arrays/null are kept verbatim so unknown entries round-trip unchanged
	}

	private static JsonElement toJson(Object value) {
		if (value instanceof JsonElement json) {
			return json;
		}
		if (value instanceof Boolean b) {
			return new JsonPrimitive(b);
		}
		if (value instanceof Number n) {
			double d = n.doubleValue();
			return d == Math.rint(d) && Math.abs(d) < 1e15 ? new JsonPrimitive((long) d) : new JsonPrimitive(d);
		}
		return new JsonPrimitive(String.valueOf(value));
	}
}
