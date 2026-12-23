package dev.nextech.api.feature;

/**
 * Reads and sets the {@link Feature}s a device type declares: the
 * {@link dev.nextech.api.capability.NexTechCapabilities#FEATURES} capability of a loaded device. Called on
 * the server thread, up to once a tick for every automation that watches a feature: keep reading cheap.
 *
 * <p>NexTech checks first that the player, automation or server may change the device and that the value is a
 * declared one. Every method has a default, so a device implements only what its features need. A method that
 * throws is logged and treated as "unknown" or "not possible now".
 */
public interface DeviceFeatures {
	/**
	 * A state now.
	 *
	 * @param feature the id of a declared STATE
	 * @return one of its values, or "" if unknown now (automations then wait)
	 */
	default String state(String feature) {
		return "";
	}

	/**
	 * A level now.
	 *
	 * @param feature the id of a declared LEVEL
	 * @return 0 to 100, or -1 if unknown now
	 */
	default int level(String feature) {
		return -1;
	}

	/**
	 * Sets a controllable state or carries out a command. Saving, updating the block and telling clients is
	 * the device's part.
	 *
	 * @param feature the feature's id
	 * @param value   one of its values
	 * @return what happened
	 */
	default FeatureResult set(String feature, String value) {
		return FeatureResult.refused("not supported");
	}
}
