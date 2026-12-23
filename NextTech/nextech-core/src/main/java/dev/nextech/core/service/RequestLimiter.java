package dev.nextech.core.service;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * A server's request limits (M11), in memory: at most one request per sending device every
 * {@link #SOURCE_INTERVAL} ticks, and at most {@link #REPLIES_PER_TICK} requests answered per tick.
 * It is asked before a request is even decoded, so a flood of requests (valid or not) costs one map
 * lookup each and never queues anything: a request that is not admitted is dropped without an
 * answer. It remembers at most {@link #MAX_TRACKED} senders; past that, senders whose interval has
 * passed are forgotten, and if all of them are recent the new sender is refused as busy.
 */
public final class RequestLimiter {
	/** Ticks between two requests of one device. */
	public static final int SOURCE_INTERVAL = 10;
	/** Most requests answered per tick. */
	public static final int REPLIES_PER_TICK = 8;
	/**
	 * Most senders remembered at once: every sender accepted within the last interval fits, so
	 * forgetting the older ones always makes room and the limit refuses no one in practice.
	 */
	public static final int MAX_TRACKED = REPLIES_PER_TICK * SOURCE_INTERVAL;

	/** What to do with a request. */
	public enum Decision {
		/** Handle and answer it. */
		ACCEPT,
		/** The device asked less than {@link #SOURCE_INTERVAL} ticks ago: dropped. */
		TOO_SOON,
		/** The tick's answers are used up, or too many devices are asking: dropped. */
		BUSY
	}

	private final Map<UUID, Long> last = new HashMap<>();
	private long tick = Long.MIN_VALUE;
	private int used;

	/**
	 * Decides about one arriving request, and counts it if it is accepted.
	 *
	 * @param source the authenticated sending device
	 * @param now    game time
	 * @return the decision
	 */
	public Decision admit(UUID source, long now) {
		if (now != tick) {
			tick = now;
			used = 0;
		}
		Long before = last.get(source);
		if (before != null && now >= before && now - before < SOURCE_INTERVAL) {
			return Decision.TOO_SOON;
		}
		if (used >= REPLIES_PER_TICK) {
			return Decision.BUSY;
		}
		if (before == null && last.size() >= MAX_TRACKED) {
			last.values().removeIf(t -> now < t || now - t >= SOURCE_INTERVAL);
			if (last.size() >= MAX_TRACKED) {
				return Decision.BUSY;
			}
		}
		last.put(source, now);
		used++;
		return Decision.ACCEPT;
	}

	/** @return how many senders are remembered (tests) */
	public int tracked() {
		return last.size();
	}

	/** Forgets everything (the server went offline). */
	public void clear() {
		last.clear();
		used = 0;
		tick = Long.MIN_VALUE;
	}
}
