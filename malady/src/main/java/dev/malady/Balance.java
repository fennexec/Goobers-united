package dev.malady;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import dev.malady.api.Rate;
import net.fabricmc.fabric.api.gamerule.v1.CustomGameRuleCategory;
import net.fabricmc.fabric.api.gamerule.v1.GameRuleFactory;
import net.fabricmc.fabric.api.gamerule.v1.GameRuleRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;

/**
 * How hard Malady is: game rules, so that every world has its own, they can be chosen when it is made, and {@code /gamerule} changes them.
 * {@code config/malady.json} says what they are in new worlds, for servers and modpacks.
 */
public final class Balance {
	private static final Logger LOGGER = LoggerFactory.getLogger(Malady.ID);
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final int MOST = 1000;
	private static final CustomGameRuleCategory CATEGORY = new CustomGameRuleCategory(Malady.id("malady"),
			Component.translatable("gamerule.category.malady").withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD));

	private static final Map<Rate, GameRules.Key<GameRules.IntegerValue>> PERCENT = new EnumMap<>(Rate.class);
	private static GameRules.Key<GameRules.BooleanValue> collapse;
	private static GameRules.Key<GameRules.BooleanValue> deadlyOrgans;
	private static GameRules.Key<GameRules.BooleanValue> organs;
	private static GameRules.Key<GameRules.BooleanValue> hunting;
	private static GameRules.Key<GameRules.BooleanValue> difficulty;

	private Balance() {
	}

	static void register() {
		register(FabricLoader.getInstance().getConfigDir().resolve("malady.json"));
	}

	private static void register(Path file) {
		JsonObject defaults = read(file);
		JsonObject all = new JsonObject();
		percent(Rate.THIRST, "maladyThirst", defaults, all);
		percent(Rate.HUNGER, "maladyHunger", defaults, all);
		percent(Rate.TIRING, "maladyTiredness", defaults, all);
		percent(Rate.EXHAUSTION, "maladyExhaustion", defaults, all);
		percent(Rate.DAMAGE, "maladyDamage", defaults, all);
		percent(Rate.BLEEDING, "maladyBleeding", defaults, all);
		percent(Rate.INFECTION, "maladyInfection", defaults, all);
		percent(Rate.HEALING, "maladyHealing", defaults, all);
		percent(Rate.EXPOSURE, "maladyClimate", defaults, all);
		collapse = yes("maladyCollapse", defaults, all);
		deadlyOrgans = yes("maladyDeadlyOrgans", defaults, all);
		organs = yes("maladyOrgans", defaults, all);
		hunting = yes("maladyHunting", defaults, all);
		difficulty = yes("maladyDifficulty", defaults, all);
		if (!all.equals(defaults)) {
			write(file, all);
		}
	}

	private static void percent(Rate rate, String name, JsonObject defaults, JsonObject all) {
		int value = 100;
		if (defaults.has(name)) {
			try {
				value = Math.clamp(defaults.get(name).getAsInt(), 0, MOST);
			} catch (RuntimeException e) { // no number
				LOGGER.warn("config/malady.json: {} has to be a number from 0 to {}, not {}", name, MOST, defaults.get(name));
			}
		}
		all.addProperty(name, value);
		PERCENT.put(rate, GameRuleRegistry.register(name, CATEGORY, GameRuleFactory.createIntRule(value, 0, MOST)));
	}

	private static GameRules.Key<GameRules.BooleanValue> yes(String name, JsonObject defaults, JsonObject all) {
		boolean value = true;
		JsonElement given = defaults.get(name);
		if (given != null && given.isJsonPrimitive() && given.getAsJsonPrimitive().isBoolean()) {
			value = given.getAsBoolean();
		} else if (given != null) {
			LOGGER.warn("config/malady.json: {} has to be true or false, not {}", name, given);
		}
		all.addProperty(name, value);
		return GameRuleRegistry.register(name, CATEGORY, GameRuleFactory.createBooleanRule(value));
	}

	/** The defaults in a file. One that is broken is left alone, to be mended; null in it means nothing. */
	private static JsonObject read(Path file) {
		if (Files.exists(file)) {
			try {
				JsonObject read = GSON.fromJson(Files.readString(file), JsonObject.class);
				return read == null ? new JsonObject() : read;
			} catch (IOException | JsonParseException e) {
				LOGGER.warn("Cannot read {}, using the usual game rules", file, e);
				broken = true;
			}
		}
		return new JsonObject();
	}

	private static boolean broken;

	private static void write(Path file, JsonObject all) {
		if (broken) {
			return;
		}
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, GSON.toJson(all) + "\n");
		} catch (IOException e) {
			LOGGER.warn("Cannot save {}", file, e);
		}
	}

	/** Whether a body collapses before it dies. */
	public static boolean collapses(ServerLevel level) {
		return level.getGameRules().getBoolean(collapse);
	}

	/** Whether a hit in the brain or the heart kills a player at once. */
	public static boolean deadlyOrgans(ServerLevel level) {
		return level.getGameRules().getBoolean(deadlyOrgans);
	}

	/** Whether what goes through a player hurts the organs on its way. */
	public static boolean organs(ServerLevel level) {
		return level.getGameRules().getBoolean(organs);
	}

	/** Whether creatures bleed and run by what was hit, and dead animals are dressed by hand. */
	public static boolean hunting(ServerLevel level) {
		return level.getGameRules().getBoolean(hunting);
	}

	/** A rate before other mods change it. */
	public static float of(ServerLevel level, Rate rate) {
		var rule = PERCENT.get(rate);
		float value = rule == null ? 1 : level.getGameRules().getInt(rule) / 100f;
		return level.getGameRules().getBoolean(difficulty) ? value * byDifficulty(level, rate) : value;
	}

	/** Damage is not among them: Minecraft's own difficulty decides how hard monsters hit. */
	private static float byDifficulty(ServerLevel level, Rate rate) {
		return switch (rate) {
			case THIRST, HUNGER, TIRING, INFECTION, EXPOSURE -> switch (level.getDifficulty()) {
				case PEACEFUL, EASY -> 0.75f;
				case NORMAL -> 1;
				case HARD -> 1.25f;
			};
			default -> 1;
		};
	}
}
