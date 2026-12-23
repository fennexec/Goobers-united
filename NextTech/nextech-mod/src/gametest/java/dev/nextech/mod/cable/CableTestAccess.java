package dev.nextech.mod.cable;

import dev.nextech.core.network.cable.CableChunkData;
import dev.nextech.core.network.cable.CableLayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Test-only access to a chunk's cable attachment (gametest source set, never shipped). It lives in
 * the attachment's package so the production classes keep their package-private construction.
 * Used by GameTests and the cable format compatibility harness to write typed cells that no
 * production path writes yet (H1: nothing places energy cells).
 */
public final class CableTestAccess {
	private CableTestAccess() {
	}

	/**
	 * Reads a chunk's cable data.
	 *
	 * @param chunk the chunk
	 * @return the data, or {@code null} if the chunk has no attachment
	 */
	public static CableChunkData read(LevelChunk chunk) {
		CableAttachment attachment = chunk.getAttached(CableAttachment.TYPE);
		return attachment == null ? null : attachment.data(chunk.getLevel().getHeight());
	}

	/**
	 * Writes a chunk's cable data through the production encoder and marks the chunk for saving.
	 *
	 * @param chunk the chunk
	 * @param data  the data
	 */
	public static void write(LevelChunk chunk, CableChunkData data) {
		chunk.setAttached(CableAttachment.TYPE, CableAttachment.of(data));
		chunk.markUnsaved();
		// written past the service: tell the grid, as a chunk load does
		if (chunk.getLevel() instanceof net.minecraft.server.level.ServerLevel level) {
			dev.nextech.mod.NexTechRuntime.energy().ifPresent(e -> e.cablesLoaded(level, chunk.getPos()));
		}
	}

	/**
	 * Writes stored fields exactly as given (for damaged or hand-made data).
	 *
	 * @param chunk  the chunk
	 * @param fields the fields
	 */
	public static void writeRaw(LevelChunk chunk, CableChunkData.Fields fields) {
		chunk.setAttached(CableAttachment.TYPE, new CableAttachment(fields));
		chunk.markUnsaved();
	}

	/**
	 * Returns the stored fields of a chunk's attachment.
	 *
	 * @param chunk the chunk
	 * @return the fields, or {@code null}
	 */
	public static CableChunkData.Fields raw(LevelChunk chunk) {
		CableAttachment attachment = chunk.getAttached(CableAttachment.TYPE);
		if (attachment == null) {
			return null;
		}
		CompoundTag tag = (CompoundTag) CableAttachment.CODEC.encodeStart(NbtOps.INSTANCE, attachment).getOrThrow();
		return fields(tag);
	}

	/**
	 * Reads stored fields from an attachment tag with the production codec.
	 *
	 * @param tag the tag
	 * @return the fields
	 */
	public static CableChunkData.Fields fields(CompoundTag tag) {
		CompoundTag again = (CompoundTag) CableAttachment.CODEC.encodeStart(NbtOps.INSTANCE,
				CableAttachment.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow()).getOrThrow();
		return new CableChunkData.Fields(again.getIntOr("version", -1), again.getLongOr("gen", 0), again.getLongOr("log_msb", 0),
				again.getLongOr("log_lsb", 0), again.getLongOr("log_seq", 0), again.getIntOr("crc", 0),
				again.getIntArray("cells").orElse(new int[0]), again.getIntArray("damaged").orElse(new int[0]), java.util.List.of());
	}

	/** Plays the start of a world whose table is in a folder. */
	public static void openTypes(java.nio.file.Path data) {
		CableTypes.open(data);
	}

	/** Stores a layer's kind, as the first cell does; {@code null} or the refusal. */
	public static String claim(CableLayer layer) {
		return CableTypes.claim(layer);
	}

	/** Takes a kind's mod away (until {@link #install}). */
	public static void uninstall(dev.nextech.api.energy.EnergyCableType type) {
		CableTypes.TYPES.remove(type.id().toString());
		CableTypes.ITEMS.remove(type.id().toString());
	}

	/** Installs a kind. */
	public static void install(dev.nextech.api.energy.EnergyCableType type, net.minecraft.world.item.Item item) {
		CableTypes.TYPES.put(type.id().toString(), type);
		CableTypes.ITEMS.put(type.id().toString(), item);
	}
}
