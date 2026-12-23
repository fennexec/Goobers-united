package dev.nextech.core.network.cable;

import dev.nextech.core.network.cable.CableChunkData.Fields;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The chunk attachment format: damage is kept, never silently cleaned (F1). */
final class CableChunkDataTest {
	static final UUID LOG = new UUID(0x1234, 0x5678);
	static final int HEIGHT = 384;

	static int entry(int key, int mask) {
		return key | mask << 20;
	}

	static CableChunkData sample() {
		return CableChunkData.explicitEmpty(LOG)
				.withCell(CableChunkData.localKey(1, 2, 70), 0b000011)
				.withCell(CableChunkData.localKey(3, 4, 5), 0b110000)
				.withLog(7, LOG);
	}

	@Test
	void roundTripsExactly() {
		CableChunkData data = sample();
		Fields fields = data.encode();
		CableChunkData back = CableChunkData.decode(fields, HEIGHT);
		assertEquals(fields, back.encode());
		assertEquals(0b000011, back.lookup(CableChunkData.localKey(1, 2, 70)));
		assertEquals(CableChunkData.NO_CELL, back.lookup(CableChunkData.localKey(0, 0, 0)));
		assertEquals(7, back.logSeq());
		assertEquals(LOG, back.logId());
		assertFalse(back.hasDamage());
		assertTrue(back.dependsOnLog());
	}

	@Test
	void explicitEmptyDoesNotDependOnTheLog() {
		CableChunkData empty = CableChunkData.decode(CableChunkData.explicitEmpty(LOG).encode(), HEIGHT);
		assertFalse(empty.dependsOnLog());
		assertEquals(0, empty.cellCount());
		assertEquals(CableChunkData.NO_SEQ, empty.logSeq());
	}

	@Test
	void crcCoversTheSequence() {
		Fields f = sample().encode();
		Fields changedSeq = new Fields(f.version(), f.gen(), f.logIdMsb(), f.logIdLsb(), f.logSeq() + 1, f.crc(), f.cells(),
				f.damaged(), f.opaqueDamaged());
		CableChunkData data = CableChunkData.decode(changedSeq, HEIGHT);
		assertTrue(data.crcMismatch());
		assertTrue(data.chunkDamaged());
	}

	@Test
	void crcMismatchIsWrittenBackVerbatim() {
		Fields f = sample().encode();
		int[] cells = f.cells();
		cells[0] ^= 1 << 20; // flip a mask bit
		Fields bad = new Fields(f.version(), f.gen(), f.logIdMsb(), f.logIdLsb(), f.logSeq(), f.crc(), cells, f.damaged(),
				f.opaqueDamaged());
		CableChunkData data = CableChunkData.decode(bad, HEIGHT);
		assertTrue(data.chunkDamaged());
		assertEquals(bad, data.encode(), "a save never turns damaged data into clean data");
		assertThrows(IllegalStateException.class, () -> data.withCell(CableChunkData.localKey(9, 9, 9), 0));
		assertThrows(IllegalStateException.class, () -> data.withLog(1, LOG));
		assertThrows(IllegalStateException.class, () -> data.repairPosition(CableChunkData.localKey(1, 2, 70), 0));
		CableChunkData repaired = data.repairChunk();
		assertFalse(repaired.chunkDamaged());
		assertEquals(2, repaired.cellCount(), "chunk repair keeps every clean cell");
	}

	@Test
	void reservedBitsAndOutOfRangeYAreKeptAsDamage() {
		int good = entry(CableChunkData.localKey(1, 1, 1), 3);
		int reserved = entry(CableChunkData.localKey(2, 2, 2), 3) | 1 << 27;
		int tooHigh = entry(CableChunkData.localKey(3, 3, 400), 3);
		int[] cells = {good, reserved, tooHigh};
		Fields f = new Fields(CableChunkData.V1, 1, LOG.getMostSignificantBits(), LOG.getLeastSignificantBits(), 0,
				CableChunkData.crc(CableChunkData.V1, 1, LOG.getMostSignificantBits(), LOG.getLeastSignificantBits(), 0, cells), cells,
				new int[0], List.of());
		CableChunkData data = CableChunkData.decode(f, HEIGHT);
		assertFalse(data.crcMismatch());
		assertTrue(data.chunkDamaged(), "an entry without a usable position makes the whole chunk unknown");
		assertEquals(1, data.cellCount());
		assertEquals(CableChunkData.DAMAGED, data.lookup(CableChunkData.localKey(3, 3, 400)));
		CableChunkData encoded = CableChunkData.decode(data.encode(), HEIGHT);
		assertEquals(2, encoded.damagedEntries().length, "damage survives a save");
		assertTrue(encoded.chunkDamaged());

		CableChunkData repaired = data.repairChunk();
		assertFalse(repaired.chunkDamaged());
		assertArrayEquals(new int[] {tooHigh}, repaired.damagedEntries(), "positioned damage stays until repaired");
		assertEquals(CableChunkData.DAMAGED, repaired.lookup(CableChunkData.localKey(3, 3, 400)));
	}

	@Test
	void duplicatePositionsAreBothDamagedAndRepairedPerPosition() {
		int key = CableChunkData.localKey(5, 5, 10);
		int other = CableChunkData.localKey(6, 6, 10);
		int[] cells = {entry(key, 1), entry(key, 2), entry(other, 3)};
		Fields f = new Fields(CableChunkData.V1, 1, LOG.getMostSignificantBits(), LOG.getLeastSignificantBits(), 0,
				CableChunkData.crc(CableChunkData.V1, 1, LOG.getMostSignificantBits(), LOG.getLeastSignificantBits(), 0, cells), cells,
				new int[0], List.of());
		CableChunkData data = CableChunkData.decode(f, HEIGHT);
		assertFalse(data.chunkDamaged());
		assertEquals(CableChunkData.DAMAGED, data.lookup(key));
		assertEquals(3, data.lookup(other));
		assertThrows(IllegalStateException.class, () -> data.withCell(key, 0));
		CableChunkData fixed = data.repairPosition(key, 2);
		assertEquals(2, fixed.lookup(key));
		assertEquals(3, fixed.lookup(other));
		assertFalse(fixed.hasDamage());
		assertEquals(CableChunkData.NO_CELL, data.repairPosition(key, CableChunkData.NO_CELL).lookup(key));
	}

	@Test
	void opaqueDataIsKeptWholeAndCannotBeEdited() {
		Object raw = new Object();
		CableChunkData data = CableChunkData.opaque(raw);
		assertTrue(data.chunkDamaged());
		assertSame(raw, data.opaqueValue());
		assertNull(data.logId());
		assertThrows(IllegalStateException.class, data::encode);
		assertThrows(IllegalStateException.class, data::repairChunk);
		assertThrows(IllegalArgumentException.class, () -> CableChunkData.decode(
				new Fields(3, 0, 0, 0, 0, 0, new int[0], new int[0], List.of()), HEIGHT));
	}

	@Test
	void opaqueDamagedEntriesMakeTheChunkUnknownUntilChunkRepair() {
		Fields f = sample().encode();
		Fields withOpaque = new Fields(f.version(), f.gen(), f.logIdMsb(), f.logIdLsb(), f.logSeq(), f.crc(), f.cells(),
				f.damaged(), List.of("not an int"));
		CableChunkData data = CableChunkData.decode(withOpaque, HEIGHT);
		assertTrue(data.chunkDamaged());
		assertEquals(withOpaque, data.encode());
		assertFalse(data.repairChunk().chunkDamaged());
	}

	@Test
	void editsAdvanceTheGeneration() {
		CableChunkData data = sample();
		long gen = data.gen();
		assertEquals(gen + 1, data.withoutCell(CableChunkData.localKey(1, 2, 70)).gen());
		assertThrows(IllegalArgumentException.class, () -> data.withCell(0, 64));
		assertThrows(IllegalArgumentException.class, () -> CableChunkData.localKey(16, 0, 0));
	}
}
