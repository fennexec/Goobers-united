package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;

import java.util.Objects;

/** Which devices one side of an {@link AccessRule} matches: any, one device, or the addresses in a subnet. */
public sealed interface AccessSelector {
	/** Matches every device. */
	AccessSelector ANY = new Any();

	/**
	 * Tests a device.
	 *
	 * @param device  the device
	 * @param address its address
	 * @return whether it matches
	 */
	boolean matches(DeviceId device, Ipv4Address address);

	/**
	 * Matches one device, whatever its address.
	 *
	 * @param device the device
	 * @return the selector
	 */
	static AccessSelector device(DeviceId device) {
		return new Device(device);
	}

	/**
	 * Matches devices whose address is in a subnet.
	 *
	 * @param subnet the subnet
	 * @return the selector
	 */
	static AccessSelector subnet(Ipv4Subnet subnet) {
		return new Subnet(subnet);
	}

	/** Matches every device. */
	record Any() implements AccessSelector {
		@Override
		public boolean matches(DeviceId device, Ipv4Address address) {
			return true;
		}
	}

	/**
	 * Matches one device.
	 *
	 * @param id the device
	 */
	record Device(DeviceId id) implements AccessSelector {
		/**
		 * Validates the selector.
		 *
		 * @throws NullPointerException if the id is null
		 */
		public Device {
			Objects.requireNonNull(id, "id");
		}

		@Override
		public boolean matches(DeviceId device, Ipv4Address address) {
			return id.equals(device);
		}
	}

	/**
	 * Matches addresses in a subnet.
	 *
	 * @param subnet the subnet
	 */
	record Subnet(Ipv4Subnet subnet) implements AccessSelector {
		/**
		 * Validates the selector.
		 *
		 * @throws NullPointerException if the subnet is null
		 */
		public Subnet {
			Objects.requireNonNull(subnet, "subnet");
		}

		@Override
		public boolean matches(DeviceId device, Ipv4Address address) {
			return subnet.contains(address);
		}
	}
}
