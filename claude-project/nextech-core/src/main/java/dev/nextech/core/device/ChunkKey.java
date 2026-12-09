package dev.nextech.core.device;

import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.id.NamespacedId;

/**
 * Identifies one chunk column in one dimension.
 *
 * @param dimension the dimension
 * @param x         chunk x
 * @param z         chunk z
 */
public record ChunkKey(NamespacedId dimension, int x, int z) {
	/**
	 * Returns the chunk that contains a location.
	 *
	 * @param location the location
	 * @return the chunk key
	 */
	public static ChunkKey of(DeviceLocation location) {
		return new ChunkKey(location.dimension(), location.chunkX(), location.chunkZ());
	}
}
