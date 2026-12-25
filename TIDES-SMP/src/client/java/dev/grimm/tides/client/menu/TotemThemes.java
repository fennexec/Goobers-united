package dev.grimm.tides.client.menu;

import dev.grimm.tides.TidesSMP;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jspecify.annotations.Nullable;

import java.util.Map;

/** The themes from every resource pack, keyed by patron ID. A patron without one gets the common theme. */
public final class TotemThemes extends SimpleJsonResourceReloadListener<TotemTheme> {

	private static final Identifier COMMON = TidesSMP.id("common");
	private static final TotemTheme FALLBACK = new TotemTheme(0xB7A9CC, 0xC9A6FF,
			TidesSMP.id("textures/gui/container/equipment/themes/common_backdrop.png"), TidesSMP.id("textures/gui/container/equipment/themes/common_seal.png"));

	private static Map<Identifier, TotemTheme> themes = Map.of();

	public TotemThemes() {
		super(TotemTheme.CODEC, FileToIdConverter.json("totem_themes"));
	}

	@Override
	protected void apply(Map<Identifier, TotemTheme> loaded, ResourceManager manager, ProfilerFiller profiler) {
		themes = Map.copyOf(loaded);
	}

	/** {@code patron} is null when the Totem slot is empty. */
	static TotemTheme of(@Nullable Identifier patron) {
		TotemTheme theme = patron == null ? null : themes.get(patron);
		return theme != null ? theme : themes.getOrDefault(COMMON, FALLBACK);
	}
}
