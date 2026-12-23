package dev.nextech.core.storage;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TransferLogTest {
	static final UUID DEST = new UUID(5, 5);
	static final UUID OTHER = new UUID(6, 6);
	static final StoredFile FILE = new StoredFile(new UUID(1, 1), "notes", FileFormat.TEXT, "hello", List.of(), 1, 1, 3);

	private static UUID t(int n) {
		return new UUID(9, n);
	}

	private static Transfer start(TransferLog log, int n) {
		return log.start(t(n), DEST, "lab", FILE, "notes", "", 10).transfer().orElseThrow();
	}

	@Test
	void transitionsAreExplicit() {
		for (TransferState from : TransferState.values()) {
			for (TransferState to : TransferState.values()) {
				boolean allowed = switch (from) {
					case QUEUED -> to != TransferState.QUEUED;
					case SENDING -> to != TransferState.SENDING;
					case FAILED -> to == TransferState.SENDING || to == TransferState.COMPLETED || to == TransferState.QUEUED;
					case COMPLETED, CANCELLED -> false;
				};
				assertEquals(allowed, from.canBecome(to), from + " -> " + to);
			}
		}
	}

	@Test
	void aTransferRecordsWhatIsSent() {
		TransferLog log = TransferLog.empty();
		Transfer tr = start(log, 1);
		assertEquals(TransferState.SENDING, tr.state());
		assertEquals(DEST, tr.peer());
		assertEquals(FILE.id(), tr.file());
		assertEquals(3, tr.revision(), "tied to the file's revision");
		assertEquals(5, tr.size());
		assertEquals(FileFormat.TEXT, tr.format());
		assertTrue(tr.outgoing());
		assertFalse(log.start(t(1), DEST, "lab", FILE, "notes", "", 11).transfer().isPresent(), "an id is used once");
		assertFalse(log.start(t(2), DEST, "lab", FILE, "../x", "", 11).transfer().isPresent(), "the destination name is checked");
	}

	@Test
	void onlyTheDestinationCompletesIt() {
		TransferLog log = TransferLog.empty();
		start(log, 1);
		assertFalse(log.confirm(t(1), OTHER, 20), "another laptop's confirmation changes nothing");
		assertFalse(log.confirm(t(2), DEST, 20), "an unknown transfer");
		assertEquals(TransferState.SENDING, log.outgoing(t(1)).orElseThrow().state());
		assertTrue(log.confirm(t(1), DEST, 21));
		Transfer done = log.outgoing(t(1)).orElseThrow();
		assertEquals(TransferState.COMPLETED, done.state());
		assertEquals(21, done.finished());
		assertFalse(log.confirm(t(1), DEST, 22), "a repeated confirmation: nothing more");
		assertFalse(log.fail(t(1), "late", 23), "completed is final");
		assertFalse(log.cancel(t(1), 23));
		assertEquals(1, log.list().size(), "one record");
	}

	@Test
	void refusalsFailWithTheReasonAndCanBeRetried() {
		TransferLog log = TransferLog.empty();
		start(log, 1);
		assertFalse(log.refuse(t(1), OTHER, "full", 20), "only the destination refuses");
		assertTrue(log.refuse(t(1), DEST, "not enough storage", 20));
		Transfer f = log.outgoing(t(1)).orElseThrow();
		assertEquals(TransferState.FAILED, f.state());
		assertTrue(f.reason().contains("not enough storage"));
		Transfer again = log.retry(t(1), "", 30).orElseThrow();
		assertEquals(TransferState.SENDING, again.state());
		assertEquals(t(1), again.id(), "the same transfer id");
		assertEquals("", again.reason());
		assertTrue(log.retry(t(1), "", 31).isEmpty(), "only a failed one is retried");
	}

	@Test
	void aLateConfirmationStillCompletesAFailedOne() {
		TransferLog log = TransferLog.empty();
		start(log, 1);
		log.fail(t(1), TransferLog.NO_CONFIRMATION, 40);
		assertTrue(log.confirm(t(1), DEST, 41), "the file is stored there: completed");
	}

	@Test
	void cancelledNeverCompletes() {
		TransferLog log = TransferLog.empty();
		start(log, 1);
		assertTrue(log.cancel(t(1), 15));
		assertFalse(log.confirm(t(1), DEST, 16), "a delayed confirmation does not complete it");
		assertFalse(log.refuse(t(1), DEST, "x", 16));
		assertTrue(log.retry(t(1), "", 17).isEmpty(), "and it is not retried");
		assertEquals(TransferState.CANCELLED, log.outgoing(t(1)).orElseThrow().state());
	}

	@Test
	void recordsAreIndependent() {
		TransferLog log = TransferLog.empty();
		start(log, 1);
		start(log, 2);
		log.confirm(t(1), DEST, 20);
		log.fail(t(2), "unreachable", 20);
		assertEquals(TransferState.COMPLETED, log.outgoing(t(1)).orElseThrow().state());
		assertEquals(TransferState.FAILED, log.outgoing(t(2)).orElseThrow().state());
		assertEquals("unreachable", log.outgoing(t(2)).orElseThrow().reason());
	}

	@Test
	void activeAndRecordsAreBounded() {
		TransferLog log = TransferLog.empty();
		for (int i = 0; i < TransferLog.MAX_ACTIVE; i++) {
			start(log, i);
		}
		assertTrue(log.start(t(99), DEST, "lab", FILE, "notes", "", 1).refusal().contains("already sending"));
		log.fail(t(0), "x", 2);
		assertTrue(log.start(t(98), DEST, "lab", FILE, "notes", "", 2).transfer().isPresent(), "room again");
		assertTrue(log.retry(t(0), "", 3).isEmpty(), "a retry also needs room");
		for (int i = 0; i < 3; i++) {
			log.fail(t(i + 1), "x", 4);
		}
		for (int i = 100; i < 100 + TransferLog.MAX_RECORDS * 2; i++) {
			log.received(new Transfer(t(i), false, OTHER, "lab", new UUID(2, i), 1, "in" + i, FileFormat.TEXT, 1, TransferState.COMPLETED, "", 0, i, i));
		}
		assertEquals(TransferLog.MAX_RECORDS, log.list().size());
		assertEquals(1, log.active().size(), "the one being sent is never dropped");
	}

	@Test
	void incomingRecordsAreKeyedBySenderAndId() {
		TransferLog log = TransferLog.empty();
		Transfer in = new Transfer(t(1), false, OTHER, "lab", new UUID(2, 2), 1, "x", FileFormat.TEXT, 1, TransferState.COMPLETED, "", 0, 5, 5);
		log.received(in);
		assertTrue(log.incoming(OTHER, t(1)).isPresent());
		assertTrue(log.incoming(DEST, t(1)).isEmpty(), "another sender's id is another transfer");
		assertThrows(IllegalArgumentException.class, () -> log.received(in), "recorded once");
		assertThrows(IllegalArgumentException.class, () -> new Transfer(t(3), false, OTHER, "lab", new UUID(2, 2), 1, "x", FileFormat.TEXT, 1,
				TransferState.SENDING, "", 0, 5, 0), "an incoming transfer is only recorded once stored");
	}

	@Test
	void attemptsAreCounted() {
		TransferLog log = TransferLog.empty();
		start(log, 1);
		log.sent(t(1));
		assertEquals(2, log.sent(t(1)).orElseThrow().attempts());
		log.fail(t(1), "x", 3);
		assertTrue(log.sent(t(1)).isEmpty(), "not being sent");
		assertEquals(0, log.retry(t(1), "", 4).orElseThrow().attempts(), "a retry starts a new try");
	}

	@Test
	void loadLetsInterruptedTransfersWaitAndKeepsFinishedOnes() {
		TransferLog log = TransferLog.empty();
		start(log, 1);
		start(log, 2);
		log.confirm(t(2), DEST, 20);
		start(log, 3);
		log.cancel(t(3), 21);
		List<Transfer> saved = new ArrayList<>(log.export());
		saved.add(saved.get(1)); // a repeated record
		TransferLog back = TransferLog.load(saved);
		assertEquals(3, back.list().size());
		assertEquals(TransferState.QUEUED, back.outgoing(t(1)).orElseThrow().state());
		assertEquals(TransferLog.INTERRUPTED, back.outgoing(t(1)).orElseThrow().reason());
		assertEquals(TransferState.COMPLETED, back.outgoing(t(2)).orElseThrow().state(), "completed never becomes active again");
		assertEquals(TransferState.CANCELLED, back.outgoing(t(3)).orElseThrow().state());
		assertTrue(back.active().isEmpty());
	}

	@Test
	void waitingOnesAreSentLaterOrExpire() {
		TransferLog log = TransferLog.empty();
		assertEquals(TransferState.QUEUED, log.start(t(1), DEST, "lab", FILE, "notes", "away", 10).transfer().orElseThrow().state());
		assertTrue(log.active().isEmpty());
		assertEquals("away", log.waiting().getFirst().reason());
		assertEquals(TransferState.SENDING, log.resume(t(1), 50).orElseThrow().state());
		assertTrue(log.resume(t(1), 51).isEmpty(), "sent once");
		assertTrue(log.hold(t(1), "no answer", 60), "and waits again");
		assertTrue(log.expire(10 + TransferLog.LIFETIME - 1).isEmpty(), "the deadline counts from the start");
		assertEquals(1, log.expire(10 + TransferLog.LIFETIME).size());
		assertEquals(TransferLog.EXPIRED, log.outgoing(t(1)).orElseThrow().reason());
		assertEquals(TransferState.QUEUED, log.retry(t(1), "away", 90_000).orElseThrow().state());
		assertTrue(log.expire(90_001).isEmpty(), "a retry has a new deadline");
		assertTrue(log.confirm(t(1), DEST, 90_002), "stored there after all");
		assertFalse(log.hold(t(1), "x", 90_003), "completed is final");
	}

	@Test
	void waitingOnesAreBoundedAndNeverDropped() {
		TransferLog log = TransferLog.empty();
		for (int i = 0; i < TransferLog.MAX_QUEUED; i++) {
			assertTrue(log.start(t(i), DEST, "lab", FILE, "notes", "away", 1).transfer().isPresent());
		}
		assertTrue(log.start(t(50), DEST, "lab", FILE, "notes", "away", 1).refusal().contains("waiting already"));
		for (int i = 100; i < 200; i++) {
			log.received(new Transfer(t(i), false, OTHER, "lab", new UUID(2, i), 1, "in" + i, FileFormat.TEXT, 1, TransferState.COMPLETED, "", 0, i, i));
		}
		assertEquals(TransferLog.MAX_QUEUED, log.waiting().size());
		assertTrue(log.cancel(t(0), 5));
		List<Transfer> many = new ArrayList<>();
		for (int i = 0; i < TransferLog.MAX_RECORDS; i++) {
			many.add(new Transfer(t(i), true, DEST, "lab", new UUID(2, i), 1, "x", FileFormat.TEXT, 1, TransferState.QUEUED, "", 0, i, 0));
		}
		TransferLog back = TransferLog.load(many);
		assertEquals(TransferLog.MAX_QUEUED + TransferLog.MAX_ACTIVE, back.waiting().size(), "edited data cannot fill the log");
		back.received(new Transfer(t(99), false, OTHER, "lab", new UUID(2, 99), 1, "in", FileFormat.TEXT, 1, TransferState.COMPLETED, "", 0, 1, 1));
		assertEquals(TransferLog.MAX_RECORDS, back.list().size());
	}
}
