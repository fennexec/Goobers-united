package dev.nextech.core.messaging;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * One laptop's conversations: bounded, deterministic, no Minecraft types. The order is activity:
 * a conversation moves to the end (most recent) when a message is sent or received in it.
 *
 * <p><b>Bounds</b>, kept after every change and on loading: at most {@link #MAX_CONVERSATIONS}
 * conversations and {@link #MAX_MESSAGES} messages. Over the message bound, the oldest message of
 * the least recently active conversation goes first; over the conversation bound, the least
 * recently active conversation goes. A message waiting to be delivered is never removed, nor its
 * conversation; a group conversation is never removed either (only its old messages), so its
 * membership is never forgotten. At most {@link Group#MAX_GROUPS} groups.
 *
 * <p><b>Outgoing queue</b>: the waiting messages are the queue (no second copy anywhere). A direct
 * message has one delivery (itself); a group message (M9.4) has one {@link Delivery} per recipient,
 * each with its own state, reason and receipt, all sharing the message's number, text and deadline.
 * At most {@link #MAX_PENDING} messages wait, with at most {@link #MAX_PENDING_DELIVERIES} waiting
 * deliveries and {@link #MAX_PENDING_CHARS} characters of text, in at most
 * {@link #MAX_PENDING_CONVERSATIONS} conversations; at most {@link #MAX_IN_FLIGHT} deliveries are
 * being sent at once. A new message beyond that is refused, never a waiting one dropped. Each
 * outgoing message keeps its number for every attempt and expires {@link #LIFETIME} ticks after
 * it was written.
 *
 * <p><b>Repeats</b>: incoming messages carry the sender's number and its low-water mark. The
 * receiver remembers the numbers it accepted at or above that mark (the highest {@link #SEEN}; in a
 * group, per author); a number it remembers, or still has in the conversation, is a repeat:
 * confirmed again, not stored again.
 *
 * <p><b>Loading</b>: a delivery still {@code SENDING} waits again ({@code QUEUED}, same number);
 * waiting messages beyond the queue bounds become {@code FAILED} ("queue limit on load"), newest
 * first, never silently dropped.
 */
public final class ConversationStore {
	/** Most conversations. */
	public static final int MAX_CONVERSATIONS = 12;
	/** Most messages, all conversations together. */
	public static final int MAX_MESSAGES = 100;
	/** Most deliveries being sent at once. */
	public static final int MAX_IN_FLIGHT = 8;
	/** Most messages waiting to be delivered (sending or queued, to anyone). */
	public static final int MAX_PENDING = 16;
	/** Most waiting deliveries (a group message has one per recipient). */
	public static final int MAX_PENDING_DELIVERIES = 64;
	/** Most characters of waiting text (16 full messages). */
	public static final int MAX_PENDING_CHARS = MAX_PENDING * ChatMessage.MAX_TEXT;
	/** Most conversations with waiting messages (with the never-evicted groups, under {@link #MAX_CONVERSATIONS}). */
	public static final int MAX_PENDING_CONVERSATIONS = 8;
	/** How long an outgoing message may wait, game ticks (one hour of server time, three Minecraft days). */
	public static final long LIFETIME = 72_000;
	/** Incoming message numbers remembered per conversation (per author in a group). */
	public static final int SEEN = 64;
	/** The waiting reason of a delivery that was being sent when the server stopped. */
	public static final String INTERRUPTED = "interrupted by a restart: will try again";
	/** The failure reason of waiting messages over the queue bounds when loaded. */
	public static final String LOAD_LIMIT = "queue limit on load";
	/** The reason of an expired message. */
	public static final String NOT_IN_TIME = "not delivered in time";
	/** The failure reason of a delivery to someone no longer in the group. */
	public static final String NOT_A_MEMBER = "no longer in the group";

	/**
	 * A delivery being sent.
	 *
	 * @param peer the recipient
	 * @param id   the message's number
	 * @param chat its conversation
	 */
	public record Pending(UUID peer, long id, ConversationId chat) {
		/** A direct message's delivery. */
		public Pending(UUID peer, long id) {
			this(peer, id, ConversationId.device(peer));
		}
	}

	/**
	 * A waiting delivery as the delivery cycle sees it.
	 *
	 * @param peer    the recipient
	 * @param id      the message's number
	 * @param status  {@code SENDING} or {@code QUEUED}
	 * @param expires its deadline
	 * @param chat    its conversation (the recipient's for a direct message, the group's for a group message)
	 */
	public record Waiting(UUID peer, long id, MessageStatus status, long expires, ConversationId chat) {
		/** A direct message's delivery. */
		public Waiting(UUID peer, long id, MessageStatus status, long expires) {
			this(peer, id, status, expires, ConversationId.device(peer));
		}
	}

	/**
	 * What sending did.
	 *
	 * @param message the stored message, if any
	 * @param refusal why not, if not
	 */
	public record Sent(Optional<ChatMessage> message, String refusal) {
	}

	/** What happened to an incoming message. */
	public enum Received {
		/** Stored (and unread). */
		NEW,
		/** Already received: not stored again. */
		REPEAT,
		/** Not accepted (a group message from someone not entitled to send it): no receipt. */
		REJECTED
	}

	/** How a group recipient can be reached when a message is written. */
	public enum Reach {
		/** Reachable now: sent at once. */
		NOW,
		/** Not reachable now but exists: queued. */
		LATER,
		/** No longer exists: failed at once. */
		GONE
	}

	/** Least recently active first. */
	private final LinkedHashMap<ConversationId, Conversation> conversations = new LinkedHashMap<>();
	private long nextId;

	private ConversationStore(long nextId) {
		this.nextId = Math.max(1, nextId);
	}

	/** @return an empty store */
	public static ConversationStore empty() {
		return new ConversationStore(1);
	}

	/**
	 * Rebuilds a store from saved conversations (least recently active first), enforcing every
	 * rule: duplicate conversations and message numbers dropped, interrupted sends queued again,
	 * the group, queue and storage bounds.
	 *
	 * @param saved  the conversations
	 * @param nextId the saved next message number
	 * @return the store
	 */
	public static ConversationStore load(Collection<Conversation> saved, long nextId) {
		return build(saved, nextId, true);
	}

	/**
	 * Rebuilds a live store from conversations another store of this laptop produced (no restart in
	 * between): like {@link #load}, but deliveries being sent stay {@code SENDING}.
	 *
	 * @param conversations the conversations, least recently active first
	 * @param nextId        the next message number
	 * @return the store
	 */
	public static ConversationStore restore(Collection<Conversation> conversations, long nextId) {
		return build(conversations, nextId, false);
	}

	/**
	 * @param saved conversations as saved
	 * @return how many group conversations {@link #load} drops over {@link Group#MAX_GROUPS}
	 */
	public static int droppedGroups(Collection<Conversation> saved) {
		return (int) Math.max(0, saved.stream().filter(c -> c.group() != null).map(Conversation::id).distinct().count() - Group.MAX_GROUPS);
	}

	private static ConversationStore build(Collection<Conversation> saved, long nextId, boolean restarted) {
		ConversationStore store = new ConversationStore(nextId);
		int groups = 0;
		for (Conversation c : saved) {
			if (store.conversations.containsKey(c.id())) {
				continue;
			}
			if (c.group() != null) {
				if (groups >= Group.MAX_GROUPS) {
					continue; // over the bound (edited data): the caller logs it
				}
				groups++;
			}
			List<ChatMessage> kept = new ArrayList<>();
			Set<String> ids = new HashSet<>();
			for (ChatMessage m : c.messages()) {
				String key = (m.outgoing() ? "o" : "i" + m.author()) + m.id();
				if (m.id() != 0 && !ids.add(key)) {
					continue; // a repeated number in one direction (from one author)
				}
				if (m.outgoing() && !c.id().replyable()) {
					continue; // only device and group conversations have sent messages
				}
				if (m.group() && c.group() == null) {
					continue; // deliveries only in a group conversation
				}
				kept.add(restarted ? interrupted(m) : m);
				if (m.outgoing()) {
					store.nextId = Math.max(store.nextId, m.id() + 1);
				}
			}
			store.conversations.put(c.id(), c.withMessages(kept));
		}
		store.limitQueueOnLoad();
		store.enforce();
		return store;
	}

	/** A message (or group delivery) that was being sent when the server stopped waits again. */
	private static ChatMessage interrupted(ChatMessage m) {
		if (m.group()) {
			ChatMessage out = m;
			for (Delivery d : m.deliveries()) {
				if (d.status() == MessageStatus.SENDING) {
					out = out.withDelivery(d.recipient(), MessageStatus.QUEUED, INTERRUPTED).orElse(out);
				}
			}
			return out;
		}
		return m.status() == MessageStatus.SENDING ? m.to(MessageStatus.QUEUED, INTERRUPTED) : m;
	}

	/** Waiting messages over the queue bounds (only possible in edited or foreign data) fail, newest first. */
	private void limitQueueOnLoad() {
		List<Waiting> waiting = waiting();
		Map<String, List<Waiting>> byMessage = new LinkedHashMap<>();
		for (Waiting w : waiting) {
			byMessage.computeIfAbsent(w.chat().encode() + "#" + w.id(), k -> new ArrayList<>()).add(w);
		}
		int messages = 0;
		int deliveries = 0;
		int inFlight = 0;
		int chars = 0;
		Set<ConversationId> chats = new HashSet<>();
		for (List<Waiting> ws : byMessage.values()) { // oldest number first
			Waiting first = ws.getFirst();
			ChatMessage m = find(first.chat(), first.id()).orElseThrow();
			int sending = (int) ws.stream().filter(w -> w.status() == MessageStatus.SENDING).count();
			boolean fits = messages < MAX_PENDING && deliveries + ws.size() <= MAX_PENDING_DELIVERIES
					&& chars + m.text().length() <= MAX_PENDING_CHARS && inFlight + sending <= MAX_IN_FLIGHT
					&& (chats.contains(first.chat()) || chats.size() < MAX_PENDING_CONVERSATIONS);
			if (fits) {
				messages++;
				deliveries += ws.size();
				inFlight += sending;
				chars += m.text().length();
				chats.add(first.chat());
			} else {
				ws.forEach(w -> change(w.chat(), w.peer(), w.id(), MessageStatus.FAILED, LOAD_LIMIT));
			}
		}
	}

	// ---- reading ----

	/** @return the conversations, least recently active first */
	public List<Conversation> conversations() {
		return List.copyOf(conversations.values());
	}

	/** @return a conversation */
	public Optional<Conversation> get(ConversationId id) {
		return Optional.ofNullable(conversations.get(id));
	}

	/** @return the groups this laptop takes part in (or took part in) */
	public List<Group> groups() {
		return conversations.values().stream().map(Conversation::group).filter(java.util.Objects::nonNull).toList();
	}

	/** @return the next outgoing message number */
	public long nextId() {
		return nextId;
	}

	/** @return all messages */
	public int messageCount() {
		return conversations.values().stream().mapToInt(c -> c.messages().size()).sum();
	}

	/** @return unread messages */
	public int unread() {
		return conversations.values().stream().mapToInt(Conversation::unread).sum();
	}

	/** @return the waiting deliveries (sending or queued), oldest number first */
	public List<Waiting> waiting() {
		List<Waiting> out = new ArrayList<>();
		conversations.values().forEach(c -> c.messages().stream().filter(m -> m.outgoing() && m.status().pending()).forEach(m -> {
			if (m.group()) {
				m.deliveries().stream().filter(d -> d.status().pending())
						.forEach(d -> out.add(new Waiting(d.recipient(), m.id(), d.status(), m.expires(), c.id())));
			} else {
				out.add(new Waiting(c.id().device().orElseThrow(), m.id(), m.status(), m.expires(), c.id()));
			}
		}));
		out.sort(Comparator.comparingLong(Waiting::id));
		return out;
	}

	/** @return the deliveries being sent */
	public List<Pending> sending() {
		return waiting().stream().filter(w -> w.status() == MessageStatus.SENDING).map(w -> new Pending(w.peer(), w.id(), w.chat())).toList();
	}

	/** @return how many deliveries are being sent */
	public int inFlight() {
		return sending().size();
	}

	/** @return how many messages wait (a group message counts once) */
	public int pendingMessages() {
		return (int) conversations.values().stream().flatMap(c -> c.messages().stream()).filter(m -> m.outgoing() && m.status().pending()).count();
	}

	/** @return the waiting messages' total text length */
	public int pendingChars() {
		return conversations.values().stream().flatMap(c -> c.messages().stream()).filter(m -> m.outgoing() && m.status().pending())
				.mapToInt(m -> m.text().length()).sum();
	}

	/**
	 * The low-water mark sent with a message to a laptop: the lowest number in that conversation
	 * that this laptop may still send again (sending, queued or failed), else the next number.
	 *
	 * @param peer the other laptop
	 * @return the mark
	 */
	public long lowWater(UUID peer) {
		return lowWater(ConversationId.device(peer));
	}

	/**
	 * The low-water mark of this laptop's own messages in a conversation (a direct one, or a group).
	 *
	 * @param chat the conversation
	 * @return the mark
	 */
	public long lowWater(ConversationId chat) {
		Conversation c = conversations.get(chat);
		if (c == null) {
			return nextId;
		}
		return c.messages().stream().filter(m -> m.outgoing() && (m.status().pending() || m.status() == MessageStatus.FAILED
				|| m.deliveries().stream().anyMatch(d -> d.status().pending() || d.status() == MessageStatus.FAILED)))
				.mapToLong(ChatMessage::id).min().orElse(nextId);
	}

	// ---- sending (direct) ----

	/**
	 * Stores a new outgoing message: {@code SENDING} if the other laptop is reachable now, else
	 * {@code QUEUED} (the caller decides whether it may be queued at all). Refused (nothing stored)
	 * when the queue is full.
	 *
	 * @param peer    the other laptop
	 * @param name    its hostname now (display)
	 * @param address its address now (display)
	 * @param text    the text
	 * @param time    game time
	 * @param now     whether it is reachable now
	 * @return the message, or why not
	 */
	public Sent send(UUID peer, String name, String address, String text, long time, boolean now) {
		ConversationId id = ConversationId.device(peer);
		Optional<String> refusal = refusal(id, new ChatMessage(0, true, text, time, MessageStatus.QUEUED, "", "", "").text().length(), 1, now ? 1 : 0);
		if (refusal.isPresent()) {
			return new Sent(Optional.empty(), refusal.get());
		}
		ChatMessage m = new ChatMessage(nextId++, true, text, time, now ? MessageStatus.SENDING : MessageStatus.QUEUED,
				now ? "" : "waiting: not reachable now", "", "", time + LIFETIME);
		Conversation c = conversations.remove(id);
		List<ChatMessage> messages = new ArrayList<>(c == null ? List.of() : c.messages());
		messages.add(m);
		conversations.put(id, new Conversation(id, name, address, messages, c == null ? List.of() : c.seen()));
		enforce();
		return new Sent(Optional.of(m), "");
	}

	private Optional<String> refusal(ConversationId chat, int chars, int deliveries, int sendingNow) {
		List<Waiting> waiting = waiting();
		if (sendingNow > 0 && inFlight() + sendingNow > MAX_IN_FLIGHT && deliveries == 1) {
			return Optional.of("too many messages being sent: try again shortly");
		}
		if (pendingMessages() >= MAX_PENDING) {
			return Optional.of("the outgoing queue is full (" + MAX_PENDING + " messages wait)");
		}
		if (waiting.size() + deliveries > MAX_PENDING_DELIVERIES) {
			return Optional.of("the outgoing queue is full (" + MAX_PENDING_DELIVERIES + " deliveries wait)");
		}
		if (pendingChars() + chars > MAX_PENDING_CHARS) {
			return Optional.of("the outgoing queue is full (too much text waits)");
		}
		Set<String> chats = new TreeSet<>();
		waiting.forEach(w -> chats.add(w.chat().encode()));
		if (!chats.contains(chat.encode()) && chats.size() >= MAX_PENDING_CONVERSATIONS) {
			return Optional.of("messages already wait for " + MAX_PENDING_CONVERSATIONS + " laptops or groups");
		}
		return Optional.empty();
	}

	/**
	 * The intended laptop confirmed an outgoing direct message: it is {@code DELIVERED}, whatever it
	 * was waiting for (a receipt proves the message was stored there).
	 *
	 * @param peer the laptop that confirmed it (must be the conversation's)
	 * @param id   the message number
	 * @return whether a message changed
	 */
	public boolean delivered(UUID peer, long id) {
		return change(ConversationId.device(peer), peer, id, MessageStatus.DELIVERED, "");
	}

	/**
	 * An attempt did not get through for now ({@code SENDING → QUEUED}): it waits again.
	 *
	 * @return whether a sending message changed
	 */
	public boolean defer(UUID peer, long id, String reason) {
		return change(ConversationId.device(peer), peer, id, MessageStatus.QUEUED, reason);
	}

	/**
	 * Sending failed for good ({@code SENDING} or {@code QUEUED → FAILED}).
	 *
	 * @return whether a waiting message changed
	 */
	public boolean failed(UUID peer, long id, String reason) {
		return change(ConversationId.device(peer), peer, id, MessageStatus.FAILED, reason);
	}

	/**
	 * An automatic attempt starts ({@code QUEUED → SENDING}, same message and number).
	 *
	 * @return the message, empty if it is not queued or too many are being sent
	 */
	public Optional<ChatMessage> attempt(UUID peer, long id) {
		return attempt(ConversationId.device(peer), peer, id);
	}

	/**
	 * Sends a failed message again by hand: the same message and number, {@code SENDING} if the other
	 * laptop is reachable now, else {@code QUEUED}. Not for an expired message, and not when the
	 * queue is full.
	 *
	 * @param now       game time
	 * @param reachable whether it is reachable now
	 * @return the message, empty if it cannot be sent again
	 */
	public Optional<ChatMessage> retry(UUID peer, long id, long now, boolean reachable) {
		return retry(ConversationId.device(peer), peer, id, now, reachable);
	}

	// ---- deliveries (direct or group) ----

	/**
	 * A recipient confirmed a message in a conversation: its delivery is {@code DELIVERED}.
	 *
	 * @param chat      the conversation (a group's, or the recipient's own)
	 * @param recipient the confirming device (authenticated by the caller)
	 * @param id        the message number
	 * @return whether a delivery changed
	 */
	public boolean delivered(ConversationId chat, UUID recipient, long id) {
		return change(chat, recipient, id, MessageStatus.DELIVERED, "");
	}

	/** One recipient's attempt did not get through for now: it waits again. */
	public boolean defer(ConversationId chat, UUID recipient, long id, String reason) {
		return change(chat, recipient, id, MessageStatus.QUEUED, reason);
	}

	/** One recipient's delivery failed for good. */
	public boolean failed(ConversationId chat, UUID recipient, long id, String reason) {
		return change(chat, recipient, id, MessageStatus.FAILED, reason);
	}

	/**
	 * An automatic attempt to one recipient starts ({@code QUEUED → SENDING}).
	 *
	 * @return the message, empty if that delivery is not queued or too many are being sent
	 */
	public Optional<ChatMessage> attempt(ConversationId chat, UUID recipient, long id) {
		if (inFlight() >= MAX_IN_FLIGHT || status(chat, recipient, id).filter(s -> s == MessageStatus.QUEUED).isEmpty()) {
			return Optional.empty();
		}
		change(chat, recipient, id, MessageStatus.SENDING, "");
		return find(chat, id);
	}

	/**
	 * Sends one recipient's failed delivery again by hand (same message and number); recipients that
	 * have it are not sent it again. Not after the deadline, not when the queue is full.
	 *
	 * @return the message, empty if that delivery cannot be sent again
	 */
	public Optional<ChatMessage> retry(ConversationId chat, UUID recipient, long id, long now, boolean reachable) {
		Optional<ChatMessage> m = find(chat, id).filter(x -> !x.expiredAt(now));
		if (m.isEmpty() || status(chat, recipient, id).filter(s -> s == MessageStatus.FAILED).isEmpty()) {
			return Optional.empty();
		}
		boolean messageWaits = m.get().status().pending();
		if (!messageWaits && refusal(chat, m.get().text().length(), 1, reachable ? 1 : 0).isPresent()
				|| messageWaits && (waiting().size() >= MAX_PENDING_DELIVERIES || reachable && inFlight() >= MAX_IN_FLIGHT)) {
			return Optional.empty();
		}
		change(chat, recipient, id, reachable ? MessageStatus.SENDING : MessageStatus.QUEUED, reachable ? "" : "waiting: not reachable now");
		return find(chat, id);
	}

	/**
	 * One recipient's delivery state.
	 *
	 * @return its state, if the message and the recipient exist there
	 */
	public Optional<MessageStatus> status(ConversationId chat, UUID recipient, long id) {
		Optional<ChatMessage> m = find(chat, id);
		if (m.isEmpty()) {
			return Optional.empty();
		}
		if (m.get().group()) {
			return m.get().delivery(recipient).map(Delivery::status);
		}
		return chat.device().filter(recipient::equals).map(d -> m.get().status());
	}

	/**
	 * Expires the waiting deliveries whose deadline has passed ({@code → EXPIRED}).
	 *
	 * @param now game time
	 * @return the expired deliveries
	 */
	public List<Pending> expire(long now) {
		List<Pending> out = new ArrayList<>();
		for (Waiting w : waiting()) {
			if (w.expires() > 0 && now >= w.expires() && change(w.chat(), w.peer(), w.id(), MessageStatus.EXPIRED, NOT_IN_TIME)) {
				out.add(new Pending(w.peer(), w.id(), w.chat()));
			}
		}
		return out;
	}

	/**
	 * @param peer the other laptop
	 * @param id   an outgoing message's number
	 * @return the message
	 */
	public Optional<ChatMessage> find(UUID peer, long id) {
		return find(ConversationId.device(peer), id);
	}

	/**
	 * @param chat a conversation
	 * @param id   an outgoing message's number
	 * @return the message
	 */
	public Optional<ChatMessage> find(ConversationId chat, long id) {
		Conversation c = conversations.get(chat);
		return c == null ? Optional.empty() : c.messages().stream().filter(m -> m.outgoing() && m.id() == id).findFirst();
	}

	private boolean change(ConversationId chat, UUID recipient, long id, MessageStatus next, String reason) {
		Conversation c = conversations.get(chat);
		if (c == null) {
			return false;
		}
		List<ChatMessage> messages = new ArrayList<>(c.messages());
		for (int i = 0; i < messages.size(); i++) {
			ChatMessage m = messages.get(i);
			if (m.outgoing() && m.id() == id) {
				Optional<ChatMessage> changed;
				if (m.group()) {
					changed = m.withDelivery(recipient, next, reason);
				} else if (chat.device().filter(recipient::equals).isPresent() && m.status().canBecome(next)) {
					changed = Optional.of(m.to(next, reason));
				} else {
					changed = Optional.empty();
				}
				if (changed.isEmpty()) {
					return false;
				}
				messages.set(i, changed.get());
				conversations.put(chat, c.withMessages(messages)); // keeps its place
				return true;
			}
		}
		return false;
	}

	// ---- groups ----

	/**
	 * Creates a group owned by this laptop and writes its first message (an event) to every other
	 * member. Refused if this laptop is already in {@link Group#MAX_GROUPS} groups, a member repeats
	 * or is this laptop, there is no other member or too many, or the queue cannot take it.
	 *
	 * @param nonce   the owner's random number (the group's id is {@link Group#idFor}(self, nonce))
	 * @param name    its name
	 * @param self    this laptop's device
	 * @param members the other members and how they can be reached now
	 * @param text    the event's text
	 * @param time    game time
	 * @return the event message, or why not
	 */
	public Sent createGroup(long nonce, String name, UUID self, LinkedHashMap<UUID, Reach> members, String text, long time) {
		UUID group = Group.idFor(self, nonce);
		if (groups().size() >= Group.MAX_GROUPS) {
			return refused("a laptop takes part in at most " + Group.MAX_GROUPS + " groups");
		}
		if (members.isEmpty() || members.containsKey(self)) {
			return refused(members.isEmpty() ? "a group needs at least one other laptop" : "this laptop is in its group already");
		}
		if (members.size() + 1 > Group.MAX_MEMBERS) {
			return refused("a group has at most " + Group.MAX_MEMBERS + " laptops");
		}
		if (ContactBook.clean(name).isEmpty()) {
			return refused("a group needs a name");
		}
		ConversationId id = ConversationId.group(group);
		if (conversations.containsKey(id)) {
			return refused("that group exists");
		}
		List<UUID> all = new ArrayList<>();
		all.add(self);
		all.addAll(members.keySet());
		Optional<String> refusal = refusal(id, text.length(), members.size(), 0);
		if (refusal.isPresent()) {
			return refused(refusal.get());
		}
		Group g = new Group(group, name, self, all, 1, false, nonce);
		conversations.put(id, new Conversation(id, g.name(), "", List.of(), List.of(), g, Map.of()));
		return writeToGroup(id, text, ChatMessage.CREATED, time, members);
	}

	/**
	 * Writes a message (or an event) to a group this laptop is a member of: one message, one
	 * delivery per recipient (reachable now: sending; exists: queued; gone: failed at once).
	 *
	 * @param chat       the group's conversation
	 * @param text       the text
	 * @param event      {@link ChatMessage#TEXT} or an event
	 * @param time       game time
	 * @param recipients each recipient and how it can be reached
	 * @return the message, or why not
	 */
	public Sent writeToGroup(ConversationId chat, String text, int event, long time, Map<UUID, Reach> recipients) {
		Conversation c = conversations.get(chat);
		if (c == null || c.group() == null) {
			return refused("no such group");
		}
		if (c.group().left() && event != ChatMessage.LEFT) {
			return refused("you are no longer in this group");
		}
		if (recipients.isEmpty()) {
			return refused("nobody else is in the group");
		}
		String clean = new ChatMessage(0, true, text, time, MessageStatus.QUEUED, "", "", "").text();
		Optional<String> refusal = refusal(chat, clean.length(), recipients.size(), 0);
		if (refusal.isPresent()) {
			return refused(refusal.get());
		}
		int room = MAX_IN_FLIGHT - inFlight();
		List<Delivery> deliveries = new ArrayList<>();
		for (Map.Entry<UUID, Reach> e : recipients.entrySet()) {
			if (e.getValue() == Reach.NOW && room > 0) {
				deliveries.add(new Delivery(e.getKey(), MessageStatus.SENDING, ""));
				room--;
			} else if (e.getValue() == Reach.GONE) {
				deliveries.add(new Delivery(e.getKey(), MessageStatus.FAILED, "the laptop no longer exists"));
			} else {
				deliveries.add(new Delivery(e.getKey(), MessageStatus.QUEUED, "waiting: not reachable now"));
			}
		}
		ChatMessage m = new ChatMessage(nextId++, true, clean, time, MessageStatus.QUEUED, "", "", "", time + LIFETIME, deliveries, event);
		conversations.remove(chat);
		List<ChatMessage> messages = new ArrayList<>(c.messages());
		messages.add(m);
		conversations.put(chat, c.withMessages(messages));
		enforce();
		return new Sent(Optional.of(m), "");
	}

	private static Sent refused(String why) {
		return new Sent(Optional.empty(), why);
	}

	/**
	 * Changes a group this laptop owns (the caller then writes the event to the members, old and new):
	 * a new name, a member added or a member removed. The revision rises; waiting deliveries of
	 * this laptop's messages to anyone no longer a member fail ("no longer in the group").
	 *
	 * @param chat   the group's conversation
	 * @param self   this laptop's device (must be the owner)
	 * @param change the change
	 * @return why not, or empty if done
	 */
	public Optional<String> changeGroup(ConversationId chat, UUID self, java.util.function.UnaryOperator<Group> change) {
		Conversation c = conversations.get(chat);
		if (c == null || c.group() == null) {
			return Optional.of("no such group");
		}
		if (!c.group().owner().equals(self) || c.group().left()) {
			return Optional.of("only the group's owner can change it");
		}
		Group next = change.apply(c.group());
		if (next.members().equals(c.group().members()) && next.name().equals(c.group().name())) {
			return Optional.of("nothing to change (the owner always stays in the group)");
		}
		conversations.put(chat, new Conversation(chat, next.name(), c.address(), c.messages(), c.seen(), next, c.seenBy()));
		failNonMembers(chat);
		return Optional.empty();
	}

	/**
	 * This laptop leaves a group (not its owner): it is marked left, its waiting deliveries in the
	 * group fail, its history stays. The caller writes the LEFT event to the members.
	 *
	 * @return why not, or empty if done
	 */
	public Optional<String> leaveGroup(ConversationId chat, UUID self) {
		Conversation c = conversations.get(chat);
		if (c == null || c.group() == null) {
			return Optional.of("no such group");
		}
		if (c.group().owner().equals(self)) {
			return Optional.of("the owner cannot leave the group");
		}
		if (c.group().left()) {
			return Optional.of("you are no longer in this group");
		}
		Group next = c.group().withLeft(true);
		conversations.put(chat, new Conversation(chat, c.name(), c.address(), c.messages(), c.seen(), next, c.seenBy()));
		for (Waiting w : waiting()) {
			if (w.chat().equals(chat)) {
				change(chat, w.peer(), w.id(), MessageStatus.FAILED, "you left the group");
			}
		}
		return Optional.empty();
	}

	private void failNonMembers(ConversationId chat) {
		Group g = conversations.get(chat).group();
		for (Waiting w : waiting()) {
			if (w.chat().equals(chat) && !g.has(w.peer())) {
				change(chat, w.peer(), w.id(), MessageStatus.FAILED, NOT_A_MEMBER);
			}
		}
	}

	/**
	 * The header a group message carries: the group as its sender knows it.
	 *
	 * @param id       the group's id
	 * @param name     its name
	 * @param owner    its owner
	 * @param members  its members
	 * @param revision the owner's revision
	 * @param nonce    the owner's random number ({@code id} must be {@link Group#idFor}(owner, nonce))
	 */
	public record Header(UUID id, String name, UUID owner, List<UUID> members, long revision, long nonce) {
	}

	/**
	 * Stores an incoming group message, if its author may send it.
	 * <ul>
	 * <li>An unknown group is accepted only from its owner (as the header names it, the author is
	 * authenticated, and the id must be {@link Group#idFor} that owner and its number, so no one can
	 * claim another laptop's group) and only if this laptop is a member: that is how a laptop learns of a group
	 * (created, or added to it). Not over {@link Group#MAX_GROUPS}.</li>
	 * <li>In a known group, the owner's message with a revision at least the known one updates the
	 * name and the members; if this laptop is no longer a member it is marked removed (that message
	 * is still stored, so the removed laptop learns of it). A LEFT event removes its own author.
	 * Anyone else must be a current member, and this laptop too; their header changes nothing.</li>
	 * <li>A number already seen from that author is a repeat.</li>
	 * </ul>
	 *
	 * @param self   this laptop's device
	 * @param author the sender, as the network engine reported it
	 * @param header the group as the sender knows it
	 * @param origin the sender's hostname (display only)
	 * @param id     the author's message number
	 * @param low    the author's low-water mark in this group
	 * @param event  the message's kind
	 * @param text   the text
	 * @param time   game time
	 * @return what happened
	 */
	public Received receiveGroup(UUID self, UUID author, Header header, String origin, long id, long low, int event, String text, long time) {
		ConversationId chat = ConversationId.group(header.id());
		Conversation c = conversations.get(chat);
		Group g;
		if (c == null) {
			if (!author.equals(header.owner()) || !header.id().equals(Group.idFor(header.owner(), header.nonce()))
					|| !header.members().contains(self) || !header.members().contains(author) || groups().size() >= Group.MAX_GROUPS) {
				return Received.REJECTED;
			}
			g = new Group(header.id(), header.name(), header.owner(), header.members(), header.revision(), false, header.nonce());
			c = new Conversation(chat, g.name(), "", List.of(), List.of(), g, Map.of());
		} else {
			g = c.group();
			if (author.equals(g.owner())) {
				if (header.revision() >= g.revision() && header.owner().equals(g.owner())) {
					Group updated = new Group(g.id(), header.name(), g.owner(), header.members(), header.revision(), g.left(), g.nonce());
					g = updated.has(self) ? updated.withLeft(false) : updated.withLeft(true);
				} else if (g.left()) {
					return Received.REJECTED;
				}
			} else if (event == ChatMessage.LEFT && g.has(author) && !g.left()) {
				g = new Group(g.id(), g.name(), g.owner(), g.members().stream().filter(m -> !m.equals(author)).toList(),
						g.revision() + (self.equals(g.owner()) ? 1 : 0), g.left(), g.nonce());
			} else if (!g.has(author) || g.left() || !g.has(self)) {
				return Received.REJECTED;
			}
		}
		List<Long> seen = new ArrayList<>(c.seenBy().getOrDefault(author, List.of()));
		boolean repeat = id > 0 && (seen.contains(id) || c.messages().stream().anyMatch(m -> !m.outgoing() && m.id() == id && m.author().equals(author.toString())));
		if (repeat) {
			return Received.REPEAT;
		}
		if (low > 0 && low <= id) {
			seen.removeIf(x -> x < low);
		}
		if (id > 0) {
			seen.add(id);
			seen.sort(null);
			while (seen.size() > SEEN) {
				seen.removeFirst();
			}
		}
		Map<UUID, List<Long>> seenBy = new HashMap<>(c.seenBy());
		seenBy.put(author, seen);
		conversations.remove(chat);
		List<ChatMessage> messages = new ArrayList<>(c.messages());
		messages.add(new ChatMessage(id, false, text, time, MessageStatus.UNREAD, "", author.toString(), origin, 0, List.of(), event));
		conversations.put(chat, new Conversation(chat, g.name(), c.address(), messages, c.seen(), g, seenBy));
		failNonMembers(chat);
		if (g.left()) { // removed: this laptop's own waiting messages there can no longer go out
			for (Waiting w : waiting()) {
				if (w.chat().equals(chat)) {
					change(chat, w.peer(), w.id(), MessageStatus.FAILED, "you were removed from the group");
				}
			}
		}
		enforce();
		return Received.NEW;
	}

	// ---- receiving (direct) ----

	/** Stores an incoming message with no low-water mark (older senders). */
	public Received receive(UUID peer, String name, String address, long id, String text, long time) {
		return receive(peer, name, address, id, 0, text, time);
	}

	/**
	 * Stores an incoming message from another laptop, unless it is a repeat.
	 *
	 * @param peer    the sender, as the network engine reported it
	 * @param name    the sender's hostname (display only)
	 * @param address its address (display only)
	 * @param id      the sender's message number, 0 if none (then never treated as a repeat)
	 * @param low     the sender's low-water mark (numbers below it are never sent again), 0 if none
	 * @param text    the text
	 * @param time    game time
	 * @return what happened
	 */
	public Received receive(UUID peer, String name, String address, long id, long low, String text, long time) {
		ConversationId cid = ConversationId.device(peer);
		Conversation c = conversations.get(cid);
		List<Long> seen = new ArrayList<>(c == null ? List.of() : c.seen());
		if (id > 0 && (seen.contains(id) || c != null && c.messages().stream().anyMatch(m -> !m.outgoing() && m.id() == id))) {
			return Received.REPEAT;
		}
		if (low > 0 && low <= id) {
			seen.removeIf(x -> x < low); // the sender will never send those again
		}
		if (id > 0) {
			seen.add(id);
			seen.sort(null);
			while (seen.size() > SEEN) {
				seen.removeFirst(); // keep the highest
			}
		}
		conversations.remove(cid);
		List<ChatMessage> messages = new ArrayList<>(c == null ? List.of() : c.messages());
		messages.add(new ChatMessage(id, false, text, time, MessageStatus.UNREAD, "", "", ""));
		conversations.put(cid, new Conversation(cid, name, address, messages, seen));
		enforce();
		return Received.NEW;
	}

	/**
	 * Stores an automation alert in the Automation conversation. One copy per automation and text:
	 * an earlier identical alert of the same automation is replaced (so repeats never push other
	 * messages out).
	 *
	 * @param tag  the automation's tag (display only)
	 * @param text the text
	 * @param time game time
	 * @return whether an earlier copy was replaced
	 */
	public boolean alert(String tag, String text, long time) {
		ConversationId cid = ConversationId.AUTOMATION;
		Conversation c = conversations.remove(cid);
		List<ChatMessage> messages = new ArrayList<>(c == null ? List.of() : c.messages());
		ChatMessage alert = new ChatMessage(0, false, text, time, MessageStatus.UNREAD, "", tag, "");
		boolean replaced = messages.removeIf(m -> m.author().equals(alert.author()) && m.text().equals(alert.text()));
		messages.add(alert);
		conversations.put(cid, new Conversation(cid, "Automation", "", messages, List.of()));
		enforce();
		return replaced;
	}

	// ---- the player's requests ----

	/**
	 * Marks a conversation's messages read (this laptop only).
	 *
	 * @return how many changed (0 for an unknown conversation)
	 */
	public int markRead(ConversationId id) {
		Conversation c = conversations.get(id);
		if (c == null) {
			return 0;
		}
		int changed = 0;
		List<ChatMessage> messages = new ArrayList<>();
		for (ChatMessage m : c.messages()) {
			if (m.status() == MessageStatus.UNREAD) {
				messages.add(m.to(MessageStatus.READ, ""));
				changed++;
			} else {
				messages.add(m);
			}
		}
		if (changed > 0) {
			conversations.put(id, c.withMessages(messages));
		}
		return changed;
	}

	/**
	 * Deletes a conversation, its waiting messages included (a receipt for one finds nothing). A
	 * group this laptop is still in cannot be deleted (it would forget the membership).
	 *
	 * @return whether it existed and was deleted
	 */
	public boolean delete(ConversationId id) {
		Conversation c = conversations.get(id);
		if (c == null || c.group() != null && !c.group().left()) {
			return false;
		}
		return conversations.remove(id) != null;
	}

	/** Deletes every conversation (message numbers keep counting). */
	public void clear() {
		conversations.clear();
	}

	// ---- bounds ----

	private void enforce() {
		while (messageCount() > MAX_MESSAGES) {
			if (!evictMessage()) {
				break; // only waiting messages left (cannot happen: MAX_PENDING < MAX_MESSAGES)
			}
		}
		while (conversations.size() > MAX_CONVERSATIONS) {
			Optional<ConversationId> victim = conversations.values().stream().filter(c -> !c.busy() && c.group() == null).map(Conversation::id)
					.findFirst();
			if (victim.isEmpty()) {
				break;
			}
			conversations.remove(victim.get());
		}
		conversations.values().removeIf(c -> c.messages().isEmpty() && c.seen().isEmpty() && c.id().kind() != ConversationId.Kind.DEVICE
				&& c.group() == null);
	}

	private boolean evictMessage() {
		for (Map.Entry<ConversationId, Conversation> e : conversations.entrySet()) {
			Conversation c = e.getValue();
			for (int i = 0; i < c.messages().size(); i++) {
				if (!c.messages().get(i).status().pending()) {
					List<ChatMessage> messages = new ArrayList<>(c.messages());
					messages.remove(i);
					if (messages.isEmpty() && c.group() == null) {
						conversations.remove(e.getKey());
					} else {
						e.setValue(c.withMessages(messages));
					}
					return true;
				}
			}
		}
		return false;
	}
}
