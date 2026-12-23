package dev.nextech.core.network.cable;

import dev.nextech.core.network.cable.CableChunkData.Fields;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Typed cable layers (H1, docs/NETWORK_SYSTEM.md §17.12): the entry layout, the version written, the
 * CRC over the stored version, unknown layers, reserved bits, duplicates and the storage cap. Every
 * case checks that nothing read is dropped.
 */
final class CableLayerFormatTest {
	static final UUID LOG = new UUID(0x1234, 0x5678);
	static final int HEIGHT = 384;
	static final int P = CableChunkData.localKey(1, 2, 70);
	static final int Q = CableChunkData.localKey(3, 4, 5);

	/** The v0.1.0-alpha.1 CRC, frozen: it hashed the constant 1 where the stored version now goes. */
	static int alpha1Crc(long gen, long msb, long lsb, long logSeq, int[] cells) {
		ByteBuffer buffer = ByteBuffer.allocate(4 + 8 * 4 + 4 + 4 * cells.length);
		buffer.putInt(1).putLong(gen).putLong(msb).putLong(lsb).putLong(logSeq).putInt(cells.length);
		for (int cell : cells) {
			buffer.putInt(cell);
		}
		CRC32 crc = new CRC32();
		crc.update(buffer.array());
		return (int) crc.getValue();
	}

	static int entry(int key, CableLayer layer, int mask) {
		return key | mask << 20 | layer.id() << 26;
	}

	static Fields fields(int version, int[] cells, int[] damaged) {
		return new Fields(version, 3, LOG.getMostSignificantBits(), LOG.getLeastSignificantBits(), 0,
				CableChunkData.crc(version, 3, LOG.getMostSignificantBits(), LOG.getLeastSignificantBits(), 0, cells), cells, damaged, List.of());
	}

	static CableChunkData network() {
		return CableChunkData.explicitEmpty(LOG).withCell(P, 0b000011).withCell(Q, 0b110000).withLog(0, LOG);
	}

	@Test
	void networkOnlyDataIsWrittenExactlyAsAlpha1WroteIt() {
		Fields f = network().encode();
		assertEquals(CableChunkData.V1, f.version());
		assertArrayEquals(new int[] {Q | 0b110000 << 20, P | 0b000011 << 20}, f.cells(), "v1 entries, sorted by position");
		assertEquals(alpha1Crc(f.gen(), f.logIdMsb(), f.logIdLsb(), f.logSeq(), f.cells()), f.crc(), "the v1 CRC is alpha.1's CRC");
		assertEquals(f, CableChunkData.decode(f, HEIGHT).encode(), "v1 round trip");
	}

	@Test
	void anotherLayerWritesVersionTwoAndRemovingItWritesVersionOneAgain() {
		CableChunkData typed = network().withCell(P, CableLayer.ENERGY_COPPER, 0b000101).withCell(Q, CableLayer.ENERGY_REINFORCED, 0);
		Fields f = typed.encode();
		assertEquals(CableChunkData.V2, f.version());
		assertArrayEquals(new int[] {Q | 0b110000 << 20, P | 0b000011 << 20, entry(P, CableLayer.ENERGY_COPPER, 0b000101),
				entry(Q, CableLayer.ENERGY_REINFORCED, 0)}, f.cells(), "network first, then by layer and position");
		assertEquals(CableChunkData.crc(2, f.gen(), f.logIdMsb(), f.logIdLsb(), f.logSeq(), f.cells()), f.crc());
		CableChunkData back = CableChunkData.decode(f, HEIGHT);
		assertEquals(0b000011, back.lookup(P), "two layers at one position are independent");
		assertEquals(0b000101, back.lookup(P, CableLayer.ENERGY_COPPER));
		assertEquals(CableChunkData.NO_CELL, back.lookup(P, CableLayer.ENERGY_REINFORCED));
		assertEquals(0, back.lookup(Q, CableLayer.ENERGY_REINFORCED));
		assertArrayEquals(new int[] {Q, P}, back.cellKeys(), "cellKeys() stays network-only");
		assertEquals(2, back.cellCount());
		assertEquals(1, back.cellCount(CableLayer.ENERGY_COPPER));
		assertFalse(back.hasDamage());
		assertEquals(f, back.encode(), "v2 round trip");
		Fields again = back.withoutCell(P, CableLayer.ENERGY_COPPER).withoutCell(Q, CableLayer.ENERGY_REINFORCED).encode();
		assertEquals(CableChunkData.V1, again.version(), "network-only again: version 1");
		assertEquals(alpha1Crc(again.gen(), again.logIdMsb(), again.logIdLsb(), again.logSeq(), again.cells()), again.crc());
	}

	@Test
	void theCrcCoversTheStoredVersion() {
		int[] cells = {entry(P, CableLayer.NETWORK, 1)};
		Fields v1 = fields(1, cells, new int[0]);
		Fields relabelled = new Fields(2, v1.gen(), v1.logIdMsb(), v1.logIdLsb(), v1.logSeq(), v1.crc(), cells, new int[0], List.of());
		assertFalse(CableChunkData.decode(v1, HEIGHT).crcMismatch());
		assertTrue(CableChunkData.decode(relabelled, HEIGHT).crcMismatch(), "the same entries under another version do not match");
		assertNotEquals(CableChunkData.crc(1, 3, 0, 0, 0, cells), CableChunkData.crc(2, 3, 0, 0, 0, cells));
	}

	@Test
	void versionOneKeepsItsOwnRulesForLayerBits() {
		int stray = entry(P, CableLayer.ENERGY_COPPER, 1); // layer bits were reserved bits in version 1
		Fields f = fields(1, new int[] {entry(Q, CableLayer.NETWORK, 1), stray}, new int[0]);
		CableChunkData data = CableChunkData.decode(f, HEIGHT);
		assertTrue(data.chunkDamaged(), "as before layers: damage without a position, the chunk is unknown");
		assertArrayEquals(new int[] {stray}, data.damagedEntries());
		Fields back = data.encode();
		assertEquals(1, back.version(), "still version 1");
		assertArrayEquals(new int[] {entry(Q, CableLayer.NETWORK, 1)}, back.cells());
		assertArrayEquals(new int[] {stray}, back.damaged(), "the entry is kept, moved to the damaged list (as alpha.1 does)");
		assertTrue(CableChunkData.decode(back, HEIGHT).chunkDamaged(), "and means the same when read again");
		assertThrows(IllegalStateException.class, () -> data.withCell(P, CableLayer.ENERGY_COPPER, 0), "no edits until repaired");
	}

	@Test
	void cellsOfOtherModsAreCellsWhateverIsInstalled() {
		int addon = P | 1 << 20 | 5 << 26;
		Fields f = fields(2, new int[] {entry(Q, CableLayer.NETWORK, 1), addon}, new int[0]);
		CableChunkData data = CableChunkData.decode(f, HEIGHT);
		assertFalse(data.hasDamage());
		assertEquals(1, data.lookup(P, CableLayer.ADDON_5));
		assertEquals(CableChunkData.NO_CELL, data.lookup(P));
		assertEquals(2, data.encode().version());
		assertEquals(f.crc(), data.encode().crc(), "written back as it was");
	}

	@Test
	void cellsAnOlderBuildSetAsideAreCellsAgain() {
		// v0.1.0-alpha.2 does not know ids 3-7: it writes such cells to the damaged list
		int addon = P | 1 << 20 | 5 << 26;
		Fields old = fields(2, new int[] {entry(Q, CableLayer.NETWORK, 1)}, new int[] {addon});
		CableChunkData data = CableChunkData.decode(old, HEIGHT);
		assertFalse(data.hasDamage());
		assertEquals(1, data.lookup(P, CableLayer.ADDON_5));
		assertEquals(0, data.encode().damaged().length);
		assertEquals(2, data.encode().cells().length);
		CableChunkData twice = CableChunkData.decode(fields(2, new int[0], new int[] {addon, P | 2 << 20 | 5 << 26}), HEIGHT);
		assertEquals(CableChunkData.DAMAGED, twice.lookup(P, CableLayer.ADDON_5), "two of them at one place: still damage");
		assertEquals(2, twice.encode().damaged().length, "and both kept");
	}

	@Test
	void reservedBitsInVersionTwoMakeTheChunkUnknownAndAreKept() {
		int reserved = P | 1 << 20 | 1 << 29;
		Fields f = fields(2, new int[] {entry(Q, CableLayer.NETWORK, 1), reserved}, new int[0]);
		CableChunkData data = CableChunkData.decode(f, HEIGHT);
		assertTrue(data.chunkDamaged());
		Fields back = data.encode();
		assertArrayEquals(new int[] {reserved}, back.damaged(), "the entry is kept, moved to the damaged list");
		assertArrayEquals(new int[] {entry(Q, CableLayer.NETWORK, 1)}, back.cells());
		assertTrue(CableChunkData.decode(back, HEIGHT).chunkDamaged(), "it means the same in the version written (" + back.version() + ")");
		CableChunkData repaired = data.repairChunk();
		assertFalse(repaired.chunkDamaged());
		assertEquals(1, repaired.lookup(Q), "chunk repair keeps the clean cells");
	}

	@Test
	void aDuplicatePositionAndLayerIsDamageButTwoLayersAtOnePositionAreNot() {
		int a = entry(P, CableLayer.ENERGY_COPPER, 1);
		int b = entry(P, CableLayer.ENERGY_COPPER, 2);
		Fields f = fields(2, new int[] {entry(P, CableLayer.NETWORK, 4), a, b, entry(Q, CableLayer.ENERGY_REINFORCED, 1)}, new int[0]);
		CableChunkData data = CableChunkData.decode(f, HEIGHT);
		assertEquals(CableChunkData.DAMAGED, data.lookup(P), "the duplicate makes its position unknown");
		assertEquals(1, data.lookup(Q, CableLayer.ENERGY_REINFORCED));
		int[] damaged = data.damagedEntries();
		Arrays.sort(damaged);
		int[] expected = {a, b};
		Arrays.sort(expected);
		assertArrayEquals(expected, damaged, "both kept");
		assertEquals(2, data.encode().damaged().length, "nothing dropped: both duplicates are written back");
		assertEquals(2, data.encode().cells().length, "and both clean cells");
		CableChunkData clean = CableChunkData.decode(fields(2, new int[] {entry(P, CableLayer.NETWORK, 4), a}, new int[0]), HEIGHT);
		assertFalse(clean.hasDamage());
		assertEquals(4, clean.lookup(P));
		assertEquals(1, clean.lookup(P, CableLayer.ENERGY_COPPER));
	}

	@Test
	void aCrcMismatchInVersionTwoIsWrittenBackWithItsStoredVersion() {
		Fields good = fields(2, new int[] {entry(P, CableLayer.ENERGY_COPPER, 1)}, new int[0]);
		Fields bad = new Fields(2, good.gen(), good.logIdMsb(), good.logIdLsb(), good.logSeq(), good.crc() ^ 1, good.cells(), good.damaged(), List.of());
		CableChunkData data = CableChunkData.decode(bad, HEIGHT);
		assertTrue(data.chunkDamaged());
		assertEquals(bad, data.encode(), "the stored version, entries and CRC, unchanged");
	}

	@Test
	void unknownVersionsAreNotReadable() {
		assertTrue(CableChunkData.readable(1));
		assertTrue(CableChunkData.readable(2));
		assertFalse(CableChunkData.readable(3));
		assertFalse(CableChunkData.readable(0));
		assertThrows(IllegalArgumentException.class, () -> CableChunkData.decode(fields(3, new int[0], new int[0]), HEIGHT));
	}

	@Test
	void theCapRefusesNewCellsOnlyAndIsPerLayer() {
		CableChunkData data = CableChunkData.explicitEmpty(LOG);
		int[] cells = new int[CableChunkData.CAP];
		for (int i = 0; i < CableChunkData.CAP; i++) {
			cells[i] = entry(i, CableLayer.NETWORK, 0);
		}
		data = CableChunkData.decode(fields(1, cells, new int[0]), HEIGHT);
		assertEquals(CableChunkData.CAP, data.cellCount());
		assertFalse(data.overCap());
		assertFalse(data.fits(CableLayer.NETWORK, 1));
		assertTrue(data.fits(CableLayer.NETWORK, 0));
		int next = CableChunkData.CAP;
		CableChunkData full = data;
		assertThrows(IllegalStateException.class, () -> full.withCell(next, 1), "a new cell is refused");
		assertEquals(0b000011, full.withCell(5, 0b000011).lookup(5), "changing an existing cell is allowed");
		assertEquals(CableChunkData.CAP - 1, full.withoutCell(5).cellCount(), "removal is allowed");
		assertEquals(1, full.withCell(next, CableLayer.ENERGY_COPPER, 0).cellCount(CableLayer.ENERGY_COPPER), "another layer has its own cap");
	}

	@Test
	void dataOverTheCapIsKeptUsedAndWrittenBackWhole() {
		int n = CableChunkData.CAP + 4;
		int[] cells = new int[n];
		for (int i = 0; i < n; i++) {
			cells[i] = entry(i, CableLayer.NETWORK, i % 2);
		}
		Fields f = fields(1, cells, new int[0]);
		CableChunkData data = CableChunkData.decode(f, HEIGHT);
		assertEquals(n, data.cellCount(), "nothing cut");
		assertTrue(data.overCap());
		assertTrue(data.overCap(CableLayer.NETWORK));
		assertFalse(data.overCap(CableLayer.ENERGY_COPPER));
		assertEquals(1, data.lookup(n - 1), "the cells past the cap are real cells");
		assertFalse(data.chunkDamaged(), "over the cap is not damage");
		assertEquals(f, data.encode(), "written back whole");
		assertThrows(IllegalStateException.class, () -> data.withCell(n, 0));
		assertEquals(n - 1, data.withoutCell(0).cellCount());
	}

	@Test
	void cellCountCountsAPositionZeroCell() {
		CableChunkData data = CableChunkData.explicitEmpty(LOG).withCell(0, 1).withCell(0, CableLayer.ENERGY_COPPER, 1)
				.withCell(1, CableLayer.ENERGY_REINFORCED, 1);
		assertEquals(1, data.cellCount(CableLayer.NETWORK));
		assertEquals(1, data.cellCount(CableLayer.ENERGY_COPPER));
		assertEquals(1, data.cellCount(CableLayer.ENERGY_REINFORCED));
		assertArrayEquals(new int[] {0}, data.cellKeys(CableLayer.ENERGY_COPPER));
	}

	@Test
	void layerIds() {
		assertEquals(CableLayer.NETWORK, CableLayer.byId(0));
		assertEquals(CableLayer.ENERGY_COPPER, CableLayer.byId(1));
		assertEquals(CableLayer.ENERGY_REINFORCED, CableLayer.byId(2));
		for (int id = 0; id < CableLayer.ID_SPACE; id++) {
			assertEquals(id, CableLayer.byId(id).id());
			assertEquals(id > 2, CableLayer.byId(id).addon(), "ids 3 to 7 are other mods' cables");
		}
	}
}
