package dev.nextech.api.capability;

import java.util.Optional;
import java.util.Set;

/**
 * The capabilities one live device exposes. It does not change while the device is loaded.
 */
public interface CapabilityContainer {

	/** An empty container. */
	CapabilityContainer EMPTY = new CapabilityContainer() {
		@Override
		public <T> Optional<T> get(CapabilityKey<T> key) {
			return Optional.empty();
		}

		@Override
		public Set<CapabilityKey<?>> keys() {
			return Set.of();
		}
	};

	/**
	 * Looks up a capability.
	 *
	 * @param key the key
	 * @param <T> the capability type
	 * @return the capability, or empty if the device does not expose it
	 */
	<T> Optional<T> get(CapabilityKey<T> key);

	/**
	 * Returns whether the device exposes a capability.
	 *
	 * @param key the key
	 * @return {@code true} if present
	 */
	default boolean has(CapabilityKey<?> key) {
		return keys().contains(key);
	}

	/**
	 * Returns every exposed key.
	 *
	 * @return an unmodifiable set
	 */
	Set<CapabilityKey<?>> keys();

	/** Collects the capabilities of a device while it becomes active (API 0.6). NexTech implements it. */
	interface Builder {
		/**
		 * Adds a capability.
		 *
		 * @param key   the key
		 * @param value the implementation
		 * @param <T>   the capability type
		 * @return this builder
		 * @throws IllegalArgumentException if the device's type does not declare the key, or it was already added
		 */
		<T> Builder add(CapabilityKey<T> key, T value);
	}
}
