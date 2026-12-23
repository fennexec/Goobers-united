package dev.nextech.mod.content.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.core.messaging.ChatMessage;
import dev.nextech.core.messaging.Contact;
import dev.nextech.core.messaging.ContactBook;
import dev.nextech.core.messaging.Group;
import dev.nextech.core.messaging.Conversation;
import dev.nextech.core.messaging.ConversationId;
import dev.nextech.core.messaging.ConversationStore;
import dev.nextech.core.messaging.MessageStatus;
import dev.nextech.core.storage.FileStore;
import dev.nextech.core.storage.StoredFile;
import dev.nextech.core.storage.Transfer;
import dev.nextech.core.storage.TransferLog;
import dev.nextech.core.storage.TransferState;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LaptopStateTest {
	static final DeviceId A = new DeviceId(new UUID(3, 7));
	static final UUID PEER = new UUID(4, 4);

	private static LaptopState reload(LaptopState state) {
		DeviceStateSavedData store = DeviceStateSavedData.parse(new CompoundTag());
		store.put(A, LaptopState.SPEC, state);
		return DeviceStateSavedData.parse(store.write()).get(A, LaptopState.SPEC);
	}

	/** A device-state file holding one laptop entry of the given schema version. */
	private static LaptopState fromFile(int version, CompoundTag data) {
		CompoundTag entry = new CompoundTag();
		entry.putString("id", A.toString());
		entry.putString("type", LaptopState.SPEC.deviceType().toString());
		entry.putInt("version", version);
		entry.put("data", data);
		ListTag states = new ListTag();
		states.add(entry);
		CompoundTag file = new CompoundTag();
		file.putInt("schema_version", 1);
		file.put("states", states);
		return DeviceStateSavedData.parse(file).get(A, LaptopState.SPEC);
	}

	@Test
	void survivesASaveAndReload() {
		ConversationStore chats = ConversationStore.empty();
		ChatMessage sent = chats.send(PEER, "lab", "10.0.0.2", "hello", 5, true).message().orElseThrow();
		chats.delivered(PEER, sent.id());
		chats.receive(PEER, "lab", "10.0.0.2", 3, "hi back", 6);
		chats.alert("auto:1234", "Furnace done", 7);
		LaptopState state = LaptopState.SPEC.defaults().get().withOn(true).withStored(12_345).withHostname("lab")
				.withWifiKey(Optional.of("secret")).withStore(chats);
		LaptopState reloaded = reload(state);
		assertEquals(state, reloaded);
		assertEquals(sent.id() + 1, reloaded.nextMessageId());
		assertEquals(List.of("hi back", "Furnace done"), reloaded.inbox().stream().map(LaptopState.Mail::text).toList(),
				"the inbox view lists received messages only");
	}

	@Test
	void newLaptopsAreOffAndEmpty() {
		LaptopState state = DeviceStateSavedData.parse(new CompoundTag()).get(A, LaptopState.SPEC);
		assertFalse(state.on());
		assertEquals(0, state.stored());
		assertEquals(List.of(), state.conversations());
		assertEquals(List.of(), state.inbox());
	}

	@Test
	void aMessageBeingSentWhenTheServerStoppedWaitsAgainWithItsNumber() {
		ConversationStore chats = ConversationStore.empty();
		chats.send(PEER, "lab", "", "in flight", 5, true);
		LaptopState state = LaptopState.SPEC.defaults().get().withStore(chats);
		assertEquals(MessageStatus.SENDING, state.store().conversations().getFirst().messages().getFirst().status(), "live: still sending");
		ChatMessage before = state.conversations().getFirst().messages().getFirst();
		ChatMessage loaded = reload(state).conversations().getFirst().messages().getFirst();
		assertEquals(MessageStatus.QUEUED, loaded.status());
		assertEquals(ConversationStore.INTERRUPTED, loaded.reason());
		assertEquals(before.id(), loaded.id(), "the same message");
		assertEquals(before.expires(), loaded.expires(), "the same deadline");
	}

	@Test
	void schemaOneInboxBecomesOneUnverifiedLegacyConversation() {
		CompoundTag v1 = new CompoundTag();
		v1.putBoolean("on", true);
		v1.putString("hostname", "desk");
		v1.putLong("stored", 999);
		ListTag inbox = new ListTag();
		for (String[] m : new String[][] {{"lab", "10.0.0.2", "first"}, {"automation", "auto:1234abcd", "alert"}, {"lab", "10.0.0.9", "same name, other address"}}) {
			CompoundTag mail = new CompoundTag();
			mail.putString("from", m[0]);
			mail.putString("address", m[1]);
			mail.putString("text", m[2]);
			mail.putLong("time", inbox.size() + 10);
			inbox.add(mail);
		}
		v1.put("inbox", inbox);
		LaptopState state = fromFile(1, v1);
		assertTrue(state.on());
		assertEquals("desk", state.hostname());
		assertEquals(999, state.stored());
		assertEquals(1, state.conversations().size(), "one legacy conversation, nothing merged by name");
		Conversation legacy = state.conversations().getFirst();
		assertEquals(ConversationId.LEGACY, legacy.id());
		assertTrue(legacy.id().device().isEmpty(), "no UUID guessed");
		assertFalse(legacy.id().replyable());
		assertEquals(3, legacy.messages().size());
		ChatMessage first = legacy.messages().getFirst();
		assertEquals("lab", first.author());
		assertEquals("10.0.0.2", first.origin());
		assertEquals("first", first.text());
		assertEquals(MessageStatus.READ, first.status(), "old messages do not become unread");
		assertEquals("automation", legacy.messages().get(1).author(), "an old alert stays history (its sender name could have been anyone's)");
		assertEquals(List.of("lab", "automation", "lab"), state.inbox().stream().map(LaptopState.Mail::from).toList(),
				"the inbox view still shows the historical names");
		assertEquals(state, reload(state), "the migrated state saves as schema 2");
	}

	@Test
	void anEmptySchemaOneInboxMakesNoConversation() {
		CompoundTag v1 = new CompoundTag();
		v1.putString("hostname", "desk");
		assertEquals(List.of(), fromFile(1, v1).conversations());
	}

	@Test
	void malformedConversationsAreDroppedAndTheLaptopKept() {
		CompoundTag v2 = new CompoundTag();
		v2.putString("hostname", "desk");
		v2.putLong("stored", 500);
		ListTag conversations = new ListTag();
		CompoundTag bad = new CompoundTag();
		bad.putString("id", "dev:not-a-uuid");
		conversations.add(bad);
		conversations.add(StringTag.valueOf("garbage"));
		CompoundTag good = new CompoundTag();
		good.putString("id", ConversationId.device(PEER).encode());
		good.putString("name", "lab");
		ListTag messages = new ListTag();
		CompoundTag ok = new CompoundTag();
		ok.putLong("id", 1);
		ok.putBoolean("out", false);
		ok.putString("text", "kept");
		ok.putLong("time", 1);
		ok.putString("status", "UNREAD");
		messages.add(ok);
		CompoundTag unknownStatus = ok.copy();
		unknownStatus.putLong("id", 2);
		unknownStatus.putString("status", "TELEPORTED");
		messages.add(unknownStatus);
		CompoundTag wrongDirection = ok.copy();
		wrongDirection.putLong("id", 3);
		wrongDirection.putString("status", "DELIVERED"); // an incoming message cannot be "delivered"
		messages.add(wrongDirection);
		good.put("messages", messages);
		conversations.add(good);
		v2.put("conversations", conversations);
		LaptopState state = fromFile(2, v2);
		assertEquals("desk", state.hostname());
		assertEquals(500, state.stored());
		assertEquals(1, state.conversations().size());
		assertEquals(List.of("kept"), state.conversations().getFirst().messages().stream().map(ChatMessage::text).toList());
	}

	@Test
	void loadingEnforcesTheBounds() {
		ListTag conversations = new ListTag();
		for (int c = 0; c < 20; c++) {
			CompoundTag conv = new CompoundTag();
			conv.putString("id", ConversationId.device(new UUID(7, c)).encode());
			ListTag messages = new ListTag();
			for (int m = 0; m < 10; m++) {
				CompoundTag msg = new CompoundTag();
				msg.putLong("id", m + 1);
				msg.putBoolean("out", false);
				msg.putString("text", "m");
				msg.putLong("time", m);
				msg.putString("status", "READ");
				messages.add(msg);
			}
			conv.put("messages", messages);
			conversations.add(conv);
		}
		CompoundTag v2 = new CompoundTag();
		v2.put("conversations", conversations);
		LaptopState state = fromFile(2, v2);
		assertTrue(state.conversations().size() <= ConversationStore.MAX_CONVERSATIONS);
		assertEquals(ConversationStore.MAX_MESSAGES, state.conversations().stream().mapToInt(c -> c.messages().size()).sum());
	}

	@Test
	void contactsSurviveASaveAndReloadBesideTheConversations() {
		ConversationStore chats = ConversationStore.empty();
		chats.receive(PEER, "lab", "", 1, "hi", 1);
		ContactBook book = ContactBook.empty();
		book.add(PEER, "lab");
		book.rename(PEER, "Alice's desk");
		book.add(new UUID(5, 5), "lab"); // the same hostname, another device
		LaptopState state = LaptopState.SPEC.defaults().get().withStore(chats).withContacts(book);
		LaptopState reloaded = reload(state);
		assertEquals(state, reloaded);
		assertEquals("Alice's desk", reloaded.contactBook().get(PEER).orElseThrow().name());
		assertEquals(2, reloaded.contacts().size());
		assertEquals(1, reloaded.conversations().size(), "conversations unaffected");
	}

	@Test
	void schemaTwoLaptopsReadWithNoContactsAndTheirConversations() {
		CompoundTag v2 = new CompoundTag();
		v2.putString("hostname", "desk");
		ListTag conversations = new ListTag();
		CompoundTag conv = new CompoundTag();
		conv.putString("id", ConversationId.device(PEER).encode());
		conv.putString("name", "lab");
		ListTag messages = new ListTag();
		CompoundTag m = new CompoundTag();
		m.putLong("id", 1);
		m.putBoolean("out", false);
		m.putString("text", "kept");
		m.putLong("time", 1);
		m.putString("status", "UNREAD");
		messages.add(m);
		conv.put("messages", messages);
		conversations.add(conv);
		v2.put("conversations", conversations);
		LaptopState state = fromFile(2, v2);
		assertEquals(List.of(), state.contacts());
		assertEquals("kept", state.conversations().getFirst().messages().getFirst().text());
		assertEquals(state, reload(state), "saved as schema 3");
	}

	@Test
	void malformedContactsAreDroppedOneByOneAndValidOnesKept() {
		ListTag contacts = new ListTag();
		CompoundTag good = new CompoundTag();
		good.putString("device", PEER.toString());
		good.putString("name", "Alice's desk");
		contacts.add(good);
		CompoundTag badUuid = new CompoundTag();
		badUuid.putString("device", "not-a-uuid");
		badUuid.putString("name", "x");
		contacts.add(badUuid);
		CompoundTag noName = new CompoundTag();
		noName.putString("device", new UUID(6, 6).toString());
		contacts.add(noName);
		CompoundTag blankName = new CompoundTag();
		blankName.putString("device", new UUID(7, 7).toString());
		blankName.putString("name", "   ");
		contacts.add(blankName);
		contacts.add(StringTag.valueOf("garbage"));
		CompoundTag repeated = good.copy();
		repeated.putString("name", "a second copy");
		contacts.add(repeated);
		CompoundTag longName = new CompoundTag();
		longName.putString("device", new UUID(8, 8).toString());
		longName.putString("name", "y".repeat(80));
		contacts.add(longName);
		CompoundTag v3 = new CompoundTag();
		v3.putString("hostname", "desk");
		v3.putLong("stored", 77);
		v3.put("contacts", contacts);
		LaptopState state = fromFile(3, v3);
		assertEquals("desk", state.hostname());
		assertEquals(77, state.stored());
		assertEquals(List.of(PEER, new UUID(8, 8)), state.contacts().stream().map(Contact::device).toList(), "the valid ones, first copy kept");
		assertEquals("Alice's desk", state.contacts().getFirst().name());
		assertEquals(ContactBook.MAX_NAME, state.contacts().get(1).name().length(), "a long name is cut, the contact kept");
	}

	@Test
	void loadingEnforcesTheContactLimit() {
		ListTag contacts = new ListTag();
		for (int i = 0; i < ContactBook.MAX_CONTACTS + 8; i++) {
			CompoundTag c = new CompoundTag();
			c.putString("device", new UUID(9, i).toString());
			c.putString("name", "c" + i);
			contacts.add(c);
		}
		CompoundTag v3 = new CompoundTag();
		v3.put("contacts", contacts);
		LaptopState state = fromFile(3, v3);
		assertEquals(ContactBook.MAX_CONTACTS, state.contacts().size());
		assertEquals(new UUID(9, 0), state.contacts().getFirst().device(), "the first ones kept (and the excess logged)");
	}


	@Test
	void queuedAndExpiredMessagesSurviveAndDeliveredOnesAreNotQueuedAgain() {
		ConversationStore chats = ConversationStore.empty();
		ChatMessage queued = chats.send(PEER, "lab", "", "waiting", 100, false).message().orElseThrow();
		ChatMessage delivered = chats.send(PEER, "lab", "", "arrived", 101, true).message().orElseThrow();
		chats.delivered(PEER, delivered.id());
		ChatMessage old = chats.send(PEER, "lab", "", "too late", 0, false).message().orElseThrow();
		chats.expire(ConversationStore.LIFETIME); // "too late" expires, "waiting" (written at 100) not yet
		ContactBook book = ContactBook.empty();
		book.add(PEER, "lab");
		LaptopState state = LaptopState.SPEC.defaults().get().withStore(chats).withContacts(book);
		LaptopState reloaded = reload(state);
		assertEquals(state, reloaded, "nothing changes on reload");
		ConversationStore back = reloaded.store();
		assertEquals(MessageStatus.QUEUED, back.find(PEER, queued.id()).orElseThrow().status());
		assertEquals(100 + ConversationStore.LIFETIME, back.find(PEER, queued.id()).orElseThrow().expires());
		assertEquals(MessageStatus.DELIVERED, back.find(PEER, delivered.id()).orElseThrow().status(), "not queued again");
		assertEquals(MessageStatus.EXPIRED, back.find(PEER, old.id()).orElseThrow().status());
		assertEquals(1, back.waiting().size());
		assertEquals(1, reloaded.contacts().size(), "contacts intact");
	}

	@Test
	void schemaThreeMessagesReadWithoutADeadline() {
		CompoundTag v3 = new CompoundTag();
		ListTag conversations = new ListTag();
		CompoundTag conv = new CompoundTag();
		conv.putString("id", ConversationId.device(PEER).encode());
		conv.putString("name", "lab");
		ListTag messages = new ListTag();
		CompoundTag failed = new CompoundTag();
		failed.putLong("id", 3);
		failed.putBoolean("out", true);
		failed.putString("text", "old failure");
		failed.putLong("time", 5);
		failed.putString("status", "FAILED");
		failed.putString("reason", "offline or unloaded");
		messages.add(failed);
		conv.put("messages", messages);
		conversations.add(conv);
		v3.put("conversations", conversations);
		ListTag contacts = new ListTag();
		CompoundTag c = new CompoundTag();
		c.putString("device", PEER.toString());
		c.putString("name", "Alice");
		contacts.add(c);
		v3.put("contacts", contacts);
		LaptopState state = fromFile(3, v3);
		ChatMessage m = state.conversations().getFirst().messages().getFirst();
		assertEquals(MessageStatus.FAILED, m.status());
		assertEquals(0, m.expires(), "no deadline: a retry may still send it");
		assertEquals("Alice", state.contacts().getFirst().name());
		assertEquals(state, reload(state), "saved as schema 4");
	}

	@Test
	void malformedQueuedMessagesAreDroppedOneByOne() {
		CompoundTag v4 = new CompoundTag();
		v4.putLong("stored", 9);
		ListTag conversations = new ListTag();
		CompoundTag conv = new CompoundTag();
		conv.putString("id", ConversationId.device(PEER).encode());
		ListTag messages = new ListTag();
		CompoundTag ok = new CompoundTag();
		ok.putLong("id", 1);
		ok.putBoolean("out", true);
		ok.putString("text", "kept");
		ok.putLong("time", 1);
		ok.putString("status", "QUEUED");
		ok.putLong("expires", 72_001);
		messages.add(ok);
		CompoundTag queuedIncoming = ok.copy();
		queuedIncoming.putLong("id", 2);
		queuedIncoming.putBoolean("out", false); // an incoming message cannot be queued
		messages.add(queuedIncoming);
		CompoundTag badExpiry = ok.copy();
		badExpiry.putLong("id", 3);
		badExpiry.putString("expires", "soon");
		messages.add(badExpiry);
		conv.put("messages", messages);
		conversations.add(conv);
		v4.put("conversations", conversations);
		LaptopState state = fromFile(4, v4);
		assertEquals(9, state.stored());
		assertEquals(List.of("kept"), state.conversations().getFirst().messages().stream().map(ChatMessage::text).toList());
	}

	@Test
	void loadingKeepsTheQueueWithinItsBounds() {
		CompoundTag v4 = new CompoundTag();
		ListTag conversations = new ListTag();
		CompoundTag conv = new CompoundTag();
		conv.putString("id", ConversationId.device(PEER).encode());
		ListTag messages = new ListTag();
		for (int i = 1; i <= ConversationStore.MAX_PENDING + 4; i++) {
			CompoundTag m = new CompoundTag();
			m.putLong("id", i);
			m.putBoolean("out", true);
			m.putString("text", "m" + i);
			m.putLong("time", i);
			m.putString("status", "QUEUED");
			m.putLong("expires", 100_000);
			messages.add(m);
		}
		conv.put("messages", messages);
		conversations.add(conv);
		v4.put("conversations", conversations);
		ConversationStore s = fromFile(4, v4).store();
		assertEquals(ConversationStore.MAX_PENDING, s.waiting().size());
		assertEquals(4, s.conversations().getFirst().messages().stream().filter(m -> m.status() == MessageStatus.FAILED
				&& m.reason().equals(ConversationStore.LOAD_LIMIT)).count(), "the excess failed, kept in the conversation");
	}


	static final UUID SELF = new UUID(1, 1);
	static final UUID B = new UUID(2, 2);

	private static ConversationStore withGroup() {
		ConversationStore chats = ConversationStore.empty();
		chats.receive(PEER, "lab", "", 4, "a direct message", 1);
		java.util.LinkedHashMap<UUID, ConversationStore.Reach> members = new java.util.LinkedHashMap<>();
		members.put(PEER, ConversationStore.Reach.NOW);
		members.put(B, ConversationStore.Reach.LATER);
		chats.createGroup(42, "Crew", SELF, members, "created the group", 2);
		return chats;
	}

	@Test
	void groupsAndPerRecipientDeliveriesSurviveASave() {
		ConversationStore chats = withGroup();
		ConversationId gid = ConversationId.group(Group.idFor(SELF, 42));
		long id = chats.get(gid).orElseThrow().messages().getLast().id();
		chats.delivered(gid, PEER, id);
		chats.receiveGroup(SELF, PEER, new ConversationStore.Header(Group.idFor(SELF, 42), "Crew", SELF, List.of(SELF, PEER, B), 1, 42), "lab", 9, 9,
				ChatMessage.TEXT, "from lab", 3);
		ContactBook book = ContactBook.empty();
		book.add(PEER, "lab");
		LaptopState state = LaptopState.SPEC.defaults().get().withStore(chats).withContacts(book);
		LaptopState reloaded = reload(state);
		ConversationStore back = reloaded.store();
		ChatMessage m = back.find(gid, id).orElseThrow();
		assertEquals(MessageStatus.DELIVERED, m.delivery(PEER).orElseThrow().status(), "a delivered recipient is not sent it again");
		assertEquals(MessageStatus.QUEUED, m.delivery(B).orElseThrow().status(), "the waiting one still waits");
		assertEquals(ChatMessage.CREATED, m.event());
		Group g = back.get(gid).orElseThrow().group();
		assertEquals("Crew", g.name());
		assertEquals(List.of(SELF, PEER, B), g.members());
		assertEquals(42, g.nonce());
		assertEquals(List.of(9L), back.get(gid).orElseThrow().seenBy().get(PEER), "the per-author seen numbers are kept");
		assertEquals(ConversationStore.Received.REPEAT, back.receiveGroup(SELF, PEER, new ConversationStore.Header(Group.idFor(SELF, 42), "Crew", SELF,
				List.of(SELF, PEER, B), 1, 42), "lab", 9, 9, ChatMessage.TEXT, "from lab", 4), "so a repeat after a restart is recognised");
		assertEquals("a direct message", back.get(ConversationId.device(PEER)).orElseThrow().messages().getFirst().text(), "direct conversations kept");
		assertEquals(1, reloaded.contacts().size(), "contacts kept");
	}

	@Test
	void anInterruptedGroupDeliveryWaitsAgainAndExpiredOnesStayExpired() {
		ConversationStore chats = withGroup();
		ConversationId gid = ConversationId.group(Group.idFor(SELF, 42));
		long id = chats.get(gid).orElseThrow().messages().getLast().id();
		ChatMessage before = chats.find(gid, id).orElseThrow();
		assertEquals(MessageStatus.SENDING, before.delivery(PEER).orElseThrow().status());
		ChatMessage after = reload(LaptopState.SPEC.defaults().get().withStore(chats)).store().find(gid, id).orElseThrow();
		assertEquals(MessageStatus.QUEUED, after.delivery(PEER).orElseThrow().status(), "interrupted: waits again, same number");
		assertEquals(ConversationStore.INTERRUPTED, after.delivery(PEER).orElseThrow().reason());
		chats.expire(ConversationStore.LIFETIME + 10);
		ChatMessage expired = reload(LaptopState.SPEC.defaults().get().withStore(chats)).store().find(gid, id).orElseThrow();
		assertTrue(expired.deliveries().stream().allMatch(d -> d.status() == MessageStatus.EXPIRED), "expired deliveries are not revived");
	}

	@Test
	void schemaFourLaptopsLoadWithTheirConversationsAndContacts() {
		CompoundTag v4 = new CompoundTag();
		v4.putString("hostname", "desk");
		ListTag conversations = new ListTag();
		CompoundTag conv = new CompoundTag();
		conv.putString("id", ConversationId.device(PEER).encode());
		conv.putString("name", "lab");
		ListTag messages = new ListTag();
		CompoundTag m = new CompoundTag();
		m.putLong("id", 3);
		m.putBoolean("out", true);
		m.putString("text", "queued before groups");
		m.putLong("time", 1);
		m.putString("status", "QUEUED");
		m.putLong("expires", 72_001);
		messages.add(m);
		conv.put("messages", messages);
		conversations.add(conv);
		v4.put("conversations", conversations);
		ListTag contacts = new ListTag();
		CompoundTag c = new CompoundTag();
		c.putString("device", PEER.toString());
		c.putString("name", "Alice");
		contacts.add(c);
		v4.put("contacts", contacts);
		LaptopState state = fromFile(4, v4);
		ChatMessage q = state.conversations().getFirst().messages().getFirst();
		assertEquals(MessageStatus.QUEUED, q.status());
		assertTrue(q.deliveries().isEmpty() && q.event() == ChatMessage.TEXT, "a direct message stays direct");
		assertEquals("Alice", state.contacts().getFirst().name());
		assertEquals(state, reload(state), "saved as schema 5");
	}

	@Test
	void malformedGroupsAreIsolated() {
		ConversationStore chats = withGroup();
		LaptopState good = LaptopState.SPEC.defaults().get().withStore(chats).withHostname("desk");
		DeviceStateSavedData store = DeviceStateSavedData.parse(new CompoundTag());
		store.put(A, LaptopState.SPEC, good);
		CompoundTag file = store.write();
		CompoundTag data = file.getListOrEmpty("states").getCompound(0).orElseThrow().getCompound("data").orElseThrow();
		ListTag convs = data.getListOrEmpty("conversations");
		// a forged group: its id is not its owner's
		CompoundTag forged = convs.getCompound(1).orElseThrow().copy();
		UUID fake = new UUID(6, 6);
		forged.putString("id", ConversationId.group(fake).encode());
		forged.getCompound("group").orElseThrow().putString("id", fake.toString());
		convs.add(forged);
		// a group conversation without its group
		CompoundTag noGroup = new CompoundTag();
		noGroup.putString("id", ConversationId.group(new UUID(7, 7)).encode());
		convs.add(noGroup);
		// a delivery to a malformed recipient inside the real group's message is dropped on its own
		CompoundTag real = convs.getCompound(1).orElseThrow();
		ListTag deliveries = real.getListOrEmpty("messages").getCompound(0).orElseThrow().getListOrEmpty("deliveries");
		CompoundTag bad = new CompoundTag();
		bad.putString("to", "nobody");
		bad.putString("status", "QUEUED");
		deliveries.add(bad);
		LaptopState loaded = DeviceStateSavedData.parse(file).get(A, LaptopState.SPEC);
		assertEquals("desk", loaded.hostname(), "the laptop is kept");
		assertEquals(2, loaded.conversations().size(), "the direct conversation and the real group; the bad ones dropped alone");
		ConversationId gid = ConversationId.group(Group.idFor(SELF, 42));
		assertEquals(2, loaded.store().get(gid).orElseThrow().messages().getLast().deliveries().size(), "the bad delivery dropped, the others kept");
	}


	static final UUID F1 = new UUID(11, 1);
	static final UUID F2 = new UUID(11, 2);
	static final UUID T1 = new UUID(12, 1);
	static final UUID T2 = new UUID(12, 2);
	static final UUID T3 = new UUID(12, 3);

	private static LaptopState withFiles() {
		FileStore files = FileStore.empty();
		files.createText(F1, "notes", "first line\nsecond line", 5);
		files.createRecord(F2, "report", List.of(new StoredFile.Field("laptop", "desk"), new StoredFile.Field("battery", "80%")), 6);
		files.write(F1, "edited", 7);
		TransferLog log = TransferLog.empty();
		StoredFile notes = files.get(F1).orElseThrow();
		log.start(T1, PEER, "lab", notes, "notes", "", 8);
		log.confirm(T1, PEER, 9);
		log.start(T2, PEER, "lab", notes, "notes 2", "", 10); // being sent when the state is saved
		log.start(T3, PEER, "lab", notes, "notes 3", "", 11);
		log.cancel(T3, 12);
		log.received(new Transfer(new UUID(13, 1), false, B, "spare", F2, 1, "report", dev.nextech.core.storage.FileFormat.RECORD, 21,
				TransferState.COMPLETED, "", 0, 13, 13));
		ContactBook book = ContactBook.empty();
		book.add(PEER, "lab");
		return LaptopState.SPEC.defaults().get().withStore(withGroup()).withContacts(book).withFiles(files).withTransfers(log).withHostname("desk");
	}

	@Test
	void filesAndTransfersSurviveASave() {
		LaptopState state = withFiles();
		LaptopState back = reload(state);
		StoredFile notes = back.fileStore().get(F1).orElseThrow();
		assertEquals("notes", notes.name());
		assertEquals("edited", notes.text());
		assertEquals(2, notes.revision());
		assertEquals(5, notes.created());
		assertEquals(7, notes.modified());
		StoredFile report = back.fileStore().get(F2).orElseThrow();
		assertEquals(List.of(new StoredFile.Field("laptop", "desk"), new StoredFile.Field("battery", "80%")), report.fields());
		assertEquals(state.fileStore().used(), back.fileStore().used(), "storage accounting is recalculated the same");
		TransferLog log = back.transferLog();
		assertEquals(TransferState.COMPLETED, log.outgoing(T1).orElseThrow().state(), "a completed transfer stays completed");
		assertEquals(TransferState.QUEUED, log.outgoing(T2).orElseThrow().state(), "one being sent waits after a restart");
		assertEquals(TransferLog.INTERRUPTED, log.outgoing(T2).orElseThrow().reason());
		assertEquals(TransferState.CANCELLED, log.outgoing(T3).orElseThrow().state(), "a cancelled one stays cancelled");
		assertTrue(log.incoming(B, new UUID(13, 1)).isPresent(), "the incoming record is kept, so a repeat is recognised");
		assertTrue(log.active().isEmpty());
		assertEquals("desk", back.hostname());
		assertEquals(1, back.contacts().size(), "contacts kept");
		assertTrue(back.store().get(ConversationId.group(Group.idFor(SELF, 42))).isPresent(), "groups kept");
		assertEquals("a direct message", back.store().get(ConversationId.device(PEER)).orElseThrow().messages().getFirst().text(), "conversations kept");
		assertEquals(back, reload(back), "a second reload changes nothing");
	}

	@Test
	void schemaFiveLaptopsLoadWithoutFiles() {
		CompoundTag v5 = new CompoundTag();
		v5.putString("hostname", "desk");
		ListTag contacts = new ListTag();
		CompoundTag c = new CompoundTag();
		c.putString("device", PEER.toString());
		c.putString("name", "Alice");
		contacts.add(c);
		v5.put("contacts", contacts);
		LaptopState state = fromFile(5, v5);
		assertTrue(state.files().isEmpty() && state.transfers().isEmpty());
		assertEquals("Alice", state.contacts().getFirst().name());
		assertEquals("desk", state.hostname());
		assertEquals(state, reload(state), "saved as schema 6");
	}

	@Test
	void malformedFilesAndTransfersAreIsolated() {
		LaptopState good = withFiles();
		DeviceStateSavedData store = DeviceStateSavedData.parse(new CompoundTag());
		store.put(A, LaptopState.SPEC, good);
		CompoundTag file = store.write();
		CompoundTag data = file.getListOrEmpty("states").getCompound(0).orElseThrow().getCompound("data").orElseThrow();
		ListTag files = data.getListOrEmpty("files");
		CompoundTag traversal = files.getCompound(0).orElseThrow().copy();
		traversal.putString("id", new UUID(11, 3).toString());
		traversal.putString("name", "../escape");
		files.add(traversal);
		CompoundTag big = files.getCompound(0).orElseThrow().copy();
		big.putString("id", new UUID(11, 4).toString());
		big.putString("name", "big");
		big.putString("text", "x".repeat(StoredFile.MAX_BYTES + 1));
		files.add(big);
		CompoundTag exe = files.getCompound(0).orElseThrow().copy();
		exe.putString("id", new UUID(11, 5).toString());
		exe.putString("name", "run");
		exe.putString("format", "exe");
		files.add(exe);
		CompoundTag noId = files.getCompound(0).orElseThrow().copy();
		noId.remove("id");
		noId.putString("name", "anonymous");
		files.add(noId);
		CompoundTag mixed = files.getCompound(0).orElseThrow().copy();
		mixed.putString("id", new UUID(11, 6).toString());
		mixed.putString("name", "mixed");
		mixed.putString("format", "rec"); // a record with text
		files.add(mixed);
		ListTag transfers = data.getListOrEmpty("transfers");
		CompoundTag badState = transfers.getCompound(0).orElseThrow().copy();
		badState.putString("id", new UUID(12, 9).toString());
		badState.putString("state", "TELEPORTED");
		transfers.add(badState);
		CompoundTag sendingIn = transfers.getCompound(0).orElseThrow().copy();
		sendingIn.putString("id", new UUID(12, 10).toString());
		sendingIn.putBoolean("out", false);
		sendingIn.putString("state", "SENDING"); // an incoming transfer is only recorded once stored
		transfers.add(sendingIn);
		LaptopState loaded = DeviceStateSavedData.parse(file).get(A, LaptopState.SPEC);
		assertEquals("desk", loaded.hostname(), "the laptop is kept");
		assertEquals(2, loaded.files().size(), "the two good files kept, every bad one dropped on its own");
		assertEquals(4, loaded.transfers().size(), "the good records kept, the bad ones dropped");
		assertEquals(2, loaded.conversations().size(), "conversations untouched");
	}

	@Test
	void fileLimitsAreEnforcedOnLoad() {
		List<StoredFile> many = new java.util.ArrayList<>();
		for (int i = 0; i < FileStore.MAX_FILES + 5; i++) {
			many.add(new StoredFile(new UUID(20, i), "f" + i, dev.nextech.core.storage.FileFormat.TEXT, "x".repeat(1000), List.of(), 1, 1, 1));
		}
		LaptopState state = new LaptopState(false, "desk", Optional.empty(), 0, List.of(), 1, List.of(), many, List.of());
		LaptopState back = reload(state);
		assertEquals(FileStore.CAPACITY / 1000, back.files().size(), "the capacity bounds the files kept, the first ones");
		assertTrue(back.fileStore().used() <= FileStore.CAPACITY);
		assertEquals("f0", back.files().getFirst().name());
	}


	// ------------------------------------------------------------------ saved servers (M11.2, schema 7)

	/** The saved data of one laptop state, as the device-state file holds it. */
	private static CompoundTag dataOf(LaptopState state) {
		DeviceStateSavedData store = DeviceStateSavedData.parse(new CompoundTag());
		store.put(A, LaptopState.SPEC, state);
		return store.write().getListOrEmpty("states").getCompoundOrEmpty(0).getCompoundOrEmpty("data");
	}

	private static CompoundTag saved(String server, String name, long time) {
		CompoundTag t = new CompoundTag();
		t.putString("server", server);
		t.putString("name", name);
		t.putLong("saved", time);
		return t;
	}

	@Test
	void savedServersSurviveASaveBesideEverythingElse() {
		List<dev.nextech.core.service.SavedServer> servers = List.of(new dev.nextech.core.service.SavedServer(new UUID(21, 1), "Plant", 100),
				new dev.nextech.core.service.SavedServer(new UUID(21, 2), "Base", 200));
		LaptopState state = withFiles().withServers(servers);
		LaptopState back = reload(state);
		assertEquals(reload(withFiles()).withServers(servers), back, "everything else loads as before (in-flight sends interrupted)");
		assertEquals(servers, back.servers());
		assertEquals(7, LaptopState.SPEC.version());
	}

	@Test
	void schemaSixLaptopsLoadWithNoSavedServersAndKeepEverything() {
		LaptopState before = reload(withFiles()); // as a schema 6 laptop loaded it
		CompoundTag v6 = dataOf(before);
		v6.remove("servers");
		LaptopState state = fromFile(6, v6);
		assertTrue(state.servers().isEmpty());
		assertEquals(before, state, "messages, contacts, groups, files, transfers and settings kept");
		assertEquals(state, reload(state), "saved as schema 7");
	}

	@Test
	void malformedSavedServersAreDroppedOneByOneAndTheLimitHolds() {
		CompoundTag data = dataOf(withFiles());
		ListTag list = new ListTag();
		list.add(saved(new UUID(22, 1).toString(), "good", 1));
		list.add(saved("not-a-uuid", "bad id", 2));
		list.add(saved(new UUID(22, 1).toString(), "repeat", 3));
		CompoundTag noId = new CompoundTag();
		noId.putString("name", "no id");
		list.add(noId);
		for (int i = 2; i < 14; i++) {
			list.add(saved(new UUID(22, i).toString(), "s" + i, i));
		}
		data.put("servers", list);
		LaptopState state = fromFile(7, data);
		assertEquals(dev.nextech.core.service.SavedServer.MAX_SAVED, state.servers().size());
		assertEquals("good", state.servers().getFirst().name(), "the first entry of a server is kept");
		assertEquals(withFiles().files(), state.files(), "the rest of the laptop is kept");
	}

	@Test
	void everyEarlierSchemaLoadsAsSchemaSevenWithItsDataAndNoSavedServers() {
		for (int version = 1; version <= 6; version++) {
			CompoundTag old = new CompoundTag();
			old.putString("hostname", "desk" + version);
			old.putLong("stored", 100 + version);
			old.putBoolean("on", true);
			LaptopState state = fromFile(version, old);
			assertEquals("desk" + version, state.hostname(), "schema " + version);
			assertEquals(100 + version, state.stored(), "schema " + version);
			assertTrue(state.on() && state.servers().isEmpty(), "schema " + version);
			assertEquals(state, reload(state), "schema " + version + " saves as 7");
		}
		assertEquals(7, LaptopState.SPEC.version());
	}
}
