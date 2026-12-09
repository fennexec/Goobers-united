package dev.nextech.api.energy;

import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.registry.Keyed;

import java.util.Optional;

/**
 * Optional bridge between NexTech's FE accounting and some other energy system, registered by an
 * interoperability module.
 *
 * <p>A service adapts a foreign energy handler (for example another mod's battery API object)
 * into a NexTech {@link EnergyProducer}, {@link EnergyConsumer} or {@link EnergyStorage}. NexTech
 * itself ships no such service and depends on no other energy API. Bridges are added only after
 * their compatibility has been verified (docs/POWER_SYSTEM.md §9).
 */
public interface EnergyTransferService extends Keyed {
	/**
	 * How many FE one unit of the foreign system is worth, as a ratio {@code numerator / denominator}.
	 * Adapters must round so that converting never creates energy.
	 *
	 * @return the numerator
	 */
	long feNumerator();

	/**
	 * Denominator of the conversion ratio.
	 *
	 * @return the denominator, {@code > 0}
	 */
	long feDenominator();

	/**
	 * Adapts a foreign handler into a storage, if this service understands it.
	 *
	 * @param foreignHandler the other system's object
	 * @return the adapter, or empty if the handler is not supported
	 */
	Optional<EnergyStorage> adaptStorage(Object foreignHandler);

	/**
	 * Identifier of this service.
	 *
	 * @return the id
	 */
	@Override
	NamespacedId id();
}
