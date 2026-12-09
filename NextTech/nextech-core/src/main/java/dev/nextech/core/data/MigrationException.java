package dev.nextech.core.data;

/** Data could not be brought to the current schema version. The input must be preserved. */
public final class MigrationException extends Exception {
	private static final long serialVersionUID = 1L;

	/** Why migration failed. */
	public enum Kind {
		/** The data is newer than this build understands (a downgrade). */
		FUTURE_VERSION,
		/** The data is older than the oldest version this build can migrate. */
		UNSUPPORTED_VERSION,
		/** A migration step threw. */
		STEP_FAILED
	}

	private final Kind kind;
	private final int dataVersion;

	/**
	 * Creates the exception.
	 *
	 * @param kind        the kind
	 * @param dataVersion the version of the input data
	 * @param message     the message
	 * @param cause       the cause, or {@code null}
	 */
	public MigrationException(Kind kind, int dataVersion, String message, Throwable cause) {
		super(message, cause);
		this.kind = kind;
		this.dataVersion = dataVersion;
	}

	/**
	 * Returns the kind.
	 *
	 * @return the kind
	 */
	public Kind kind() {
		return kind;
	}

	/**
	 * Returns the input data's version.
	 *
	 * @return the version
	 */
	public int dataVersion() {
		return dataVersion;
	}
}
