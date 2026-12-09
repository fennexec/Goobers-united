package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;

import java.util.Objects;

/**
 * One interface of one device: the device's id and the interface's index in the order the device
 * declared its interfaces.
 *
 * @param device the device id
 * @param index  the interface index, 0 to {@link NetworkLimits#MAX_INTERFACES} − 1
 */
public record InterfaceRef(DeviceId device, int index) implements Comparable<InterfaceRef> {

	/**
	 * Validates the reference.
	 *
	 * @throws NullPointerException     if {@code device} is null
	 * @throws IllegalArgumentException if the index is out of range
	 */
	public InterfaceRef {
		Objects.requireNonNull(device, "device");
		if (index < 0 || index >= NetworkLimits.MAX_INTERFACES) {
			throw new IllegalArgumentException("Interface index out of range: " + index);
		}
	}

	@Override
	public int compareTo(InterfaceRef other) {
		int c = device.compareTo(other.device);
		return c != 0 ? c : Integer.compare(index, other.index);
	}

	@Override
	public String toString() {
		return device + "/" + index;
	}
}
