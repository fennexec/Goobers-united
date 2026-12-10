package dev.nextech.mod.cable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.core.network.cable.CableChunkData;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.ResourceLocation;

import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

/**
 * A chunk's cable cells, stored as a persistent Fabric chunk attachment. Holds the stored fields
 * verbatim (so damaged or unknown-version data is written back unchanged) and caches the decoded
 * {@link CableChunkData}. Immutable: an edit attaches a new value.
 */
public final class CableAttachment {
	private static final Codec<int[]> INTS = Codec.INT_STREAM.xmap(IntStream::toArray, Arrays::stream);

	/** The stored form. */
	static final Codec<CableAttachment> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.INT.fieldOf("version").forGetter(a -> a.raw.version()),
			Codec.LONG.fieldOf("gen").forGetter(a -> a.raw.gen()),
			Codec.LONG.fieldOf("log_msb").forGetter(a -> a.raw.logIdMsb()),
			Codec.LONG.fieldOf("log_lsb").forGetter(a -> a.raw.logIdLsb()),
			Codec.LONG.fieldOf("log_seq").forGetter(a -> a.raw.logSeq()),
			Codec.INT.fieldOf("crc").forGetter(a -> a.raw.crc()),
			INTS.fieldOf("cells").forGetter(a -> a.raw.cells()),
			INTS.optionalFieldOf("damaged", new int[0]).forGetter(a -> a.raw.damaged()))
			.apply(i, (version, gen, msb, lsb, seq, crc, cells, damaged) -> new CableAttachment(
					new CableChunkData.Fields(version, gen, msb, lsb, seq, crc, cells, damaged, List.of()))));

	/** The attachment type ({@code nextech:cables}). */
	public static final AttachmentType<CableAttachment> TYPE = AttachmentRegistry.create(
			ResourceLocation.fromNamespaceAndPath("nextech", "cables"), builder -> builder.persistent(CODEC));

	private final CableChunkData.Fields raw;
	private CableChunkData decoded;
	private int decodedHeight = -1;

	CableAttachment(CableChunkData.Fields raw) {
		this.raw = raw;
	}

	/**
	 * Builds the stored form of clean data.
	 *
	 * @param data the data
	 * @return the attachment
	 */
	static CableAttachment of(CableChunkData data) {
		CableAttachment attachment = new CableAttachment(data.encode());
		return attachment;
	}

	/**
	 * Returns the decoded data (cached).
	 *
	 * @param height the world height
	 * @return the data; unknown versions are opaque (the chunk reads unknown)
	 */
	CableChunkData data(int height) {
		if (decoded == null || decodedHeight != height) {
			decoded = raw.version() == CableChunkData.VERSION ? CableChunkData.decode(raw, height) : CableChunkData.opaque(raw);
			decodedHeight = height;
		}
		return decoded;
	}

	/** Forces class initialisation (registration). */
	public static void register() {
		// TYPE is registered by the static initialiser
	}
}
