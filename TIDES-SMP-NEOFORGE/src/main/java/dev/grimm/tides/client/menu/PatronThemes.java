package dev.grimm.tides.client.menu;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import dev.grimm.tides.TidesSMP;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/** The themes from every resource pack, keyed by patron ID. A patron without one gets the common theme. */
public final class PatronThemes extends SimpleJsonResourceReloadListener {

	private static final ResourceLocation COMMON = TidesSMP.id("common");
	private static final PatronTheme FALLBACK = new PatronTheme(0xB7A9CC, 0xC9A6FF,
			TidesSMP.id("textures/gui/container/equipment/themes/common_backdrop.png"),
			TidesSMP.id("textures/gui/container/equipment/themes/common_seal.png"));

	private static Map<ResourceLocation, PatronTheme> themes = Map.of();

	public PatronThemes() {
		super(new Gson(), "patron_themes");
	}

	@Override
	protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
		Map<ResourceLocation, PatronTheme> loaded = new HashMap<>();
		files.forEach((id, json) -> PatronTheme.CODEC.parse(JsonOps.INSTANCE, json)
				.resultOrPartial(error -> TidesSMP.LOGGER.error("Patron theme {}: {}", id, error))
				.ifPresent(theme -> loaded.put(id, theme)));
		themes = Map.copyOf(loaded);
	}

	/** {@code patron} is null when nothing is chosen: then the common theme. */
	static PatronTheme of(@Nullable ResourceLocation patron) {
		PatronTheme theme = patron == null ? null : themes.get(patron);
		return theme != null ? theme : themes.getOrDefault(COMMON, FALLBACK);
	}
}
