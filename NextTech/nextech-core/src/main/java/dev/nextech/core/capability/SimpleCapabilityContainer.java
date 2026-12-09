package dev.nextech.core.capability;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.CapabilityKey;
import dev.nextech.api.device.DeviceType;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** An immutable {@link CapabilityContainer}, checked against its {@link DeviceType}. */
public final class SimpleCapabilityContainer implements CapabilityContainer {
	private final Map<CapabilityKey<?>, Object> capabilities;

	private SimpleCapabilityContainer(Map<CapabilityKey<?>, Object> capabilities) {
		this.capabilities = Collections.unmodifiableMap(new LinkedHashMap<>(capabilities));
	}

	/**
	 * Starts building a container for a device of the given type.
	 *
	 * @param type the device type; only its declared capabilities may be added
	 * @return a builder
	 */
	public static Builder builder(DeviceType type) {
		return new Builder(type);
	}

	@Override
	public <T> Optional<T> get(CapabilityKey<T> key) {
		Object value = capabilities.get(key);
		return value == null ? Optional.empty() : Optional.of(key.cast(value));
	}

	@Override
	public Set<CapabilityKey<?>> keys() {
		return capabilities.keySet();
	}

	/** Builder for {@link SimpleCapabilityContainer}. */
	public static final class Builder {
		private final DeviceType type;
		private final Map<CapabilityKey<?>, Object> capabilities = new LinkedHashMap<>();

		private Builder(DeviceType type) {
			this.type = Objects.requireNonNull(type, "type");
		}

		/**
		 * Adds a capability.
		 *
		 * @param key   the key
		 * @param value the implementation
		 * @param <T>   the capability type
		 * @return this builder
		 * @throws IllegalArgumentException if the type does not declare the key, or it was already added
		 */
		public <T> Builder add(CapabilityKey<T> key, T value) {
			Objects.requireNonNull(key, "key");
			Objects.requireNonNull(value, "value");
			if (!type.declares(key)) {
				throw new IllegalArgumentException("Device type " + type.id() + " does not declare capability " + key.id());
			}
			if (capabilities.putIfAbsent(key, key.cast(value)) != null) {
				throw new IllegalArgumentException("Capability " + key.id() + " added twice for " + type.id());
			}
			return this;
		}

		/**
		 * Builds the container.
		 *
		 * @return the container
		 */
		public CapabilityContainer build() {
			return capabilities.isEmpty() ? CapabilityContainer.EMPTY : new SimpleCapabilityContainer(capabilities);
		}
	}
}
