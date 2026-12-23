package dev.nextech.mod.persist;

import dev.nextech.mod.NexTechLog;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/**
 * File-level safety for NexTech's global {@code SavedData} files.
 *
 * <p>Vanilla writes saved data in place (not atomically), and if a file cannot be decoded it
 * creates an empty instance that would overwrite the file on the next save. NexTech adds:
 * <ul>
 *   <li>a verified last-known-good copy ({@code <name>.dat.nextech-bak}), refreshed before each save;</li>
 *   <li>preservation of unreadable files under {@code <world>/nextech/backups/} before anything replaces them;</li>
 *   <li>timestamped backups before schema migrations.</li>
 * </ul>
 */
public final class DataFiles {
	private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
	private static final String BAK_SUFFIX = ".dat.nextech-bak";

	private DataFiles() {
	}

	/**
	 * Returns the folder holding global saved data (the overworld's {@code data} folder).
	 *
	 * @param server the server
	 * @return the folder
	 */
	public static Path globalDataFolder(MinecraftServer server) {
		return DimensionType.getStorageFolder(Level.OVERWORLD, server.getWorldPath(LevelResource.ROOT)).resolve("data");
	}

	/**
	 * Returns NexTech's backup folder.
	 *
	 * @param server the server
	 * @return the folder
	 */
	public static Path backupFolder(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("nextech").resolve("backups");
	}

	/**
	 * Writes a tag to a timestamped backup file.
	 *
	 * @param server the server
	 * @param name   the data name
	 * @param reason a short reason used in the file name
	 * @param tag    the tag
	 */
	public static void backupTag(MinecraftServer server, String name, String reason, CompoundTag tag) {
		Path file = backupFolder(server).resolve(name + "-" + reason + "-" + STAMP.format(LocalDateTime.now()) + ".nbt");
		try {
			Files.createDirectories(file.getParent());
			NbtIo.writeCompressed(tag, file);
			NexTechLog.DATA.info("Backed up {} ({}) to {}", name, reason, file);
		} catch (IOException e) {
			NexTechLog.DATA.error("Could not write backup {}", file, e);
		}
	}

	/**
	 * Copies an unreadable data file into the backup folder so it is never overwritten.
	 *
	 * @param server the server
	 * @param name   the data name
	 */
	public static void preserveUnreadable(MinecraftServer server, String name) {
		Path source = globalDataFolder(server).resolve(name + ".dat");
		if (!Files.exists(source)) {
			return;
		}
		Path target = backupFolder(server).resolve(name + "-unreadable-" + STAMP.format(LocalDateTime.now()) + ".dat");
		try {
			Files.createDirectories(target.getParent());
			Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
			NexTechLog.DATA.error("{}.dat could not be read; the original was preserved as {}", name, target);
		} catch (IOException e) {
			NexTechLog.DATA.error("Could not preserve unreadable {}.dat", name, e);
		}
	}

	/**
	 * Returns whether the main data file exists.
	 *
	 * @param server the server
	 * @param name   the data name
	 * @return {@code true} if {@code <name>.dat} exists
	 */
	public static boolean exists(MinecraftServer server, String name) {
		return Files.exists(globalDataFolder(server).resolve(name + ".dat"));
	}

	/**
	 * Reads the {@code data} compound of the last-known-good copy.
	 *
	 * @param server the server
	 * @param name   the data name
	 * @return the data, or empty if there is no readable copy
	 */
	public static Optional<CompoundTag> readKnownGood(MinecraftServer server, String name) {
		Path bak = globalDataFolder(server).resolve(name + BAK_SUFFIX);
		if (!Files.exists(bak)) {
			return Optional.empty();
		}
		try {
			return NbtIo.readCompressed(bak, NbtAccounter.unlimitedHeap()).getCompound("data");
		} catch (IOException | RuntimeException e) {
			NexTechLog.DATA.error("Last-known-good copy {} is unreadable too", bak, e);
			return Optional.empty();
		}
	}

	/**
	 * Path of a NexTech file's main copy ({@code <name>.dat}). Server thread: it reads the server's
	 * world folder.
	 *
	 * @param server the server
	 * @param name   the data name
	 * @return the path
	 */
	public static Path mainPath(MinecraftServer server, String name) {
		return globalDataFolder(server).resolve(name + ".dat");
	}

	/**
	 * Reads a file once, verifies it, and refreshes its last-known-good copy from the very bytes that
	 * were verified; returns the decoded {@code data} compound. Pure file I/O on the given paths: safe
	 * on an IO thread. A missing, unreadable, truncated (for example still being written) or
	 * data-less file returns empty and leaves the known-good copy unchanged. The copy is written to a
	 * unique temporary file and moved into place atomically, so overlapping calls never mix bytes.
	 *
	 * @param main the main file
	 * @param name the data name (for logs and the copy's name)
	 * @return the data compound, or empty
	 */
	public static Optional<CompoundTag> readVerifyAndRefresh(Path main, String name) {
		if (!Files.exists(main)) {
			return Optional.empty();
		}
		try {
			byte[] bytes = Files.readAllBytes(main);
			CompoundTag verified = NbtIo.readCompressed(new java.io.ByteArrayInputStream(bytes), NbtAccounter.unlimitedHeap());
			Optional<CompoundTag> data = verified.getCompound("data");
			if (data.isEmpty()) {
				NexTechLog.DATA.warn("{} has no data compound; keeping the previous known-good copy; nothing confirmed", main);
				return Optional.empty();
			}
			Path tmp = Files.createTempFile(main.getParent(), name + BAK_SUFFIX, ".tmp");
			Files.write(tmp, bytes);
			Files.move(tmp, main.resolveSibling(name + BAK_SUFFIX), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			return data;
		} catch (IOException | RuntimeException e) {
			NexTechLog.DATA.debug("{} could not be read back ({}); nothing confirmed by this attempt", main, e.getMessage());
			return Optional.empty();
		}
	}

	/** Delays between read-back attempts: an attempt can meet vanilla's in-place write of the same file. */
	private static final long[] RETRY_DELAYS_MS = {1_000, 3_000};

	/**
	 * {@link #readVerifyAndRefresh} on an executor, retried after short delays (never blocking a
	 * thread while waiting) when the file cannot be read: vanilla writes saved data in place on the
	 * IO pool, so a read can meet a write in progress. A file that is still unreadable after the last
	 * attempt keeps its known-good copy and is logged as an ERROR, as {@link #refreshKnownGood} does.
	 *
	 * @param main     the main file
	 * @param name     the data name
	 * @param executor where to read (the IO pool)
	 * @return the data compound, or empty
	 */
	public static java.util.concurrent.CompletableFuture<Optional<CompoundTag>> readVerifyAndRefreshAsync(Path main, String name,
			java.util.concurrent.Executor executor) {
		return attempt(main, name, executor, 0);
	}

	private static java.util.concurrent.CompletableFuture<Optional<CompoundTag>> attempt(Path main, String name,
			java.util.concurrent.Executor executor, int n) {
		java.util.concurrent.Executor run = n == 0 ? executor
				: java.util.concurrent.CompletableFuture.delayedExecutor(RETRY_DELAYS_MS[n - 1], java.util.concurrent.TimeUnit.MILLISECONDS, executor);
		return java.util.concurrent.CompletableFuture.supplyAsync(() -> Files.exists(main) ? readVerifyAndRefresh(main, name) : null, run)
				.thenCompose(data -> {
					if (data == null) {
						return java.util.concurrent.CompletableFuture.completedFuture(Optional.<CompoundTag>empty()); // no file: nothing to confirm
					}
					if (data.isPresent() || n == RETRY_DELAYS_MS.length) {
						if (data.isEmpty()) {
							NexTechLog.DATA.error("{} failed verification; the previous known-good copy is kept (nothing confirmed)", main);
						}
						return java.util.concurrent.CompletableFuture.completedFuture(data);
					}
					return attempt(main, name, executor, n + 1);
				});
	}

	/**
	 * Refreshes the last-known-good copy from the current file, but only if the current file
	 * reads back correctly. Call before vanilla saves.
	 *
	 * @param server the server
	 * @param name   the data name
	 */
	public static void refreshKnownGood(MinecraftServer server, String name) {
		Path main = globalDataFolder(server).resolve(name + ".dat");
		if (!Files.exists(main)) {
			return;
		}
		try {
			CompoundTag verified = NbtIo.readCompressed(main, NbtAccounter.unlimitedHeap());
			if (verified.getCompound("data").isEmpty()) {
				NexTechLog.DATA.warn("{} has no data compound; keeping the previous known-good copy", main);
				return;
			}
			Path tmp = main.resolveSibling(name + BAK_SUFFIX + ".tmp");
			Files.copy(main, tmp, StandardCopyOption.REPLACE_EXISTING);
			Files.move(tmp, main.resolveSibling(name + BAK_SUFFIX), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException | RuntimeException e) {
			NexTechLog.DATA.error("{} failed verification; the previous known-good copy is kept", main, e);
		}
	}
}
