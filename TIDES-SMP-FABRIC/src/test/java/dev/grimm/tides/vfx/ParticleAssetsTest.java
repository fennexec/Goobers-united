package dev.grimm.tides.vfx;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The mod's particles: each has a definition naming sprites that exist, and every particle an effect
 * asks for is either vanilla or one of them. A misspelt name would otherwise only show as a log line.
 */
class ParticleAssetsTest {

	private static final Set<String> OURS = Set.of("glint", "mote", "wisp", "rune", "shard", "veil");

	private Path assets() throws URISyntaxException {
		return Path.of(getClass().getResource("/assets/tides/vfx").toURI()).getParent().getParent();
	}

	@Test
	void everyParticleHasItsSprites() throws IOException, URISyntaxException {
		Path assets = assets();
		List<String> problems = new ArrayList<>();
		for (String name : OURS) {
			Path definition = assets.resolve("tides/particles/" + name + ".json");
			assertTrue(Files.exists(definition), "No particles/" + name + ".json");
			var sprites = JsonParser.parseString(Files.readString(definition)).getAsJsonObject().getAsJsonArray("textures");
			assertTrue(sprites.size() >= 4, name + " should animate over several frames");
			for (var sprite : sprites) {
				String id = sprite.getAsString();
				if (!Files.exists(assets.resolve("tides/textures/particle/" + id.substring(id.indexOf(':') + 1) + ".png"))) {
					problems.add(name + " names a missing sprite " + id);
				}
			}
		}
		assertEquals(List.of(), problems);
	}

	@Test
	void effectsOnlyAskForParticlesThatExist() throws IOException, URISyntaxException {
		Path vfx = assets().resolve("tides/vfx");
		List<String> problems = new ArrayList<>();
		try (Stream<Path> files = Files.walk(vfx)) {
			for (Path file : files.filter(f -> f.toString().endsWith(".json")).toList()) {
				String text = Files.readString(file);
				var matcher = java.util.regex.Pattern.compile("\"particle\":\\s*\"tides:([a-z_]+)\"").matcher(text);
				while (matcher.find()) {
					if (!OURS.contains(matcher.group(1))) {
						problems.add(vfx.relativize(file) + " asks for unknown tides:" + matcher.group(1));
					}
				}
			}
		}
		assertEquals(List.of(), problems);
	}
}
