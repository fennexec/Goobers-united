package dev.nextech.core.messaging;

import java.util.List;
import java.util.Objects;

/**
 * A conversation as stored: who it is with, the messages (oldest first) and the incoming message
 * numbers seen lately (so a repeated delivery is not stored twice).
 *
 * @param id       which conversation
 * @param name     display name: the other laptop's hostname when last seen (display only, never an identity)
 * @param address  its address when last seen, display only
 * @param messages messages, oldest first
 * @param seen     incoming message numbers received lately, oldest first (at most {@link ConversationStore#SEEN})
 * @param group    for a group conversation, the group (M9.4); null otherwise
 * @param seenBy   for a group conversation, the incoming numbers seen lately per author
 */
public record Conversation(ConversationId id, String name, String address, List<ChatMessage> messages, List<Long> seen, Group group,
		java.util.Map<java.util.UUID, List<Long>> seenBy) {
	/** A direct (or legacy, or automation) conversation. */
	public Conversation(ConversationId id, String name, String address, List<ChatMessage> messages, List<Long> seen) {
		this(id, name, address, messages, seen, null, java.util.Map.of());
	}
	/** Longest name. */
	public static final int MAX_NAME = 48;

	public Conversation {
		Objects.requireNonNull(id, "id");
		name = ChatMessage.cut(name, MAX_NAME);
		address = ChatMessage.cut(address, 32);
		messages = List.copyOf(messages);
		seen = seen.size() > ConversationStore.SEEN ? List.copyOf(seen.subList(seen.size() - ConversationStore.SEEN, seen.size())) : List.copyOf(seen);
		if (id.kind() == ConversationId.Kind.GROUP) {
			Objects.requireNonNull(group, "a group conversation needs its group");
		} else {
			group = null;
		}
		java.util.Map<java.util.UUID, List<Long>> by = new java.util.TreeMap<>();
		if (group != null && seenBy != null) {
			seenBy.forEach((author, ids) -> {
				if (author != null && ids != null && by.size() < Group.MAX_MEMBERS) {
					List<Long> sorted = new java.util.ArrayList<>(ids);
					sorted.sort(null);
					by.put(author, List.copyOf(sorted.size() > ConversationStore.SEEN ? sorted.subList(sorted.size() - ConversationStore.SEEN,
							sorted.size()) : sorted));
				}
			});
		}
		seenBy = java.util.Collections.unmodifiableMap(by);
	}

	/** @return unread incoming messages */
	public int unread() {
		return (int) messages.stream().filter(m -> m.status() == MessageStatus.UNREAD).count();
	}

	/** @return whether a message in it is waiting to be delivered (sending or queued): it is never evicted */
	public boolean busy() {
		return messages.stream().anyMatch(m -> m.status().pending());
	}

	/** @return the same conversation with other messages (everything else kept) */
	public Conversation withMessages(List<ChatMessage> next) {
		return new Conversation(id, name, address, next, seen, group, seenBy);
	}
}
