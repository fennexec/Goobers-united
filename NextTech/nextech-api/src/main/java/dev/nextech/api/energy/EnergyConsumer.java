package dev.nextech.api.energy;

/**
 * Something that takes energy out of a network: a light, computer, machine, charger and so on.
 *
 * <p>Each tick the engine reads {@link #request()}, allocates energy by {@link #priority()} and
 * reports the result through {@link #onReceived(long, long)}. A consumer never receives more than
 * it requested.
 */
public interface EnergyConsumer {
	/**
	 * Upper bound for {@link #request()}, in FE/t. Requests above it are clamped and reported.
	 *
	 * @return the maximum consumption in FE/t, {@code >= 0}
	 */
	long maxConsumption();

	/**
	 * Energy wanted this tick, in FE/t.
	 *
	 * @return the request, between 0 and {@link #maxConsumption()}
	 */
	long request();

	/**
	 * Allocation priority. Higher values are served first. When energy runs short, a consumer
	 * gets nothing until every consumer with a higher priority is fully served (or limited by
	 * cable capacity). Consumers with equal priority share in proportion to their requests.
	 *
	 * @return the priority, {@code 0} by default
	 */
	default int priority() {
		return 0;
	}

	/**
	 * Whether a partial delivery is useful. A consumer that returns {@code false} receives
	 * either its full request or nothing.
	 *
	 * @return {@code true} (the default) if partial delivery is allowed
	 */
	default boolean acceptsPartial() {
		return true;
	}

	/**
	 * Whether the consumer takes part in the network this tick.
	 *
	 * @return {@code true} if enabled
	 */
	default boolean enabled() {
		return true;
	}

	/**
	 * Called once per tick with the result. The unmet demand is {@code requested - received}.
	 *
	 * @param received  FE delivered this tick (after transfer losses), {@code <= requested}
	 * @param requested the validated request for this tick
	 */
	void onReceived(long received, long requested);
}
