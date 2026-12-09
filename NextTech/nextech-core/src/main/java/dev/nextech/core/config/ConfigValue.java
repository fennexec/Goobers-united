package dev.nextech.core.config;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * One typed configuration entry with a default and a validation rule.
 *
 * @param <T> the value type: {@link Boolean}, {@link Integer}, {@link Long} or {@link String}
 */
public final class ConfigValue<T> {
	private final String key;
	private final Class<T> type;
	private final T defaultValue;
	private final Predicate<T> validator;
	private final String constraint;
	private final String comment;

	private ConfigValue(String key, Class<T> type, T defaultValue, Predicate<T> validator, String constraint, String comment) {
		this.key = Objects.requireNonNull(key, "key");
		this.type = Objects.requireNonNull(type, "type");
		this.defaultValue = Objects.requireNonNull(defaultValue, "defaultValue");
		this.validator = Objects.requireNonNull(validator, "validator");
		this.constraint = Objects.requireNonNull(constraint, "constraint");
		this.comment = Objects.requireNonNull(comment, "comment");
		if (!validator.test(defaultValue)) {
			throw new IllegalArgumentException("Default for '" + key + "' violates its own constraint: " + constraint);
		}
	}

	/**
	 * Creates a boolean entry.
	 *
	 * @param key          dotted key, for example {@code debug.logLifecycle}
	 * @param defaultValue the default
	 * @param comment      a description for the config file
	 * @return the entry
	 */
	public static ConfigValue<Boolean> bool(String key, boolean defaultValue, String comment) {
		return new ConfigValue<>(key, Boolean.class, defaultValue, v -> true, "true or false", comment);
	}

	/**
	 * Creates an integer entry with an inclusive range.
	 *
	 * @param key          dotted key
	 * @param defaultValue the default
	 * @param min          minimum, inclusive
	 * @param max          maximum, inclusive
	 * @param comment      a description for the config file
	 * @return the entry
	 */
	public static ConfigValue<Integer> intRange(String key, int defaultValue, int min, int max, String comment) {
		return new ConfigValue<>(key, Integer.class, defaultValue, v -> v >= min && v <= max,
				"integer in [" + min + ", " + max + "]", comment);
	}

	/**
	 * Returns the key.
	 *
	 * @return the key
	 */
	public String key() {
		return key;
	}

	/**
	 * Returns the value type.
	 *
	 * @return the value type
	 */
	public Class<T> type() {
		return type;
	}

	/**
	 * Returns the default.
	 *
	 * @return the default
	 */
	public T defaultValue() {
		return defaultValue;
	}

	/**
	 * Returns a human-readable description of the valid values.
	 *
	 * @return the constraint
	 */
	public String constraint() {
		return constraint;
	}

	/**
	 * Returns the comment.
	 *
	 * @return the comment
	 */
	public String comment() {
		return comment;
	}

	/**
	 * Converts and validates a raw value read from a file.
	 *
	 * @param raw a {@link Boolean}, {@link Number} or {@link String}
	 * @return the typed value, or empty if it has the wrong type or violates the constraint
	 */
	public Optional<T> accept(Object raw) {
		Object converted = convert(raw);
		if (converted == null || !type.isInstance(converted)) {
			return Optional.empty();
		}
		T value = type.cast(converted);
		return validator.test(value) ? Optional.of(value) : Optional.empty();
	}

	private Object convert(Object raw) {
		if (raw instanceof Number n && (type == Integer.class || type == Long.class)) {
			double d = n.doubleValue();
			if (d != Math.rint(d)) {
				return null;
			}
			if (type == Integer.class) {
				return d >= Integer.MIN_VALUE && d <= Integer.MAX_VALUE ? (Object) (int) d : null;
			}
			return (long) d;
		}
		return raw;
	}
}
