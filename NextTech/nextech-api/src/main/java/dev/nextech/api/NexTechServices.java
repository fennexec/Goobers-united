package dev.nextech.api;

import dev.nextech.api.capability.CapabilityKey;
import dev.nextech.api.device.DeviceDirectory;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.event.EventBus;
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
}
