package dev.nextech.api.network;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Ipv4AddressTest {

	@Test
	void parsesAndPrintsDottedDecimal() {
		Ipv4Address a = Ipv4Address.parse("192.168.1.10");
		assertEquals(Ipv4Address.of(192, 168, 1, 10), a);
		assertEquals(0xC0A8010A, a.bits());
		assertEquals("192.168.1.10", a.toString());
		assertEquals(168, a.octet(1));
		assertEquals(0xC0A8010AL, a.unsigned());
		assertEquals("0.0.0.0", Ipv4Address.parse("0.0.0.0").toString());
		assertEquals("255.255.255.255", new Ipv4Address(-1).toString());
	}

	@Test
	void roundTripsRandomAddresses() {
		Random random = new Random(41);
		for (int i = 0; i < 10_000; i++) {
			Ipv4Address a = new Ipv4Address(random.nextInt());
			assertEquals(a, Ipv4Address.parse(a.toString()));
			assertEquals(a, Ipv4Address.of(a.octet(0), a.octet(1), a.octet(2), a.octet(3)));
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "1.2.3", "1.2.3.4.5", "256.1.1.1", "1.2.3.-4", "+1.2.3.4", "1..2.3", ".1.2.3",
			"1.2.3.4.", "01.2.3.4", "1.2.3.00", "1.2.3.4 ", " 1.2.3.4", "a.b.c.d", "1.2.3.4/24", "1000.1.1.1", "1,2,3,4",
			"1.2.3.0x1", "１.2.3.4"})
	void rejectsMalformedText(String text) {
		assertThrows(IllegalArgumentException.class, () -> Ipv4Address.parse(text));
	}

	@Test
	void rejectsNullAndBadOctets() {
		assertThrows(IllegalArgumentException.class, () -> Ipv4Address.parse(null));
		assertThrows(IllegalArgumentException.class, () -> Ipv4Address.of(1, 2, 3, 256));
		assertThrows(IllegalArgumentException.class, () -> Ipv4Address.of(-1, 2, 3, 4));
		assertThrows(IndexOutOfBoundsException.class, () -> Ipv4Address.of(1, 2, 3, 4).octet(4));
	}

	@Test
	void ordersUnsigned() {
		List<Ipv4Address> list = new ArrayList<>(List.of(Ipv4Address.parse("192.168.1.1"), Ipv4Address.parse("10.0.0.1"),
				Ipv4Address.parse("255.0.0.1"), Ipv4Address.parse("127.0.0.1"), Ipv4Address.parse("128.0.0.0")));
		Collections.sort(list);
		assertEquals("[10.0.0.1, 127.0.0.1, 128.0.0.0, 192.168.1.1, 255.0.0.1]", list.toString());
	}

	@Test
	void usableUnicastExcludesReservedRanges() {
		for (String ok : List.of("1.0.0.0", "10.0.0.1", "126.255.255.255", "128.0.0.0", "172.16.5.4", "192.168.1.1", "223.255.255.255")) {
			assertTrue(Ipv4Address.parse(ok).isUsableUnicast(), ok);
		}
		for (String bad : List.of("0.0.0.0", "0.1.2.3", "127.0.0.1", "127.255.255.255", "224.0.0.1", "239.1.1.1", "240.0.0.1",
				"255.255.255.255")) {
			assertFalse(Ipv4Address.parse(bad).isUsableUnicast(), bad);
		}
	}
}
