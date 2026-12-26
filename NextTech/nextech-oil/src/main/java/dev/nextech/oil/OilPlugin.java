package dev.nextech.oil;

import dev.nextech.api.capability.CapabilityKey;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.feature.Feature;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.plugin.NexTechPlugin;
import dev.nextech.api.plugin.NexTechRegistrar;

/** What this mod tells NexTech: its device types and its laptop app. */
public final class OilPlugin implements NexTechPlugin {
	/** What a surveyor found, for the app. */
	public static final CapabilityKey<Survey> SURVEY = CapabilityKey.of(NamespacedId.of(NexTechOil.ID, "survey"), Survey.class);

	/** The pumpjack. */
	public static final DeviceType PUMPJACK = DeviceType.builder(NamespacedId.of(NexTechOil.ID, "pumpjack"))
			.capability(NexTechCapabilities.ENERGY_CONSUMER).capability(NexTechCapabilities.MACHINE)
			.feature(Feature.level("tank")).feature(Feature.level("field")).feature(Feature.state("pump", "pumping", "stopped")).build();

	/** The refinery. */
	public static final DeviceType REFINERY = DeviceType.builder(NamespacedId.of(NexTechOil.ID, "refinery"))
			.capability(NexTechCapabilities.ENERGY_CONSUMER).capability(NexTechCapabilities.MACHINE)
			.feature(Feature.level("crude_oil")).feature(Feature.level("diesel")).feature(Feature.level("petrol")).feature(Feature.level("bitumen"))
			.feature(Feature.state("refinery", "stopped", "refining", "flaring")).build();

	/** The surveyor. */
	public static final DeviceType SURVEYOR = DeviceType.builder(NamespacedId.of(NexTechOil.ID, "oil_surveyor"))
			.capability(NexTechCapabilities.ENERGY_CONSUMER).capability(NexTechCapabilities.MACHINE).capability(SURVEY)
			.feature(Feature.level("survey")).feature(Feature.state("oil", "unknown", "none", "found")).build();

	@Override
	public void register(NexTechRegistrar registrar) {
		registrar.capability(SURVEY);
		registrar.deviceType(PUMPJACK);
		registrar.deviceType(REFINERY);
		registrar.deviceType(SURVEYOR);
		registrar.laptopApp(new SurveyApp());
	}
}
