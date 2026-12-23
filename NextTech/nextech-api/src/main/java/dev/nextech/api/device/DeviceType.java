package dev.nextech.api.device;

import dev.nextech.api.capability.CapabilityKey;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.feature.Feature;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.registry.Keyed;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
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
	private final List<Feature> features;

	private DeviceType(NamespacedId id, Set<CapabilityKey<?>> capabilities, List<Feature> features) {
		this.id = id;
		this.features = List.copyOf(features);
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

	/**
	 * Returns the features instances of this type have (API 0.6).
	 *
	 * @return an unmodifiable list, in the order declared
	 */
	public List<Feature> features() {
		return features;
	}

	/**
	 * Finds a declared feature (API 0.6).
	 *
	 * @param featureId its id
	 * @return the feature, if declared
	 */
	public Optional<Feature> feature(String featureId) {
		return features.stream().filter(f -> f.id().equals(featureId)).findFirst();
	}

	@Override
	public String toString() {
		return "DeviceType[" + id + "]";
	}

	/** Builder for {@link DeviceType}. */
	public static final class Builder {
		private final NamespacedId id;
		private final Set<CapabilityKey<?>> capabilities = new LinkedHashSet<>();
		private final List<Feature> features = new ArrayList<>();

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
		 * Declares a feature, and with it {@link NexTechCapabilities#FEATURES} (API 0.6): the host must then add a
		 * {@link dev.nextech.api.feature.DeviceFeatures} for that key.
		 *
		 * @param feature the feature
		 * @return this builder
		 * @throws IllegalArgumentException if the id is used already or there are {@link Feature#MAX_FEATURES}
		 */
		public Builder feature(Feature feature) {
			if (features.size() >= Feature.MAX_FEATURES) {
				throw new IllegalArgumentException(id + ": at most " + Feature.MAX_FEATURES + " features");
			}
			if (features.stream().anyMatch(f -> f.id().equals(feature.id()))) {
				throw new IllegalArgumentException(id + ": feature " + feature.id() + " declared twice");
			}
			features.add(feature);
			return capability(NexTechCapabilities.FEATURES);
		}

		/**
		 * Builds the type.
		 *
		 * @return the type
		 */
		public DeviceType build() {
			return new DeviceType(id, capabilities, features);
		}
	}
}
