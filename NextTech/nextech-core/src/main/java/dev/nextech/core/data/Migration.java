package dev.nextech.core.data;

import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * One schema upgrade step from {@code fromVersion} to {@code fromVersion + 1}.
 *
 * @param fromVersion the version this step reads
 * @param description what the step changes, for logs
 * @param step        the transformation; may return a new object or modify and return its input
 * @param <T>         the data representation (for example an NBT tag in the mod, a map in tests)
 */
public record Migration<T>(int fromVersion, String description, UnaryOperator<T> step) {
	/**
	 * Validates the step.
	 *
	 * @throws IllegalArgumentException if {@code fromVersion} is negative
	 */
	public Migration {
		if (fromVersion < 0) {
			throw new IllegalArgumentException("fromVersion must be >= 0");
		}
		Objects.requireNonNull(description, "description");
		Objects.requireNonNull(step, "step");
	}

	/**
	 * Returns the version this step produces.
	 *
	 * @return {@code fromVersion + 1}
	 */
	public int toVersion() {
		return fromVersion + 1;
	}
}
