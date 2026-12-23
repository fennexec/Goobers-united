package dev.nextech.api.machine;

/** What a machine's redstone input does. A change of the input acts, so the last change, by hand, laptop or redstone, wins. */
public enum RedstoneMode {
	/** Redstone does nothing. */
	IGNORE,
	/** On while powered, off while not. */
	ON_WHEN_POWERED,
	/** Off while powered, on while not. */
	OFF_WHEN_POWERED
}
