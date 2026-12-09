package dev.nextech.api.network;

import java.util.Objects;

/**
 * An IPv4 subnet in CIDR form, for example {@code 192.168.1.0/24}.
 *
 * <p>Always normalised: the host bits of {@link #network()} are zero. Use {@link #of} to build
 * one from any address inside it.
 *
 * <p>Host addresses follow the usual rules: for prefixes up to /30 the network and broadcast
 * addresses are not hosts. A /31 has two hosts and no broadcast (point-to-point, RFC 3021), and a
 * /32 is a single host. NexTech routers use /16 to /30 ({@link NetworkLimits}).
 *
 * @param network      the network address (host bits zero)
 * @param prefixLength the prefix length, 0–32
 */
public record Ipv4Subnet(Ipv4Address network, int prefixLength) {

	/**
	 * Validates the subnet.
	 *
	 * @throws NullPointerException     if {@code network} is null
	 * @throws IllegalArgumentException if the prefix length is outside 0–32 or host bits are set
	 */
	public Ipv4Subnet {
		Objects.requireNonNull(network, "network");
		if (prefixLength < 0 || prefixLength > 32) {
			throw new IllegalArgumentException("Prefix length out of range: " + prefixLength);
		}
		if ((network.bits() & ~mask(prefixLength)) != 0) {
			throw new IllegalArgumentException("Host bits set in network address " + network + "/" + prefixLength);
		}
	}

	/**
	 * Creates the subnet of the given length that contains an address (host bits are cleared).
	 *
	 * @param address      any address in the subnet
	 * @param prefixLength the prefix length, 0–32
	 * @return the subnet
	 * @throws IllegalArgumentException if the prefix length is outside 0–32
	 */
	public static Ipv4Subnet of(Ipv4Address address, int prefixLength) {
		if (prefixLength < 0 || prefixLength > 32) {
			throw new IllegalArgumentException("Prefix length out of range: " + prefixLength);
		}
		return new Ipv4Subnet(new Ipv4Address(address.bits() & mask(prefixLength)), prefixLength);
	}

	/**
	 * Parses CIDR notation, for example {@code "192.168.1.0/24"}.
	 *
	 * <p>The address must already be the network address: {@code "192.168.1.5/24"} is rejected, so
	 * a typing mistake never silently becomes a different subnet.
	 *
	 * @param text the text
	 * @return the subnet
	 * @throws IllegalArgumentException if the text is not a valid, normalised subnet
	 */
	public static Ipv4Subnet parse(String text) {
		if (text == null) {
			throw new IllegalArgumentException("Not an IPv4 subnet: null");
		}
		int slash = text.indexOf('/');
		if (slash < 0 || slash != text.lastIndexOf('/')) {
			throw new IllegalArgumentException("Not an IPv4 subnet: " + text);
		}
		String length = text.substring(slash + 1);
		if (length.isEmpty() || length.length() > 2 || !length.chars().allMatch(c -> c >= '0' && c <= '9')
				|| (length.length() == 2 && length.charAt(0) == '0')) {
			throw new IllegalArgumentException("Invalid prefix length in " + text);
		}
		return new Ipv4Subnet(Ipv4Address.parse(text.substring(0, slash)), Integer.parseInt(length));
	}

	/**
	 * Returns the netmask bits for a prefix length.
	 *
	 * @param prefixLength 0–32
	 * @return the mask, for example {@code 0xFFFFFF00} for 24
	 */
	public static int mask(int prefixLength) {
		return prefixLength == 0 ? 0 : -1 << (32 - prefixLength);
	}

	/**
	 * Returns the netmask as an address.
	 *
	 * @return for example {@code 255.255.255.0} for a /24
	 */
	public Ipv4Address netmask() {
		return new Ipv4Address(mask(prefixLength));
	}

	/**
	 * Returns the number of addresses in the subnet, including network and broadcast.
	 *
	 * @return 2<sup>32 − prefixLength</sup>
	 */
	public long size() {
		return 1L << (32 - prefixLength);
	}

	/**
	 * Returns the broadcast address (the highest address in the subnet).
	 *
	 * @return the broadcast address
	 */
	public Ipv4Address broadcast() {
		return new Ipv4Address(network.bits() | ~mask(prefixLength));
	}

	/**
	 * Returns the number of usable host addresses.
	 *
	 * @return size − 2 for prefixes up to /30, 2 for a /31, 1 for a /32
	 */
	public long hostCount() {
		return prefixLength >= 31 ? size() : size() - 2;
	}

	/**
	 * Returns the lowest host address.
	 *
	 * @return network + 1 for prefixes up to /30, otherwise the network address itself
	 */
	public Ipv4Address firstHost() {
		return prefixLength >= 31 ? network : new Ipv4Address(network.bits() + 1);
	}

	/**
	 * Returns the highest host address.
	 *
	 * @return broadcast − 1 for prefixes up to /30, otherwise the broadcast address itself
	 */
	public Ipv4Address lastHost() {
		return prefixLength >= 31 ? broadcast() : new Ipv4Address(broadcast().bits() - 1);
	}

	/**
	 * Whether an address is inside the subnet (network and broadcast included).
	 *
	 * @param address the address
	 * @return {@code true} if inside
	 */
	public boolean contains(Ipv4Address address) {
		return (address.bits() & mask(prefixLength)) == network.bits();
	}

	/**
	 * Whether another subnet lies completely inside this one.
	 *
	 * @param other the other subnet
	 * @return {@code true} if every address of {@code other} is inside this subnet
	 */
	public boolean contains(Ipv4Subnet other) {
		return other.prefixLength >= prefixLength && contains(other.network);
	}

	/**
	 * Whether two subnets share at least one address. Two CIDR subnets either do not overlap or
	 * one contains the other.
	 *
	 * @param other the other subnet
	 * @return {@code true} if they overlap
	 */
	public boolean overlaps(Ipv4Subnet other) {
		return contains(other) || other.contains(this);
	}

	/**
	 * Whether an address can be given to a host in this subnet: inside it, usable unicast
	 * ({@link Ipv4Address#isUsableUnicast()}), and not the network or broadcast address (for
	 * prefixes up to /30).
	 *
	 * @param address the address
	 * @return {@code true} if it is a valid host address of this subnet
	 */
	public boolean isHostAddress(Ipv4Address address) {
		if (!contains(address) || !address.isUsableUnicast()) {
			return false;
		}
		return prefixLength >= 31 || (!address.equals(network) && !address.equals(broadcast()));
	}

	/**
	 * Returns CIDR notation.
	 *
	 * @return for example {@code "192.168.1.0/24"}
	 */
	@Override
	public String toString() {
		return network + "/" + prefixLength;
	}
}
