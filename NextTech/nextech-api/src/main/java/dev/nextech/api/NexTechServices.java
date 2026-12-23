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

	/**
	 * Announces that a device's {@link dev.nextech.api.feature.Feature.Kind#EVENT} happened (API 0.6), so the
	 * automations that wait for it run. Server thread only.
	 *
	 * @param device  the device, loaded
	 * @param feature the id of an EVENT its type declares
	 * @return whether it was accepted ({@code false}: no server, not loaded, or no such event)
	 */
	default boolean announce(dev.nextech.api.device.DeviceId device, String feature) {
		return false;
	}

	/**
	 * Shows a notification on a laptop, from one of your apps (API 0.6): a pop-up for whoever has the laptop open, and a line in
	 * its notification list. Players turn an app's pop-ups off in Settings. Each app may notify a laptop once a second.
	 * Server thread only.
	 *
	 * @param laptop    the laptop
	 * @param app       the id of a registered app that names its {@link dev.nextech.api.laptop.LaptopApp#notifications()}
	 * @param title     a short title, at most 48 characters
	 * @param text      the text, at most 128 characters
	 * @param important whether it stays longer and is marked red
	 * @return whether it was shown ({@code false}: no such laptop loaded and on, no such app, or too soon)
	 */
	default boolean notifyLaptop(dev.nextech.api.device.DeviceId laptop, dev.nextech.api.id.NamespacedId app, String title, String text, boolean important) {
		return false;
	}
}
