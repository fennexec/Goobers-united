package dev.nextech.core.messaging;

import dev.nextech.core.messaging.ConversationStore.Reach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** M9.4: groups, per-recipient delivery and the receiver's group rules, in {@link ConversationStore}. */
class GroupConversationTest {
	static final UUID SELF = new UUID(9, 0);
	static final UUID A = new UUID(9, 1);
	static final UUID B = new UUID(9, 2);
	static final UUID C = new UUID(9, 3);
	static final long NONCE = 77;
	static final UUID G = Group.idFor(SELF, NONCE);
	static final UUID A_GROUP = Group.idFor(A, NONCE);
	static final ConversationId CHAT = ConversationId.group(G);

	private static LinkedHashMap<UUID, Reach> reach(Object... pairs) {
		LinkedHashMap<UUID, Reach> out = new LinkedHashMap<>();
		for (int i = 0; i < pairs.length; i += 2) {
			out.put((UUID) pairs[i], (Reach) pairs[i + 1]);
		}
		return out;
	}

	/** A store owning group G with A (reachable), B (later) and C (reachable). */
	private static ConversationStore owned() {
		ConversationStore s = ConversationStore.empty();
		assertTrue(s.createGroup(NONCE, "Workshop", SELF, reach(A, Reach.NOW, B, Reach.LATER, C, Reach.NOW), "created the group", 0).message().isPresent());
		return s;
	}

	private static Group group(ConversationStore s) {
		return s.get(CHAT).orElseThrow().group();
	}

	private static ChatMessage last(ConversationStore s) {
		return s.get(CHAT).orElseThrow().messages().getLast();
	}

	@Test
	void groupIdentityIsItsIdNotItsName() {
		ConversationStore s = owned();
		Group g = group(s);
		assertEquals(G, g.id());
		assertEquals("Workshop", g.name());
		assertEquals(SELF, g.owner());
		assertEquals(List.of(SELF, A, B, C), g.members(), "owner first, in the order chosen");
		assertEquals("grp:" + G, CHAT.encode());
		assertEquals(java.util.Optional.of(CHAT), ConversationId.decode(CHAT.encode()));
		assertTrue(s.changeGroup(CHAT, SELF, x -> x.withName("  Night   shift ")).isEmpty());
		assertEquals("Night shift", group(s).name());
		assertEquals(G, group(s).id(), "renaming keeps the identity");
		assertTrue(group(s).revision() > g.revision());
	}

	@Test
	void creationIsValidated() {
		ConversationStore s = ConversationStore.empty();
		assertTrue(s.createGroup(NONCE, "x", SELF, reach(), "c", 0).refusal().contains("at least one other"));
		assertTrue(s.createGroup(NONCE, "x", SELF, reach(SELF, Reach.NOW), "c", 0).refusal().contains("already"));
		assertTrue(s.createGroup(NONCE, "   ", SELF, reach(A, Reach.NOW), "c", 0).refusal().contains("name"));
		LinkedHashMap<UUID, Reach> many = new LinkedHashMap<>();
		for (int i = 0; i < Group.MAX_MEMBERS; i++) {
			many.put(new UUID(5, i), Reach.LATER);
		}
		assertTrue(s.createGroup(NONCE, "big", SELF, many, "c", 0).refusal().contains("at most " + Group.MAX_MEMBERS));
		for (int i = 0; i < Group.MAX_GROUPS; i++) {
			assertTrue(s.createGroup(100 + i, "g" + i, SELF, reach(A, Reach.LATER), "c", 0).message().isPresent());
		}
		assertTrue(s.createGroup(NONCE, "one more", SELF, reach(A, Reach.LATER), "c", 0).refusal().contains("at most " + Group.MAX_GROUPS + " groups"));
		assertEquals(Group.MAX_GROUPS, s.groups().size());
	}

	@Test
	void membersAreDistinctAndBounded() {
		Group g = new Group(G, "g", SELF, List.of(A, A, SELF, B), 1, false, 0);
		assertEquals(List.of(SELF, A, B), g.members(), "repeats ignored, owner once and first");
		List<UUID> many = new java.util.ArrayList<>();
		for (int i = 0; i < 20; i++) {
			many.add(new UUID(4, i));
		}
		assertEquals(Group.MAX_MEMBERS, new Group(G, "g", SELF, many, 1, false, 0).members().size());
		assertThrows(IllegalArgumentException.class, () -> new Group(G, "  ", SELF, List.of(A), 1, false, 0));
	}

	@Test
	void eachRecipientHasItsOwnDeliveryState() {
		ConversationStore s = owned();
		ChatMessage m = last(s);
		assertEquals(3, m.deliveries().size());
		assertEquals(MessageStatus.SENDING, m.delivery(A).orElseThrow().status());
		assertEquals(MessageStatus.QUEUED, m.delivery(B).orElseThrow().status());
		assertTrue(s.delivered(CHAT, A, m.id()), "A's receipt");
		ChatMessage after = last(s);
		assertEquals(MessageStatus.DELIVERED, after.delivery(A).orElseThrow().status());
		assertEquals(MessageStatus.QUEUED, after.delivery(B).orElseThrow().status(), "one recipient's receipt never delivers the others");
		assertEquals(MessageStatus.SENDING, after.delivery(C).orElseThrow().status());
		assertEquals(MessageStatus.SENDING, after.status(), "the message as a whole is not delivered");
		assertEquals(1, s.get(CHAT).orElseThrow().messages().size(), "one logical message");
	}

	@Test
	void receiptsChangeOnlyTheirOwnRecipientGroupAndMessage() {
		ConversationStore s = owned();
		long id = last(s).id();
		assertFalse(s.delivered(CHAT, new UUID(1, 1), id), "a device not among the recipients");
		assertFalse(s.delivered(ConversationId.group(new UUID(8, 8)), A, id), "another group");
		assertFalse(s.delivered(CHAT, A, id + 100), "another message");
		assertFalse(s.delivered(A, id), "a direct receipt for a group message");
		assertTrue(last(s).deliveries().stream().noneMatch(d -> d.status() == MessageStatus.DELIVERED));
		assertTrue(s.delivered(CHAT, A, id));
		assertFalse(s.delivered(CHAT, A, id), "a second receipt changes nothing");
	}

	@Test
	void retryAndExpiryArePerRecipient() {
		ConversationStore s = owned();
		long id = last(s).id();
		s.delivered(CHAT, A, id);
		assertTrue(s.failed(CHAT, C, id, "the laptop no longer exists"));
		assertTrue(s.retry(CHAT, A, id, 0, true).isEmpty(), "a delivered recipient is never sent it again");
		assertTrue(s.retry(CHAT, C, id, 0, false).isPresent(), "only the failed recipient is retried");
		assertEquals(MessageStatus.QUEUED, last(s).delivery(C).orElseThrow().status());
		assertEquals(MessageStatus.DELIVERED, last(s).delivery(A).orElseThrow().status());
		assertEquals(List.of(B, C), s.waiting().stream().filter(w -> w.chat().equals(CHAT)).map(ConversationStore.Waiting::peer).sorted().toList());
		s.expire(ConversationStore.LIFETIME);
		ChatMessage m = last(s);
		assertEquals(MessageStatus.EXPIRED, m.delivery(B).orElseThrow().status());
		assertEquals(MessageStatus.EXPIRED, m.delivery(C).orElseThrow().status());
		assertEquals(MessageStatus.DELIVERED, m.delivery(A).orElseThrow().status(), "expiry leaves delivered recipients alone");
		assertEquals(MessageStatus.EXPIRED, m.status());
		assertTrue(s.delivered(CHAT, B, id), "a late receipt still proves B has it");
	}

	@Test
	void attemptsAreForOneRecipientAndBounded() {
		ConversationStore s = owned();
		long id = last(s).id();
		assertTrue(s.attempt(CHAT, B, id).isPresent());
		assertEquals(MessageStatus.SENDING, last(s).delivery(B).orElseThrow().status());
		assertTrue(s.attempt(CHAT, B, id).isEmpty(), "already sending");
		assertTrue(s.defer(CHAT, B, id, "waiting: offline"));
		assertEquals("waiting: offline", last(s).delivery(B).orElseThrow().reason());
		assertThrows(IllegalStateException.class, () -> new Delivery(A, MessageStatus.DELIVERED, "").to(MessageStatus.FAILED, "x"));
		assertThrows(IllegalArgumentException.class, () -> new Delivery(A, MessageStatus.UNREAD, ""));
		assertThrows(IllegalStateException.class, () -> last(s).to(MessageStatus.FAILED, "x"), "a group message changes delivery by delivery");
	}

	@Test
	void onlyTheOwnerChangesTheGroupAndRemovedMembersGetNothingNew() {
		ConversationStore s = owned();
		assertTrue(s.changeGroup(CHAT, A, g -> g.withName("mine")).orElseThrow().contains("owner"), "a member cannot");
		long first = last(s).id();
		assertTrue(s.changeGroup(CHAT, SELF, g -> g.without(B)).isEmpty());
		assertFalse(group(s).has(B));
		assertEquals(MessageStatus.FAILED, s.get(CHAT).orElseThrow().messages().getLast().delivery(B).orElseThrow().status(),
				"B's waiting delivery fails");
		assertEquals(ConversationStore.NOT_A_MEMBER, s.get(CHAT).orElseThrow().messages().getLast().delivery(B).orElseThrow().reason());
		ChatMessage next = s.writeToGroup(CHAT, "after", ChatMessage.TEXT, 5, Map.of(A, Reach.NOW, C, Reach.NOW)).message().orElseThrow();
		assertTrue(next.delivery(B).isEmpty(), "a later message has no delivery for B");
		assertEquals(2, s.get(CHAT).orElseThrow().messages().size(), "history stays");
		assertTrue(s.changeGroup(CHAT, SELF, g -> g.without(SELF)).isPresent(), "the owner stays");
		assertTrue(s.changeGroup(CHAT, SELF, g -> g.with(B)).isEmpty());
		assertTrue(group(s).has(B));
		assertTrue(first < next.id());
	}

	static final ConversationId A_CHAT = ConversationId.group(A_GROUP);

	private static ConversationStore.Header byA(long revision, String name, UUID... members) {
		return new ConversationStore.Header(A_GROUP, name, A, List.of(members), revision, NONCE);
	}

	private static Group groupOf(ConversationStore s, ConversationId chat) {
		return s.get(chat).orElseThrow().group();
	}

	@Test
	void aMemberLeavesAndKeepsTheHistoryButCannotWrite() {
		ConversationStore r = ConversationStore.empty();
		assertEquals(ConversationStore.Received.NEW, r.receiveGroup(SELF, A, byA(1, "Workshop", A, SELF, B), "a", 1, 1, ChatMessage.CREATED,
				"created the group", 0));
		assertTrue(r.leaveGroup(A_CHAT, SELF).isEmpty());
		assertTrue(groupOf(r, A_CHAT).left());
		assertEquals(1, r.get(A_CHAT).orElseThrow().messages().size(), "history kept");
		assertTrue(r.writeToGroup(A_CHAT, "hi", ChatMessage.TEXT, 1, Map.of(A, Reach.NOW)).refusal().contains("no longer"));
		assertTrue(r.leaveGroup(A_CHAT, SELF).isPresent(), "leaving twice");
		assertTrue(r.delete(A_CHAT), "a group one has left can be deleted");
		ConversationStore owner = owned();
		assertTrue(owner.leaveGroup(CHAT, SELF).orElseThrow().contains("owner"));
		assertFalse(owner.delete(CHAT), "a group one is in cannot be deleted");
	}

	@Test
	void theReceiverAcceptsAnUnknownGroupOnlyFromItsOwner() {
		ConversationStore r = ConversationStore.empty();
		ConversationStore.Header h = byA(1, "Workshop", A, SELF, B);
		assertEquals(ConversationStore.Received.REJECTED, r.receiveGroup(SELF, B, h, "b", 1, 1, ChatMessage.TEXT, "hi", 0),
				"a member's message before the owner's: rejected (B keeps it queued)");
		assertEquals(ConversationStore.Received.REJECTED, r.receiveGroup(SELF, B,
				new ConversationStore.Header(A_GROUP, "Hijacked", B, List.of(B, SELF), 1, NONCE), "b", 1, 1, ChatMessage.CREATED, "mine now", 0),
				"B cannot claim A's group id as its own (the id is A's)");
		assertEquals(ConversationStore.Received.REJECTED, r.receiveGroup(SELF, A, byA(1, "x", A, B), "a", 1, 1, ChatMessage.CREATED, "c", 0),
				"not listed as a member");
		assertTrue(r.get(A_CHAT).isEmpty());
		assertEquals(ConversationStore.Received.NEW, r.receiveGroup(SELF, A, h, "a", 1, 1, ChatMessage.CREATED, "created", 0));
		assertEquals(A, groupOf(r, A_CHAT).owner());
		assertEquals(ConversationStore.Received.NEW, r.receiveGroup(SELF, B, h, "b", 1, 1, ChatMessage.TEXT, "hi", 1),
				"now B's message (same number as A's, another author) is accepted");
		assertEquals(ConversationStore.Received.REPEAT, r.receiveGroup(SELF, B, h, "b", 1, 1, ChatMessage.TEXT, "hi", 2));
		assertEquals(ConversationStore.Received.REJECTED, r.receiveGroup(SELF, C, h, "c", 1, 1, ChatMessage.TEXT, "intruder", 3), "not a member");
		assertEquals(2, r.get(A_CHAT).orElseThrow().messages().size());
		assertEquals(B.toString(), r.get(A_CHAT).orElseThrow().messages().getLast().author(), "the author is the authenticated device");
	}

	@Test
	void onlyTheOwnersHeaderChangesMembershipAndARemovedLaptopLearnsIt() {
		ConversationStore r = ConversationStore.empty();
		r.receiveGroup(SELF, A, byA(1, "Workshop", A, SELF, B), "a", 1, 1, ChatMessage.CREATED, "c", 0);
		r.receiveGroup(SELF, B, new ConversationStore.Header(A_GROUP, "Hijacked", B, List.of(B, SELF, C), 9, NONCE), "b", 1, 1, ChatMessage.TEXT, "x", 1);
		assertEquals("Workshop", groupOf(r, A_CHAT).name(), "a member's header changes nothing");
		assertEquals(A, groupOf(r, A_CHAT).owner());
		assertFalse(groupOf(r, A_CHAT).has(C));
		r.receiveGroup(SELF, A, byA(2, "Workshop", A, SELF, B, C), "a", 2, 2, ChatMessage.MEMBERS, "added c", 2);
		assertTrue(groupOf(r, A_CHAT).has(C), "the owner's newer header adds C");
		r.receiveGroup(SELF, A, byA(1, "Old", A, SELF), "a", 3, 3, ChatMessage.TEXT, "stale", 3);
		assertTrue(groupOf(r, A_CHAT).has(C), "a stale revision changes nothing");
		assertEquals(ConversationStore.Received.NEW, r.receiveGroup(SELF, A, byA(3, "Workshop", A, B, C), "a", 4, 4, ChatMessage.MEMBERS,
				"removed you", 4), "the removal itself is stored");
		assertTrue(groupOf(r, A_CHAT).left(), "marked removed");
		assertEquals(ConversationStore.Received.REJECTED, r.receiveGroup(SELF, B, byA(3, "Workshop", A, B, C), "b", 2, 1, ChatMessage.TEXT,
				"after removal", 5));
		assertEquals(5, r.get(A_CHAT).orElseThrow().messages().size(), "history kept, nothing new");
		assertEquals(ConversationStore.Received.NEW, r.receiveGroup(SELF, A, byA(4, "Workshop", A, SELF, B, C), "a", 5, 5, ChatMessage.MEMBERS,
				"added you back", 6));
		assertFalse(groupOf(r, A_CHAT).left(), "added back by the owner");
	}

	@Test
	void aLeaveEventRemovesItsAuthorOnly() {
		ConversationStore owner = owned();
		ConversationStore.Header h = new ConversationStore.Header(G, "Workshop", SELF, List.of(SELF, A, B, C), 1, NONCE);
		assertEquals(ConversationStore.Received.NEW, owner.receiveGroup(SELF, B, h, "b", 3, 3, ChatMessage.LEFT, "left the group", 1));
		assertFalse(group(owner).has(B));
		assertTrue(group(owner).has(A));
		assertEquals(MessageStatus.FAILED, owner.get(CHAT).orElseThrow().messages().getFirst().delivery(B).orElseThrow().status(),
				"the owner's waiting delivery to B fails");
	}

	@Test
	void groupConversationsAreNeverEvicted() {
		ConversationStore s = owned();
		for (int i = 0; i < ConversationStore.MAX_MESSAGES + 50; i++) {
			s.receive(new UUID(2, i % 20), "p", "", i + 1, "m", i + 1);
		}
		assertTrue(s.get(CHAT).isPresent(), "the group (and its membership) stays");
		assertTrue(s.messageCount() <= ConversationStore.MAX_MESSAGES);
		assertTrue(s.conversations().size() <= ConversationStore.MAX_CONVERSATIONS);
	}

	@Test
	void groupDeliveriesCountTowardsTheQueueBounds() {
		ConversationStore s = owned();
		int before = s.waiting().size();
		assertEquals(3, before, "three recipients waiting");
		int writes = 0;
		while (s.writeToGroup(CHAT, "m" + writes, ChatMessage.TEXT, writes, Map.of(A, Reach.LATER, B, Reach.LATER, C, Reach.LATER))
				.message().isPresent()) {
			writes++;
		}
		assertTrue(s.waiting().size() <= ConversationStore.MAX_PENDING_DELIVERIES);
		assertTrue(s.pendingMessages() <= ConversationStore.MAX_PENDING);
		assertEquals(ConversationStore.MAX_PENDING - 1, writes, "the 16-message bound refuses the next write");
		assertTrue(s.writeToGroup(CHAT, "x", ChatMessage.TEXT, 99, Map.of(A, Reach.LATER)).refusal().contains("queue is full"));
	}

	@Test
	void loadingRequeuesInterruptedDeliveriesAndKeepsTheGroup() {
		ConversationStore s = owned();
		long id = last(s).id();
		s.delivered(CHAT, A, id);
		ConversationStore back = ConversationStore.load(s.conversations(), s.nextId());
		ChatMessage m = back.get(CHAT).orElseThrow().messages().getLast();
		assertEquals(MessageStatus.DELIVERED, m.delivery(A).orElseThrow().status(), "not sent again");
		assertEquals(MessageStatus.QUEUED, m.delivery(C).orElseThrow().status(), "interrupted: waits again");
		assertEquals(ConversationStore.INTERRUPTED, m.delivery(C).orElseThrow().reason());
		assertEquals(id, m.id());
		assertEquals(group(s), back.get(CHAT).orElseThrow().group());
		assertEquals(1, ConversationStore.droppedGroups(List.of(
				new Conversation(ConversationId.group(new UUID(1, 1)), "a", "", List.of(), List.of(), new Group(new UUID(1, 1), "a", SELF, List.of(A), 1, false, 0), Map.of()),
				new Conversation(ConversationId.group(new UUID(1, 2)), "b", "", List.of(), List.of(), new Group(new UUID(1, 2), "b", SELF, List.of(A), 1, false, 0), Map.of()),
				new Conversation(ConversationId.group(new UUID(1, 3)), "c", "", List.of(), List.of(), new Group(new UUID(1, 3), "c", SELF, List.of(A), 1, false, 0), Map.of()),
				new Conversation(ConversationId.group(new UUID(1, 4)), "d", "", List.of(), List.of(), new Group(new UUID(1, 4), "d", SELF, List.of(A), 1, false, 0), Map.of()))));
	}
}
