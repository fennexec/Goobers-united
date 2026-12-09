package dev.nextech.api.capability;

import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.registry.Keyed;

import java.util.Objects;

/**
 * A typed key that names one capability a device can expose, for example
 * "can store energy" or "has a network port".
 *
 * <p>Engines look capabilities up by key. They never check a device's concrete class.
 * Any mod can declare new keys. Register a key in
 * {@link dev.nextech.api.NexTechServices#capabilities()} so tools can discover it.
 *
 * <p>Two keys are equal when their ids are equal. Registering two keys with the same id
 * and different types is rejected by the registry.
 *
 * @param <T> the capability interface
 */
public final class CapabilityKey<T> implements Keyed {
	private final NamespacedId id;
	private final Class<T> type;

	private CapabilityKey(NamespacedId id, Class<T> type) {
		this.id = Objects.requireNonNull(id, "id");
		this.type = Objects.requireNonNull(type, "type");
		if (!type.isInterface()) {
			throw new IllegalArgumentException("Capability type must be an interface: " + type.getName());
		}
	}

	/**
	 * Creates a key.
	 *
	 * @param id   unique capability id
	 * @param type the capability interface
	 * @param <T>  the capability interface
	 * @return a new key
	 */
	public static <T> CapabilityKey<T> of(NamespacedId id, Class<T> type) {
		return new CapabilityKey<>(id, type);
	}

	@Override
	public NamespacedId id() {
		return id;
	}

	/**
	 * Returns the capability interface.
	 *
	 * @return the capability interface
	 */
	public Class<T> type() {
		return type;
	}

	/**
	 * Casts an object to this capability's type.
	 *
	 * @param value the object
	 * @return the object, typed
	 * @throws ClassCastException if the object does not implement the capability
	 */
	public T cast(Object value) {
		return type.cast(value);
	}

	@Override
	public boolean equals(Object o) {
		return o instanceof CapabilityKey<?> other && id.equals(other.id);
	}

	@Override
	public int hashCode() {
		return id.hashCode();
	}

	@Override
	public String toString() {
		return "CapabilityKey[" + id + " -> " + type.getSimpleName() + "]";
	}
}
