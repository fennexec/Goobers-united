package dev.nextech.core.network.cable;

import dev.nextech.core.network.cable.CableChunkClassifier.Reason;
import dev.nextech.core.network.cable.CableChunkClassifier.Result;
import dev.nextech.core.network.cable.CableChunkClassifier.Status;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whether a chunk's cable data may be used, checked against the log (F1 and the completeness correction). */
final class CableChunkClassifierTest {
	static final UUID LOG = new UUID(1, 2);

	static final class FakeLog implements CableLogView {
		State state = State.READY;
		UUID id = LOG;
		final List<Long> records = new ArrayList<>();

		FakeLog record(int cx, int cz) {
			records.add(CablePos.chunkKey(cx, cz));
			return this;
		}

		@Override
		public State state() {
			return state;
		}

		@Override
		public UUID logId() {
			return id;
		}

		@Override
		public long anchoredCount() {
			return records.size();
		}

		@Override
		public long chunkAt(long seq) {
			return seq >= 0 && seq < records.size() ? records.get((int) seq) : Long.MIN_VALUE;
		}

		@Override
		public boolean contains(int cx, int cz) {
			return records.contains(CablePos.chunkKey(cx, cz));
		}
	}

	static CableChunkData cells(long seq, UUID id) {
		return CableChunkData.explicitEmpty(id).withCell(CableChunkData.localKey(0, 0, 64), 0).withLog(seq, id);
	}

	@Test
	void notLoadedIsUnknown() {
		assertEquals(Reason.NOT_LOADED, CableChunkClassifier.classify(false, null, 0, 0, new FakeLog()).reason());
	}

	@Test
	void missingAttachmentIsEmptyOnlyWhenTheTrustedLogDoesNotListTheChunk() {
		FakeLog log = new FakeLog().record(3, 4);
		assertEquals(Status.KNOWN_EMPTY, CableChunkClassifier.classify(true, null, 0, 0, log).status());
		assertEquals(Reason.MISSING, CableChunkClassifier.classify(true, null, 3, 4, log).reason());
		for (CableLogView.State untrusted : List.of(CableLogView.State.DEGRADED, CableLogView.State.UNAVAILABLE)) {
			log.state = untrusted;
			assertEquals(Reason.LOG_UNTRUSTED, CableChunkClassifier.classify(true, null, 0, 0, log).reason());
		}
		for (CableLogView.State trusted : List.of(CableLogView.State.AWAITING_ID, CableLogView.State.FAILED)) {
			log.state = trusted;
			assertEquals(Status.KNOWN_EMPTY, CableChunkClassifier.classify(true, null, 0, 0, log).status());
		}
	}

	@Test
	void matchingRecordIsKnown() {
		FakeLog log = new FakeLog().record(9, 9).record(5, -6);
		Result result = CableChunkClassifier.classify(true, cells(1, LOG), 5, -6, log);
		assertEquals(Status.KNOWN, result.status());
		assertFalse(result.degradeLog());
	}

	@Test
	void recordOfAnotherChunkIsAMismatchEvenWhenWithinTheCount() {
		FakeLog log = new FakeLog().record(9, 9).record(5, -6);
		Result result = CableChunkClassifier.classify(true, cells(0, LOG), 5, -6, log);
		assertEquals(Reason.LOG_MISMATCH, result.reason());
		assertTrue(result.degradeLog());
	}

	@Test
	void sameCoordinatesInAnotherDimensionAreAMismatch() {
		// each dimension has its own log and id: data whose id is another dimension's log does not match
		FakeLog overworld = new FakeLog().record(5, -6);
		Result result = CableChunkClassifier.classify(true, cells(0, new UUID(7, 7)), 5, -6, overworld);
		assertEquals(Reason.LOG_MISMATCH, result.reason());
		assertTrue(result.degradeLog());
	}

	@Test
	void sequenceBeyondTheAnchoredCountOrNegativeIsAMismatch() {
		FakeLog log = new FakeLog().record(5, -6);
		assertEquals(Reason.LOG_MISMATCH, CableChunkClassifier.classify(true, cells(1, LOG), 5, -6, log).reason());
		assertEquals(Reason.LOG_MISMATCH, CableChunkClassifier.classify(true, cells(-1, LOG), 5, -6, log).reason());
	}

	@Test
	void cellsWithoutARecordAreAMismatch() {
		CableChunkData noRecord = CableChunkData.explicitEmpty(LOG).withCell(CableChunkData.localKey(0, 0, 64), 0);
		Result result = CableChunkClassifier.classify(true, noRecord, 0, 0, new FakeLog());
		assertEquals(Reason.LOG_MISMATCH, result.reason());
		assertTrue(result.degradeLog());
	}

	@Test
	void explicitEmptyIsKnownWithoutTheLog() {
		FakeLog log = new FakeLog();
		log.state = CableLogView.State.DEGRADED;
		assertEquals(Status.KNOWN, CableChunkClassifier.classify(true, CableChunkData.explicitEmpty(LOG), 0, 0, log).status());
	}

	@Test
	void untrustedLogCannotCheckButDoesNotHideKnownData() {
		FakeLog log = new FakeLog();
		log.state = CableLogView.State.DEGRADED;
		Result result = CableChunkClassifier.classify(true, cells(42, new UUID(9, 9)), 0, 0, log);
		assertEquals(Status.KNOWN, result.status());
		assertFalse(result.degradeLog());
	}

	@Test
	void chunkDamageIsUnknownWithoutDegradingTheLog() {
		Result result = CableChunkClassifier.classify(true, CableChunkData.opaque("v2"), 0, 0, new FakeLog());
		assertEquals(Reason.DAMAGED, result.reason());
		assertFalse(result.degradeLog());
	}
}
