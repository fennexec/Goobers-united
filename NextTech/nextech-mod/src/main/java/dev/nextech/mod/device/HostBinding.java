package dev.nextech.mod.device;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.core.network.BindingToken;

import java.util.Objects;

/**
 * One binding of a {@link DeviceHostBlockEntity} (M5.2): created by each {@code bind}, dropped by
 * {@code unbind}. The network compares bindings by identity and reads the receiver and sender
 * capabilities from here, never through the host's overridable {@code capabilities()}.
 */
public final class HostBinding implements BindingToken {
	private final CapabilityContainer capabilities;
	private final long serial;

	HostBinding(CapabilityContainer capabilities, long serial) {
		this.capabilities = Objects.requireNonNull(capabilities, "capabilities");
		this.serial = serial;
	}

	@Override
	public CapabilityContainer capabilities() {
		return capabilities;
	}

	/**
	 * Returns the binding's serial number (increases with every binding on this server; diagnostics).
	 *
	 * @return the serial
	 */
	public long serial() {
		return serial;
	}

	@Override
	public String toString() {
		return "HostBinding#" + serial;
	}
}
