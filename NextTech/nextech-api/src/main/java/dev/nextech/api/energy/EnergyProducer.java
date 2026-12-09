package dev.nextech.api.energy;

/**
 * Something that puts energy into a network: a generator, solar panel, turbine and so on.
 *
 * <p>Each tick the engine calls {@link #offer()} once, decides how much of the offer the network
 * uses, and reports that through {@link #onProduced(long)}. Energy that is offered but not used
 * is <b>never created</b>. What the producer does with unused capacity (keep the fuel, waste it)
 * is up to the producer.
 *
 * <p>All methods are called on the server thread, inside the energy phase of the tick.
 */
public interface EnergyProducer {
	/**
	 * Upper bound for {@link #offer()}, in FE/t. Offers above it are clamped and reported.
	 *
	 * @return the maximum production in FE/t, {@code >= 0}
	 */
	long maxProduction();

	/**
	 * Energy available this tick, in FE/t. Fixed producers return a constant, variable ones
	 * (solar, wind) whatever they can produce right now.
	 *
	 * @return the offer, between 0 and {@link #maxProduction()}
	 */
	long offer();

	/**
	 * Whether the producer takes part in the network this tick. Disabled producers offer nothing.
	 *
	 * @return {@code true} if enabled
	 */
	default boolean enabled() {
		return true;
	}

	/**
	 * Called once per tick with the energy the network actually took from this producer.
	 *
	 * @param accepted FE taken this tick, between 0 and the validated offer
	 */
	void onProduced(long accepted);
}
