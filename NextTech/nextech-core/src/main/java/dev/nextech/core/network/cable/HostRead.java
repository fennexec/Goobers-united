package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;

import java.util.Objects;

/**
 * What is at a position as far as device hosts go.
 *
 * @param kind   the kind
 * @param device the bound device, for {@link Kind#BOUND} only
 */
public record HostRead(Kind kind, DeviceId device) {
	/** No device host here (known). */
	public static final HostRead NONE = new HostRead(Kind.NONE, null);
	/** A device host whose device is not bound (live) yet: pending, so unknown for topology. */
	public static final HostRead UNBOUND = new HostRead(Kind.UNBOUND, null);
	/** The position cannot be observed. */
	public static final HostRead UNKNOWN = new HostRead(Kind.UNKNOWN, null);

	/** The kinds. */
	public enum Kind {
		/** No host. */
		NONE,
		/** A host with a bound device. */
		BOUND,
		/** A host without a bound device. */
		UNBOUND,
		/** Not observable. */
		UNKNOWN
	}

	/** Checks that only BOUND carries a device. */
	public HostRead {
		Objects.requireNonNull(kind, "kind");
		if ((kind == Kind.BOUND) != (device != null)) {
			throw new IllegalArgumentException("a device exactly for BOUND");
		}
	}

	/**
	 * A host with a bound device.
	 *
	 * @param device the device
	 * @return the read
	 */
	public static HostRead bound(DeviceId device) {
		return new HostRead(Kind.BOUND, Objects.requireNonNull(device, "device"));
	}

	/** @return whether a host (bound or not) is known to be here */
	public boolean isHost() {
		return kind == Kind.BOUND || kind == Kind.UNBOUND;
	}
}
