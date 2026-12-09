package dev.nextech.api;

import java.util.Objects;

/**
 * Static access point to the NexTech services.
 *
 * <p>The implementation is installed once by NexTech during mod initialisation. Plugins
 * receive what they need through {@link dev.nextech.api.plugin.NexTechPlugin} and should
 * only call {@link #get()} after initialisation, for example from world or server events.
 */
public final class NexTechApi {
	private static volatile NexTechServices services;

	private NexTechApi() {
	}

	/**
	 * Returns the services.
	 *
	 * @return the services
	 * @throws IllegalStateException if NexTech has not finished initialising
	 */
	public static NexTechServices get() {
		NexTechServices current = services;
		if (current == null) {
			throw new IllegalStateException("NexTech API accessed before NexTech initialised");
		}
		return current;
	}

	/**
	 * Returns whether the services are available.
	 *
	 * @return {@code true} after NexTech initialised
	 */
	public static boolean isAvailable() {
		return services != null;
	}

	/**
	 * Installs the implementation. Called once by NexTech; addons must not call it.
	 *
	 * @param implementation the implementation
	 * @throws IllegalStateException if already installed
	 */
	public static synchronized void install(NexTechServices implementation) {
		Objects.requireNonNull(implementation, "implementation");
		if (services != null) {
			throw new IllegalStateException("NexTech API already installed");
		}
		services = implementation;
	}
}
