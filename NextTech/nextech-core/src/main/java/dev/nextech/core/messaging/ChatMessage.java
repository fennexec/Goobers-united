package dev.nextech.core.messaging;

import java.util.List;
import java.util.Objects;

/**
 * One message in a conversation.
 *
 * @param id       for outgoing ones this laptop's own message number (sent with it, echoed by the
 *                 receipt); for incoming ones the sender's number (0 if the sender sent none); unique
 *                 within its conversation and direction
 * @param outgoing whether this laptop sent it
 * @param text     the text, at most {@link #MAX_TEXT} characters
 * @param time     game time it was sent or received
 * @param status   its state (an outgoing state for an outgoing message)
 * @param reason   why it failed, or ""
 * @param author   historical sender name (legacy messages) or automation tag, display only; "" otherwise
 * @param origin   historical sender address (legacy messages), display only; "" otherwise
 * @param expires  for an outgoing message, the game time after which it is no longer delivered
 *                 ({@link MessageStatus#EXPIRED}); 0 for none
 * @param deliveries for an outgoing group message, one {@link Delivery} per recipient (then
 *                 {@code status} is derived from them: {@link #summary}); empty otherwise
 * @param event    {@link #TEXT}, or a group event ({@link #CREATED}, {@link #MEMBERS}, {@link #LEFT})
 */
public record ChatMessage(long id, boolean outgoing, String text, long time, MessageStatus status, String reason, String author, String origin,
		long expires, List<Delivery> deliveries, int event) {
	/** An ordinary message. */
	public static final int TEXT = 0;
	/** A group event: the group was created (the owner's first message). */
	public static final int CREATED = 1;
	/** A group event: the owner renamed the group or changed its members. */
	public static final int MEMBERS = 2;
	/** A group event: its author left the group. */
	public static final int LEFT = 3;
	/** Longest text. */
	public static final int MAX_TEXT = 128;
	/** Longest reason. */
	public static final int MAX_REASON = 64;
	/** Longest author or origin. */
	public static final int MAX_META = 48;

	/** A message without a deadline (incoming messages, and those from before M9.3). */
	public ChatMessage(long id, boolean outgoing, String text, long time, MessageStatus status, String reason, String author, String origin) {
		this(id, outgoing, text, time, status, reason, author, origin, 0);
	}

	/** A direct (or incoming) message: no deliveries, an ordinary message. */
	public ChatMessage(long id, boolean outgoing, String text, long time, MessageStatus status, String reason, String author, String origin,
			long expires) {
		this(id, outgoing, text, time, status, reason, author, origin, expires, List.of(), TEXT);
	}

	public ChatMessage {
		Objects.requireNonNull(status, "status");
		if (status.outgoing() != outgoing) {
			throw new IllegalArgumentException("status " + status + " does not fit an " + (outgoing ? "outgoing" : "incoming") + " message");
		}
		text = cut(text, MAX_TEXT);
		reason = cut(reason, MAX_REASON);
		author = cut(author, MAX_META);
		origin = cut(origin, MAX_META);
		expires = outgoing ? Math.max(0, expires) : 0;
		deliveries = outgoing && deliveries != null ? List.copyOf(deliveries) : List.of();
		event = event < TEXT || event > LEFT ? TEXT : event;
		if (!deliveries.isEmpty()) {
			status = summary(deliveries);
		}
	}

	static String cut(String s, int max) {
		if (s == null) {
			return "";
		}
		return s.length() > max ? s.substring(0, max) : s;
	}

	/**
	 * The same message in another state.
	 *
	 * @param next   the state
	 * @param reason why (kept for FAILED, QUEUED and EXPIRED), else ""
	 * @return the message
	 * @throws IllegalStateException if the change is not allowed ({@link MessageStatus#canBecome})
	 */
	public ChatMessage to(MessageStatus next, String reason) {
		if (!status.canBecome(next)) {
			throw new IllegalStateException("a message cannot go from " + status + " to " + next);
		}
		if (!deliveries.isEmpty()) {
			throw new IllegalStateException("a group message changes one delivery at a time");
		}
		boolean keepsReason = next == MessageStatus.FAILED || next == MessageStatus.QUEUED || next == MessageStatus.EXPIRED;
		return new ChatMessage(id, outgoing, text, time, next, keepsReason ? reason : "", author, origin, expires, deliveries, event);
	}

	/** @return whether this is an outgoing group message (with deliveries) */
	public boolean group() {
		return !deliveries.isEmpty();
	}

	/**
	 * The same group message with one recipient's delivery changed.
	 *
	 * @return the message, or empty if that recipient has no delivery or the change is not allowed
	 */
	public java.util.Optional<ChatMessage> withDelivery(java.util.UUID recipient, MessageStatus next, String reason) {
		List<Delivery> next2 = new java.util.ArrayList<>(deliveries);
		for (int i = 0; i < next2.size(); i++) {
			Delivery d = next2.get(i);
			if (d.recipient().equals(recipient)) {
				if (!d.status().canBecome(next)) {
					return java.util.Optional.empty();
				}
				next2.set(i, d.to(next, reason));
				return java.util.Optional.of(new ChatMessage(id, outgoing, text, time, status, this.reason, author, origin, expires, next2, event));
			}
		}
		return java.util.Optional.empty();
	}

	/** @return a recipient's delivery */
	public java.util.Optional<Delivery> delivery(java.util.UUID recipient) {
		return deliveries.stream().filter(d -> d.recipient().equals(recipient)).findFirst();
	}

	/**
	 * A group message's overall state, for the list and the queue: sending if any delivery is,
	 * else queued if any is, else delivered if all are, else failed if any is, else expired.
	 *
	 * @param deliveries the deliveries (not empty)
	 * @return the state
	 */
	public static MessageStatus summary(List<Delivery> deliveries) {
		if (deliveries.stream().anyMatch(d -> d.status() == MessageStatus.SENDING)) {
			return MessageStatus.SENDING;
		}
		if (deliveries.stream().anyMatch(d -> d.status() == MessageStatus.QUEUED)) {
			return MessageStatus.QUEUED;
		}
		if (deliveries.stream().allMatch(d -> d.status() == MessageStatus.DELIVERED)) {
			return MessageStatus.DELIVERED;
		}
		if (deliveries.stream().anyMatch(d -> d.status() == MessageStatus.FAILED)) {
			return MessageStatus.FAILED;
		}
		return MessageStatus.EXPIRED;
	}

	/** @return whether its deadline has passed at this game time */
	public boolean expiredAt(long now) {
		return expires > 0 && now >= expires;
	}
}
