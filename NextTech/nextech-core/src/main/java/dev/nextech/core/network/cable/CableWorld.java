package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;

/**
 * The raw, read-only world the cable code observes, for one dimension. The mod implements it over
 * loaded chunks only ({@code getChunkNow}, never loading anything); tests implement it in memory.
 *
 * <p>Contract for implementations: every method is bounded (constant work, or a binary search over
 * one chunk's cells), has no side effects, never loads a chunk and never calls addon code. Each call
 * is one work unit, charged by {@link CableView}; the cable algorithms see the world only through
 * that view, so no lookup escapes the counters.
 */
public interface CableWorld {
	/** {@link #cellAt}: the position is known and holds no cable cell. */
	int NO_CELL = -1;
	/** {@link #cellAt} and {@link #wiredInterfaceAt}: the answer is not known (unloaded, damaged, missing, pending). */
	int UNKNOWN = -2;
	/** {@link #wiredInterfaceAt}: known: the face is no wired port. */
	int NO_PORT = -1;

	/**
	 * Reads the cable cell at a position.
	 *
	 * @param pos the position
	 * @return the cell's link mask (0 to 63, possibly malformed with more than two bits),
	 *         {@link #NO_CELL} or {@link #UNKNOWN}
	 */
	int cellAt(CablePos pos);

	/**
	 * Reads the device host at a position.
	 *
	 * @param pos the position
	 * @return the read
	 */
	HostRead hostAt(CablePos pos);

	/**
	 * Returns where a device's host is, if the device is live (bound).
	 *
	 * @param device the device
	 * @return the host position, or {@code null} if the device is not live here
	 */
	CablePos hostOf(DeviceId device);

	/**
	 * Returns which wired interface a face of a live device is, from the NexTech-controlled face
	 * table cached when the device became live or was (re)admitted; never by calling addon code.
	 *
	 * @param device the device
	 * @param face   the face of the device's host
	 * @return the interface index, {@link #NO_PORT}, or {@link #UNKNOWN} (no table cached)
	 */
	int wiredInterfaceAt(DeviceId device, CableFace face);
}
