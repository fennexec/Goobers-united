package dev.nextech.api.plugin;

import dev.nextech.api.capability.CapabilityKey;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.energy.EnergyCableType;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.laptop.LaptopApp;
import dev.nextech.api.network.AccessPolicy;

/** What a {@link NexTechPlugin} can register during startup. */
public interface NexTechRegistrar {
	/**
	 * Registers a capability key so tools can discover it.
	 *
	 * @param key the key
	 * @param <T> the capability type
	 * @return the key
	 */
	<T> CapabilityKey<T> capability(CapabilityKey<T> key);

	/**
	 * Registers a device type. Every capability it declares must already be registered.
	 *
	 * @param type the type
	 * @return the type
	 */
	DeviceType deviceType(DeviceType type);

	/**
	 * Registers a global network access policy (docs/NETWORK_SYSTEM.md §8). It is installed into
	 * every server's network engine when the server starts, and asked about every message after the
	 * destination's and the routers' access lists; returning {@code false}, or throwing, denies the
	 * message. Policies run in id order. Policies are code, never saved: register it again on every
	 * start (which this entrypoint does automatically).
	 *
	 * @param id     the policy id (unique; at most {@link dev.nextech.api.network.NetworkLimits#MAX_ACCESS_POLICIES} in total)
	 * @param policy the policy
	 * @return the policy
	 * @throws IllegalArgumentException if the id is taken or the limit is reached
	 */
	AccessPolicy accessPolicy(NamespacedId id, AccessPolicy policy);

	/**
	 * Registers an application for the laptop (API 0.6). It appears on every laptop, after NexTech's own.
	 *
	 * @param app the app; its id, title, icon and notifications are read now
	 * @return the app
	 * @throws IllegalArgumentException if its id is taken, something about it does not fit, or there are too many apps
	 */
	LaptopApp laptopApp(LaptopApp app);

	/**
	 * Registers a kind of hidden energy cable (API 0.6). It also needs an item, see {@link EnergyCableType}.
	 *
	 * @param type the kind
	 * @return the kind
	 * @throws IllegalArgumentException if its id is taken
	 */
	EnergyCableType energyCable(EnergyCableType type);
}
