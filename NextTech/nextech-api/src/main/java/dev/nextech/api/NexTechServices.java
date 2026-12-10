package dev.nextech.api;

import dev.nextech.api.capability.CapabilityKey;
import dev.nextech.api.device.DeviceDirectory;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.event.EventBus;
import dev.nextech.api.network.NetworkService;
import dev.nextech.api.registry.Registry;

import java.util.Optional;

/** The services NexTech provides to other mods. Get it from {@link NexTechApi#get()}. */
public interface NexTechServices {
	/**
	 * Returns the device type registry.
	 *
	 * @return the device type registry
	 */
	Registry<DeviceType> deviceTypes();

	/**
	 * Returns the capability key registry.
	 *
	 * @return the capability key registry
	 */
	Registry<CapabilityKey<?>> capabilities();

	/**
	 * Returns the global event bus. Device lifecycle events are posted here.
	 *
	 * @return the event bus
	 */
	EventBus events();

	/**
	 * Returns the device directory of the running server.
	 *
	 * @return the directory, or empty when no server is running
	 */
	Optional<DeviceDirectory> devices();

	/**
	 * Returns the read-only network service of the running server (API 0.4, M5.2). Devices send through
	 * their own {@link dev.nextech.api.network.NetworkEndpoint}, never through this service.
	 *
	 * @return the service, or empty when no server is running
	 */
	default Optional<NetworkService> network() {
		return Optional.empty();
	}
}
