package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;

import java.util.Objects;
import java.util.Optional;

/**
 * Engine reads charged as G units. The cable algorithms read the engine only through this class.
 */
public final class MeteredLinks {
	private final CableLinkOps ops;
	private final WorkMeter meter;

	/**
	 * Creates the reader.
	 *
	 * @param ops   the operations
	 * @param meter the meter
	 */
	public MeteredLinks(CableLinkOps ops, WorkMeter meter) {
		this.ops = Objects.requireNonNull(ops, "ops");
		this.meter = Objects.requireNonNull(meter, "meter");
	}

	/**
	 * @param device a device
	 * @return whether it is registered (one G)
	 */
	public boolean registered(DeviceId device) {
		meter.charge(WorkMeter.Unit.G);
		return ops.registered(device);
	}

	/**
	 * @param ref an interface
	 * @return whether it is wired (one G)
	 */
	public boolean isWired(InterfaceRef ref) {
		meter.charge(WorkMeter.Unit.G);
		return ops.isWired(ref);
	}

	/**
	 * @param ref an interface
	 * @return its cable's other end (one G)
	 */
	public Optional<InterfaceRef> linkOf(InterfaceRef ref) {
		meter.charge(WorkMeter.Unit.G);
		return ops.linkOf(ref);
	}

	/**
	 * @param ref an interface with a cable
	 * @return the cable's enabled flag (one G)
	 */
	public boolean linkEnabled(InterfaceRef ref) {
		meter.charge(WorkMeter.Unit.G);
		return ops.linkEnabled(ref);
	}
}
