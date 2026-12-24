package dev.malady.device;

import dev.malady.Malady;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.feature.Feature;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.plugin.NexTechPlugin;
import dev.nextech.api.plugin.NexTechRegistrar;

/** What Malady tells NexTech: the "nextech" entrypoint. Ids and values are saved in worlds and automations: never rename them. */
public final class MaladyPlugin implements NexTechPlugin {
	public static final DeviceType WATER_PURIFIER = type("water_purifier").feature(Feature.level("clean")).feature(Feature.level("raw")).build();
	public static final DeviceType STERILIZER = type("sterilizer").feature(Feature.state("cycle", "empty", "waiting", "running", "done"))
			.feature(Feature.level("progress")).feature(Feature.event("finished")).build();
	public static final DeviceType MEDICAL_FRIDGE = type("medical_fridge").feature(Feature.state("inside", "cold", "warm")).feature(Feature.level("stock")).build();
	public static final DeviceType PATIENT_MONITOR = type("patient_monitor").feature(Feature.state("patient", "none", "stable", "weak", "critical"))
			.feature(Feature.level("blood")).feature(Feature.level("vitality")).feature(Feature.setting("sound", "on", "off")).feature(Feature.event("alarm")).build();
	public static final DeviceType ROOM_HEATER = climate("room_heater").build();
	public static final DeviceType AIR_CONDITIONER = climate("air_conditioner").feature(Feature.state("supply", "none", "off", "on")).build();

	public static final DeviceType CENTRAL_AIR = type("central_air").feature(Feature.setting("target", "low", "medium", "high"))
			.feature(Feature.setting("mode", "auto", "heat", "cool")).feature(Feature.state("work", "idle", "heating", "cooling")).build();

	private static DeviceType.Builder type(String id) {
		return DeviceType.builder(NamespacedId.of(Malady.ID, id)).capability(NexTechCapabilities.ENERGY_CONSUMER).capability(NexTechCapabilities.MACHINE);
	}

	private static DeviceType.Builder climate(String id) {
		return type(id).feature(Feature.setting("target", "low", "medium", "high")).feature(Feature.state("air", "cold", "cool", "mild", "warm", "hot"))
				.feature(Feature.state("room", "closed", "open"));
	}

	@Override
	public void register(NexTechRegistrar registrar) {
		registrar.deviceType(WATER_PURIFIER);
		registrar.deviceType(STERILIZER);
		registrar.deviceType(MEDICAL_FRIDGE);
		registrar.deviceType(PATIENT_MONITOR);
		registrar.deviceType(ROOM_HEATER);
		registrar.deviceType(AIR_CONDITIONER);
		registrar.deviceType(CENTRAL_AIR);
		registrar.laptopApp(new HealthApp());
	}
}
