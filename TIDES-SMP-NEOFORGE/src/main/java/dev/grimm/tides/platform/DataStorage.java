package dev.grimm.tides.platform;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;

/** The server's world data: the overworld's data storage, in {@code <world>/data}. */
public record DataStorage(DimensionDataStorage storage) {

	public static DataStorage of(MinecraftServer server) {
		return new DataStorage(server.overworld().getDataStorage());
	}

	/** The folder the data files are in. */
	public static Path folder(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("data");
	}

	/** The stored data, or null if there is none or it could not be read. */
	public <T extends SavedData> @Nullable T get(SavedDataType<T> type) {
		return storage.get(type.factory(), type.fileName());
	}

	public <T extends SavedData> T computeIfAbsent(SavedDataType<T> type) {
		return storage.computeIfAbsent(type.factory(), type.fileName());
	}

	/** Write changed data and wait until it is on disk. */
	public void saveAndJoin() {
		storage.save();
		net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
	}

	/** Nothing to release; kept for symmetry with opening a storage. */
	public void close() {}

	/** Write changed data now rather than at the next autosave. */
	public void scheduleSave() {
		storage.save();
	}
}
