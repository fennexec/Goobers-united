package dev.nextech.core.service;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A server's limits for control operations (M11.3), in memory, on top of {@link RequestLimiter}
 * (which every request passes first): at most one control operation per laptop every
 * {@link #SOURCE_INTERVAL} ticks and {@link #PER_TICK} per server per tick. A refused operation is
 * answered "rate limited" (the general limiter already admitted, and counts, that answer); nothing
 * waits. It also remembers the last {@link #MAX_REPLIES} control replies by sender and request id,
 * so a request delivered twice gets the same answer and is never carried out twice.
 */
public final class ControlLimiter {
	/** Ticks between two control operations of one laptop. */
	public static final int SOURCE_INTERVAL = 20;
	/** Most control operations a server carries out per tick. */
	public static final int PER_TICK = 2;
	/** Most senders remembered. */
	public static final int MAX_TRACKED = PER_TICK * SOURCE_INTERVAL;
	/** Most control replies remembered for repeated requests. */
	public static final int MAX_REPLIES = 64;

	private final Map<UUID, Long> last = new HashMap<>();
	private final LinkedHashMap<String, String> replies = new LinkedHashMap<>();
	private long tick = Long.MIN_VALUE;
	private int used;

	/**
	 * The reply already given to this request, if it was seen before.
	 *
	 * @param source  the authenticated sender
	 * @param request the request id
	 * @return the earlier reply
	 */
	public Optional<String> repeated(UUID source, UUID request) {
		return Optional.ofNullable(replies.get(source + "/" + request));
	}

	/**
	 * Remembers the reply to a request (the oldest is forgotten past {@link #MAX_REPLIES}).
	 *
	 * @param source  the authenticated sender
	 * @param request the request id
	 * @param reply   the reply sent
	 */
	public void answered(UUID source, UUID request, String reply) {
		replies.put(source + "/" + request, reply);
		while (replies.size() > MAX_REPLIES) {
			replies.remove(replies.keySet().iterator().next());
		}
	}

	/**
	 * Decides whether one control operation may run now, and counts it if so.
	 *
	 * @param source the authenticated sender
	 * @param now    game time
	 * @return whether it may run
	 */
	public boolean admit(UUID source, long now) {
		if (now != tick) {
			tick = now;
			used = 0;
		}
		Long before = last.get(source);
		if (before != null && now >= before && now - before < SOURCE_INTERVAL) {
			return false;
		}
		if (used >= PER_TICK) {
			return false;
		}
		if (before == null && last.size() >= MAX_TRACKED) {
			last.values().removeIf(t -> now < t || now - t >= SOURCE_INTERVAL);
			if (last.size() >= MAX_TRACKED) {
				return false;
			}
		}
		last.put(source, now);
		used++;
		return true;
	}

	/** @return remembered senders and replies (tests) */
	public int tracked() {
		return last.size() + replies.size();
	}
}
