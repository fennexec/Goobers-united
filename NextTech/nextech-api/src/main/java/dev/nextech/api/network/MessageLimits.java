package dev.nextech.api.network;

/**
 * The message limits of an engine (docs/NETWORK_SYSTEM.md §7.3, §10).
 *
 * @param maxPayloadBytes    largest payload accepted, 1 to {@link NetworkLimits#MAX_PAYLOAD_BYTES}
 * @param maxOutbox          messages one device may have queued, 1 to {@code maxQueued}
 * @param maxQueued          messages the engine may have queued, 1 to {@link NetworkLimits#MAX_QUEUED_MESSAGES}
 * @param deliveriesPerTick  messages finished per tick at most (expired ones included), 1 to {@link NetworkLimits#MAX_QUEUED_MESSAGES}
 * @param expiryTicks        a message older than this many ticks is not delivered, 1 to {@link NetworkLimits#MAX_EXPIRY_TICKS}
 */
public record MessageLimits(int maxPayloadBytes, int maxOutbox, int maxQueued, int deliveriesPerTick, int expiryTicks) {

	/** The defaults: 4 096 bytes, 64 per device, 65 536 queued, 10 000 per tick, 200 ticks. */
	public static final MessageLimits DEFAULT = new MessageLimits(4096, 64, 65_536, 10_000, 200);

	/**
	 * Validates the limits.
	 *
	 * @throws IllegalArgumentException if a limit is out of range
	 */
	public MessageLimits {
		check("maxPayloadBytes", maxPayloadBytes, NetworkLimits.MAX_PAYLOAD_BYTES);
		check("maxQueued", maxQueued, NetworkLimits.MAX_QUEUED_MESSAGES);
		check("maxOutbox", maxOutbox, maxQueued);
		check("deliveriesPerTick", deliveriesPerTick, NetworkLimits.MAX_QUEUED_MESSAGES);
		check("expiryTicks", expiryTicks, NetworkLimits.MAX_EXPIRY_TICKS);
	}

	private static void check(String name, int value, int max) {
		if (value < 1 || value > max) {
			throw new IllegalArgumentException(name + " must be 1 to " + max + ": " + value);
		}
	}
}
