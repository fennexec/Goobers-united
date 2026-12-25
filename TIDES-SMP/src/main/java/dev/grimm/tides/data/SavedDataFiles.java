package dev.grimm.tides.data;

import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.SavedDataStorage;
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

	/** {@code onUnreadable} prepares the replacement object if an existing file could not be read. */
	public static <T extends SavedData> T load(SavedDataStorage storage, Path dataFolder, Identifier id,
			SavedDataType<T> type, Consumer<T> onUnreadable) {
		Path file = dataFolder.resolve(id.getNamespace()).resolve(id.getPath() + ".dat");
		boolean existed = Files.exists(file);
		T loaded = storage.get(type);
		if (loaded != null) {
			return loaded;
		}
		if (existed) {
			Path backup = file.resolveSibling(file.getFileName() + ".damaged-" + System.currentTimeMillis());
			try {
				Files.copy(file, backup);
				LOGGER.error("{} was unreadable. The original is kept at {}", id, backup);
			} catch (IOException e) {
				LOGGER.error("{} was unreadable and could not be backed up to {}", id, backup, e);
			}
		}
		T replacement = storage.computeIfAbsent(type);
		if (existed) {
			onUnreadable.accept(replacement);
		}
		return replacement;
	}
}
