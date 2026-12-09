package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Ipv4Subnet;
import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AddressPoolTest {
	static final DeviceId ROUTER = new DeviceId(new UUID(1, 0));

	static DeviceId dev(int n) {
		return new DeviceId(new UUID(2, n));
	}

	@Test
	void routerHoldsFirstHostAndPoolHandsOutLowestFree() {
		AddressPool pool = new AddressPool(Ipv4Subnet.parse("192.168.1.0/24"), ROUTER);
		assertEquals(Ipv4Address.parse("192.168.1.1"), pool.routerAddress());
		assertEquals(ROUTER, pool.holder(pool.routerAddress()));
		assertEquals(Ipv4Address.parse("192.168.1.2"), pool.lowestFree());
		pool.claim(Ipv4Address.parse("192.168.1.2"), dev(1));
		pool.claim(Ipv4Address.parse("192.168.1.4"), dev(2));
		assertEquals(Ipv4Address.parse("192.168.1.3"), pool.lowestFree());
		pool.release(Ipv4Address.parse("192.168.1.2"), dev(1));
		assertEquals(Ipv4Address.parse("192.168.1.2"), pool.lowestFree());
		assertFalse(pool.isFree(Ipv4Address.parse("192.168.1.0")));
		assertFalse(pool.isFree(Ipv4Address.parse("192.168.1.255")));
		assertFalse(pool.isFree(Ipv4Address.parse("192.168.2.5")));
	}

	@Test
	void exhaustsSlash30AndSlash24() {
		AddressPool p30 = new AddressPool(Ipv4Subnet.parse("10.0.0.4/30"), ROUTER);
		p30.claim(p30.lowestFree(), dev(1));
		assertEquals(dev(1), p30.holder(Ipv4Address.parse("10.0.0.6")));
		assertNull(p30.lowestFree());
		AddressPool p24 = new AddressPool(Ipv4Subnet.parse("10.0.1.0/24"), ROUTER);
		for (int i = 0; i < 253; i++) {
			p24.claim(p24.lowestFree(), dev(i));
		}
		assertNull(p24.lowestFree());
		assertEquals(254, p24.usedCount());
	}

	@Test
	void slash16HasItsFullRange() {
		AddressPool pool = new AddressPool(Ipv4Subnet.parse("10.9.0.0/16"), ROUTER);
		assertTrue(pool.isFree(Ipv4Address.parse("10.9.255.254")));
		assertFalse(pool.isFree(Ipv4Address.parse("10.9.255.255")));
		pool.claim(Ipv4Address.parse("10.9.255.254"), dev(1));
		assertEquals(dev(1), pool.holder(Ipv4Address.parse("10.9.255.254")));
		assertEquals(Ipv4Address.parse("10.9.0.2"), pool.lowestFree());
	}

	@Test
	void refusesInvalidClaimsAndReleases() {
		AddressPool pool = new AddressPool(Ipv4Subnet.parse("10.0.0.0/24"), ROUTER);
		assertThrows(IllegalStateException.class, () -> pool.claim(Ipv4Address.parse("10.0.0.1"), dev(1)));
		assertThrows(IllegalStateException.class, () -> pool.claim(Ipv4Address.parse("10.0.0.0"), dev(1)));
		assertThrows(IllegalStateException.class, () -> pool.release(Ipv4Address.parse("10.0.0.1"), ROUTER));
		pool.claim(Ipv4Address.parse("10.0.0.9"), dev(1));
		assertThrows(IllegalStateException.class, () -> pool.release(Ipv4Address.parse("10.0.0.9"), dev(2)));
		assertThrows(IllegalArgumentException.class, () -> new AddressPool(Ipv4Subnet.parse("10.0.0.0/31"), ROUTER));
	}

	/** Lowest-free against a set-based reference model on a /20 (4 094 hosts). */
	@Test
	void matchesSetModel() {
		Ipv4Subnet subnet = Ipv4Subnet.parse("10.7.0.0/20");
		AddressPool pool = new AddressPool(subnet, ROUTER);
		TreeMap<Long, DeviceId> model = new TreeMap<>();
		model.put(subnet.firstHost().unsigned(), ROUTER);
		Random random = new Random(3);
		int next = 0;
		for (int step = 0; step < 50_000; step++) {
			if (random.nextInt(3) > 0 || model.size() < 2) {
				long expected = -1;
				for (long a = subnet.firstHost().unsigned(); a <= subnet.lastHost().unsigned(); a++) {
					if (!model.containsKey(a)) {
						expected = a;
						break;
					}
				}
				Ipv4Address got = pool.lowestFree();
				assertEquals(expected, got == null ? -1 : got.unsigned());
				if (got != null) {
					DeviceId d = dev(next++);
					pool.claim(got, d);
					model.put(got.unsigned(), d);
				}
			} else {
				Long key = model.ceilingKey(subnet.firstHost().unsigned() + 1 + random.nextInt(4_000));
				if (key != null) {
					pool.release(new Ipv4Address(key.intValue()), model.remove(key));
				}
			}
			assertEquals(model.size(), pool.usedCount());
		}
		assertTrue(pool.usedCount() > 100);
	}
}
