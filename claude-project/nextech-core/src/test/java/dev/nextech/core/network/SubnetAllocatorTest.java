package dev.nextech.core.network;

import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Ipv4Subnet;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SubnetAllocatorTest {

	@Test
	void candidateOrderFollowsTheThreeRanges() {
		assertEquals("192.168.1.0/24", SubnetAllocator.candidate(0).toString());
		assertEquals("192.168.254.0/24", SubnetAllocator.candidate(253).toString());
		assertEquals("10.0.0.0/24", SubnetAllocator.candidate(254).toString());
		assertEquals("10.255.255.0/24", SubnetAllocator.candidate(254 + 65_535).toString());
		assertEquals("172.16.0.0/24", SubnetAllocator.candidate(254 + 65_536).toString());
		assertEquals("172.31.255.0/24", SubnetAllocator.candidate(SubnetAllocator.CANDIDATES - 1).toString());
		assertEquals(69_886, SubnetAllocator.CANDIDATES);
		assertThrows(IndexOutOfBoundsException.class, () -> SubnetAllocator.candidate(SubnetAllocator.CANDIDATES));
	}

	@Test
	void firstCandidateIndexMatchesBruteForce() {
		Random random = new Random(11);
		List<Ipv4Subnet> probes = new ArrayList<>(List.of(Ipv4Subnet.parse("192.168.0.0/16"), Ipv4Subnet.parse("192.168.0.0/24"),
				Ipv4Subnet.parse("192.168.255.0/24"), Ipv4Subnet.parse("10.0.0.0/16"), Ipv4Subnet.parse("10.200.3.128/25"),
				Ipv4Subnet.parse("172.31.255.252/30"), Ipv4Subnet.parse("8.8.8.0/24"), Ipv4Subnet.parse("172.15.0.0/16")));
		for (int i = 0; i < 300; i++) {
			int[] bases = {0xC0A80000, 0x0A000000, 0xAC100000};
			probes.add(Ipv4Subnet.of(new Ipv4Address(bases[random.nextInt(3)] + random.nextInt(1 << 20)), 16 + random.nextInt(15)));
		}
		for (Ipv4Subnet probe : probes) {
			int expected = -1;
			for (int i = 0; i < SubnetAllocator.CANDIDATES; i++) {
				if (SubnetAllocator.candidate(i).overlaps(probe)) {
					expected = i;
					break;
				}
			}
			assertEquals(expected, SubnetAllocator.firstCandidateIndex(probe), probe.toString());
		}
	}

	@Test
	void lookupAndOverlap() {
		SubnetAllocator<String> table = new SubnetAllocator<>();
		table.put(Ipv4Subnet.parse("10.0.0.0/16"), "a");
		table.put(Ipv4Subnet.parse("192.168.5.0/24"), "b");
		assertEquals("a", table.lookup(Ipv4Address.parse("10.0.200.1")));
		assertNull(table.lookup(Ipv4Address.parse("10.1.0.1")));
		assertTrue(table.overlaps(Ipv4Subnet.parse("10.0.3.0/24"), null));
		assertTrue(table.overlaps(Ipv4Subnet.parse("192.168.0.0/16"), null));
		assertFalse(table.overlaps(Ipv4Subnet.parse("10.0.3.0/24"), "a"));
		assertTrue(table.overlaps(Ipv4Subnet.parse("192.168.0.0/16"), "a"));
		assertFalse(table.overlaps(Ipv4Subnet.parse("10.1.0.0/24"), null));
		assertThrows(IllegalStateException.class, () -> table.put(Ipv4Subnet.parse("10.0.9.0/24"), "c"));
		assertThrows(IllegalStateException.class, () -> table.remove(Ipv4Subnet.parse("10.0.0.0/24")));
	}

	@Test
	void automaticAllocationSkipsStaticSubnetsAndReusesFreedOnes() {
		SubnetAllocator<String> table = new SubnetAllocator<>();
		table.put(Ipv4Subnet.parse("192.168.2.0/24"), "static");
		Ipv4Subnet first = table.nextAutomatic(null, null);
		assertEquals("192.168.1.0/24", first.toString());
		table.put(first, "r1");
		Ipv4Subnet second = table.nextAutomatic(null, null);
		assertEquals("192.168.3.0/24", second.toString());
		table.put(second, "r2");
		table.remove(first);
		assertEquals("192.168.1.0/24", table.nextAutomatic(null, null).toString());
		table.put(first, "r1");
		// A group's own current subnet counts as free for it.
		assertEquals("192.168.2.0/24", table.nextAutomatic("static", Ipv4Subnet.parse("192.168.2.0/24")).toString());
		assertEquals("192.168.4.0/24", table.nextAutomatic(null, null).toString());
	}

	/** Fills every candidate, exhausts, frees one and gets exactly that one back; checked against brute force. */
	@Test
	void exhaustionAndRandomChurnMatchBruteForce() {
		SubnetAllocator<Integer> table = new SubnetAllocator<>();
		table.put(Ipv4Subnet.parse("10.0.0.0/16"), -1);
		for (int i = 0; i < SubnetAllocator.CANDIDATES - 256; i++) {
			Ipv4Subnet s = table.nextAutomatic(null, null);
			table.put(s, i);
		}
		assertNull(table.nextAutomatic(null, null));
		assertEquals(SubnetAllocator.CANDIDATES - 255, table.size());
		Random random = new Random(5);
		List<Ipv4Subnet> held = new ArrayList<>(table.subnets());
		held.remove(Ipv4Subnet.parse("10.0.0.0/16"));
		for (int step = 0; step < 400; step++) {
			if (random.nextBoolean() && !held.isEmpty()) {
				table.remove(held.remove(random.nextInt(held.size())));
			}
			Ipv4Subnet expected = null;
			for (int i = 0; i < SubnetAllocator.CANDIDATES; i++) {
				if (!table.overlaps(SubnetAllocator.candidate(i), null)) {
					expected = SubnetAllocator.candidate(i);
					break;
				}
			}
			Ipv4Subnet got = table.nextAutomatic(null, null);
			assertEquals(expected, got);
			if (got != null && random.nextBoolean()) {
				table.put(got, step);
				held.add(got);
			}
		}
		assertEquals(-1, table.lookup(Ipv4Address.parse("10.0.200.1")));
	}
}
