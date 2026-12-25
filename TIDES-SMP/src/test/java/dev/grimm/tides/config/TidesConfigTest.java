package dev.grimm.tides.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class TidesConfigTest {

	@TempDir
	Path folder;

	@Test
	void writesReleaseDefaultsWhenMissing() {
		Path file = folder.resolve("config/tides.json");
		TidesConfig config = TidesConfig.load(file);
		assertEquals(900, config.combat.playerSeconds);
		assertTrue(Files.exists(file));
	}

	@Test
	void missingValuesKeepDefaultsAndImpossibleLimitsAreCorrected() throws IOException {
		Path file = Files.writeString(folder.resolve("m.json"),
				"{\"combat\":{\"playerSeconds\":30},\"lifesteal\":{\"minHearts\":8,\"maxHearts\":3}}");
		TidesConfig config = TidesConfig.load(file);
		assertEquals(30, config.combat.playerSeconds);
		assertEquals(60, config.combat.mobSeconds);
		assertEquals(8, config.lifesteal.maxHearts);
		assertEquals(8, config.lifesteal.startHearts);
		assertEquals(2, config.lifesteal.maxLossPerWindow);
	}

	@Test
	void aBrokenFileIsLeftAlone() throws IOException {
		Path file = Files.writeString(folder.resolve("m.json"), "{ oops");
		assertEquals(900, TidesConfig.load(file).combat.playerSeconds);
		assertEquals("{ oops", Files.readString(file));
	}

	@Test
	void classTimesCanBeFractionsAndTheRestKeepTheirDefaults() throws IOException {
		Path file = Files.writeString(folder.resolve("c.json"),
				"{\"classes\":{\"galeSeconds\":1.5,\"parryWindow\":0.25,\"windburst\":3,\"awakenedDurationPercent\":0}}");
		TidesConfig config = TidesConfig.load(file);
		assertEquals(1.5, config.classes.galeSeconds);
		assertEquals(0.25, config.classes.parryWindow);
		assertEquals(3, config.classes.windburst);
		// Untouched values keep their defaults, and an impossible percent is corrected.
		assertEquals(8, config.classes.cocktail);
		assertEquals(100, config.classes.awakenedDurationPercent);
	}
}
