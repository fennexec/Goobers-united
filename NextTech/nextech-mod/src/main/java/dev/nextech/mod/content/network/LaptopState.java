package dev.nextech.mod.content.network;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.core.data.Migration;
import dev.nextech.core.data.MigrationChain;
import dev.nextech.core.messaging.ChatMessage;
import dev.nextech.core.messaging.Contact;
import dev.nextech.core.messaging.ContactBook;
import dev.nextech.core.messaging.Conversation;
import dev.nextech.core.messaging.ConversationId;
import dev.nextech.core.messaging.ConversationStore;
import dev.nextech.core.messaging.Delivery;
import dev.nextech.core.messaging.Group;
import dev.nextech.core.messaging.MessageStatus;
import dev.nextech.core.storage.FileFormat;
import dev.nextech.core.service.SavedServer;
import dev.nextech.core.storage.FileStore;
import dev.nextech.core.storage.StoredFile;
import dev.nextech.core.storage.Transfer;
import dev.nextech.core.storage.TransferLog;
import dev.nextech.core.storage.TransferState;
import dev.nextech.mod.device.state.DeviceStateSpec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A laptop's persistent state, kept in its M1 device state (never in block-entity NBT), so it
 * survives unloads and restarts.
 *
 * <p>Schema 5 (M9.4) adds groups: a group conversation's {@code group} (id, name, owner, members,
 * revision, left, nonce; an id that is not its owner's is rejected), its per-author {@code seen_by}
 * numbers, and an outgoing group message's {@code deliveries} (one per recipient) and {@code event}.
 * A malformed group or delivery is dropped on its own; the laptop's other state is kept.
 *
 * <p>Schema 4 (M9.3) adds an optional {@code expires} to messages (the outgoing queue's deadline;
 * older messages have none). Loading queues a message that was being sent again (same number).
 *
 * <p>Schema 3 (M9.2) adds {@code contacts}: device UUID and the users' own label, decoded entry by
 * entry (a malformed one is dropped, the first of a repeated device kept, at most 32: the excess is
 * logged, never dropped silently); schema 2 data reads with no contacts.
 *
 * <p>Schema 2 (M9.1) keeps messages as conversations ({@link ConversationStore}: at most 12
 * conversations and 100 messages). Schema 1's {@code inbox} is migrated into one read-only
 * "Earlier messages" conversation whose senders' names and addresses are kept as unverified
 * history, never as identities. Conversations decode leniently: a malformed message or
 * conversation is dropped, the rest of the laptop's state is kept. Loading applies the store's
 * rules (bounds; a message still being sent when the server stopped becomes failed).
 *
 * @param on            whether it is switched on
 * @param hostname      the name other laptops see (empty: a name derived from the device id)
 * @param wifiKey       the key it presents to secured wireless networks
 * @param stored        internal battery charge, FE
 * @param conversations conversations, least recently active first
 * @param nextMessageId the next outgoing message number
 * @param contacts      saved contacts (schema 3, M9.2), in the order added, at most {@link ContactBook#MAX_CONTACTS}
 * @param files         stored files (schema 6, M10), in the order created, within {@link FileStore}'s limits
 * @param transfers     file transfer records (schema 6, M10), oldest first, at most {@link TransferLog#MAX_RECORDS}
 * @param servers       saved servers (schema 7, M11.2), in the order saved, at most {@link SavedServer#MAX_SAVED}; bookmarks
 *                      only, never access
 */
public record LaptopState(boolean on, String hostname, Optional<String> wifiKey, long stored, List<Conversation> conversations, long nextMessageId,
		List<Contact> contacts, List<StoredFile> files, List<Transfer> transfers, List<SavedServer> servers) {
	/** Longest hostname. */
	public static final int MAX_HOSTNAME = 24;
	/** Longest message text. */
	public static final int MAX_TEXT = ChatMessage.MAX_TEXT;
	/** The legacy conversation's name. */
	public static final String LEGACY_NAME = "Earlier messages";

	/**
	 * A received message as the old inbox listed it (a read-only view of the conversations, kept for
	 * callers that only need "what arrived").
	 *
	 * @param from    sender name: the conversation's name, the historical name (legacy) or "automation"
	 * @param address sender address, the historical address (legacy) or the automation's tag
	 * @param text    text
	 * @param time    game time
	 */
	public record Mail(String from, String address, String text, long time) {
	}

	/** Reads a list element by element, dropping those that do not decode (never failing the whole list). */
	static <T> Codec<List<T>> lenientList(Codec<T> codec, int max) {
		return Codec.PASSTHROUGH.listOf().xmap(
				(List<Dynamic<?>> list) -> {
					List<T> out = new ArrayList<>();
					for (Dynamic<?> d : list.subList(0, Math.min(max, list.size()))) {
						codec.parse(d).result().ifPresent(out::add);
					}
					return List.copyOf(out);
				},
				(List<T> list) -> {
					List<Dynamic<?>> out = new ArrayList<>();
					for (T t : list) {
						out.add(new Dynamic<>(NbtOps.INSTANCE, codec.encodeStart(NbtOps.INSTANCE, t).getOrThrow()));
					}
					return out;
				});
	}

	private static final Codec<MessageStatus> STATUS = Codec.STRING.comapFlatMap(s -> {
		try {
			return DataResult.success(MessageStatus.valueOf(s));
		} catch (IllegalArgumentException e) {
			return DataResult.error(() -> "unknown message status " + s);
		}
	}, MessageStatus::name);

	private static final Codec<java.util.UUID> UUID_CODEC = Codec.STRING.comapFlatMap(s -> {
		try {
			return DataResult.success(java.util.UUID.fromString(s));
		} catch (IllegalArgumentException e) {
			return DataResult.error(() -> "bad uuid " + s);
		}
	}, java.util.UUID::toString);

	/** A group message's delivery to one recipient (M9.4). */
	private static final Codec<Delivery> DELIVERY = RecordCodecBuilder.<DeliveryRaw>create(i -> i.group(
			UUID_CODEC.fieldOf("to").forGetter(DeliveryRaw::to),
			STATUS.fieldOf("status").forGetter(DeliveryRaw::status),
			Codec.string(0, ChatMessage.MAX_REASON).optionalFieldOf("reason", "").forGetter(DeliveryRaw::reason)
	).apply(i, DeliveryRaw::new)).flatXmap(r -> {
		try {
			return DataResult.success(new Delivery(r.to(), r.status(), r.reason()));
		} catch (RuntimeException e) {
			return DataResult.error(() -> "bad delivery: " + e.getMessage());
		}
	}, d -> DataResult.success(new DeliveryRaw(d.recipient(), d.status(), d.reason())));

	private record DeliveryRaw(java.util.UUID to, MessageStatus status, String reason) {
	}

	/** A message as stored, before the rules of {@link ChatMessage} are checked. */
	private record RawMessage(long id, boolean out, String text, long time, MessageStatus status, String reason, String author, String origin,
			long expires, List<Delivery> deliveries, int event) {
	}

	private static final Codec<RawMessage> RAW_MESSAGE = RecordCodecBuilder.create(i -> i.group(
			Codec.LONG.fieldOf("id").forGetter(RawMessage::id),
			Codec.BOOL.fieldOf("out").forGetter(RawMessage::out),
			Codec.string(0, ChatMessage.MAX_TEXT).fieldOf("text").forGetter(RawMessage::text),
			Codec.LONG.fieldOf("time").forGetter(RawMessage::time),
			STATUS.fieldOf("status").forGetter(RawMessage::status),
			Codec.string(0, ChatMessage.MAX_REASON).optionalFieldOf("reason", "").forGetter(RawMessage::reason),
			Codec.string(0, ChatMessage.MAX_META).optionalFieldOf("author", "").forGetter(RawMessage::author),
			Codec.string(0, ChatMessage.MAX_META).optionalFieldOf("origin", "").forGetter(RawMessage::origin),
			Codec.LONG.optionalFieldOf("expires", 0L).forGetter(RawMessage::expires),
			lenientList(DELIVERY, Group.MAX_MEMBERS).optionalFieldOf("deliveries", List.of()).forGetter(RawMessage::deliveries),
			Codec.INT.optionalFieldOf("event", ChatMessage.TEXT).forGetter(RawMessage::event)
	).apply(i, RawMessage::new));

	/** A message; one that breaks a rule (a state that does not fit its direction) is an error, never an exception. */
	private static final Codec<ChatMessage> MESSAGE = RAW_MESSAGE.flatXmap(r -> {
		try {
			if (r.out() && r.deliveries().isEmpty() && r.event() != ChatMessage.TEXT) {
				return DataResult.error(() -> "a group event without deliveries");
			}
			return DataResult.success(new ChatMessage(r.id(), r.out(), r.text(), r.time(), r.status(), r.reason(), r.author(), r.origin(), r.expires(),
					r.deliveries(), r.event()));
		} catch (RuntimeException e) {
			return DataResult.error(() -> "bad message: " + e.getMessage());
		}
	}, m -> DataResult.success(new RawMessage(m.id(), m.outgoing(), m.text(), m.time(), m.status(), m.reason(), m.author(), m.origin(),
			m.expires(), m.deliveries(), m.event())));

	private static final Codec<ConversationId> CONVERSATION_ID = Codec.STRING.comapFlatMap(
			s -> ConversationId.decode(s).map(DataResult::success).orElseGet(() -> DataResult.error(() -> "bad conversation id " + s)),
			ConversationId::encode);

	/** A group (M9.4); one whose id is not its owner's ({@link Group#idFor}) is an error. */
	private static final Codec<Group> GROUP = RecordCodecBuilder.<GroupRaw>create(i -> i.group(
			UUID_CODEC.fieldOf("id").forGetter(GroupRaw::id),
			Codec.STRING.fieldOf("name").forGetter(GroupRaw::name),
			UUID_CODEC.fieldOf("owner").forGetter(GroupRaw::owner),
			lenientList(UUID_CODEC, Group.MAX_MEMBERS * 2).fieldOf("members").forGetter(GroupRaw::members),
			Codec.LONG.optionalFieldOf("revision", 1L).forGetter(GroupRaw::revision),
			Codec.BOOL.optionalFieldOf("left", false).forGetter(GroupRaw::left),
			Codec.LONG.fieldOf("nonce").forGetter(GroupRaw::nonce)
	).apply(i, GroupRaw::new)).flatXmap(r -> {
		try {
			if (!r.id().equals(Group.idFor(r.owner(), r.nonce()))) {
				return DataResult.error(() -> "a group id that is not its owner's");
			}
			return DataResult.success(new Group(r.id(), r.name(), r.owner(), r.members(), r.revision(), r.left(), r.nonce()));
		} catch (RuntimeException e) {
			return DataResult.error(() -> "bad group: " + e.getMessage());
		}
	}, g -> DataResult.success(new GroupRaw(g.id(), g.name(), g.owner(), g.members(), g.revision(), g.left(), g.nonce())));

	private record GroupRaw(java.util.UUID id, String name, java.util.UUID owner, List<java.util.UUID> members, long revision, boolean left,
			long nonce) {
	}

	/** Numbers seen from one author in a group. */
	private record SeenBy(java.util.UUID author, List<Long> ids) {
	}

	private static final Codec<SeenBy> SEEN_BY = RecordCodecBuilder.create(i -> i.group(
			UUID_CODEC.fieldOf("author").forGetter(SeenBy::author),
			Codec.LONG.listOf().fieldOf("ids").forGetter(SeenBy::ids)
	).apply(i, SeenBy::new));

	private record ConversationRaw(ConversationId id, String name, String address, List<ChatMessage> messages, List<Long> seen,
			Optional<Group> group, List<SeenBy> seenBy) {
	}

	/** A conversation; a group conversation without a valid group is an error (that conversation dropped, the rest kept). */
	private static final Codec<Conversation> CONVERSATION = RecordCodecBuilder.<ConversationRaw>create(i -> i.group(
			CONVERSATION_ID.fieldOf("id").forGetter(ConversationRaw::id),
			Codec.string(0, Conversation.MAX_NAME).optionalFieldOf("name", "").forGetter(ConversationRaw::name),
			Codec.string(0, 32).optionalFieldOf("address", "").forGetter(ConversationRaw::address),
			lenientList(MESSAGE, 2 * ConversationStore.MAX_MESSAGES).optionalFieldOf("messages", List.of()).forGetter(ConversationRaw::messages),
			Codec.LONG.listOf().optionalFieldOf("seen", List.of()).forGetter(ConversationRaw::seen),
			GROUP.optionalFieldOf("group").forGetter(ConversationRaw::group),
			lenientList(SEEN_BY, Group.MAX_MEMBERS).optionalFieldOf("seen_by", List.of()).forGetter(ConversationRaw::seenBy)
	).apply(i, ConversationRaw::new)).flatXmap(r -> {
		try {
			if (r.id().kind() == ConversationId.Kind.GROUP && (r.group().isEmpty() || !r.id().group().orElseThrow().equals(r.group().get().id()))) {
				return DataResult.error(() -> "a group conversation without its group");
			}
			java.util.Map<java.util.UUID, List<Long>> by = new java.util.HashMap<>();
			r.seenBy().forEach(x -> by.putIfAbsent(x.author(), x.ids()));
			return DataResult.success(new Conversation(r.id(), r.name(), r.address(), r.messages(), r.seen(), r.group().orElse(null), by));
		} catch (RuntimeException e) {
			return DataResult.error(() -> "bad conversation: " + e.getMessage());
		}
	}, c -> DataResult.success(new ConversationRaw(c.id(), c.name(), c.address(), c.messages(), c.seen(), Optional.ofNullable(c.group()),
			c.seenBy().entrySet().stream().map(e -> new SeenBy(e.getKey(), e.getValue())).toList())));

	/** A contact; a bad UUID or a name that is empty once cleaned is an error (that entry dropped), never an exception. */
	private static final Codec<Contact> CONTACT = RecordCodecBuilder.<ContactRaw>create(i -> i.group(
			Codec.STRING.fieldOf("device").forGetter(ContactRaw::device),
			Codec.STRING.fieldOf("name").forGetter(ContactRaw::name)
	).apply(i, ContactRaw::new)).flatXmap(r -> {
		try {
			return DataResult.success(new Contact(java.util.UUID.fromString(r.device()), r.name()));
		} catch (RuntimeException e) {
			return DataResult.error(() -> "bad contact: " + e.getMessage());
		}
	}, c -> DataResult.success(new ContactRaw(c.device().toString(), c.name())));

	private record ContactRaw(String device, String name) {
	}

	private static final Codec<FileFormat> FORMAT = Codec.STRING.comapFlatMap(
			s -> FileFormat.of(s).map(DataResult::success).orElseGet(() -> DataResult.error(() -> "unknown file format " + s)), FileFormat::extension);

	private static final Codec<StoredFile.Field> FIELD = RecordCodecBuilder.<FieldRaw>create(i -> i.group(
			Codec.STRING.fieldOf("k").forGetter(FieldRaw::k),
			Codec.STRING.fieldOf("v").forGetter(FieldRaw::v)
	).apply(i, FieldRaw::new)).flatXmap(r -> {
		try {
			return DataResult.success(new StoredFile.Field(r.k(), r.v()));
		} catch (RuntimeException e) {
			return DataResult.error(() -> "bad field: " + e.getMessage());
		}
	}, f -> DataResult.success(new FieldRaw(f.key(), f.value())));

	private record FieldRaw(String k, String v) {
	}

	/**
	 * A stored file (M10); one that breaks a rule (a bad name, content over the limit, a bad field) is
	 * an error: that file is dropped on its own, never the laptop's other state.
	 */
	private static final Codec<StoredFile> FILE = RecordCodecBuilder.<FileRaw>create(i -> i.group(
			UUID_CODEC.fieldOf("id").forGetter(FileRaw::id),
			Codec.string(0, 4 * StoredFile.MAX_NAME).fieldOf("name").forGetter(FileRaw::name),
			FORMAT.fieldOf("format").forGetter(FileRaw::format),
			Codec.string(0, StoredFile.MAX_BYTES).optionalFieldOf("text", "").forGetter(FileRaw::text),
			FIELD.listOf(0, StoredFile.MAX_FIELDS).optionalFieldOf("fields", List.of()).forGetter(FileRaw::fields),
			Codec.LONG.fieldOf("created").forGetter(FileRaw::created),
			Codec.LONG.fieldOf("modified").forGetter(FileRaw::modified),
			Codec.LONG.optionalFieldOf("revision", 1L).forGetter(FileRaw::revision)
	).apply(i, FileRaw::new)).flatXmap(r -> {
		try {
			return DataResult.success(new StoredFile(r.id(), r.name(), r.format(), r.text(), r.fields(), r.created(), r.modified(), r.revision()));
		} catch (RuntimeException e) {
			return DataResult.error(() -> "bad file: " + e.getMessage());
		}
	}, f -> DataResult.success(new FileRaw(f.id(), f.name(), f.format(), f.text(), f.fields(), f.created(), f.modified(), f.revision())));

	private record FileRaw(java.util.UUID id, String name, FileFormat format, String text, List<StoredFile.Field> fields, long created, long modified,
			long revision) {
	}

	private static final Codec<TransferState> TRANSFER_STATE = Codec.STRING.comapFlatMap(s -> {
		try {
			return DataResult.success(TransferState.valueOf(s));
		} catch (IllegalArgumentException e) {
			return DataResult.error(() -> "unknown transfer state " + s);
		}
	}, TransferState::name);

	/** A transfer record (M10); a malformed one is dropped on its own. */
	private static final Codec<Transfer> TRANSFER = RecordCodecBuilder.<TransferRaw>create(i -> i.group(
			UUID_CODEC.fieldOf("id").forGetter(TransferRaw::id),
			Codec.BOOL.fieldOf("out").forGetter(TransferRaw::out),
			UUID_CODEC.fieldOf("peer").forGetter(TransferRaw::peer),
			Codec.string(0, 4 * Transfer.MAX_PEER_NAME).optionalFieldOf("peer_name", "").forGetter(TransferRaw::peerName),
			UUID_CODEC.fieldOf("file").forGetter(TransferRaw::file),
			Codec.LONG.optionalFieldOf("revision", 1L).forGetter(TransferRaw::revision),
			Codec.string(0, 4 * StoredFile.MAX_NAME).fieldOf("name").forGetter(TransferRaw::name),
			FORMAT.fieldOf("format").forGetter(TransferRaw::format),
			Codec.INT.fieldOf("size").forGetter(TransferRaw::size),
			TRANSFER_STATE.fieldOf("state").forGetter(TransferRaw::state),
			Codec.string(0, 4 * Transfer.MAX_REASON).optionalFieldOf("reason", "").forGetter(TransferRaw::reason),
			Codec.INT.optionalFieldOf("attempts", 0).forGetter(TransferRaw::attempts),
			Codec.LONG.fieldOf("created").forGetter(TransferRaw::created),
			Codec.LONG.optionalFieldOf("finished", 0L).forGetter(TransferRaw::finished)
	).apply(i, TransferRaw::new)).flatXmap(r -> {
		try {
			return DataResult.success(new Transfer(r.id(), r.out(), r.peer(), r.peerName(), r.file(), r.revision(), r.name(), r.format(), r.size(),
					r.state(), r.reason(), r.attempts(), r.created(), r.finished()));
		} catch (RuntimeException e) {
			return DataResult.error(() -> "bad transfer: " + e.getMessage());
		}
	}, t -> DataResult.success(new TransferRaw(t.id(), t.outgoing(), t.peer(), t.peerName(), t.file(), t.revision(), t.name(), t.format(), t.size(),
			t.state(), t.reason(), t.attempts(), t.created(), t.finished())));

	private record TransferRaw(java.util.UUID id, boolean out, java.util.UUID peer, String peerName, java.util.UUID file, long revision, String name,
			FileFormat format, int size, TransferState state, String reason, int attempts, long created, long finished) {
	}

	/** A saved server (M11.2); a malformed one is dropped on its own. */
	private static final Codec<SavedServer> SAVED_SERVER = RecordCodecBuilder.<SavedServerRaw>create(i -> i.group(
			UUID_CODEC.fieldOf("server").forGetter(SavedServerRaw::server),
			Codec.string(0, 4 * SavedServer.MAX_NAME).optionalFieldOf("name", "").forGetter(SavedServerRaw::name),
			Codec.LONG.optionalFieldOf("saved", 0L).forGetter(SavedServerRaw::saved)
	).apply(i, SavedServerRaw::new)).flatXmap(r -> {
		try {
			return DataResult.success(new SavedServer(r.server(), r.name(), r.saved()));
		} catch (RuntimeException e) {
			return DataResult.error(() -> "bad saved server: " + e.getMessage());
		}
	}, v -> DataResult.success(new SavedServerRaw(v.server(), v.name(), v.saved())));

	private record SavedServerRaw(java.util.UUID server, String name, long saved) {
	}

	private static final Codec<LaptopState> RAW = RecordCodecBuilder.create(i -> i.group(
			Codec.BOOL.optionalFieldOf("on", false).forGetter(LaptopState::on),
			Codec.string(0, MAX_HOSTNAME).optionalFieldOf("hostname", "").forGetter(LaptopState::hostname),
			Codec.string(1, 64).optionalFieldOf("wifi_key").forGetter(LaptopState::wifiKey),
			Codec.LONG.optionalFieldOf("stored", 0L).forGetter(LaptopState::stored),
			lenientList(CONVERSATION, 4 * ConversationStore.MAX_CONVERSATIONS).optionalFieldOf("conversations", List.of())
					.forGetter(LaptopState::conversations),
			Codec.LONG.optionalFieldOf("next_message_id", 1L).forGetter(LaptopState::nextMessageId),
			lenientList(CONTACT, 4 * ContactBook.MAX_CONTACTS).optionalFieldOf("contacts", List.of()).forGetter(LaptopState::contacts),
			lenientList(FILE, 2 * FileStore.MAX_FILES).optionalFieldOf("files", List.of()).forGetter(LaptopState::files),
			lenientList(TRANSFER, 2 * TransferLog.MAX_RECORDS).optionalFieldOf("transfers", List.of()).forGetter(LaptopState::transfers),
			lenientList(SAVED_SERVER, 2 * SavedServer.MAX_SAVED).optionalFieldOf("servers", List.of()).forGetter(LaptopState::servers)
	).apply(i, LaptopState::new));

	/** Codec of the current schema; decoding applies the store's loading rules. */
	public static final Codec<LaptopState> CODEC = RAW.xmap(LaptopState::loaded, s -> s);

	/** Schema 1 → 2: the inbox becomes one read-only legacy conversation (unverified senders kept as history). */
	static Tag migrateInbox(Tag tag) {
		if (!(tag instanceof CompoundTag c)) {
			return tag;
		}
		CompoundTag out = c.copy();
		ListTag inbox = out.getListOrEmpty("inbox");
		out.remove("inbox");
		ListTag messages = new ListTag();
		long id = 1;
		for (Tag t : inbox) {
			if (t instanceof CompoundTag mail) {
				CompoundTag m = new CompoundTag();
				m.putLong("id", id++);
				m.putBoolean("out", false);
				m.putString("text", mail.getStringOr("text", ""));
				m.putLong("time", mail.getLongOr("time", 0));
				m.putString("status", MessageStatus.READ.name()); // there was no unread state: nothing new
				m.putString("author", mail.getStringOr("from", ""));
				m.putString("origin", mail.getStringOr("address", ""));
				messages.add(m);
			}
		}
		ListTag conversations = new ListTag();
		if (!messages.isEmpty()) {
			CompoundTag legacy = new CompoundTag();
			legacy.putString("id", ConversationId.LEGACY.encode());
			legacy.putString("name", LEGACY_NAME);
			legacy.put("messages", messages);
			conversations.add(legacy);
		}
		out.put("conversations", conversations);
		return out;
	}

	/** Persistence spec (schema 7). */
	public static final DeviceStateSpec<LaptopState> SPEC = new DeviceStateSpec<>(NetworkKind.LAPTOP.type().id(), CODEC,
			() -> new LaptopState(false, "", Optional.empty(), 0, List.of(), 1, List.of(), List.of(), List.of(), List.of()),
			MigrationChain.<Tag>builder("laptop_state", 7).add(new Migration<>(1, "inbox into a legacy conversation (M9.1)", LaptopState::migrateInbox))
					.add(new Migration<>(2, "contacts (M9.2): none yet", tag -> tag))
					.add(new Migration<>(3, "message deadlines (M9.3): none on older messages", tag -> tag))
					.add(new Migration<>(4, "groups (M9.4): none yet", tag -> tag))
					.add(new Migration<>(5, "files and transfers (M10): none yet", tag -> tag))
					.add(new Migration<>(6, "saved servers (M11.2): none yet", tag -> tag)).build());

	public LaptopState {
		conversations = List.copyOf(conversations);
		contacts = List.copyOf(contacts);
		files = List.copyOf(files);
		transfers = List.copyOf(transfers);
		servers = List.copyOf(servers);
		stored = Math.max(0, stored);
		nextMessageId = Math.max(1, nextMessageId);
	}

	/** The state as read from disk: the store's loading rules applied. */
	private static LaptopState loaded(LaptopState raw) {
		int droppedGroups = ConversationStore.droppedGroups(raw.conversations());
		if (droppedGroups > 0) {
			dev.nextech.mod.NexTechLog.DATA.warn("A laptop's saved conversations had {} group(s) over the limit of {}; kept the first ones",
					droppedGroups, Group.MAX_GROUPS);
		}
		int dropped = ContactBook.dropped(raw.contacts());
		if (dropped > 0) {
			dev.nextech.mod.NexTechLog.DATA.warn("A laptop's saved contacts had {} repeated or excess entr{} (limit {}); kept the first ones",
					dropped, dropped == 1 ? "y" : "ies", ContactBook.MAX_CONTACTS);
		}
		int droppedFiles = FileStore.dropped(raw.files());
		if (droppedFiles > 0) {
			dev.nextech.mod.NexTechLog.DATA.warn("A laptop's saved files had {} repeated or excess entr{} (limits {} files, {} bytes); kept the first ones",
					droppedFiles, droppedFiles == 1 ? "y" : "ies", FileStore.MAX_FILES, FileStore.CAPACITY);
		}
		int droppedServers = SavedServer.dropped(raw.servers());
		if (droppedServers > 0) {
			dev.nextech.mod.NexTechLog.DATA.warn("A laptop's saved servers had {} repeated or excess entr{} (limit {}); kept the first ones",
					droppedServers, droppedServers == 1 ? "y" : "ies", SavedServer.MAX_SAVED);
		}
		return raw.withStore(ConversationStore.load(raw.conversations(), raw.nextMessageId())).withContacts(ContactBook.load(raw.contacts()))
				.withFiles(FileStore.load(raw.files())).withTransfers(TransferLog.load(raw.transfers())).withServers(SavedServer.load(raw.servers()));
	}

	/**
	 * The state before M11.2 (no saved servers).
	 */
	public LaptopState(boolean on, String hostname, Optional<String> wifiKey, long stored, List<Conversation> conversations, long nextMessageId,
			List<Contact> contacts, List<StoredFile> files, List<Transfer> transfers) {
		this(on, hostname, wifiKey, stored, conversations, nextMessageId, contacts, files, transfers, List.of());
	}

	/** @return the state with these saved servers (M11.2) */
	public LaptopState withServers(List<SavedServer> list) {
		return new LaptopState(on, hostname, wifiKey, stored, conversations, nextMessageId, contacts, files, transfers, list);
	}

	/**
	 * The state before M10 (no files, no transfers).
	 */
	public LaptopState(boolean on, String hostname, Optional<String> wifiKey, long stored, List<Conversation> conversations, long nextMessageId,
			List<Contact> contacts) {
		this(on, hostname, wifiKey, stored, conversations, nextMessageId, contacts, List.of(), List.of(), List.of());
	}

	/** @return the files as a live store (changes are kept with {@link #withFiles}) */
	public FileStore fileStore() {
		return FileStore.load(files);
	}

	/** @return the state with these files */
	public LaptopState withFiles(FileStore store) {
		return new LaptopState(on, hostname, wifiKey, stored, conversations, nextMessageId, contacts, store.export(), transfers, servers);
	}

	/** @return the transfer records as a live log (changes are kept with {@link #withTransfers}) */
	public TransferLog transferLog() {
		return TransferLog.restore(transfers);
	}

	/** @return the state with these transfer records */
	public LaptopState withTransfers(TransferLog log) {
		return new LaptopState(on, hostname, wifiKey, stored, conversations, nextMessageId, contacts, files, log.export(), servers);
	}

	/** @return the contacts as a live book (changes are kept with {@link #withContacts}) */
	public ContactBook contactBook() {
		return ContactBook.load(contacts);
	}

	/** @return the state with these contacts */
	public LaptopState withContacts(ContactBook book) {
		return new LaptopState(on, hostname, wifiKey, stored, conversations, nextMessageId, book.export(), files, transfers, servers);
	}

	/** @return the conversations as a live store (changes are kept with {@link #withStore}) */
	public ConversationStore store() {
		return ConversationStore.restore(conversations, nextMessageId);
	}

	/** @return the state with these conversations */
	public LaptopState withStore(ConversationStore store) {
		return new LaptopState(on, hostname, wifiKey, stored, store.conversations(), store.nextId(), contacts, files, transfers, servers);
	}

	/** @return every received message, oldest first, as the old inbox listed them */
	public List<Mail> inbox() {
		List<Mail> out = new ArrayList<>();
		for (Conversation c : conversations) {
			for (ChatMessage m : c.messages()) {
				if (m.outgoing()) {
					continue;
				}
				out.add(switch (c.id().kind()) {
					case DEVICE -> new Mail(c.name(), c.address(), m.text(), m.time());
					case LEGACY -> new Mail(m.author(), m.origin(), m.text(), m.time());
					case AUTOMATION -> new Mail(LaptopBlockEntity.ALERT_FROM, m.author(), m.text(), m.time());
					case GROUP -> new Mail(m.origin(), c.name(), m.text(), m.time());
				});
			}
		}
		out.sort(java.util.Comparator.comparingLong(Mail::time));
		return out;
	}

	public LaptopState withOn(boolean value) {
		return new LaptopState(value, hostname, wifiKey, stored, conversations, nextMessageId, contacts, files, transfers, servers);
	}

	public LaptopState withStored(long value) {
		return new LaptopState(on, hostname, wifiKey, value, conversations, nextMessageId, contacts, files, transfers, servers);
	}

	public LaptopState withHostname(String value) {
		return new LaptopState(on, value, wifiKey, stored, conversations, nextMessageId, contacts, files, transfers, servers);
	}

	public LaptopState withWifiKey(Optional<String> value) {
		return new LaptopState(on, hostname, value, stored, conversations, nextMessageId, contacts, files, transfers, servers);
	}
}
