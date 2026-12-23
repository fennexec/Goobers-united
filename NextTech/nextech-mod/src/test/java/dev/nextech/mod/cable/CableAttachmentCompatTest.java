package dev.nextech.mod.cable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.core.network.cable.CableChunkData;
import dev.nextech.core.network.cable.CableLayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The typed cable attachment against the codec of the published v0.1.0-alpha.1 build (H1,
 * docs/NETWORK_SYSTEM.md §17.12). Every fixture must survive the old build's read and write exactly,
 * and every case the new build reads must come back without loss. The end-to-end check with the
 * real alpha.1 server is scripts/cable-compat-test.sh.
 */
final class CableAttachmentCompatTest {
	static final int HEIGHT = 384;
	static final UUID LOG = new UUID(0xABCD, 0x1234);

	/**
	 * The v0.1.0-alpha.1 codec, frozen: copied unchanged from
	 * {@code nextech-mod/src/main/java/dev/nextech/mod/cable/CableAttachment.java} at tag
	 * {@code v0.1.0-alpha.1} (git blob 4f5dc8abbb90ffc6a5542e3e2f6a923285fead42), with its result held
	 * in {@link Alpha1Stored} instead of the attachment class. Alpha.1 decodes only version 1 and
	 * keeps every other version whole ({@code raw.version() == CableChunkData.VERSION ? decode :
	 * opaque}, VERSION = 1).
	 */
	static final class Alpha1 {
		private static final Codec<int[]> INTS = Codec.INT_STREAM.xmap(IntStream::toArray, Arrays::stream);

		static final Codec<Alpha1Stored> CODEC = RecordCodecBuilder.create(i -> i.group(
				Codec.INT.fieldOf("version").forGetter(a -> a.version()),
				Codec.LONG.fieldOf("gen").forGetter(a -> a.gen()),
				Codec.LONG.fieldOf("log_msb").forGetter(a -> a.logIdMsb()),
				Codec.LONG.fieldOf("log_lsb").forGetter(a -> a.logIdLsb()),
				Codec.LONG.fieldOf("log_seq").forGetter(a -> a.logSeq()),
				Codec.INT.fieldOf("crc").forGetter(a -> a.crc()),
				INTS.fieldOf("cells").forGetter(a -> a.cells()),
				INTS.optionalFieldOf("damaged", new int[0]).forGetter(a -> a.damaged()))
				.apply(i, Alpha1Stored::new));

		static boolean decodesNormally(int version) {
			return version == 1;
		}
	}

	record Alpha1Stored(int version, long gen, long logIdMsb, long logIdLsb, long logSeq, int crc, int[] cells, int[] damaged) {
	}

	// ------------------------------------------------------------------ fixtures

	static CableChunkData.Fields fields(int version, int[] cells, int[] damaged) {
		return new CableChunkData.Fields(version, 9, LOG.getMostSignificantBits(), LOG.getLeastSignificantBits(), 2,
				crcOf(version, cells), cells, damaged, List.of());
	}

	/** The CRC over the stored version (docs/NETWORK_SYSTEM.md §17.12), computed independently of core. */
	static int crcOf(int version, int[] cells) {
		java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(4 + 32 + 4 + 4 * cells.length);
		b.putInt(version).putLong(9).putLong(LOG.getMostSignificantBits()).putLong(LOG.getLeastSignificantBits()).putLong(2).putInt(cells.length);
		for (int c : cells) {
			b.putInt(c);
		}
		java.util.zip.CRC32 crc = new java.util.zip.CRC32();
		crc.update(b.array());
		return (int) crc.getValue();
	}

	static int key(int x, int z, int y) {
		return CableChunkData.localKey(x, z, y);
	}

	static int entry(int key, int layer, int mask) {
		return key | mask << 20 | layer << 26;
	}

	/** Every case of the H1 matrix, as the stored fields a world could hold. */
	static Map<String, CableChunkData.Fields> fixtures() {
		Map<String, CableChunkData.Fields> out = new LinkedHashMap<>();
		CableChunkData network = CableChunkData.explicitEmpty(LOG).withCell(key(1, 1, 70), 0b000011).withCell(key(2, 1, 70), 0b000011).withLog(2, LOG);
		out.put("v1 network", network.encode());
		out.put("v2 typed", network.withCell(key(1, 1, 70), CableLayer.ENERGY_COPPER, 0b000101)
				.withCell(key(5, 5, 5), CableLayer.ENERGY_REINFORCED, 0).encode());
		int net = entry(key(1, 1, 70), 0, 3);
		out.put("unknown layer", fields(2, new int[] {net, entry(key(3, 3, 3), 6, 1)}, new int[0]));
		out.put("reserved bits", fields(2, new int[] {net, key(4, 4, 4) | 1 << 30}, new int[0]));
		out.put("duplicate position and layer", fields(2, new int[] {net, entry(key(6, 6, 6), 1, 1), entry(key(6, 6, 6), 1, 2)}, new int[0]));
		CableChunkData.Fields typed = out.get("v2 typed");
		out.put("crc mismatch", new CableChunkData.Fields(2, typed.gen(), typed.logIdMsb(), typed.logIdLsb(), typed.logSeq(), typed.crc() ^ 0x55,
				typed.cells(), typed.damaged(), List.of()));
		out.put("opaque version", new CableChunkData.Fields(7, 1, 2, 3, 4, 5, new int[] {0xFFFF_FFFF, 42}, new int[] {7}, List.of()));
		int[] many = new int[CableChunkData.CAP + 8];
		for (int i = 0; i < many.length; i++) {
			many[i] = entry(i, 0, i % 4);
		}
		out.put("over the cap", fields(1, many, new int[0]));
		out.put("damage kept from an earlier load", fields(2, new int[] {net}, new int[] {entry(key(9, 9, 9), 4, 1), 1 << 31}));
		return out;
	}

	static CompoundTag newWrite(CableChunkData.Fields f) {
		return (CompoundTag) CableAttachment.CODEC.encodeStart(NbtOps.INSTANCE, new CableAttachment(f)).getOrThrow();
	}

	static Alpha1Stored oldRead(Tag tag) {
		return Alpha1.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
	}

	static Tag oldWrite(Alpha1Stored stored) {
		return Alpha1.CODEC.encodeStart(NbtOps.INSTANCE, stored).getOrThrow();
	}

	static CableAttachment newRead(Tag tag) {
		return CableAttachment.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
	}

	static void assertSameFields(CableChunkData.Fields f, Alpha1Stored s) {
		assertEquals(f.version(), s.version());
		assertEquals(f.gen(), s.gen());
		assertEquals(f.logIdMsb(), s.logIdMsb());
		assertEquals(f.logIdLsb(), s.logIdLsb());
		assertEquals(f.logSeq(), s.logSeq());
		assertEquals(f.crc(), s.crc());
		assertArrayEquals(f.cells(), s.cells());
		assertArrayEquals(f.damaged(), s.damaged());
	}

	// ------------------------------------------------------------------ the four directions

	@Test
	void theOldCodecDecodesVersionOne() {
		CableChunkData.Fields f = fixtures().get("v1 network");
		Alpha1Stored s = oldRead(newWrite(f));
		assertSameFields(f, s);
		assertTrue(Alpha1.decodesNormally(s.version()), "alpha.1 reads it as cables, as before");
	}

	@Test
	void theOldCodecDecodesVersionTwoWithoutErrorAndKeepsItWhole() {
		CableChunkData.Fields f = fixtures().get("v2 typed");
		CompoundTag tag = newWrite(f);
		DataResult<Alpha1Stored> result = Alpha1.CODEC.parse(NbtOps.INSTANCE, tag);
		assertTrue(result.isSuccess(), "Fabric skips an attachment whose codec fails; this one must parse: " + result);
		assertSameFields(f, result.getOrThrow());
		assertFalse(Alpha1.decodesNormally(2), "alpha.1 keeps version 2 opaque: its chunk reads unknown, nothing is edited");
		assertEquals(tag, oldWrite(result.getOrThrow()), "alpha.1 writes the identical tag back");
	}

	@Test
	void theNewCodecDecodesVersionOneWrittenByTheOldCodec() {
		CableChunkData.Fields f = fixtures().get("v1 network");
		Tag written = oldWrite(oldRead(newWrite(f)));
		CableChunkData data = newRead(written).data(HEIGHT);
		assertFalse(data.hasDamage());
		assertEquals(0b000011, data.lookup(key(1, 1, 70)));
		assertEquals(f, data.encode(), "re-encoded identically");
	}

	@Test
	void theNewCodecDecodesVersionTwoAfterTheOldBuildSavedIt() {
		CableChunkData.Fields f = fixtures().get("v2 typed");
		Tag written = oldWrite(oldRead(newWrite(f)));
		CableChunkData data = newRead(written).data(HEIGHT);
		assertFalse(data.hasDamage());
		assertEquals(0b000011, data.lookup(key(1, 1, 70)));
		assertEquals(0b000101, data.lookup(key(1, 1, 70), CableLayer.ENERGY_COPPER));
		assertEquals(0, data.lookup(key(5, 5, 5), CableLayer.ENERGY_REINFORCED));
		assertEquals(f, data.encode());
	}

	// ------------------------------------------------------------------ exact preservation, every case

	@Test
	void everyCaseSurvivesTheOldBuildsReadAndWriteExactly() {
		for (Map.Entry<String, CableChunkData.Fields> e : fixtures().entrySet()) {
			CompoundTag tag = newWrite(e.getValue());
			assertEquals(Set.of("version", "gen", "log_msb", "log_lsb", "log_seq", "crc", "cells", "damaged"), tag.keySet(), e.getKey());
			assertEquals(tag, oldWrite(oldRead(tag)), e.getKey() + ": the eight fields, values and tag types survive alpha.1");
			assertSameFields(e.getValue(), oldRead(tag));
		}
	}

	@Test
	void everyCaseSurvivesTheNewBuildsReadAndWriteWithoutLoss() {
		for (Map.Entry<String, CableChunkData.Fields> e : fixtures().entrySet()) {
			CompoundTag tag = newWrite(e.getValue());
			CableAttachment read = newRead(tag);
			assertEquals(tag, CableAttachment.CODEC.encodeStart(NbtOps.INSTANCE, read).getOrThrow(), e.getKey() + ": the attachment is kept as read");
			CableChunkData data = read.data(HEIGHT);
			if (data.opaqueValue() != null) {
				assertEquals("opaque version", e.getKey());
				assertTrue(data.chunkDamaged(), "an unreadable version reads unknown");
				continue;
			}
			CableChunkData.Fields again = data.encode();
			int stored = e.getValue().cells().length + e.getValue().damaged().length;
			assertEquals(stored, again.cells().length + again.damaged().length, e.getKey() + ": every entry is a cell or kept damage");
			int[] before = IntStream.concat(Arrays.stream(e.getValue().cells()), Arrays.stream(e.getValue().damaged())).sorted().toArray();
			int[] after = IntStream.concat(Arrays.stream(again.cells()), Arrays.stream(again.damaged())).sorted().toArray();
			if (!data.crcMismatch()) {
				assertArrayEquals(before, after, e.getKey() + ": the same entries, bit for bit");
			} else {
				assertEquals(e.getValue(), again, "a CRC mismatch is written back verbatim");
			}
		}
	}

	@Test
	void theDamageCasesReadAsSpecified() {
		Map<String, CableChunkData.Fields> f = fixtures();
		CableChunkData unknown = CableChunkData.decode(f.get("unknown layer"), HEIGHT);
		assertFalse(unknown.chunkDamaged());
		assertEquals(CableChunkData.DAMAGED, unknown.lookup(key(3, 3, 3)), "an unknown layer: its position is unknown");
		assertEquals(CableChunkData.DAMAGED, unknown.lookup(key(3, 3, 3), CableLayer.ENERGY_COPPER), "for every layer");
		assertEquals(CableChunkData.V2, unknown.encode().version(), "and the chunk stays version 2");
		assertTrue(CableChunkData.decode(f.get("reserved bits"), HEIGHT).chunkDamaged(), "reserved bits: the chunk is unknown");
		assertEquals(CableChunkData.DAMAGED, CableChunkData.decode(f.get("duplicate position and layer"), HEIGHT).lookup(key(6, 6, 6)));
		assertTrue(CableChunkData.decode(f.get("crc mismatch"), HEIGHT).chunkDamaged(), "a CRC mismatch: the chunk is unknown");
		CableChunkData over = CableChunkData.decode(f.get("over the cap"), HEIGHT);
		assertTrue(over.overCap());
		assertFalse(over.hasDamage(), "over the cap is not damage");
		assertEquals(CableChunkData.CAP + 8, over.cellCount(), "and nothing is cut");
		CableChunkData kept = CableChunkData.decode(f.get("damage kept from an earlier load"), HEIGHT);
		assertTrue(kept.chunkDamaged(), "the high-bit entry is damage without a position");
		assertEquals(CableChunkData.DAMAGED, kept.lookup(key(9, 9, 9), CableLayer.NETWORK), "the layer-4 entry is damage at its position");
	}

	// ------------------------------------------------------------------ the hazards the format avoids

	@Test
	void hazardAnExtraFieldIsDroppedByTheOldCodec() {
		CompoundTag tag = newWrite(fixtures().get("v2 typed"));
		CompoundTag extended = tag.copy();
		extended.putIntArray("layers", new int[] {1, 2});
		Tag rewritten = oldWrite(oldRead(extended));
		assertFalse(((CompoundTag) rewritten).contains("layers"), "alpha.1 drops a key it does not know: why the format adds no field");
		assertEquals(tag, rewritten, "the eight fields themselves survive");
	}

	@Test
	void hazardAChangedFieldTypeIsLostByTheOldCodec() {
		CompoundTag tag = newWrite(fixtures().get("v2 typed"));
		CompoundTag longCells = tag.copy();
		longCells.put("cells", new LongArrayTag(new long[] {(1L << 33) | 5, 7}));
		CompoundTag stringCrc = tag.copy();
		stringCrc.put("crc", StringTag.valueOf("0"));
		DataResult<Alpha1Stored> coerced = Alpha1.CODEC.parse(NbtOps.INSTANCE, longCells);
		assertTrue(coerced.isSuccess(), "cells as a long array: the old codec does NOT fail ...");
		assertArrayEquals(new int[] {5, 7}, coerced.getOrThrow().cells(), "... it silently cuts each value to an int (data loss)");
		assertTrue(Alpha1.CODEC.parse(NbtOps.INSTANCE, stringCrc).isError(), "crc as text: the old codec fails, so Fabric would skip it");
		assertTrue(tag.get("cells") instanceof IntArrayTag, "the new writer keeps cells an int array");
		assertTrue(tag.get("damaged") instanceof IntArrayTag);
		assertEquals(Tag.TAG_INT, tag.get("version").getId());
		assertEquals(Tag.TAG_INT, tag.get("crc").getId());
		for (String k : List.of("gen", "log_msb", "log_lsb", "log_seq")) {
			assertEquals(Tag.TAG_LONG, tag.get(k).getId(), k);
		}
	}
}
