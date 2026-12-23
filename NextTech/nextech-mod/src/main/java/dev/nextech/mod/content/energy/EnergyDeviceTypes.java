package dev.nextech.mod.content.energy;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.id.NamespacedId;

import java.util.List;

/**
 * Device types of NexTech's first energy content (M3). Registered by the built-in plugin through
 * the public {@code NexTechRegistrar}, like any addon would. Each type declares exactly the energy
 * capability its hosts expose, so the energy world needs no knowledge of these classes.
 */
public final class EnergyDeviceTypes {
	/** Generator: producer. */
	public static final DeviceType GENERATOR = type("generator").capability(NexTechCapabilities.ENERGY_PRODUCER).build();
	/** Solar panel: producer. */
	public static final DeviceType SOLAR_PANEL = type("solar_panel").capability(NexTechCapabilities.ENERGY_PRODUCER).build();
	/** Battery: storage. */
	public static final DeviceType BATTERY = type("battery").capability(NexTechCapabilities.ENERGY_STORAGE).build();
	/** Electric lamp: consumer. */
	public static final DeviceType ELECTRIC_LAMP = type("electric_lamp").capability(NexTechCapabilities.ENERGY_CONSUMER).build();
	/** Power switch: connector acting as a switch. */
	public static final DeviceType POWER_SWITCH = type("power_switch").capability(NexTechCapabilities.ENERGY_CONNECTOR).build();
	/** Circuit breaker: connector acting as a breaker. */
	public static final DeviceType CIRCUIT_BREAKER = type("circuit_breaker").capability(NexTechCapabilities.ENERGY_CONNECTOR).build();

	/** Presence sensor: a consumer that detects players nearby. */
	public static final DeviceType PRESENCE_SENSOR = type("presence_sensor").capability(NexTechCapabilities.ENERGY_CONSUMER).build();

	private EnergyDeviceTypes() {
	}

	private static DeviceType.Builder type(String path) {
		return DeviceType.builder(NamespacedId.of("nextech", path));
	}

	/**
	 * Returns every energy device type, cable tiers included.
	 *
	 * @return the types
	 */
	public static List<DeviceType> all() {
		return List.of(GENERATOR, SOLAR_PANEL, BATTERY, ELECTRIC_LAMP, POWER_SWITCH, CIRCUIT_BREAKER, PRESENCE_SENSOR,
				CableTier.COPPER.deviceType(), CableTier.REINFORCED.deviceType());
	}
}
