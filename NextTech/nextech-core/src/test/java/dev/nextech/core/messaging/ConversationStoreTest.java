package dev.nextech.core.messaging;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConversationStoreTest {
	static final UUID A = new UUID(0, 1);
	static final UUID B = new UUID(0, 2);

	private static UUID peer(int i) {
		return new UUID(1, i);
	}

	private static ChatMessage only(ConversationStore s, UUID peer) {
		return s.get(ConversationId.device(peer)).orElseThrow().messages().getLast();
	}

	@Test
	void statusTransitionsAreExplicit() {
		java.util.Map<MessageStatus, java.util.Set<MessageStatus>> allowed = java.util.Map.of(
				MessageStatus.SENDING, java.util.Set.of(MessageStatus.DELIVERED, MessageStatus.QUEUED, MessageStatus.FAILED, MessageStatus.EXPIRED),
				MessageStatus.QUEUED, java.util.Set.of(MessageStatus.SENDING, MessageStatus.FAILED, MessageStatus.EXPIRED, MessageStatus.DELIVERED),
				MessageStatus.FAILED, java.util.Set.of(MessageStatus.SENDING, MessageStatus.QUEUED, MessageStatus.DELIVERED),
				MessageStatus.EXPIRED, java.util.Set.of(MessageStatus.DELIVERED),
				MessageStatus.UNREAD, java.util.Set.of(MessageStatus.READ),
				MessageStatus.DELIVERED, java.util.Set.of(),
				MessageStatus.READ, java.util.Set.of());
		for (MessageStatus from : MessageStatus.values()) {
			for (MessageStatus to : MessageStatus.values()) {
				assertEquals(allowed.get(from).contains(to), from.canBecome(to), from + " -> " + to);
			}
		}
		assertEquals(List.of(MessageStatus.SENDING, MessageStatus.QUEUED), java.util.Arrays.stream(MessageStatus.values()).filter(MessageStatus::pending).toList());
		ChatMessage delivered = new ChatMessage(1, true, "x", 0, MessageStatus.DELIVERED, "", "", "");
		assertThrows(IllegalStateException.class, () -> delivered.to(MessageStatus.FAILED, "late"));
		assertThrows(IllegalArgumentException.class, () -> new ChatMessage(1, true, "x", 0, MessageStatus.READ, "", "", ""),
				"a sent message can never be read");
	}

	@Test
	void sendingThenDeliveredOrFailedWithItsReason() {
		ConversationStore s = ConversationStore.empty();
		ChatMessage m = s.send(A, "lab", "10.0.0.2", "hello", 5, true).message().orElseThrow();
		assertEquals(MessageStatus.SENDING, m.status());
		assertEquals(List.of(new ConversationStore.Pending(A, m.id())), s.sending());
		assertFalse(s.delivered(B, m.id()), "a receipt from another laptop changes nothing");
		assertTrue(s.delivered(A, m.id()));
		assertEquals(MessageStatus.DELIVERED, only(s, A).status());
		assertFalse(s.failed(A, m.id(), "late"), "delivered is final");
		ChatMessage second = s.send(A, "lab", "10.0.0.2", "again", 6, true).message().orElseThrow();
		assertTrue(second.id() > m.id(), "numbers increase");
		assertTrue(s.failed(A, second.id(), "offline or unloaded"));
		assertEquals("offline or unloaded", only(s, A).reason());
		assertTrue(s.delivered(A, second.id()), "a late receipt from the intended laptop still delivers it (it was stored there)");
	}

	@Test
	void retryKeepsTheMessageAndItsNumber() {
		ConversationStore s = ConversationStore.empty();
		ChatMessage m = s.send(A, "lab", "", "hello", 5, true).message().orElseThrow();
		s.failed(A, m.id(), "unreachable");
		ChatMessage again = s.retry(A, m.id(), 0, true).orElseThrow();
		assertEquals(m.id(), again.id());
		assertEquals(m.text(), again.text());
		assertEquals(m.time(), again.time());
		assertEquals(MessageStatus.SENDING, again.status());
		assertEquals("", again.reason());
		assertEquals(1, s.messageCount(), "no second copy");
		assertTrue(s.retry(A, m.id(), 0, true).isEmpty(), "only a failed message can be retried");
		s.delivered(A, m.id());
		assertTrue(s.retry(A, m.id(), 0, true).isEmpty());
		assertTrue(s.retry(B, m.id(), 0, true).isEmpty(), "another conversation's number");
	}

	@Test
	void incomingAreUnreadAndRepeatsAreNotStoredTwice() {
		ConversationStore s = ConversationStore.empty();
		assertEquals(ConversationStore.Received.NEW, s.receive(A, "desk", "10.0.0.1", 7, "hi", 1));
		assertEquals(ConversationStore.Received.REPEAT, s.receive(A, "desk", "10.0.0.1", 7, "hi", 2), "the same number again");
		assertEquals(ConversationStore.Received.NEW, s.receive(B, "other", "10.0.0.3", 7, "hi", 2), "same number, another sender");
		assertEquals(ConversationStore.Received.NEW, s.receive(A, "desk", "", 0, "old style", 3));
		assertEquals(ConversationStore.Received.NEW, s.receive(A, "desk", "", 0, "old style", 4), "no number: never a repeat");
		assertEquals(4, s.messageCount());
		assertEquals(4, s.unread());
		assertEquals(3, s.markRead(ConversationId.device(A)));
		assertEquals(1, s.unread());
		assertEquals(0, s.markRead(ConversationId.device(new UUID(9, 9))), "an unknown conversation");
	}

	@Test
	void theConversationIsTheDeviceNotTheName() {
		ConversationStore s = ConversationStore.empty();
		s.receive(A, "lab", "", 1, "from A", 1);
		s.receive(B, "lab", "", 1, "from B, renamed to look like A", 2);
		assertEquals(2, s.conversations().size(), "same name, two devices, two conversations");
		s.receive(A, "lab-renamed", "", 2, "A again", 3);
		assertEquals("lab-renamed", s.get(ConversationId.device(A)).orElseThrow().name(), "the name follows the device");
		assertEquals(2, s.get(ConversationId.device(A)).orElseThrow().messages().size());
	}

	@Test
	void activityOrdersConversations() {
		ConversationStore s = ConversationStore.empty();
		s.receive(A, "a", "", 1, "1", 1);
		s.receive(B, "b", "", 1, "2", 2);
		assertEquals(List.of(ConversationId.device(A), ConversationId.device(B)), s.conversations().stream().map(Conversation::id).toList());
		s.send(A, "a", "", "3", 3, true);
		assertEquals(ConversationId.device(A), s.conversations().getLast().id(), "most recent last");
		s.delivered(A, 1);
		s.markRead(ConversationId.device(B));
		assertEquals(ConversationId.device(A), s.conversations().getLast().id(), "status changes do not reorder");
	}

	@Test
	void messageBoundEvictsTheOldestOfTheLeastRecentConversation() {
		ConversationStore s = ConversationStore.empty();
		s.receive(A, "a", "", 1, "a-first", 0);
		for (int i = 0; i < ConversationStore.MAX_MESSAGES; i++) {
			s.receive(B, "b", "", i + 1, "b" + i, i + 1);
		}
		assertEquals(ConversationStore.MAX_MESSAGES, s.messageCount());
		assertTrue(s.get(ConversationId.device(A)).isEmpty(), "A's only message went first, and A with it");
		s.receive(peer(5), "c", "", 1, "c", 200);
		assertEquals(ConversationStore.MAX_MESSAGES, s.messageCount());
		assertEquals("b1", s.get(ConversationId.device(B)).orElseThrow().messages().getFirst().text(), "then B's oldest");
	}

	@Test
	void conversationBoundEvictsTheLeastRecent() {
		ConversationStore s = ConversationStore.empty();
		for (int i = 0; i < ConversationStore.MAX_CONVERSATIONS + 3; i++) {
			s.receive(peer(i), "p" + i, "", 1, "m", i);
		}
		assertEquals(ConversationStore.MAX_CONVERSATIONS, s.conversations().size());
		assertTrue(s.get(ConversationId.device(peer(0))).isEmpty());
		assertTrue(s.get(ConversationId.device(peer(2))).isEmpty());
		assertTrue(s.get(ConversationId.device(peer(3))).isPresent());
	}

	@Test
	void sendingMessagesAndTheirConversationsAreNeverEvicted() {
		ConversationStore s = ConversationStore.empty();
		ChatMessage busy = s.send(A, "a", "", "in flight", 0, true).message().orElseThrow();
		for (int i = 0; i < ConversationStore.MAX_MESSAGES + 20; i++) {
			s.receive(peer(i % 20), "p", "", i + 1, "m" + i, i + 1);
		}
		assertTrue(s.get(ConversationId.device(A)).isPresent(), "the busy conversation stays");
		assertEquals(busy.id(), only(s, A).id());
		assertTrue(s.messageCount() <= ConversationStore.MAX_MESSAGES);
		assertTrue(s.conversations().size() <= ConversationStore.MAX_CONVERSATIONS);
		assertTrue(s.delivered(A, busy.id()), "and its receipt still finds it");
	}

	@Test
	void inFlightIsBounded() {
		ConversationStore s = ConversationStore.empty();
		List<ChatMessage> sent = new ArrayList<>();
		for (int i = 0; i < ConversationStore.MAX_IN_FLIGHT; i++) {
			sent.add(s.send(peer(i), "p", "", "m", i, true).message().orElseThrow());
		}
		assertTrue(s.send(A, "a", "", "one too many", 9, true).message().isEmpty());
		s.failed(peer(0), sent.getFirst().id(), "x");
		assertTrue(s.send(A, "a", "", "now there is room", 9, true).message().isPresent());
		assertTrue(s.retry(peer(0), sent.getFirst().id(), 0, true).isEmpty(), "a retry counts too");
	}

	@Test
	void automationAlertsAreOneCopyPerAutomationAndText() {
		ConversationStore s = ConversationStore.empty();
		assertFalse(s.alert("auto:1", "Furnace done", 1));
		assertFalse(s.alert("auto:2", "Furnace done", 2), "another automation");
		assertTrue(s.alert("auto:1", "Furnace done", 3), "a repeat replaces its copy");
		Conversation auto = s.get(ConversationId.AUTOMATION).orElseThrow();
		assertEquals(2, auto.messages().size());
		assertEquals("auto:1", auto.messages().getLast().author());
		assertEquals(3, auto.messages().getLast().time());
		assertFalse(ConversationId.AUTOMATION.replyable());
	}

	@Test
	void loadingFailsInterruptedSendsAndEnforcesTheRules() {
		ConversationId a = ConversationId.device(A);
		List<ChatMessage> messages = new ArrayList<>();
		messages.add(new ChatMessage(4, true, "was sending", 1, MessageStatus.SENDING, "", "", ""));
		messages.add(new ChatMessage(4, true, "same number again", 2, MessageStatus.DELIVERED, "", "", ""));
		messages.add(new ChatMessage(4, false, "incoming 4 is fine", 3, MessageStatus.UNREAD, "", "", ""));
		List<Conversation> saved = new ArrayList<>();
		saved.add(new Conversation(a, "a", "", messages, List.of(4L)));
		saved.add(new Conversation(a, "a twice", "", List.of(), List.of()));
		saved.add(new Conversation(ConversationId.AUTOMATION, "Automation", "",
				List.of(new ChatMessage(1, true, "a sent alert cannot exist", 0, MessageStatus.DELIVERED, "", "", "")), List.of()));
		for (int i = 0; i < 20; i++) {
			List<ChatMessage> many = new ArrayList<>();
			for (int j = 0; j < 10; j++) {
				many.add(new ChatMessage(j + 1, false, "m", j, MessageStatus.READ, "", "", ""));
			}
			saved.add(new Conversation(ConversationId.device(peer(i)), "p", "", many, List.of()));
		}
		ConversationStore s = ConversationStore.load(saved, 1);
		Conversation loaded = s.get(a).orElse(null);
		// a is the least recent: evicted by the bounds; check the rules on a small load instead
		ConversationStore small = ConversationStore.load(saved.subList(0, 3), 1);
		Conversation c = small.get(a).orElseThrow();
		assertEquals(2, c.messages().size(), "a repeated outgoing number is dropped");
		assertEquals(MessageStatus.QUEUED, c.messages().getFirst().status(), "an interrupted send waits again");
		assertEquals(4, c.messages().getFirst().id(), "same number");
		assertEquals(ConversationStore.INTERRUPTED, c.messages().getFirst().reason());
		assertEquals("a", c.name(), "a duplicate conversation is dropped");
		assertTrue(small.get(ConversationId.AUTOMATION).isEmpty(), "a sent message in the automation conversation is dropped (and so the empty conversation)");
		assertEquals(5, small.nextId(), "numbering continues after the highest sent one");
		assertTrue(small.sending().isEmpty());
		assertEquals(1, small.waiting().size());
		// 202 saved messages: the message bound drains the least recent conversations first, but never the one
		// with a waiting message (the interrupted send, queued again): a + 10 others
		assertEquals(ConversationStore.MAX_MESSAGES, s.messageCount());
		assertEquals(11, s.conversations().size());
		assertEquals(ConversationId.device(peer(19)), s.conversations().getLast().id(), "the most recent kept");
		assertTrue(loaded != null && loaded.messages().stream().anyMatch(m -> m.status() == MessageStatus.QUEUED),
				"the conversation with a waiting message is kept");
	}

	@Test
	void deleteAndClear() {
		ConversationStore s = ConversationStore.empty();
		ChatMessage m = s.send(A, "a", "", "x", 1, true).message().orElseThrow();
		assertTrue(s.delete(ConversationId.device(A)));
		assertFalse(s.delivered(A, m.id()), "a receipt for a deleted conversation finds nothing");
		s.receive(B, "b", "", 1, "y", 2);
		s.clear();
		assertEquals(0, s.messageCount());
		assertTrue(s.send(A, "a", "", "z", 3, true).message().orElseThrow().id() > m.id(), "numbers are never reused");
	}

	@Test
	void conversationIdsRoundTripAndRejectGarbage() {
		ConversationId d = ConversationId.device(A);
		assertEquals(Optional.of(d), ConversationId.decode(d.encode()));
		assertEquals(Optional.of(ConversationId.LEGACY), ConversationId.decode("legacy:earlier"));
		assertEquals(Optional.of(ConversationId.AUTOMATION), ConversationId.decode("auto"));
		for (String bad : new String[] {"dev:not-a-uuid", "legacy:other", "", "dev:", null, "AUTO"}) {
			assertEquals(Optional.empty(), ConversationId.decode(bad), bad);
		}
		assertEquals(Optional.of(A), d.device());
		assertTrue(d.replyable());
		assertFalse(ConversationId.LEGACY.replyable());
	}

	@Test
	void fieldsAreBounded() {
		ChatMessage m = new ChatMessage(1, false, "x".repeat(500), 0, MessageStatus.UNREAD, "r".repeat(500), null, null);
		assertEquals(ChatMessage.MAX_TEXT, m.text().length());
		assertEquals(ChatMessage.MAX_REASON, m.reason().length());
		assertEquals("", m.author());
		List<Long> seen = new ArrayList<>();
		for (long i = 0; i < 100; i++) {
			seen.add(i);
		}
		assertEquals(ConversationStore.SEEN, new Conversation(ConversationId.device(A), "n".repeat(100), "", List.of(), seen).seen().size());
	}
}
