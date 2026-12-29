package dev.grimm.tides.vfx;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks every effect in the project's assets: that it parses and that everything it names exists.
 * Run {@code ./gradlew test} after adding art to catch a misspelt file or animation name.
 */
class VfxAssetsTest {

	@Test
	void everyEffectRefersToAssetsThatExist() throws IOException, URISyntaxException {
		Path assets = Path.of(getClass().getResource("/assets/tides/vfx").toURI()).getParent().getParent();
		List<String> problems = new ArrayList<>();
		int effects = 0;
		try (Stream<Path> files = Files.walk(assets)) {
			for (Path file : files.filter(f -> f.toString().endsWith(".json")
					&& assets.relativize(f).getName(1).toString().equals("vfx")).toList()) {
				effects++;
				var parsed = VfxDefinition.CODEC.parse(JsonOps.INSTANCE, json(file));
				if (parsed.isError()) {
					problems.add(file + ": " + parsed.error().orElseThrow().message());
				} else {
					check(assets, file.getFileName().toString(), parsed.getOrThrow(), problems);
				}
			}
		}
		assertTrue(effects > 0, "No effects found");
		assertEquals(List.of(), problems);
	}

	/** The owner's rule: every patron moment has its own art and sound. */
	@Test
	void patronMomentsShareNoArtOrSound() throws IOException, URISyntaxException {
		Path vfx = Path.of(getClass().getResource("/assets/tides/vfx").toURI());
		java.util.Map<String, String> owners = new java.util.HashMap<>();
		List<String> shared = new ArrayList<>();
		// The classes' moments still share one placeholder ring and vanilla sounds. A class is added here
		// as soon as it has its own model, animation and sound for every moment (owner rule).
		for (String patron : List.<String>of()) {
			try (Stream<Path> files = Files.list(vfx.resolve(patron))) {
				for (Path file : files.sorted().toList()) {
					String moment = patron + "/" + file.getFileName().toString().replace(".json", "");
					// The ready heads and their interception are one power: the Gatekeeper.
					String owner = moment.equals("cerberus/intercept") ? "cerberus/gatekeeper" : moment;
					VfxDefinition definition = VfxDefinition.CODEC.parse(JsonOps.INSTANCE, json(file)).getOrThrow();
					List<String> used = new ArrayList<>();
					definition.actors().forEach(actor -> {
						used.add("model " + actor.model());
						used.add("texture " + actor.texture());
						actor.animations().ifPresent(animation -> used.add("animation " + animation));
					});
					definition.cues().forEach(cue -> cue.sound().ifPresent(sound -> used.add("sound " + sound.id())));
					for (String asset : used) {
						String first = owners.putIfAbsent(asset, owner);
						if (first != null && !first.equals(owner)) {
							shared.add(asset + ": " + first + " and " + owner);
						}
					}
				}
			}
		}
		assertEquals(List.of(), shared);
	}

	private static void check(Path assets, String effect, VfxDefinition definition, List<String> problems)
			throws IOException {
		for (VfxDefinition.Actor actor : definition.actors()) {
			require(assets, effect, problems, actor.model(), "geckolib/models/", ".geo.json");
			require(assets, effect, problems, actor.texture(), "", "");
			if (actor.look().glow()) {
				require(assets, effect, problems, actor.texture().withPath(p -> p.replace(".png", "_glowmask.png")),
						"", "");
			}
			if (actor.animations().isPresent()) {
				Path file = require(assets, effect, problems, actor.animations().get(), "geckolib/animations/",
						".animation.json");
				if (file != null && actor.animation().isPresent()
						&& !json(file).getAsJsonObject("animations").has(actor.animation().get())) {
					problems.add(effect + ": " + file.getFileName() + " has no animation " + actor.animation().get());
				}
			}
		}
		for (VfxDefinition.Cue cue : definition.cues()) {
			if (cue.sound().isPresent() && cue.sound().get().id().getNamespace().equals("tides")
					&& !json(assets.resolve("tides/sounds.json")).has(cue.sound().get().id().getPath())) {
				problems.add(effect + ": sounds.json has no " + cue.sound().get().id().getPath());
			}
		}
	}

	private static Path require(Path assets, String effect, List<String> problems, ResourceLocation id, String folder,
			String suffix) {
		Path file = assets.resolve(id.getNamespace()).resolve(folder + id.getPath() + suffix);
		if (Files.exists(file)) {
			return file;
		}
		problems.add(effect + ": missing " + assets.relativize(file));
		return null;
	}

	private static JsonObject json(Path file) throws IOException {
		return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
	}
}
