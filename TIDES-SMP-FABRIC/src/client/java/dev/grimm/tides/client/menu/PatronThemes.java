package dev.grimm.tides.client.menu;

import dev.grimm.tides.TidesSMP;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/** The themes from every resource pack, keyed by patron ID. A patron without one gets the common theme. */
public final class PatronThemes extends SimpleJsonResourceReloadListener<PatronTheme> {

	private static final ResourceLocation COMMON = TidesSMP.id("common");
	private static final PatronTheme FALLBACK = new PatronTheme(0xB7A9CC, 0xC9A6FF,
			TidesSMP.id("textures/gui/container/equipment/themes/common_backdrop.png"),
			TidesSMP.id("textures/gui/container/equipment/themes/common_seal.png"));

	private static Map<ResourceLocation, PatronTheme> themes = Map.of();

	public PatronThemes() {
		super(PatronTheme.CODEC, FileToIdConverter.json("patron_themes"));
	}

	@Override
	protected void apply(Map<ResourceLocation, PatronTheme> loaded, ResourceManager manager, ProfilerFiller profiler) {
		themes = Map.copyOf(loaded);
	}

	/** {@code patron} is null when nothing is chosen: then the common theme. */
	static PatronTheme of(@Nullable ResourceLocation patron) {
		PatronTheme theme = patron == null ? null : themes.get(patron);
		return theme != null ? theme : themes.getOrDefault(COMMON, FALLBACK);
	}
}
