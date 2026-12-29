package dev.grimm.tides;

import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Every menu theme names textures that exist, and every patron has one. */
class PatronThemeAssetsTest {

	@Test
	void themesAreComplete() throws IOException, URISyntaxException {
		Path assets = Path.of(getClass().getResource("/assets/tides/patron_themes").toURI()).getParent().getParent();
		for (String patron : new String[] {"arbiter", "bulwark", "drifter", "mirage", "marauder", "farsight", "hermit", "wraith", "common"}) {
			assertTrue(Files.exists(assets.resolve("tides/patron_themes/" + patron + ".json")), patron);
		}
		try (Stream<Path> themes = Files.list(assets.resolve("tides/patron_themes"))) {
			for (Path file : themes.toList()) {
				var theme = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
				for (String key : new String[] {"accent", "glow"}) {
					assertTrue(theme.get(key).getAsString().matches("#[0-9a-fA-F]{6}"), file + " " + key);
				}
				for (String key : new String[] {"backdrop", "seal"}) {
					ResourceLocation id = ResourceLocation.parse(theme.get(key).getAsString());
					assertTrue(Files.exists(assets.resolve(id.getNamespace()).resolve(id.getPath())), id.toString());
				}
			}
		}
	}
}
