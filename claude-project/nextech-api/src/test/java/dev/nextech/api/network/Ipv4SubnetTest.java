package dev.nextech.api.network;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Ipv4SubnetTest {

	@Test
	void slash24Maths() {
		Ipv4Subnet s = Ipv4Subnet.parse("192.168.1.0/24");
		assertEquals("192.168.1.0", s.network().toString());
		assertEquals("255.255.255.0", s.netmask().toString());
		assertEquals("192.168.1.255", s.broadcast().toString());
		assertEquals("192.168.1.1", s.firstHost().toString());
		assertEquals("192.168.1.254", s.lastHost().toString());
		assertEquals(256, s.size());
		assertEquals(254, s.hostCount());
		assertEquals("192.168.1.0/24", s.toString());
		assertTrue(s.isHostAddress(Ipv4Address.parse("192.168.1.77")));
		assertFalse(s.isHostAddress(s.network()));
		assertFalse(s.isHostAddress(s.broadcast()));
		assertFalse(s.isHostAddress(Ipv4Address.parse("192.168.2.1")));
	}

	@Test
	void routerPrefixRangeMaths() {
		assertEquals(65_534, Ipv4Subnet.parse("10.1.0.0/16").hostCount());
		assertEquals("10.1.255.255", Ipv4Subnet.parse("10.1.0.0/16").broadcast().toString());
		Ipv4Subnet s30 = Ipv4Subnet.parse("10.0.0.4/30");
		assertEquals(2, s30.hostCount());
		assertEquals("10.0.0.5", s30.firstHost().toString());
		assertEquals("10.0.0.6", s30.lastHost().toString());
		assertEquals("10.0.0.7", s30.broadcast().toString());
		Ipv4Subnet s31 = Ipv4Subnet.parse("10.0.0.4/31");
		assertEquals(2, s31.hostCount());
		assertTrue(s31.isHostAddress(s31.network()));
		Ipv4Subnet s32 = Ipv4Subnet.parse("10.0.0.4/32");
		assertEquals(1, s32.hostCount());
		assertEquals(s32.network(), s32.firstHost());
		assertEquals(s32.network(), s32.lastHost());
		Ipv4Subnet all = Ipv4Subnet.parse("0.0.0.0/0");
		assertEquals(1L << 32, all.size());
		assertEquals("255.255.255.255", all.broadcast().toString());
	}

	/** Every prefix length against an independent long-arithmetic reference. */
	@Test
	void matchesLongArithmeticReference() {
		Random random = new Random(7);
		for (int i = 0; i < 20_000; i++) {
			int prefix = random.nextInt(33);
			long addr = random.nextLong() & 0xFFFFFFFFL;
			long size = 1L << (32 - prefix);
			long network = addr / size * size;
			long broadcast = network + size - 1;
			Ipv4Subnet s = Ipv4Subnet.of(new Ipv4Address((int) addr), prefix);
			assertEquals(network, s.network().unsigned());
			assertEquals(broadcast, s.broadcast().unsigned());
			assertEquals(size, s.size());
			assertEquals(prefix >= 31 ? size : size - 2, s.hostCount());
			assertEquals(prefix >= 31 ? network : network + 1, s.firstHost().unsigned());
			assertEquals(prefix >= 31 ? broadcast : broadcast - 1, s.lastHost().unsigned());
			long probe = random.nextBoolean() ? network + (random.nextLong() & 0xFFFFFFFFL) % size : random.nextLong() & 0xFFFFFFFFL;
			assertEquals(probe >= network && probe <= broadcast, s.contains(new Ipv4Address((int) probe)), s + " contains " + probe);
			assertEquals(s, Ipv4Subnet.parse(s.toString()));
		}
	}

	@Test
	void overlapAndContainment() {
		Ipv4Subnet big = Ipv4Subnet.parse("10.0.0.0/16");
		Ipv4Subnet small = Ipv4Subnet.parse("10.0.5.0/24");
		Ipv4Subnet other = Ipv4Subnet.parse("10.1.0.0/24");
		assertTrue(big.contains(small));
		assertFalse(small.contains(big));
		assertTrue(big.overlaps(small));
		assertTrue(small.overlaps(big));
		assertFalse(big.overlaps(other));
		assertTrue(small.overlaps(small));
	}

	@Test
	void hostAddressExcludesReservedRanges() {
		Ipv4Subnet loopback = Ipv4Subnet.parse("127.0.0.0/24");
		assertFalse(loopback.isHostAddress(Ipv4Address.parse("127.0.0.1")));
	}

	@ParameterizedTest
	@ValueSource(strings = {"192.168.1.5/24", "192.168.1.0", "192.168.1.0/", "192.168.1.0/33", "192.168.1.0/-1",
			"192.168.1.0/024", "192.168.1.0/2 4", "192.168.1.0/24/24", "192.168.1/24", "x/24", "192.168.1.0/+8"})
	void rejectsMalformedOrUnnormalisedText(String text) {
		assertThrows(IllegalArgumentException.class, () -> Ipv4Subnet.parse(text));
	}

	@Test
	void constructorValidates() {
		assertThrows(IllegalArgumentException.class, () -> new Ipv4Subnet(Ipv4Address.parse("10.0.0.1"), 24));
		assertThrows(IllegalArgumentException.class, () -> new Ipv4Subnet(Ipv4Address.parse("10.0.0.0"), 33));
		assertThrows(NullPointerException.class, () -> new Ipv4Subnet(null, 24));
		assertThrows(IllegalArgumentException.class, () -> Ipv4Subnet.of(Ipv4Address.parse("10.0.0.1"), -1));
		assertThrows(IllegalArgumentException.class, () -> Ipv4Subnet.parse(null));
		assertEquals(Ipv4Subnet.parse("10.0.0.0/8"), Ipv4Subnet.of(Ipv4Address.parse("10.9.8.7"), 8));
	}

	@Test
	void lanGroupRefValidates() {
		var id = new dev.nextech.api.device.DeviceId(new java.util.UUID(0, 1));
		assertThrows(IllegalArgumentException.class, () -> new LanGroupRef(id, -1));
		assertThrows(IllegalArgumentException.class, () -> new LanGroupRef(id, NetworkLimits.MAX_LAN_GROUPS));
		assertEquals("00000000-0000-0000-0000-000000000001#3", new LanGroupRef(id, 3).toString());
	}
}
