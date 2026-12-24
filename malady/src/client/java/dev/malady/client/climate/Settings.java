package dev.malady.client.climate;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.malady.Malady;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** What each player chooses for themself: config/malady-client.json. */
public final class Settings {
	private static final Logger LOGGER = LoggerFactory.getLogger(Malady.ID);
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("malady-client.json");

	private static Values values = load();

	private static final class Values {
		boolean fahrenheit;
	}

	private Settings() {
	}

	private static Values load() {
		if (Files.exists(FILE)) {
			try {
				Values read = GSON.fromJson(Files.readString(FILE), Values.class);
				if (read != null) {
					return read;
				}
			} catch (IOException | JsonParseException e) {
				LOGGER.warn("Cannot read {}, using the defaults", FILE, e);
			}
		}
		return new Values();
	}

	public static boolean fahrenheit() {
		return values.fahrenheit;
	}

	public static void setFahrenheit(boolean fahrenheit) {
		values.fahrenheit = fahrenheit;
		try {
			Files.createDirectories(FILE.getParent());
			Files.writeString(FILE, GSON.toJson(values) + "\n");
		} catch (IOException e) {
			LOGGER.warn("Cannot save {}", FILE, e);
		}
	}

	/** A temperature in the chosen unit. Everything else in Malady is in °C. */
	public static String temperature(float celsius, int digits) {
		float shown = values.fahrenheit ? celsius * 1.8f + 32 : celsius;
		String number = String.format(Locale.ROOT, "%." + digits + "f", shown);
		return (number.equals("-0") ? "0" : number) + (values.fahrenheit ? " °F" : " °C");
	}

	/** Wind goes with it: km/h or mph. */
	public static String wind(float metres) {
		return values.fahrenheit ? Math.round(metres * 2.237f) + " mph" : Math.round(metres * 3.6f) + " km/h";
	}
}
