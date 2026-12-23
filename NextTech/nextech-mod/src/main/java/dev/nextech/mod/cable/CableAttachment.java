package dev.nextech.mod.cable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.core.network.cable.CableCell;
import dev.nextech.core.network.cable.CableChunkData;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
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

	/** The most bytes of cells sent for one chunk: Fabric refuses attachments over about 32,000. */
	private static final int SYNC_BYTES = 30_000;

	/**
	 * What clients get, for drawing only: the readable cells, as steps between their sorted entries (three
	 * bytes a cell in a full chunk). A chunk with more than fits (over 7,500 cells at the very least) is
	 * drawn in part. Damage and the stored fields stay on the server.
	 */
	static final StreamCodec<ByteBuf, CableAttachment> VIEW = StreamCodec.of((buf, a) -> {
		int[] cells = CableChunkData.readable(a.raw.version()) ? a.raw.cells() : new int[0];
		int end = buf.writerIndex() + SYNC_BYTES;
		int last = 0;
		for (int cell : cells) {
			// position and layer first, so that neighbours in storage order are small steps
			int key = (cell >>> 26) << 20 | cell & 0xF_FFFF;
			if (key < last || cell >>> 29 != 0 || buf.writerIndex() >= end) {
				break;
			}
			VarInt.write(buf, key - last + 1);
			buf.writeByte(cell >>> 20 & CableCell.ALL);
			last = key;
		}
		VarInt.write(buf, 0);
	}, buf -> {
		IntStream.Builder cells = IntStream.builder();
		int key = 0;
		for (int step = VarInt.read(buf); step != 0; step = VarInt.read(buf)) {
			key += step - 1;
			cells.add((key >>> 20) << 26 | buf.readByte() << 20 | key & 0xF_FFFF);
		}
		return new CableAttachment(new CableChunkData.Fields(CableChunkData.V2, 0, 0, 0, 0, 0, cells.build().toArray(), new int[0], List.of()));
	});

	/** The attachment type ({@code nextech:cables}): saved with the chunk, and its cells sent to the players near it. */
	public static final AttachmentType<CableAttachment> TYPE = AttachmentRegistry.create(
			ResourceLocation.fromNamespaceAndPath("nextech", "cables"),
			builder -> builder.persistent(CODEC).syncWith(VIEW, AttachmentSyncPredicate.all()));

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
	 * @return the data; versions this build does not read are opaque (the chunk reads unknown)
	 */
	CableChunkData data(int height) {
		if (decoded == null || decodedHeight != height) {
			decoded = CableChunkData.readable(raw.version()) ? CableChunkData.decode(raw, height) : CableChunkData.opaque(raw);
			decodedHeight = height;
		}
		return decoded;
	}

	/**
	 * The stored cell entries, for drawing: local x (4 bits), local z (4), y above the world's bottom (12),
	 * link mask (6), layer (3).
	 *
	 * @return the entries (a copy)
	 */
	public int[] entries() {
		return raw.cells();
	}

	/** Forces class initialisation (registration). */
	public static void register() {
		// TYPE is registered by the static initialiser
	}
}
