package dev.nextech.mod.content.energy;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.energy.EnergyConnector;
import dev.nextech.api.id.NamespacedId;

import java.util.List;

/**
 * A cable tier: registry name, transfer capacity and device type. Every tier is its own block and
 * device type. All tiers use the standard channel, so different tiers connect to each other and a
 * mixed run is limited by its weakest cable (docs/POWER_SYSTEM.md §4). A new tier needs a constant
 * here, a block registration in {@link EnergyContent} and its assets.
 *
 * @param name       registry path, e.g. {@code copper_cable}
 * @param capacity   transfer capacity in FE/t
 * @param deviceType the device type (declares {@code nextech:energy_connector})
 */
public record CableTier(String name, long capacity, DeviceType deviceType) {
	/** Basic cable: 256 FE/t. */
	public static final CableTier COPPER = of("copper_cable", 256);
	/** High-capacity cable: 4096 FE/t. */
	public static final CableTier REINFORCED = of("reinforced_cable", 4096);

	/** All tiers. */
	public static final List<CableTier> ALL = List.of(COPPER, REINFORCED);

	/** Codec by name (used by the block codec). */
	public static final Codec<CableTier> CODEC = Codec.STRING.comapFlatMap(
			name -> ALL.stream().filter(t -> t.name.equals(name)).findFirst()
					.map(DataResult::success).orElseGet(() -> DataResult.error(() -> "unknown cable tier " + name)),
			CableTier::name);

	/**
	 * Creates a tier with its device type.
	 *
	 * @param name     registry path
	 * @param capacity FE/t
	 * @return the tier
	 */
	public static CableTier of(String name, long capacity) {
		return new CableTier(name, capacity, DeviceType.builder(NamespacedId.of("nextech", name))
				.capability(NexTechCapabilities.ENERGY_CONNECTOR).build());
	}

	/**
	 * Creates the connector capability of a cable of this tier.
	 *
	 * @return a new connector
	 */
	public EnergyConnector connector() {
		long c = capacity;
		return () -> c;
	}
}
