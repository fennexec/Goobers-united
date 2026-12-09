package dev.nextech.api.network;

import java.util.Objects;
import java.util.Optional;

/**
 * The wireless network an access-point interface hosts. The key is game-level access control
 * (clients must present the same key), not cryptography.
 *
 * @param name    1 to {@link #MAX_NAME_LENGTH} characters
 * @param key     the key clients must give, or empty for an open network; at most
 *                {@link #MAX_KEY_LENGTH} characters
 * @param enabled whether clients can currently use the network
 */
public record WirelessNetworkConfig(String name, Optional<String> key, boolean enabled) {
	/** Longest network name. */
	public static final int MAX_NAME_LENGTH = 32;
	/** Longest key. */
	public static final int MAX_KEY_LENGTH = 64;

	/**
	 * Validates the configuration.
	 *
	 * @throws NullPointerException     if {@code name} or {@code key} is null
	 * @throws IllegalArgumentException if the name or key is empty or too long
	 */
	public WirelessNetworkConfig {
		Objects.requireNonNull(name, "name");
		Objects.requireNonNull(key, "key");
		if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
			throw new IllegalArgumentException("Wireless network name must have 1-" + MAX_NAME_LENGTH + " characters");
		}
		if (key.isPresent() && (key.get().isEmpty() || key.get().length() > MAX_KEY_LENGTH)) {
			throw new IllegalArgumentException("Wireless key must have 1-" + MAX_KEY_LENGTH + " characters");
		}
	}

	/**
	 * Returns an enabled open network.
	 *
	 * @param name the name
	 * @return the configuration
	 */
	public static WirelessNetworkConfig open(String name) {
		return new WirelessNetworkConfig(name, Optional.empty(), true);
	}

	/**
	 * Returns an enabled network that needs a key.
	 *
	 * @param name the name
	 * @param key  the key
	 * @return the configuration
	 */
	public static WirelessNetworkConfig secured(String name, String key) {
		return new WirelessNetworkConfig(name, Optional.of(key), true);
	}
}
