package dev.nextech.api.capability;

import java.util.function.BiConsumer;

/**
 * Optional capability: the device can describe its internal state as key/value lines for
 * debugging tools and diagnostic commands. Implementations must be cheap and side-effect free.
 */
public interface DeviceDiagnostics {
	/**
	 * Writes diagnostic lines.
	 *
	 * @param sink receives {@code (label, value)} pairs in display order
	 */
	void describe(BiConsumer<String, String> sink);
}
