package dev.nextech.api.capability;

import dev.nextech.api.energy.EnergyConnector;
import dev.nextech.api.energy.EnergyConsumer;
import dev.nextech.api.energy.EnergyProducer;
import dev.nextech.api.energy.EnergyStorage;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.MessageReceiver;
import dev.nextech.api.network.NetworkDevice;
import dev.nextech.api.network.NetworkSender;

/** Capability keys defined by NexTech itself. */
public final class NexTechCapabilities {
	/** See {@link DeviceDiagnostics}. */
	public static final CapabilityKey<DeviceDiagnostics> DIAGNOSTICS =
			CapabilityKey.of(NamespacedId.of("nextech", "diagnostics"), DeviceDiagnostics.class);

	/** The device puts energy into a network. See {@link EnergyProducer}. */
	public static final CapabilityKey<EnergyProducer> ENERGY_PRODUCER =
			CapabilityKey.of(NamespacedId.of("nextech", "energy_producer"), EnergyProducer.class);

	/** The device takes energy from a network. See {@link EnergyConsumer}. */
	public static final CapabilityKey<EnergyConsumer> ENERGY_CONSUMER =
			CapabilityKey.of(NamespacedId.of("nextech", "energy_consumer"), EnergyConsumer.class);

	/** The device buffers energy. See {@link EnergyStorage}. */
	public static final CapabilityKey<EnergyStorage> ENERGY_STORAGE =
			CapabilityKey.of(NamespacedId.of("nextech", "energy_storage"), EnergyStorage.class);

	/** The device carries energy (cable, distribution block). See {@link EnergyConnector}. */
	public static final CapabilityKey<EnergyConnector> ENERGY_CONNECTOR =
			CapabilityKey.of(NamespacedId.of("nextech", "energy_connector"), EnergyConnector.class);

	/** The device takes part in the NexTech network (M5.1). See {@link NetworkDevice}. */
	public static final CapabilityKey<NetworkDevice> NETWORK_DEVICE =
			CapabilityKey.of(NamespacedId.of("nextech", "network_device"), NetworkDevice.class);

	/** The device's message handlers (M5.2); needs {@link #NETWORK_DEVICE}. See {@link MessageReceiver}. */
	public static final CapabilityKey<MessageReceiver> MESSAGE_RECEIVER =
			CapabilityKey.of(NamespacedId.of("nextech", "message_receiver"), MessageReceiver.class);

	/** The device sends messages through its own endpoint (M5.2); needs {@link #NETWORK_DEVICE}. See {@link NetworkSender}. */
	public static final CapabilityKey<NetworkSender> NETWORK_SENDER =
			CapabilityKey.of(NamespacedId.of("nextech", "network_sender"), NetworkSender.class);

	/** The device can be switched on and off and managed as a machine (API 0.5). See {@link dev.nextech.api.machine.Machine}. */
	public static final CapabilityKey<dev.nextech.api.machine.Machine> MACHINE =
			CapabilityKey.of(NamespacedId.of("nextech", "machine"), dev.nextech.api.machine.Machine.class);

	/**
	 * The device tells and does what its type declares with {@link dev.nextech.api.device.DeviceType.Builder#feature}
	 * (API 0.6). See {@link dev.nextech.api.feature.DeviceFeatures}.
	 */
	public static final CapabilityKey<dev.nextech.api.feature.DeviceFeatures> FEATURES =
			CapabilityKey.of(NamespacedId.of("nextech", "features"), dev.nextech.api.feature.DeviceFeatures.class);

	private NexTechCapabilities() {
	}
}
