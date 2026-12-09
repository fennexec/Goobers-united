package dev.nextech.api.registry;

import dev.nextech.api.id.NamespacedId;

import java.util.Collection;
import java.util.Optional;

/**
 * A NexTech registry of {@link Keyed} entries.
 *
 * <p>Registries are open while plugins register (see
 * {@link dev.nextech.api.plugin.NexTechPlugin}) and are <em>frozen</em> before any world
 * loads. After freezing, {@link #register} throws. Reads are allowed at any time.
 *
 * @param <T> entry type
 */
public interface Registry<T extends Keyed> {

	/**
	 * Registers an entry.
	 *
	 * @param entry the entry
	 * @param <E>   the concrete entry type
	 * @return the same entry, for fluent static initialisation
	 * @throws IllegalStateException    if the registry is frozen
	 * @throws IllegalArgumentException if an entry with the same id already exists
	 */
	<E extends T> E register(E entry);

	/**
	 * Looks up an entry.
	 *
	 * @param id the id
	 * @return the entry, or empty if none is registered
	 */
	Optional<T> get(NamespacedId id);

	/**
	 * Returns whether an entry is registered.
	 *
	 * @param id the id
	 * @return {@code true} if registered
	 */
	boolean contains(NamespacedId id);

	/**
	 * Returns all entries in registration order.
	 *
	 * @return an unmodifiable view
	 */
	Collection<T> entries();

	/**
	 * Returns whether the registry is frozen.
	 *
	 * @return {@code true} once registration has closed
	 */
	boolean isFrozen();
}
