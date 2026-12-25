package dev.grimm.tides.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Server settings in {@code config/tides.json}, read when a server starts. The defaults are the
 * release values; the development server writes short ones (see build.gradle).
 */
public final class TidesConfig {

	public static final class Combat {
		/** After damage between players, or with a boss. */
		public int playerSeconds = 15 * 60;
		/** After damage involving any other mob. */
		public int mobSeconds = 60;
	}

	public static final class Lifesteal {
		public boolean enabled = true;
		public int startHearts = 10;
		public int minHearts = 5;
		public int maxHearts = 20;
		/** How long before a heart can move between the same two players again, either way. */
		public int pairCooldownMinutes = 24 * 60;
		/** The period the two limits below count over. */
		public int windowMinutes = 24 * 60;
		public int maxLossPerWindow = 2;
		public int maxGainPerWindow = 3;
		/** Newer players can neither lose hearts nor be farmed. */
		public int minVictimPlayMinutes = 120;
		public boolean blockSameAddress = true;
		/** A death this soon after a player's hit counts as that player's kill. */
		public int killCreditSeconds = 30;
		/** Disconnecting this soon after a player's hit counts as dying. 0 turns this off. */
		public int combatLogSeconds = 15;
	}

	/** Kept so that config files and the network payload keep their shape; the classes use {@link Classes}. */
	public static final class Abilities {}

	/** Resonance: a meter that fills in fights and charges the next ability. */
	public static final class Resonance {
		public boolean enabled = true;
		/** The meter is full at this value; a full meter charges the next ability. */
		public int max = 100;
		public int hitPlayer = 5;
		public int hitMob = 2;
		public int hurtByPlayer = 3;
		/** Seconds without fighting before the meter starts to drain. */
		public int drainAfterSeconds = 20;
		/** 0 keeps what you have charged: the gauge also charges by itself now. */
		public int drainPerSecond = 0;
		/** Charge gained every second with no fighting at all (tides:charge_speed scales it). */
		public float passivePerSecond = 1.0F;
		/** At one heart the meter fills this many times faster (1 turns the comeback off). */
		public float comebackMultiplier = 2.0F;
		/** Seconds after a utility ability during which the active ability is Primed. 0 turns it off. */
		public int primedSeconds = 6;
	}

	/** Wounds: a recoverable cost of dying. Healed with Ash of Mending at the Totem Shrine. */
	public static final class Wounds {
		public boolean enabled = true;
		public int max = 3;
		/** "player" (killed by a player) or "any". */
		public String cause = "player";
		/** Each wound lengthens cooldowns by this much and slows Resonance by the next value. */
		public float cooldownPerWound = 0.10F;
		public float resonancePerWound = 0.20F;
	}

	/** Cooldowns and numbers of the Nightfarer-inspired classes (seconds unless noted). */
	public static final class Classes {
		// All times are in seconds, and every one of them can be a fraction.

		/** The Awakened (Soul) form lasts this many percent as long as the normal form, wherever it lasts longer. */
		public int awakenedDurationPercent = 150;

		// Arbiter
		/** Most sword-block charges the Arbiter can hold, and how long they last unrefreshed. */
		public int parryMax = 5;
		public double parrySeconds = 10;
		/** How long before a blow the sword must have been raised to parry it; it grows by 0.1 per stage. */
		public double parryWindow = 0.5;
		public double primalSeconds = 20;

		// Bulwark
		public double windburst = 14;
		/** How long the gale stands, and how often it hurts what it holds. */
		public double galeSeconds = 3;
		public double galeDamageInterval = 0.5;
		/** How long a blocked blow hardens the Bulwark. */
		public double ironStanceSeconds = 4;
		public int sanctuaryHeal = 6;
		/** Longest a held Sanctuary lasts. */
		public double sanctuarySeconds = 8;
		/** How long the Awakened dive stuns. */
		public double awakenedStunSeconds = 2;

		// Drifter
		public double grapple = 10;
		/** Seconds before Second Wind can save the Drifter again, and what it gives. */
		public double secondWind = 10 * 60;
		public double secondWindRegenSeconds = 6;
		public double secondWindResistSeconds = 3;
		/** How long a grappled creature is dragged, and the longest fall immunity lasts. */
		public double dragSeconds = 1;
		public double grappleImmunitySeconds = 20;
		/** How long the Awakened Siege Spike pins what it hits. */
		public double pinSeconds = 3;

		// Mirage
		public double echo = 15;
		/** Echo repeats damage dealt this far back. */
		public double echoWindowSeconds = 5;
		public double vanishSeconds = 10;
		public double evadeRecharge = 8;

		// Marauder
		public double counterpunch = 12;
		public double windUpSeconds = 0.8;
		/** The punch's stun, plus a quarter second per stage. */
		public double punchStunSeconds = 1;
		public double bannerSeconds = 20;
		public double bannerTickSeconds = 1;

		// Farsight
		public double markDash = 10;
		public double markSeconds = 10;
		/** How wide the Farsight shot is, in blocks. */
		public double shotWidth = 5.0;

		// Hermit
		public double cocktail = 8;
		public double residueCooldownSeconds = 0.75;
		public double igniteSeconds = 4;
		public double frostSeconds = 3;
		public double threadSeconds = 15;
		/** The Cocktail's three kinds: a fire one, a frost one, and a shock one. */
		public double shockSeconds = 5;

		// Elixirs
		/** Resonance in a Bottle: cooldowns become this percent of normal, for this long. */
		public int elixirCooldownPercent = 70;
		public double elixirCooldownSeconds = 300;
		/** Attuned Soul: the Art gauge charges at this percent of normal speed, for this long. */
		public int elixirChargePercent = 150;
		public double elixirChargeSeconds = 300;

		// Wraith
		/** Cooldown of Call the Fallen, and how long the called creatures and the raised dead stay. */
		public double spirit = 20;
		public double callSeconds = 120;
		public double riseSeconds = 60;
		public double marchSeconds = 15;
		/** How long a creature marked for capture stays marked. */
		public double captureMarkSeconds = 60;
		/** True: every hostile creature the Wraith kills joins the pool, as well as captured ones. */
		public boolean autoRecordKills = false;
	}


	/** The crafted Frames: one effect each, for one class. Percentages are of the normal value. */
	public static final class Frames {
		public int cooldownPercent = 70;
		public int tearPercent = 140;
		public int bladePercent = 25;
		public float bladeCost = 1;
		public float shootHeal = 1;
		public int reflectPercent = 30;
		public double fangSeconds = 4;
		public double poisonSeconds = 6;
		public int medalPercent = 15;
		public int fletcherPercent = 15;
		public float coinHeal = 1;
		public int boneHearts = 3;
		public float clawHeal = 4;
		public int portraitGauge = 25;
		public int cordPercent = 25;
		public double cordSeconds = 5;
		public int brushPercentPerServant = 8;
	}

	public Frames frames = new Frames();

	public Classes classes = new Classes();

	public Resonance resonance = new Resonance();
	public Wounds wounds = new Wounds();

	public static final class Domains {
		/** How long a Totem must stay in a shrine. */
		public int chargeSeconds = 5 * 60;
	}

	public Domains domain = new Domains();
	public Combat combat = new Combat();
	public Abilities abilities = new Abilities();
	public Lifesteal lifesteal = new Lifesteal();

	private static final Logger LOGGER = LoggerFactory.getLogger(TidesConfig.class);
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static TidesConfig current = new TidesConfig();

	public static TidesConfig get() {
		return current;
	}

	public static void init() {
		ServerLifecycleEvents.SERVER_STARTING.register(server ->
				current = load(FabricLoader.getInstance().getConfigDir().resolve("tides.json")));
	}

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("tides.json");
	}

	/** Read the file again, for {@code /tides config reload}. */
	public static void reload() {
		current = load(file());
	}

	/** Every setting as a dotted path with its current value, such as {@code classes.spirit=20.0}. */
	public static java.util.SortedMap<String, String> settings() {
		java.util.SortedMap<String, String> out = new java.util.TreeMap<>();
		flatten("", GSON.toJsonTree(current), out);
		return out;
	}

	private static void flatten(String prefix, com.google.gson.JsonElement node, java.util.Map<String, String> out) {
		if (node.isJsonObject()) {
			node.getAsJsonObject().entrySet().forEach(e ->
					flatten(prefix.isEmpty() ? e.getKey() : prefix + "." + e.getKey(), e.getValue(), out));
		} else if (node.isJsonPrimitive()) {
			out.put(prefix, node.getAsString());
		}
	}

	/** Change one setting, save the file and apply it at once. Returns an error message, or null on success. */
	public static String set(String path, String value) {
		com.google.gson.JsonObject tree = GSON.toJsonTree(current).getAsJsonObject();
		com.google.gson.JsonObject parent = tree;
		String[] parts = path.split("\\.");
		for (int i = 0; i < parts.length - 1; i++) {
			if (!parent.has(parts[i]) || !parent.get(parts[i]).isJsonObject()) {
				return "No such setting: " + path;
			}
			parent = parent.getAsJsonObject(parts[i]);
		}
		String key = parts[parts.length - 1];
		if (!parent.has(key) || !parent.get(key).isJsonPrimitive()) {
			return "No such setting: " + path;
		}
		var old = parent.getAsJsonPrimitive(key);
		try {
			if (old.isBoolean()) {
				if (!value.equals("true") && !value.equals("false")) {
					return path + " is true or false";
				}
				parent.addProperty(key, Boolean.parseBoolean(value));
			} else if (old.isNumber()) {
				parent.addProperty(key, new java.math.BigDecimal(value));
			} else {
				parent.addProperty(key, value);
			}
			TidesConfig changed = GSON.fromJson(tree, TidesConfig.class).sanitised();
			Files.writeString(file(), GSON.toJson(changed));
			current = changed;
			return null;
		} catch (NumberFormatException e) {
			return path + " is a number";
		} catch (IOException | JsonParseException e) {
			return "Could not save: " + e.getMessage();
		}
	}

	/** Missing values keep their defaults. A broken file is left alone and the defaults are used. */
	static TidesConfig load(Path file) {
		try {
			if (!Files.exists(file)) {
				TidesConfig defaults = new TidesConfig();
				Files.createDirectories(file.getParent());
				Files.writeString(file, GSON.toJson(defaults));
				return defaults;
			}
			try (Reader reader = Files.newBufferedReader(file)) {
				TidesConfig loaded = GSON.fromJson(reader, TidesConfig.class);
				return loaded == null ? new TidesConfig() : loaded.sanitised();
			}
		} catch (IOException | JsonParseException e) {
			LOGGER.error("Could not read {}; using the default settings", file, e);
			return new TidesConfig();
		}
	}

	private TidesConfig sanitised() {
		if (combat == null) {
			combat = new Combat();
		}
		if (resonance == null) {
			resonance = new Resonance();
		}
		if (classes == null) {
			classes = new Classes();
		}
		if (classes.awakenedDurationPercent <= 0) {
			classes.awakenedDurationPercent = 100;
		}
		if (wounds == null) {
			wounds = new Wounds();
		}
		if (domain == null) {
			domain = new Domains();
		}
		if (abilities == null) {
			abilities = new Abilities();
		}
		if (lifesteal == null) {
			lifesteal = new Lifesteal();
		}
		lifesteal.minHearts = Math.max(1, lifesteal.minHearts);
		lifesteal.maxHearts = Math.max(lifesteal.minHearts, lifesteal.maxHearts);
		lifesteal.startHearts = Math.clamp(lifesteal.startHearts, lifesteal.minHearts, lifesteal.maxHearts);
		return this;
	}
}
