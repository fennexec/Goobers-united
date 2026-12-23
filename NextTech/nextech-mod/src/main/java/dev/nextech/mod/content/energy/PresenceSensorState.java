package dev.nextech.mod.content.energy;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.core.data.MigrationChain;
import dev.nextech.mod.device.state.DeviceStateSpec;
import net.minecraft.nbt.Tag;

/**
 * A presence sensor's settings, kept in its device state (never in block-entity NBT). Only the
 * radius: no player, count or history is stored.
 *
 * @param radius detection radius in blocks, a sphere around the sensor's centre, same dimension only
 */
public record PresenceSensorState(int radius) {
	/** Smallest radius, blocks. */
	public static final int MIN_RADIUS = 1;
	/** Largest radius, blocks (two chunks). */
	public static final int MAX_RADIUS = 32;
	/** Radius of a new sensor, blocks. */
	public static final int DEFAULT_RADIUS = 8;

	/** Codec (schema version 1); a radius out of bounds does not decode (the default applies, the entry is kept). */
	public static final Codec<PresenceSensorState> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.intRange(MIN_RADIUS, MAX_RADIUS).fieldOf("radius").forGetter(PresenceSensorState::radius)
	).apply(i, PresenceSensorState::new));

	/** State spec. */
	public static final DeviceStateSpec<PresenceSensorState> SPEC = new DeviceStateSpec<>(EnergyDeviceTypes.PRESENCE_SENSOR.id(), CODEC,
			() -> new PresenceSensorState(DEFAULT_RADIUS), MigrationChain.<Tag>builder("presence_sensor_state", 1).build());

	/**
	 * Whether a radius may be stored.
	 *
	 * @param radius blocks
	 * @return whether it is within bounds
	 */
	public static boolean valid(int radius) {
		return radius >= MIN_RADIUS && radius <= MAX_RADIUS;
	}
}
