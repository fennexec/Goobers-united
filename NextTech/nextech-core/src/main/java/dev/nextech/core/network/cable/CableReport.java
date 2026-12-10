package dev.nextech.core.network.cable;

import dev.nextech.api.network.InterfaceRef;

import java.util.Objects;

/**
 * Something cable reconciliation reports (to the log, the diagnostic device and the probe).
 *
 * @param kind        what happened
 * @param port        the port concerned
 * @param other       the other interface concerned, or {@code null}
 * @param observation the observation behind it, or {@code null}
 * @param detail      free text for operators, possibly empty
 */
public record CableReport(Kind kind, InterfaceRef port, InterfaceRef other, CableObservation observation, String detail) {
	/** Report kinds. */
	public enum Kind {
		/** A port's observation changed (reported once per change). */
		OBSERVATION,
		/** The reconciler connected {@code port} to {@code other}. */
		CONNECTED,
		/** The reconciler removed the cable on {@code port} (it went to {@code other}). */
		DISCONNECTED,
		/** A port or its far end has a quarantined wired setting (M5.1); nothing about it was changed (D5). */
		QUARANTINED_LINK,
		/** A replacement failed and was undone; the port is retried next round. */
		REPLACEMENT_UNDONE,
		/** A port failed {@link CableLimits#MAX_FAILURES} times in a row and waits for a new trigger. */
		RETRIES_EXHAUSTED,
		/** An undo failed or the engine threw: no more cable mutations until restart. */
		SUSPENDED
	}

	/** Rejects nulls. */
	public CableReport {
		Objects.requireNonNull(kind, "kind");
		Objects.requireNonNull(detail, "detail");
	}
}
