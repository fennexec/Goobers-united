package dev.nextech.core.network;

import java.util.Objects;
import java.util.Optional;

/**
 * The outcome of {@link NetworkEngine#commitReconfigure}.
 *
 * @param status  what happened
 * @param failure for {@link Status#FAILED}, what went wrong
 */
public record ReconfigureResult(Status status, Optional<String> failure) {

	/** What a commit did. */
	public enum Status {
		/** The new declaration is in place; the plan's settings were set aside. */
		APPLIED,
		/** The plan was not a {@link ReconfigurePlan.Status#CHANGE}; nothing happened. */
		NOT_APPLICABLE,
		/** The plan belongs to another engine, or the engine changed since it was made; nothing happened. */
		STALE_PLAN,
		/** The commit failed and was rolled back; configuration, handlers and events are as before. */
		FAILED
	}

	/** Applied. */
	public static final ReconfigureResult APPLIED = new ReconfigureResult(Status.APPLIED, Optional.empty());
	/** Not applicable. */
	public static final ReconfigureResult NOT_APPLICABLE = new ReconfigureResult(Status.NOT_APPLICABLE, Optional.empty());
	/** Stale plan. */
	public static final ReconfigureResult STALE_PLAN = new ReconfigureResult(Status.STALE_PLAN, Optional.empty());

	/**
	 * Validates the value.
	 *
	 * @throws NullPointerException if a component is null
	 */
	public ReconfigureResult {
		Objects.requireNonNull(status, "status");
		Objects.requireNonNull(failure, "failure");
	}

	/**
	 * Returns a failure result.
	 *
	 * @param failure what went wrong
	 * @return the result
	 */
	public static ReconfigureResult failed(String failure) {
		return new ReconfigureResult(Status.FAILED, Optional.of(failure));
	}

	/**
	 * Returns whether the commit applied the change.
	 *
	 * @return {@code true} for {@link Status#APPLIED}
	 */
	public boolean applied() {
		return status == Status.APPLIED;
	}
}
