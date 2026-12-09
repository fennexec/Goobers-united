package dev.nextech.api.device;

import dev.nextech.api.capability.CapabilityKey;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.registry.Keyed;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Describes one kind of device: its id and the capabilities its instances may expose.
 *
 * <p>A live device must not expose a capability its type has not declared. This makes
 * capability discovery possible without loading any device.
 */
public final class DeviceType implements Keyed {
	private final NamespacedId id;
	private final Set<CapabilityKey<?>> capabilities;

	private DeviceType(NamespacedId id, Set<CapabilityKey<?>> capabilities) {
		this.id = id;
		this.capabilities = Set.copyOf(capabilities);
	}

	/**
	 * Starts building a type.
	 *
	 * @param id the unique type id
	 * @return a builder
	 */
	public static Builder builder(NamespacedId id) {
		return new Builder(id);
	}

	@Override
	public NamespacedId id() {
		return id;
	}

	/**
	 * Returns the capabilities instances of this type may expose.
	 *
	 * @return an unmodifiable set
	 */
	public Set<CapabilityKey<?>> declaredCapabilities() {
		return capabilities;
	}

	/**
	 * Returns whether instances may expose a capability.
	 *
	 * @param key the key
	 * @return {@code true} if declared
	 */
	public boolean declares(CapabilityKey<?> key) {
		return capabilities.contains(key);
	}

	@Override
	public String toString() {
		return "DeviceType[" + id + "]";
	}

	/** Builder for {@link DeviceType}. */
	public static final class Builder {
		private final NamespacedId id;
		private final Set<CapabilityKey<?>> capabilities = new LinkedHashSet<>();

		private Builder(NamespacedId id) {
			this.id = Objects.requireNonNull(id, "id");
		}

		/**
		 * Declares a capability.
		 *
		 * @param key the key
		 * @return this builder
		 */
		public Builder capability(CapabilityKey<?> key) {
			capabilities.add(Objects.requireNonNull(key, "key"));
			return this;
		}

		/**
		 * Builds the type.
		 *
		 * @return the type
		 */
		public DeviceType build() {
			return new DeviceType(id, capabilities);
		}
	}
}
