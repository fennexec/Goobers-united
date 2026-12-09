package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Ipv4Subnet;

import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The host addresses of one router subnet and who holds each one.
 *
 * <p>The router always holds the subnet's first host. Any other holder is a device that uses or
 * reserves the address (online or offline). Lookups and the lowest free address are O(1) and
 * O(hosts / 64) respectively.
 */
final class AddressPool {
	private final Ipv4Subnet subnet;
	private final int first;
	private final int hosts;
	private final BitSet used = new BitSet();
	private final Map<Integer, DeviceId> holders = new HashMap<>();

	AddressPool(Ipv4Subnet subnet, DeviceId router) {
		this.subnet = Objects.requireNonNull(subnet, "subnet");
		if (subnet.prefixLength() > 30) {
			throw new IllegalArgumentException("Router subnet needs a network and broadcast address: " + subnet);
		}
		this.first = subnet.firstHost().bits();
		this.hosts = (int) subnet.hostCount();
		claim(subnet.firstHost(), router);
	}

	Ipv4Subnet subnet() {
		return subnet;
	}

	/** Returns the router's own address: the subnet's first host. */
	Ipv4Address routerAddress() {
		return subnet.firstHost();
	}

	/** Returns the device holding an address, or {@code null} if it is free or not a host of this subnet. */
	DeviceId holder(Ipv4Address address) {
		return holders.get(address.bits());
	}

	/** Whether the address is a host of this subnet that nobody holds. */
	boolean isFree(Ipv4Address address) {
		return subnet.isHostAddress(address) && !used.get(index(address));
	}

	/** Returns the lowest free host, or {@code null} if the pool is full. */
	Ipv4Address lowestFree() {
		int index = used.nextClearBit(0);
		return index < hosts ? new Ipv4Address(first + index) : null;
	}

	void claim(Ipv4Address address, DeviceId device) {
		Objects.requireNonNull(device, "device");
		if (!isFree(address)) {
			throw new IllegalStateException(address + " is not free in " + subnet);
		}
		used.set(index(address));
		holders.put(address.bits(), device);
	}

	void release(Ipv4Address address, DeviceId device) {
		if (!device.equals(holders.get(address.bits()))) {
			throw new IllegalStateException(address + " is not held by " + device);
		}
		if (address.equals(routerAddress())) {
			throw new IllegalStateException("The router address cannot be released: " + address);
		}
		used.clear(index(address));
		holders.remove(address.bits());
	}

	/** Returns the number of held addresses, the router's included. */
	int usedCount() {
		return holders.size();
	}

	private int index(Ipv4Address address) {
		return address.bits() - first;
	}
}
