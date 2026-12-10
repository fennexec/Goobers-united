package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.NetworkConfigResult;

import java.util.Optional;

/**
 * The M4 operations cable reconciliation uses: reads, and the existing connect/disconnect/enable
 * calls, unchanged. {@link EngineCableLinks} implements it over the network engine; tests wrap it
 * to inject failures.
 */
public interface CableLinkOps {
	/**
	 * @param device a device
	 * @return whether the engine knows it
	 */
	boolean registered(DeviceId device);

	/**
	 * @param ref an interface
	 * @return whether it exists and is wired
	 */
	boolean isWired(InterfaceRef ref);

	/**
	 * @param ref a wired interface
	 * @return the interface its cable goes to, if any
	 */
	Optional<InterfaceRef> linkOf(InterfaceRef ref);

	/**
	 * Returns the enabled flag of the cable on an interface.
	 *
	 * @param ref a wired interface that has a cable
	 * @return the flag
	 */
	boolean linkEnabled(InterfaceRef ref);

	/**
	 * @param a one end
	 * @param b the other end
	 * @return the engine's result
	 */
	NetworkConfigResult connect(InterfaceRef a, InterfaceRef b);

	/**
	 * @param ref either end
	 * @return the engine's result
	 */
	NetworkConfigResult disconnect(InterfaceRef ref);

	/**
	 * @param ref     either end
	 * @param enabled the flag
	 * @return the engine's result
	 */
	NetworkConfigResult setConnectionEnabled(InterfaceRef ref, boolean enabled);
}
