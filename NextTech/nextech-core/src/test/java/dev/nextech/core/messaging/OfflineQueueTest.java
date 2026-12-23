package dev.nextech.core.messaging;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** M9.3: the outgoing queue inside {@link ConversationStore}. */
class OfflineQueueTest {
	static final UUID A = new UUID(0, 1);
	static final UUID B = new UUID(0, 2);

	private static UUID peer(int i) {
		return new UUID(3, i);
	}

	private static ChatMessage msg(ConversationStore s, UUID peer, long id) {
		return s.find(peer, id).orElseThrow();
	}

	@Test
	void anUnreachableRecipientQueuesTheMessageWithADeadline() {
		ConversationStore s = ConversationStore.empty();
		ChatMessage m = s.send(A, "lab", "", "hello", 100, false).message().orElseThrow();
		assertEquals(MessageStatus.QUEUED, m.status());
		assertEquals(100 + ConversationStore.LIFETIME, m.expires());
		assertTrue(m.reason().startsWith("waiting"));
		assertEquals(List.of(new ConversationStore.Waiting(A, m.id(), MessageStatus.QUEUED, m.expires())), s.waiting());
		assertTrue(s.sending().isEmpty(), "queued is not in flight");
		assertEquals(MessageStatus.SENDING, s.send(B, "b", "", "now", 100, true).message().orElseThrow().status());
	}

	@Test
	void attemptsKeepTheNumberAndATemporaryFailureWaitsAgain() {
		ConversationStore s = ConversationStore.empty();
		ChatMessage m = s.send(A, "lab", "", "hello", 0, false).message().orElseThrow();
		ChatMessage sending = s.attempt(A, m.id()).orElseThrow();
		assertEquals(m.id(), sending.id());
		assertEquals(m.text(), sending.text());
		assertEquals(m.time(), sending.time());
		assertEquals(m.expires(), sending.expires());
		assertEquals(MessageStatus.SENDING, sending.status());
		assertTrue(s.attempt(A, m.id()).isEmpty(), "already sending: no second attempt");
		assertTrue(s.defer(A, m.id(), "waiting: no receipt yet"));
		assertEquals(MessageStatus.QUEUED, msg(s, A, m.id()).status(), "temporary: queued again, not failed");
		assertEquals("waiting: no receipt yet", msg(s, A, m.id()).reason());
		assertFalse(s.defer(A, m.id(), "x"), "only a sending message waits again");
		assertTrue(s.delivered(A, m.id()), "a receipt while it waits delivers it");
		assertEquals(1, s.messageCount(), "never a second copy");
		assertTrue(s.waiting().isEmpty());
	}

	@Test
	void onlyTheIntendedLaptopsReceiptDelivers() {
		ConversationStore s = ConversationStore.empty();
		ChatMessage m = s.send(A, "lab", "", "hello", 0, false).message().orElseThrow();
		assertFalse(s.delivered(B, m.id()), "another laptop's receipt");
		assertFalse(s.delivered(A, m.id() + 1), "an unrelated number");
		assertEquals(MessageStatus.QUEUED, msg(s, A, m.id()).status());
		assertTrue(s.delivered(A, m.id()));
		assertFalse(s.delivered(A, m.id()), "a second receipt changes nothing");
		assertFalse(s.failed(A, m.id(), "x"), "delivered is final");
	}

	@Test
	void expiryIsDeterministicAndKeepsTheMessage() {
		ConversationStore s = ConversationStore.empty();
		ChatMessage early = s.send(A, "lab", "", "early", 0, false).message().orElseThrow();
		ChatMessage late = s.send(A, "lab", "", "late", 1000, false).message().orElseThrow();
		ChatMessage inFlight = s.send(B, "b", "", "sending", 0, true).message().orElseThrow();
		assertTrue(s.expire(ConversationStore.LIFETIME - 1).isEmpty(), "not yet");
		assertEquals(List.of(new ConversationStore.Pending(A, early.id()), new ConversationStore.Pending(B, inFlight.id())),
				s.expire(ConversationStore.LIFETIME));
		assertEquals(MessageStatus.EXPIRED, msg(s, A, early.id()).status());
		assertEquals(ConversationStore.NOT_IN_TIME, msg(s, A, early.id()).reason());
		assertEquals(MessageStatus.QUEUED, msg(s, A, late.id()).status());
		assertEquals(3, s.messageCount(), "expired messages stay in the conversation");
		assertTrue(s.retry(A, early.id(), ConversationStore.LIFETIME, true).isEmpty(), "an expired message is never retried");
		assertTrue(s.attempt(A, early.id()).isEmpty());
		assertTrue(s.delivered(A, early.id()), "but a late receipt still proves it arrived");
	}

	@Test
	void theQueueIsBoundedAndRefusesInsteadOfDropping() {
		ConversationStore s = ConversationStore.empty();
		for (int i = 0; i < ConversationStore.MAX_PENDING; i++) {
			assertTrue(s.send(peer(i % 4), "p", "", "m" + i, i, false).message().isPresent());
		}
		ConversationStore.Sent refused = s.send(peer(0), "p", "", "one more", 99, false);
		assertTrue(refused.message().isEmpty());
		assertTrue(refused.refusal().contains("queue is full"), refused.refusal());
		assertEquals(ConversationStore.MAX_PENDING, s.waiting().size(), "nothing dropped");
		s.delivered(peer(1), s.waiting().get(1).id());
		assertTrue(s.send(peer(0), "p", "", "now there is room", 100, false).message().isPresent());
	}

	@Test
	void totalWaitingTextIsBounded() {
		ConversationStore s = ConversationStore.empty();
		String full = "x".repeat(ChatMessage.MAX_TEXT);
		for (int i = 0; i < ConversationStore.MAX_PENDING; i++) {
			s.send(A, "a", "", full, i, false);
		}
		assertEquals(ConversationStore.MAX_PENDING_CHARS, s.pendingChars());
		assertTrue(s.send(A, "a", "", "x", 99, false).message().isEmpty());
	}

	@Test
	void waitingMessagesSpanAtMostEightConversations() {
		ConversationStore s = ConversationStore.empty();
		for (int i = 0; i < ConversationStore.MAX_PENDING_CONVERSATIONS; i++) {
			s.send(peer(i), "p", "", "m", i, false);
		}
		ConversationStore.Sent ninth = s.send(peer(99), "p", "", "m", 9, false);
		assertTrue(ninth.message().isEmpty() && ninth.refusal().contains("8 laptops"), ninth.refusal());
		assertTrue(s.send(peer(0), "p", "", "more for a laptop already waited for", 10, false).message().isPresent());
	}

	@Test
	void waitingMessagesAreNeverEvicted() {
		ConversationStore s = ConversationStore.empty();
		ChatMessage queued = s.send(A, "a", "", "waiting", 0, false).message().orElseThrow();
		for (int i = 0; i < ConversationStore.MAX_MESSAGES + 30; i++) {
			s.receive(peer(i % 20), "p", "", i + 1, "m" + i, i + 1);
		}
		assertEquals(MessageStatus.QUEUED, msg(s, A, queued.id()).status());
		assertTrue(s.messageCount() <= ConversationStore.MAX_MESSAGES);
		assertTrue(s.conversations().size() <= ConversationStore.MAX_CONVERSATIONS);
	}

	@Test
	void manualRetryReusesTheNumberAndQueuesWhenUnreachable() {
		ConversationStore s = ConversationStore.empty();
		ChatMessage m = s.send(A, "a", "", "x", 0, true).message().orElseThrow();
		s.failed(A, m.id(), "the laptop no longer exists");
		ChatMessage again = s.retry(A, m.id(), 10, false).orElseThrow();
		assertEquals(m.id(), again.id());
		assertEquals(MessageStatus.QUEUED, again.status());
		assertTrue(s.retry(A, m.id(), 10, true).isEmpty(), "a second click: it is no longer failed");
		assertEquals(1, s.messageCount());
	}

	@Test
	void theWaitingListIsOrderedByNumber() {
		ConversationStore s = ConversationStore.empty();
		long a1 = s.send(A, "a", "", "1", 0, false).message().orElseThrow().id();
		long b1 = s.send(B, "b", "", "2", 1, false).message().orElseThrow().id();
		long a2 = s.send(A, "a", "", "3", 2, false).message().orElseThrow().id();
		assertEquals(List.of(a1, b1, a2), s.waiting().stream().map(ConversationStore.Waiting::id).toList());
	}

	@Test
	void theLowWaterMarkIsTheOldestNumberThatMayBeSentAgain() {
		ConversationStore s = ConversationStore.empty();
		assertEquals(s.nextId(), s.lowWater(A), "nothing for A: the next number");
		ChatMessage first = s.send(A, "a", "", "1", 0, true).message().orElseThrow();
		ChatMessage second = s.send(A, "a", "", "2", 0, true).message().orElseThrow();
		assertEquals(first.id(), s.lowWater(A));
		s.delivered(A, first.id());
		assertEquals(second.id(), s.lowWater(A));
		s.failed(A, second.id(), "x");
		assertEquals(second.id(), s.lowWater(A), "a failed message may be retried by hand");
		s.send(B, "b", "", "other", 0, true);
		assertEquals(second.id(), s.lowWater(A), "per conversation");
	}

	@Test
	void theReceiverRecognisesARepeatAcrossManyMessagesWithinTheWindow() {
		ConversationStore r = ConversationStore.empty();
		assertEquals(ConversationStore.Received.NEW, r.receive(A, "a", "", 10, 10, "first copy (its receipt was lost)", 0));
		for (long id = 11; id < 11 + ConversationStore.SEEN - 1; id++) {
			r.receive(A, "a", "", id, 10, "m" + id, id); // the sender still has 10 waiting: its mark stays 10
		}
		assertEquals(ConversationStore.Received.REPEAT, r.receive(A, "a", "", 10, 10, "first copy again", 999), "63 newer messages later");
		assertEquals(1, r.get(ConversationId.device(A)).orElseThrow().messages().stream().filter(m -> m.id() == 10).count());
	}

	@Test
	void theLowWaterMarkLetsTheReceiverForgetWhatCanNeverComeAgain() {
		ConversationStore r = ConversationStore.empty();
		for (long id = 1; id <= 40; id++) {
			r.receive(A, "a", "", id, id, "m" + id, id); // every message delivered at once: low = its own number
		}
		List<Long> seen = r.get(ConversationId.device(A)).orElseThrow().seen();
		assertEquals(List.of(40L), seen, "everything below the mark is forgotten");
		assertEquals(ConversationStore.Received.REPEAT, r.receive(A, "a", "", 40, 40, "again", 50));
		assertEquals(ConversationStore.Received.NEW, r.receive(B, "b", "", 40, 1, "another sender's 40", 50));
	}

	@Test
	void theRememberedNumbersAreBounded() {
		ConversationStore r = ConversationStore.empty();
		for (long id = 1; id <= 200; id++) {
			r.receive(A, "a", "", id, 1, "m", id); // low stays 1: nothing can be forgotten by the mark
		}
		List<Long> seen = r.get(ConversationId.device(A)).orElseThrow().seen();
		assertEquals(ConversationStore.SEEN, seen.size());
		assertEquals(200 - ConversationStore.SEEN + 1, seen.getFirst(), "the highest are kept");
	}

	@Test
	void loadingQueuesInterruptedSendsAndFailsWhatIsOverTheBounds() {
		ConversationId a = ConversationId.device(A);
		List<ChatMessage> messages = new ArrayList<>();
		for (int i = 1; i <= ConversationStore.MAX_PENDING + 3; i++) {
			messages.add(new ChatMessage(i, true, "m" + i, i, i % 2 == 0 ? MessageStatus.SENDING : MessageStatus.QUEUED, "", "", "", i + 1000));
		}
		messages.add(new ChatMessage(50, true, "delivered", 50, MessageStatus.DELIVERED, "", "", "", 1050));
		ConversationStore s = ConversationStore.load(List.of(new Conversation(a, "a", "", messages, List.of())), 1);
		assertEquals(ConversationStore.MAX_PENDING, s.waiting().size());
		assertTrue(s.sending().isEmpty(), "nothing is in flight after a restart");
		for (long id = 1; id <= ConversationStore.MAX_PENDING; id++) {
			assertEquals(MessageStatus.QUEUED, msg(s, A, id).status(), "the oldest wait: " + id);
		}
		for (long id = ConversationStore.MAX_PENDING + 1; id <= ConversationStore.MAX_PENDING + 3; id++) {
			assertEquals(MessageStatus.FAILED, msg(s, A, id).status(), "the newest over the bound fail, kept: " + id);
			assertEquals(ConversationStore.LOAD_LIMIT, msg(s, A, id).reason());
		}
		assertEquals(MessageStatus.DELIVERED, msg(s, A, 50).status(), "delivered messages are not queued again");
		assertEquals(51, s.nextId());
	}
}
