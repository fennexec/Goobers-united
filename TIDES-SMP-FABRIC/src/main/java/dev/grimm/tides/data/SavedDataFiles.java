package dev.grimm.tides.data;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Loads world data without silently losing it: Minecraft replaces unreadable saved data with an
 * empty object, so the original file is copied aside first.
 */
public final class SavedDataFiles {

	private static final Logger LOGGER = LoggerFactory.getLogger(SavedDataFiles.class);

	private SavedDataFiles() {}

	/**
	 * The name to save data under, so that it is kept in {@code <world>/data/<namespace>/<path>.dat}.
	 * Minecraft 1.21.9 names saved data with plain text and does not create that folder: see
	 * {@link dev.grimm.tides.mixin.DimensionDataStorageMixin}.
	 */
	public static String name(ResourceLocation id) {
		return id.getNamespace() + "/" + id.getPath();
	}

	/** The folder that the overworld's saved data storage writes to. */
	public static Path folder(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("data");
	}

	/** {@code onUnreadable} prepares the replacement object if an existing file could not be read. */
	public static <T extends SavedData> T load(DimensionDataStorage storage, Path dataFolder, SavedDataType<T> type,
			Consumer<T> onUnreadable) {
		Path file = dataFolder.resolve(type.id() + ".dat");
		boolean existed = Files.exists(file);
		T loaded = storage.get(type);
		if (loaded != null) {
			return loaded;
		}
		if (existed) {
			Path backup = file.resolveSibling(file.getFileName() + ".damaged-" + System.currentTimeMillis());
			try {
				Files.copy(file, backup);
				LOGGER.error("{} was unreadable. The original is kept at {}", type.id(), backup);
			} catch (IOException e) {
				LOGGER.error("{} was unreadable and could not be backed up to {}", type.id(), backup, e);
			}
		}
		T replacement = storage.computeIfAbsent(type);
		if (existed) {
			onUnreadable.accept(replacement);
		}
		return replacement;
	}
}
