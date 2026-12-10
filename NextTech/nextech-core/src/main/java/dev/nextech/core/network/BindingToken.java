package dev.nextech.core.network;

import dev.nextech.api.capability.CapabilityContainer;

/**
 * One binding of a device's host (M5.2, docs/NETWORK_SYSTEM.md §17.8): a new object each time the
 * host is bound, none after it is unbound. Network identity checks compare tokens by identity, and read
 * the receiver and sender capabilities only through {@link #capabilities()}, never through an
 * overridable host method.
 */
public interface BindingToken {
	/**
	 * Returns the capabilities built for this binding. They never change.
	 *
	 * @return the capabilities
	 */
	CapabilityContainer capabilities();
}
