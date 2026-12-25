package dev.grimm.tides.domain;

import dev.grimm.tides.patron.TotemStage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The specified numbers, and the cooldown arithmetic that waits for its value. */
class DomainRulesTest {

	@Test
	void specifiedNumbers() {
		assertEquals(6000, DomainService.CHARGE_TICKS);
		assertEquals(64, DomainService.RADIUS);
	}

	@Test
	void domainsShortenCooldownsByATenth() {
		assertEquals(90, DomainService.reduced(100, DomainService.COOLDOWN_REDUCTION));
		assertEquals(90, DomainService.reduced(100, 0.1));
		assertEquals(0, DomainService.reduced(0, 0.1));
	}
}
