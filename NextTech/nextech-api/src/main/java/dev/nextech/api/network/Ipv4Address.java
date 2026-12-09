package dev.nextech.api.network;

/**
 * An IPv4 address in NexTech's simulated device network.
 *
 * <p>The 32 address bits are held in an {@code int}. Ordering and arithmetic treat them as
 * <b>unsigned</b>, so {@code 10.0.0.1} sorts before {@code 192.168.1.1}. An address is a value
 * that can change over a device's life. The permanent identity of a device is always its
 * {@link dev.nextech.api.device.DeviceId}, never its address.
 *
 * @param bits the address bits, most significant octet first
 */
public record Ipv4Address(int bits) implements Comparable<Ipv4Address> {

	/**
	 * Creates an address from its four octets.
	 *
	 * @param a first octet, 0–255
	 * @param b second octet, 0–255
	 * @param c third octet, 0–255
	 * @param d fourth octet, 0–255
	 * @return the address
	 * @throws IllegalArgumentException if an octet is outside 0–255
	 */
	public static Ipv4Address of(int a, int b, int c, int d) {
		return new Ipv4Address(checkOctet(a) << 24 | checkOctet(b) << 16 | checkOctet(c) << 8 | checkOctet(d));
	}

	private static int checkOctet(int value) {
		if (value < 0 || value > 255) {
			throw new IllegalArgumentException("IPv4 octet out of range: " + value);
		}
		return value;
	}

	/**
	 * Parses dotted-decimal notation, for example {@code "192.168.1.10"}.
	 *
	 * <p>Strict: exactly four decimal octets 0–255 separated by dots, no signs, no spaces, and no
	 * leading zeros (so {@code "010"}, which some systems read as octal, is rejected).
	 *
	 * @param text the text
	 * @return the address
	 * @throws IllegalArgumentException if the text is not a valid address
	 */
	public static Ipv4Address parse(String text) {
		if (text == null || text.isEmpty() || text.length() > 15) {
			throw new IllegalArgumentException("Not an IPv4 address: " + text);
		}
		int bits = 0;
		int octets = 0;
		int value = -1;
		int digits = 0;
		for (int i = 0; i <= text.length(); i++) {
			char c = i < text.length() ? text.charAt(i) : '.';
			if (c >= '0' && c <= '9') {
				if (digits == 1 && value == 0) {
					throw new IllegalArgumentException("Leading zero in IPv4 address: " + text);
				}
				value = (value < 0 ? 0 : value * 10) + (c - '0');
				digits++;
				if (digits > 3 || value > 255) {
					throw new IllegalArgumentException("IPv4 octet out of range: " + text);
				}
			} else if (c == '.' && digits > 0) {
				bits = bits << 8 | value;
				octets++;
				value = -1;
				digits = 0;
			} else {
				throw new IllegalArgumentException("Not an IPv4 address: " + text);
			}
		}
		if (octets != 4) {
			throw new IllegalArgumentException("Not an IPv4 address: " + text);
		}
		return new Ipv4Address(bits);
	}

	/**
	 * Returns one octet.
	 *
	 * @param index 0 for the first (most significant) octet, up to 3
	 * @return the octet value, 0–255
	 * @throws IndexOutOfBoundsException if the index is not 0–3
	 */
	public int octet(int index) {
		if (index < 0 || index > 3) {
			throw new IndexOutOfBoundsException("octet index " + index);
		}
		return bits >>> (24 - 8 * index) & 0xFF;
	}

	/**
	 * Returns the address as an unsigned value.
	 *
	 * @return the address bits as a number from 0 to 2<sup>32</sup> − 1
	 */
	public long unsigned() {
		return Integer.toUnsignedLong(bits);
	}

	/**
	 * Whether this address may be given to a device at all, whatever its subnet: it is not in
	 * {@code 0.0.0.0/8} ("this network"), {@code 127.0.0.0/8} (loopback), {@code 224.0.0.0/4}
	 * (multicast) or {@code 240.0.0.0/4} (reserved, including the limited broadcast
	 * {@code 255.255.255.255}).
	 *
	 * @return {@code true} if usable as a device or router address
	 */
	public boolean isUsableUnicast() {
		int first = bits >>> 24;
		return first != 0 && first != 127 && first < 224;
	}

	@Override
	public int compareTo(Ipv4Address other) {
		return Integer.compareUnsigned(bits, other.bits);
	}

	/**
	 * Returns dotted-decimal notation.
	 *
	 * @return for example {@code "192.168.1.10"}
	 */
	@Override
	public String toString() {
		return (bits >>> 24) + "." + (bits >>> 16 & 0xFF) + "." + (bits >>> 8 & 0xFF) + "." + (bits & 0xFF);
	}
}
