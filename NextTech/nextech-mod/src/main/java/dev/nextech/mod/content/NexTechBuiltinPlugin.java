package dev.nextech.mod.content;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.plugin.NexTechPlugin;
import dev.nextech.api.plugin.NexTechRegistrar;

/**
 * NexTech registers its own capabilities and device types through the same
 * {@link NexTechPlugin} entrypoint that addons use, so the public path is always exercised.
 */
public final class NexTechBuiltinPlugin implements NexTechPlugin {
	/** Development-only diagnostic device (see {@code DiagnosticDeviceBlock}). */
	public static final DeviceType DIAGNOSTIC_DEVICE = DeviceType.builder(NamespacedId.of("nextech", "diagnostic_device"))
			.capability(NexTechCapabilities.DIAGNOSTICS)
			.capability(NexTechCapabilities.NETWORK_DEVICE)
			.build();

	@Override
	public void register(NexTechRegistrar registrar) {
		registrar.capability(NexTechCapabilities.DIAGNOSTICS);
		registrar.capability(NexTechCapabilities.NETWORK_DEVICE);
		registrar.capability(NexTechCapabilities.MESSAGE_RECEIVER);
		registrar.capability(NexTechCapabilities.NETWORK_SENDER);
		registrar.capability(NexTechCapabilities.ENERGY_PRODUCER);
		registrar.capability(NexTechCapabilities.ENERGY_CONSUMER);
		registrar.capability(NexTechCapabilities.ENERGY_STORAGE);
		registrar.capability(NexTechCapabilities.ENERGY_CONNECTOR);
		registrar.capability(NexTechCapabilities.MACHINE);
		registrar.capability(NexTechCapabilities.FEATURES);
		if (NexTechContent.DIAGNOSTICS) {
			registrar.deviceType(DIAGNOSTIC_DEVICE);
		}
		// M3 energy content: discovered by the energy world through these capabilities only.
		dev.nextech.mod.content.energy.EnergyDeviceTypes.all().forEach(registrar::deviceType);
		dev.nextech.mod.content.machine.MachineContent.deviceTypes().forEach(registrar::deviceType);
		dev.nextech.mod.content.fluid.FluidContent.deviceTypes().forEach(registrar::deviceType);
		registrar.deviceType(dev.nextech.mod.content.diesel.DieselContent.GENERATOR_TYPE);
		registrar.deviceType(dev.nextech.mod.content.kit.BuildingSite.TYPE);
		registrar.deviceType(dev.nextech.mod.content.workbench.WorkbenchContent.TYPE);
		// M5 network content: routers, switches, access points and terminals.
		dev.nextech.mod.content.network.NetworkContent.deviceTypes().forEach(registrar::deviceType);
	}
}
