package dev.nextech.core.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A versioned set of {@link ConfigValue}s. Loading is lenient: a bad value falls back to its
 * default and is reported, and unknown keys are kept so that the file can be rewritten
 * without losing them.
 */
public final class ConfigSpec {
	private final int version;
	private final Map<String, ConfigValue<?>> values;

	private ConfigSpec(int version, Map<String, ConfigValue<?>> values) {
		this.version = version;
		this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
	}

	/**
	 * Starts building a spec.
	 *
	 * @param version the config schema version
	 * @return a builder
	 */
	public static Builder builder(int version) {
		return new Builder(version);
	}

	/**
	 * Returns the schema version.
	 *
	 * @return the version
	 */
	public int version() {
		return version;
	}

	/**
	 * Returns the entries in declaration order.
	 *
	 * @return the entries
	 */
	public Iterable<ConfigValue<?>> values() {
		return values.values();
	}

	/**
	 * Interprets raw key/value pairs read from a file.
	 *
	 * @param raw flat map of dotted keys to {@link Boolean}, {@link Number} or {@link String}
	 * @return the loaded snapshot
	 */
	public Snapshot load(Map<String, Object> raw) {
		Map<ConfigValue<?>, Object> loaded = new LinkedHashMap<>();
		List<String> problems = new ArrayList<>();
		Map<String, Object> unknown = new LinkedHashMap<>();
		for (ConfigValue<?> value : values.values()) {
			Object input = raw.get(value.key());
			if (input == null) {
				loaded.put(value, value.defaultValue());
				continue;
			}
			Optional<?> accepted = value.accept(input);
			if (accepted.isPresent()) {
				loaded.put(value, accepted.get());
			} else {
				loaded.put(value, value.defaultValue());
				problems.add("'" + value.key() + "' = " + input + " is invalid (expected " + value.constraint()
						+ "); using default " + value.defaultValue());
			}
		}
		for (Map.Entry<String, Object> entry : raw.entrySet()) {
			if (!values.containsKey(entry.getKey())) {
				unknown.put(entry.getKey(), entry.getValue());
			}
		}
		return new Snapshot(loaded, List.copyOf(problems), Collections.unmodifiableMap(unknown));
	}

	/** Builder for {@link ConfigSpec}. */
	public static final class Builder {
		private final int version;
		private final Map<String, ConfigValue<?>> values = new LinkedHashMap<>();

		private Builder(int version) {
			this.version = version;
		}

		/**
		 * Adds an entry.
		 *
		 * @param value the entry
		 * @param <T>   the value type
		 * @return the entry, for storing in a constant
		 */
		public <T> ConfigValue<T> add(ConfigValue<T> value) {
			Objects.requireNonNull(value, "value");
			if (values.putIfAbsent(value.key(), value) != null) {
				throw new IllegalArgumentException("Duplicate config key " + value.key());
			}
			return value;
		}

		/**
		 * Builds the spec.
		 *
		 * @return the spec
		 */
		public ConfigSpec build() {
			return new ConfigSpec(version, values);
		}
	}

	/** Loaded values, the problems found while loading, and keys the spec does not know. */
	public static final class Snapshot {
		private final Map<ConfigValue<?>, Object> values;
		private final List<String> problems;
		private final Map<String, Object> unknown;

		private Snapshot(Map<ConfigValue<?>, Object> values, List<String> problems, Map<String, Object> unknown) {
			this.values = values;
			this.problems = problems;
			this.unknown = unknown;
		}

		/**
		 * Returns a value.
		 *
		 * @param value the entry
		 * @param <T>   the value type
		 * @return the loaded or default value
		 * @throws IllegalArgumentException if the entry is not part of this spec
		 */
		public <T> T get(ConfigValue<T> value) {
			Object result = values.get(value);
			if (result == null) {
				throw new IllegalArgumentException("Unknown config entry " + value.key());
			}
			return value.type().cast(result);
		}

		/**
		 * Returns problems found while loading.
		 *
		 * @return problem descriptions
		 */
		public List<String> problems() {
			return problems;
		}

		/**
		 * Returns keys that the spec does not define.
		 *
		 * @return unknown keys and their raw values
		 */
		public Map<String, Object> unknown() {
			return unknown;
		}
	}
}
