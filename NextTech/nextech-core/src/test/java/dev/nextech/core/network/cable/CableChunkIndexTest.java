package dev.nextech.core.network.cable;

import dev.nextech.core.network.cable.CableChunkIndex.Problem;
import dev.nextech.core.network.cable.CableLogView.State;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The simplified cable chunk index: atomic rewrite, CRC, fail-closed recovery. */
final class CableChunkIndexTest {
	static final String DIM = "minecraft:overworld";

	@Test
	void createAddReopen() throws IOException {
		SimFs fs = new SimFs();
		CableChunkIndex index = CableChunkIndex.open(fs, DIM);
		assertEquals(State.READY, index.state());
		assertEquals(Problem.CREATED, index.problem());
		assertEquals(0, index.add(3, -4));
		assertEquals(1, index.add(5, 5));
		assertEquals(0, index.add(3, -4));
		CableChunkIndex again = CableChunkIndex.open(fs.image(false), DIM);
		assertEquals(State.READY, again.state());
		assertEquals(index.logId(), again.logId());
		assertEquals(2, again.anchoredCount());
		assertEquals(CablePos.chunkKey(5, 5), again.chunkAt(1));
		assertTrue(again.contains(3, -4));
	}

	@Test
	void crashAtEveryWriteStepKeepsAConsistentIndex() throws IOException {
		for (int at = 0; at < 6; at++) {
			for (boolean keep : new boolean[] {false, true}) {
				SimFs fs = new SimFs();
				CableChunkIndex index = CableChunkIndex.open(fs, DIM);
				index.add(1, 1);
				fs.crashAt = fs.ops + at;
				boolean acknowledged;
				try {
					index.add(2, 2);
					acknowledged = true;
				} catch (IOException | RuntimeException e) {
					acknowledged = false;
				}
				CableChunkIndex again = CableChunkIndex.open(fs.image(keep), DIM);
				String where = "crash " + at + " keep " + keep;
				assertEquals(State.READY, again.state(), where);
				assertTrue(again.contains(1, 1), where);
				if (acknowledged) {
					assertTrue(again.contains(2, 2), where);
				}
			}
		}
	}

	@Test
	void corruptionDegradesAndResetRecovers() throws IOException {
		SimFs fs = new SimFs();
		CableChunkIndex.open(fs, DIM).add(1, 1);
		byte[] bytes = fs.bytes(CableChunkIndex.FILE);
		bytes[bytes.length - 10] ^= 1;
		fs.damage(CableChunkIndex.FILE, bytes);
		CableChunkIndex index = CableChunkIndex.open(fs, DIM);
		assertEquals(State.DEGRADED, index.state());
		assertEquals(Problem.CORRUPT, index.problem());
		assertFalse(index.recordsTrusted());
		assertThrows(IOException.class, () -> index.add(2, 2));
		UUID before = index.logId();
		index.reset();
		assertEquals(State.READY, index.state());
		assertNotEquals(before, index.logId());
		assertEquals(0, index.add(2, 2));
	}

	@Test
	void otherDimensionDegrades() throws IOException {
		SimFs fs = new SimFs();
		CableChunkIndex.open(fs, DIM).add(1, 1);
		assertEquals(Problem.DIMENSION_MISMATCH, CableChunkIndex.open(fs, "minecraft:the_nether").problem());
	}

	@Test
	void writeFailureFailsClosed() throws IOException {
		SimFs fs = new SimFs();
		CableChunkIndex index = CableChunkIndex.open(fs, DIM);
		fs.failOn = op -> op.startsWith("move:");
		assertThrows(IOException.class, () -> index.add(1, 1));
		assertEquals(State.FAILED, index.state());
		assertFalse(index.contains(1, 1));
		assertTrue(index.recordsTrusted());
		fs.failOn = op -> false;
		assertThrows(IOException.class, () -> index.add(1, 1));
	}

	@Test
	void realFileSystem(@TempDir Path dir) throws IOException {
		CableChunkIndex index = CableChunkIndex.open(new NioCableLogFiles(dir), DIM);
		index.add(7, 8);
		CableChunkIndex again = CableChunkIndex.open(new NioCableLogFiles(dir), DIM);
		assertEquals(State.READY, again.state());
		assertTrue(again.contains(7, 8));
	}
}
