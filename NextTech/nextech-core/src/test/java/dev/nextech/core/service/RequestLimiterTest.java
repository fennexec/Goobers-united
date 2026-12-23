package dev.nextech.core.service;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequestLimiterTest {
	@Test
	void oneRequestPerDeviceEveryInterval() {
		RequestLimiter l = new RequestLimiter();
		UUID a = new UUID(1, 1);
		assertEquals(RequestLimiter.Decision.ACCEPT, l.admit(a, 100));
		assertEquals(RequestLimiter.Decision.TOO_SOON, l.admit(a, 100));
		assertEquals(RequestLimiter.Decision.TOO_SOON, l.admit(a, 100 + RequestLimiter.SOURCE_INTERVAL - 1));
		assertEquals(RequestLimiter.Decision.ACCEPT, l.admit(a, 100 + RequestLimiter.SOURCE_INTERVAL));
	}

	@Test
	void atMostEightAnswersPerTick() {
		RequestLimiter l = new RequestLimiter();
		for (int i = 0; i < RequestLimiter.REPLIES_PER_TICK; i++) {
			assertEquals(RequestLimiter.Decision.ACCEPT, l.admit(new UUID(2, i), 50));
		}
		UUID late = new UUID(2, 99);
		assertEquals(RequestLimiter.Decision.BUSY, l.admit(late, 50));
		assertEquals(RequestLimiter.Decision.ACCEPT, l.admit(late, 51), "a busy refusal does not count against the device");
	}

	@Test
	void aFloodOfDevicesNeverGrowsItsMemory() {
		RequestLimiter l = new RequestLimiter();
		int accepted = 0;
		for (long tick = 0; tick < 1000; tick++) {
			for (int i = 0; i < 50; i++) {
				if (l.admit(UUID.randomUUID(), tick) == RequestLimiter.Decision.ACCEPT) {
					accepted++;
				}
				assertTrue(l.tracked() <= RequestLimiter.MAX_TRACKED);
			}
		}
		assertEquals(1000 * RequestLimiter.REPLIES_PER_TICK, accepted);
	}

	@Test
	void oldSendersAreForgottenToMakeRoom() {
		RequestLimiter l = new RequestLimiter();
		for (int i = 0; i < RequestLimiter.MAX_TRACKED; i++) {
			assertEquals(RequestLimiter.Decision.ACCEPT, l.admit(new UUID(3, i), i / RequestLimiter.REPLIES_PER_TICK));
		}
		long now = RequestLimiter.MAX_TRACKED / RequestLimiter.REPLIES_PER_TICK + RequestLimiter.SOURCE_INTERVAL;
		assertEquals(RequestLimiter.Decision.ACCEPT, l.admit(new UUID(4, 0), now));
		assertTrue(l.tracked() < RequestLimiter.MAX_TRACKED);
		l.clear();
		assertEquals(0, l.tracked());
	}
}
