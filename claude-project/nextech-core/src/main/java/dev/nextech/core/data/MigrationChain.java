package dev.nextech.core.data;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;

/**
 * An ordered, gap-free list of {@link Migration} steps that brings data from any supported
 * version up to {@link #currentVersion()}.
 *
 * <p>Versions start at 1. A chain whose current version is 1 has no steps. Building a chain
 * with a gap or a duplicate step fails at construction time, not when a player loads a world.
 *
 * @param <T> the data representation
 */
public final class MigrationChain<T> {
	private final String name;
	private final int currentVersion;
	private final int oldestVersion;
	private final List<Migration<T>> steps;

	private MigrationChain(String name, int currentVersion, int oldestVersion, List<Migration<T>> steps) {
		this.name = name;
		this.currentVersion = currentVersion;
		this.oldestVersion = oldestVersion;
		this.steps = List.copyOf(steps);
	}

	/**
	 * Starts building a chain.
	 *
	 * @param name           the data's name, for messages
	 * @param currentVersion the version this build writes (at least 1)
	 * @param <T>            the data representation
	 * @return a builder
	 */
	public static <T> Builder<T> builder(String name, int currentVersion) {
		return new Builder<>(name, currentVersion);
	}

	/**
	 * Returns the version this build writes.
	 *
	 * @return the current version
	 */
	public int currentVersion() {
		return currentVersion;
	}

	/**
	 * Returns the oldest version that can be migrated.
	 *
	 * @return the oldest supported version
	 */
	public int oldestVersion() {
		return oldestVersion;
	}

	/**
	 * Upgrades data to the current version.
	 *
	 * @param data        the data
	 * @param dataVersion its version
	 * @return the upgraded data and the steps applied
	 * @throws MigrationException if the version is unsupported or a step failed; the input
	 *                            should then be quarantined, not discarded
	 */
	public Result<T> migrate(T data, int dataVersion) throws MigrationException {
		Objects.requireNonNull(data, "data");
		if (dataVersion > currentVersion) {
			throw new MigrationException(MigrationException.Kind.FUTURE_VERSION, dataVersion,
					name + " has schema version " + dataVersion + " but this build only understands up to " + currentVersion, null);
		}
		if (dataVersion < oldestVersion) {
			throw new MigrationException(MigrationException.Kind.UNSUPPORTED_VERSION, dataVersion,
					name + " has schema version " + dataVersion + " but the oldest supported version is " + oldestVersion, null);
		}
		T current = data;
		List<Migration<T>> applied = new ArrayList<>();
		for (Migration<T> step : steps) {
			if (step.fromVersion() < dataVersion) {
				continue;
			}
			try {
				current = Objects.requireNonNull(step.step().apply(current), "migration returned null");
			} catch (RuntimeException e) {
				throw new MigrationException(MigrationException.Kind.STEP_FAILED, dataVersion,
						name + ": migration " + step.fromVersion() + "->" + step.toVersion() + " (" + step.description() + ") failed: " + e, e);
			}
			applied.add(step);
		}
		return new Result<>(current, dataVersion, List.copyOf(applied));
	}

	/**
	 * Result of a migration.
	 *
	 * @param data        the upgraded data
	 * @param fromVersion the input version
	 * @param applied     the steps applied, in order (empty if already current)
	 * @param <T>         the data representation
	 */
	public record Result<T>(T data, int fromVersion, List<Migration<T>> applied) {
		/**
		 * Returns whether any step ran.
		 *
		 * @return {@code true} if the data changed version
		 */
		public boolean migrated() {
			return !applied.isEmpty();
		}
	}

	/**
	 * Builder for {@link MigrationChain}.
	 *
	 * @param <T> the data representation
	 */
	public static final class Builder<T> {
		private final String name;
		private final int currentVersion;
		private final TreeMap<Integer, Migration<T>> steps = new TreeMap<>();

		private Builder(String name, int currentVersion) {
			this.name = Objects.requireNonNull(name, "name");
			if (currentVersion < 1) {
				throw new IllegalArgumentException("currentVersion must be >= 1");
			}
			this.currentVersion = currentVersion;
		}

		/**
		 * Adds a step.
		 *
		 * @param migration the step
		 * @return this builder
		 */
		public Builder<T> add(Migration<T> migration) {
			Objects.requireNonNull(migration, "migration");
			if (migration.toVersion() > currentVersion) {
				throw new IllegalArgumentException(name + ": step " + migration.fromVersion() + "->" + migration.toVersion()
						+ " goes past current version " + currentVersion);
			}
			if (steps.putIfAbsent(migration.fromVersion(), migration) != null) {
				throw new IllegalArgumentException(name + ": duplicate step from version " + migration.fromVersion());
			}
			return this;
		}

		/**
		 * Builds the chain.
		 *
		 * @return the chain
		 * @throws IllegalStateException if the steps do not form a gap-free path to the current version
		 */
		public MigrationChain<T> build() {
			int oldest = steps.isEmpty() ? currentVersion : steps.firstKey();
			int expected = oldest;
			for (int from : steps.keySet()) {
				if (from != expected) {
					throw new IllegalStateException(name + ": missing migration step from version " + expected);
				}
				expected++;
			}
			if (expected != currentVersion) {
				throw new IllegalStateException(name + ": migration steps end at " + expected + ", not at current version " + currentVersion);
			}
			return new MigrationChain<>(name, currentVersion, oldest, new ArrayList<>(steps.values()));
		}
	}
}
