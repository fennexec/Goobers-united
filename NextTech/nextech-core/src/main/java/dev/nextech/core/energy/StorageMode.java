package dev.nextech.core.energy;

/** Input/output restriction of a {@link SimpleEnergyStorage}. */
public enum StorageMode {
	/** Charges and discharges. */
	BOTH(true, true),
	/** Only charges (for example a storage that feeds something outside the network). */
	INPUT_ONLY(true, false),
	/** Only discharges. */
	OUTPUT_ONLY(false, true),
	/** Neither, the storage is isolated. */
	DISABLED(false, false);

	private final boolean input;
	private final boolean output;

	StorageMode(boolean input, boolean output) {
		this.input = input;
		this.output = output;
	}

	/**
	 * Whether charging is allowed.
	 *
	 * @return {@code true} if the storage accepts input
	 */
	public boolean allowsInput() {
		return input;
	}

	/**
	 * Whether discharging is allowed.
	 *
	 * @return {@code true} if the storage gives output
	 */
	public boolean allowsOutput() {
		return output;
	}
}
