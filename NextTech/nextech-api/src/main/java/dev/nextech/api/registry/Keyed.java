package dev.nextech.api.registry;

import dev.nextech.api.id.NamespacedId;

/** Something that is identified by a unique {@link NamespacedId} within its registry. */
public interface Keyed {
	/**
	 * Returns the unique id.
	 *
	 * @return the unique id
	 */
	NamespacedId id();
}
