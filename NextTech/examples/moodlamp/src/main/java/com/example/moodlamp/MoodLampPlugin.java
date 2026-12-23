package com.example.moodlamp;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.energy.EnergyCableType;
import dev.nextech.api.feature.Feature;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.plugin.NexTechPlugin;
import dev.nextech.api.plugin.NexTechRegistrar;

/** What this mod tells NexTech: its device type, its cable and its laptop app. The "nextech" entrypoint in fabric.mod.json. */
public final class MoodLampPlugin implements NexTechPlugin {
	/**
	 * The lamp. The features are all it takes to appear in the Devices app, automations and server controls.
	 * Ids and values are saved in worlds: never rename them.
	 */
	public static final DeviceType LAMP = DeviceType.builder(NamespacedId.of(MoodLamp.ID, "mood_lamp"))
			.capability(NexTechCapabilities.ENERGY_CONSUMER)
			.feature(Feature.setting("power", "on", "off"))
			.feature(Feature.setting("colour", "white", "red", "green", "blue"))
			.feature(Feature.state("light", "lit", "dark"))
			.feature(Feature.event("touched"))
			.build();

	/** A cable between copper (256) and reinforced (4,096 FE/t). */
	public static final EnergyCableType GOLD_CABLE =
			new EnergyCableType(NamespacedId.of(MoodLamp.ID, "gold_cable"), "Gold", 1024, 0xFFE066);

	@Override
	public void register(NexTechRegistrar registrar) {
		registrar.deviceType(LAMP);
		registrar.energyCable(GOLD_CABLE);
		registrar.laptopApp(new LampsApp());
	}
}
