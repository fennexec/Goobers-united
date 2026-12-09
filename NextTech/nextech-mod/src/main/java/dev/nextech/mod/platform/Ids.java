package dev.nextech.mod.platform;

import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.id.NamespacedId;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

/** Conversions between NexTech's loader-independent types and Minecraft types. */
public final class Ids {
	private Ids() {
	}

	/**
	 * Converts an id.
	 *
	 * @param id the NexTech id
	 * @return the Minecraft resource location
	 */
	public static ResourceLocation toMc(NamespacedId id) {
		return ResourceLocation.fromNamespaceAndPath(id.namespace(), id.path());
	}

	/**
	 * Converts an id.
	 *
	 * @param location the Minecraft resource location
	 * @return the NexTech id
	 */
	public static NamespacedId fromMc(ResourceLocation location) {
		return NamespacedId.of(location.getNamespace(), location.getPath());
	}

	/**
	 * Builds a device location.
	 *
	 * @param dimension the dimension key
	 * @param pos       the block position
	 * @return the location
	 */
	public static DeviceLocation location(ResourceKey<Level> dimension, BlockPos pos) {
		return new DeviceLocation(fromMc(dimension.location()), pos.getX(), pos.getY(), pos.getZ());
	}

	/**
	 * Returns the dimension key of a location.
	 *
	 * @param location the location
	 * @return the dimension key
	 */
	public static ResourceKey<Level> dimension(DeviceLocation location) {
		return ResourceKey.create(Registries.DIMENSION, toMc(location.dimension()));
	}

	/**
	 * Returns the block position of a location.
	 *
	 * @param location the location
	 * @return the block position
	 */
	public static BlockPos pos(DeviceLocation location) {
		return new BlockPos(location.x(), location.y(), location.z());
	}

	/**
	 * Returns the chunk position of a location.
	 *
	 * @param location the location
	 * @return the chunk position
	 */
	public static ChunkPos chunk(DeviceLocation location) {
		return new ChunkPos(location.chunkX(), location.chunkZ());
	}
}
