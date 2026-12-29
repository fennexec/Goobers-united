package dev.grimm.tides.client.vfx;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.vfx.VfxDefinition;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * The effect definitions from every resource pack, reloaded with F3+T. A broken file is reported in
 * the log by Minecraft and skipped.
 */
public final class VfxLibrary extends SimpleJsonResourceReloadListener<VfxDefinition> {

	private static Map<ResourceLocation, VfxDefinition> definitions = Map.of();

	VfxLibrary() {
		super(VfxDefinition.CODEC, FileToIdConverter.json("vfx"));
	}

	@Override
	protected void apply(Map<ResourceLocation, VfxDefinition> loaded, ResourceManager manager, ProfilerFiller profiler) {
		definitions = Map.copyOf(loaded);
		VfxManager.clear();
		VfxRenderer.reload();
	}

	public static @Nullable VfxDefinition get(ResourceLocation id) {
		return definitions.get(id);
	}

	/**
	 * The effect, or else the shared one of the same name: a patron without {@code <patron>/equip}
	 * gets {@code tides:common/equip}.
	 */
	public static @Nullable VfxDefinition find(ResourceLocation id) {
		VfxDefinition definition = definitions.get(id);
		int slash = id.getPath().lastIndexOf('/');
		return definition != null || slash < 0 ? definition
				: definitions.get(TidesSMP.id("common" + id.getPath().substring(slash)));
	}
}
