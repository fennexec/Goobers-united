package dev.nextech.core.network;

import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Ipv4Subnet;
import dev.nextech.api.network.NetworkLimits;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * The world-wide table of router subnets: no two overlap (docs/NETWORK_SYSTEM.md §4.3, Q-1).
 *
 * <p>Automatic subnets are the lowest free /24 in a fixed order: {@code 192.168.1.0/24} to
 * {@code 192.168.254.0/24}, then {@code 10.0.0.0/24} to {@code 10.255.255.0/24}, then
 * {@code 172.16.0.0/24} to {@code 172.31.255.0/24}. A cursor remembers below which candidate
 * nothing is free, so allocating thousands of subnets stays cheap.
 *
 * @param <V> what each subnet belongs to
 */
final class SubnetAllocator<V> {
	private static final int[] RANGE_BASE = {0xC0A80100, 0x0A000000, 0xAC100000};
	private static final int[] RANGE_COUNT = {254, 65536, 4096};
	/** Number of automatic /24 candidates in all three ranges. */
	static final int CANDIDATES = 254 + 65536 + 4096;

	private record Entry<V>(Ipv4Subnet subnet, V value) {
	}

	private final TreeMap<Integer, Entry<V>> byNetwork = new TreeMap<>(Integer::compareUnsigned);
	private int cursor;

	/**
	 * Returns automatic candidate number {@code index}.
	 *
	 * @param index 0 to {@link #CANDIDATES} − 1
	 * @return the /24 subnet
	 */
	static Ipv4Subnet candidate(int index) {
		Objects.checkIndex(index, CANDIDATES);
		int offset = index;
		for (int r = 0; r < RANGE_BASE.length; r++) {
			if (offset < RANGE_COUNT[r]) {
				return new Ipv4Subnet(new Ipv4Address(RANGE_BASE[r] + (offset << 8)), NetworkLimits.DEFAULT_ROUTER_PREFIX);
			}
			offset -= RANGE_COUNT[r];
		}
		throw new AssertionError(index);
	}

	/** Returns the lowest candidate index that overlaps the subnet, or −1 if none does. */
	static int firstCandidateIndex(Ipv4Subnet subnet) {
		int offset = 0;
		int aligned = subnet.network().bits() & 0xFFFFFF00;
		for (int r = 0; r < RANGE_BASE.length; r++) {
			int start = RANGE_BASE[r];
			int end = start + ((RANGE_COUNT[r] - 1) << 8);
			int low = Integer.compareUnsigned(aligned, start) > 0 ? aligned : start;
			if (Integer.compareUnsigned(low, end) <= 0 && Integer.compareUnsigned(low, subnet.broadcast().bits()) <= 0) {
				return offset + ((low - start) >>> 8);
			}
			offset += RANGE_COUNT[r];
		}
		return -1;
	}

	/** Returns the value whose subnet contains the address, or {@code null}. */
	V lookup(Ipv4Address address) {
		Map.Entry<Integer, Entry<V>> floor = byNetwork.floorEntry(address.bits());
		return floor != null && floor.getValue().subnet().contains(address) ? floor.getValue().value() : null;
	}

	/**
	 * Whether the subnet overlaps a subnet in the table that does not belong to {@code ignore}.
	 *
	 * @param subnet the subnet to check
	 * @param ignore a value whose subnet does not count, or {@code null}
	 * @return {@code true} if it overlaps
	 */
	boolean overlaps(Ipv4Subnet subnet, V ignore) {
		int network = subnet.network().bits();
		Map.Entry<Integer, Entry<V>> lower = byNetwork.lowerEntry(network);
		// Table subnets never overlap each other, so at most one lower entry can contain this subnet.
		if (lower != null && lower.getValue().value() != ignore && lower.getValue().subnet().contains(subnet.network())) {
			return true;
		}
		for (Entry<V> inside : byNetwork.subMap(network, true, subnet.broadcast().bits(), true).values()) {
			if (inside.value() != ignore) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Returns the lowest automatic candidate that overlaps nothing in the table, without adding it.
	 *
	 * @param ignore a value whose current subnet counts as free, or {@code null}
	 * @param ignoredSubnet that value's current subnet, or {@code null}
	 * @return the subnet, or {@code null} if all candidates are taken
	 */
	Ipv4Subnet nextAutomatic(V ignore, Ipv4Subnet ignoredSubnet) {
		int start = cursor;
		if (ignoredSubnet != null) {
			int first = firstCandidateIndex(ignoredSubnet);
			if (first >= 0) {
				start = Math.min(start, first);
			}
		}
		for (int i = start; i < CANDIDATES; i++) {
			Ipv4Subnet candidate = candidate(i);
			if (!overlaps(candidate, ignore)) {
				if (ignore == null || i >= cursor) {
					cursor = i;
				}
				return candidate;
			}
		}
		if (ignore == null) {
			cursor = CANDIDATES;
		}
		return null;
	}

	/** Adds a subnet. The caller has checked that it overlaps nothing. */
	void put(Ipv4Subnet subnet, V value) {
		if (overlaps(subnet, null)) {
			throw new IllegalStateException("Overlapping router subnet " + subnet);
		}
		byNetwork.put(subnet.network().bits(), new Entry<>(subnet, value));
	}

	/** Returns the search position (saved by a reconfiguration so a rollback can restore it). */
	int cursor() {
		return cursor;
	}

	/** Restores a search position returned by {@link #cursor()}. */
	void cursor(int saved) {
		cursor = saved;
	}

	/** Removes a subnet; its candidates become allocatable again. */
	void remove(Ipv4Subnet subnet) {
		Entry<V> removed = byNetwork.remove(subnet.network().bits());
		if (removed == null || !removed.subnet().equals(subnet)) {
			throw new IllegalStateException("Not in the table: " + subnet);
		}
		int first = firstCandidateIndex(subnet);
		if (first >= 0) {
			cursor = Math.min(cursor, first);
		}
	}

	int size() {
		return byNetwork.size();
	}

	/** Returns the subnets in address order (for verification). */
	List<Ipv4Subnet> subnets() {
		return byNetwork.values().stream().map(Entry::subnet).toList();
	}
}
