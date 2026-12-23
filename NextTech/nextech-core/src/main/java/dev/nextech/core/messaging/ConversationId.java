package dev.nextech.core.messaging;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Which conversation a message belongs to. A {@link Kind#DEVICE} conversation is identified by the
 * other laptop's device UUID as the network engine reported it (never by a name); a
 * {@link Kind#LEGACY} one holds messages kept from before conversations existed, whose senders are
 * unverified; {@link Kind#AUTOMATION} holds the laptop's automation alerts.
 *
 * @param kind the kind
 * @param key  the device UUID as text, or a fixed key for the other kinds
 */
public record ConversationId(Kind kind, String key) {
	/** The automation alerts' conversation. */
	public static final ConversationId AUTOMATION = new ConversationId(Kind.AUTOMATION, "automation");
	/** The conversation migrated from the old inbox. */
	public static final ConversationId LEGACY = new ConversationId(Kind.LEGACY, "earlier");

	/** What a conversation is with. */
	public enum Kind {
		/** Another laptop, by device UUID. */
		DEVICE,
		/** Messages from before conversations (read only, unverified senders). */
		LEGACY,
		/** The laptop's automation alerts (read only). */
		AUTOMATION,
		/** A group conversation, by its group id (M9.4). */
		GROUP
	}

	public ConversationId {
		Objects.requireNonNull(kind, "kind");
		Objects.requireNonNull(key, "key");
		if (kind == Kind.DEVICE || kind == Kind.GROUP) {
			key = UUID.fromString(key).toString(); // canonical form; throws for anything else
		}
	}

	/**
	 * @param device the other laptop's device UUID
	 * @return its conversation's id
	 */
	public static ConversationId device(UUID device) {
		return new ConversationId(Kind.DEVICE, device.toString());
	}

	/**
	 * @param group a group's id
	 * @return its conversation's id
	 */
	public static ConversationId group(UUID group) {
		return new ConversationId(Kind.GROUP, group.toString());
	}

	/** @return the group's id, for a group conversation */
	public Optional<UUID> group() {
		return kind == Kind.GROUP ? Optional.of(UUID.fromString(key)) : Optional.empty();
	}

	/** @return the other laptop's UUID, for a device conversation */
	public Optional<UUID> device() {
		return kind == Kind.DEVICE ? Optional.of(UUID.fromString(key)) : Optional.empty();
	}

	/** @return whether one can write in it (a device or a group conversation) */
	public boolean replyable() {
		return kind == Kind.DEVICE || kind == Kind.GROUP;
	}

	/** @return the text form: {@code dev:<uuid>}, {@code legacy:earlier}, {@code auto} */
	public String encode() {
		return switch (kind) {
			case DEVICE -> "dev:" + key;
			case LEGACY -> "legacy:" + key;
			case AUTOMATION -> "auto";
			case GROUP -> "grp:" + key;
		};
	}

	/**
	 * Reads the text form; anything malformed is empty (never an exception).
	 *
	 * @param text the text
	 * @return the id
	 */
	public static Optional<ConversationId> decode(String text) {
		if (text == null) {
			return Optional.empty();
		}
		try {
			if (text.startsWith("dev:")) {
				return Optional.of(device(UUID.fromString(text.substring(4))));
			}
			if (text.startsWith("grp:")) {
				return Optional.of(group(UUID.fromString(text.substring(4))));
			}
			if (text.equals(LEGACY.encode())) {
				return Optional.of(LEGACY);
			}
			if (text.equals("auto")) {
				return Optional.of(AUTOMATION);
			}
		} catch (IllegalArgumentException e) {
			return Optional.empty();
		}
		return Optional.empty();
	}
}
