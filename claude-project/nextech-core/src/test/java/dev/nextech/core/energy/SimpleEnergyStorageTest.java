package dev.nextech.core.energy;

import dev.nextech.api.energy.EnergyUnits;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SimpleEnergyStorageTest {
	@Test
	void ratesAndRoomLimitChargeAndDischarge() {
		SimpleEnergyStorage s = new SimpleEnergyStorage(100, 30, 20);
		assertEquals(30, s.chargeLimit());
		assertEquals(0, s.dischargeLimit(), "empty");
		s.restore(90, 0);
		assertEquals(10, s.chargeLimit(), "only the remaining room");
		assertEquals(20, s.dischargeLimit());
		s.restore(100, 0);
		assertEquals(0, s.chargeLimit(), "full");
		assertThrows(IllegalArgumentException.class, () -> s.charge(1));
	}

	@Test
	void chargeEfficiencyCarriesTheRemainder() {
		SimpleEnergyStorage s = new SimpleEnergyStorage(1_000_000, 100, 100, 900_000, EnergyUnits.PPM, StorageMode.BOTH);
		for (int i = 0; i < 10; i++) {
			s.charge(1); // 0.9 FE each
		}
		assertEquals(9, s.stored(), "ten 0.9 FE charges make 9 FE, not 0");
		s.charge(100);
		assertEquals(99, s.stored());
	}

	@Test
	void dischargeEfficiencyRoundsAgainstTheStorage() {
		SimpleEnergyStorage s = new SimpleEnergyStorage(1000, 100, 100, EnergyUnits.PPM, 800_000, StorageMode.BOTH);
		s.restore(100, 0);
		assertEquals(80, s.dischargeLimit(), "100 FE stored deliver at most 80 FE");
		s.discharge(1);
		assertEquals(98, s.stored(), "1 FE out costs ceil(1.25) = 2 FE");
		s.discharge(s.dischargeLimit());
		assertEquals(true, s.stored() >= 0);
	}

	@Test
	void chargeLimitNeverOverfillsWithEfficiency() {
		SimpleEnergyStorage s = new SimpleEnergyStorage(1000, 1000, 1000, 700_000, EnergyUnits.PPM, StorageMode.BOTH);
		s.restore(990, 0);
		long limit = s.chargeLimit();
		s.charge(limit);
		assertEquals(true, s.stored() <= 1000);
	}

	@Test
	void restoreClampsAndReportsTheDifference() {
		SimpleEnergyStorage s = new SimpleEnergyStorage(100, 10, 10);
		assertEquals(50, s.restore(150, 0), "50 FE did not fit and are reported");
		assertEquals(100, s.stored());
		assertEquals(0, s.restore(-5, 0));
		assertEquals(0, s.stored());
		s.restore(10, 2_000_000);
		assertEquals(0, s.chargeRemainder(), "invalid remainder dropped");
	}

	@Test
	void invalidConstructionIsRejected() {
		assertThrows(IllegalArgumentException.class, () -> new SimpleEnergyStorage(-1, 1, 1));
		assertThrows(IllegalArgumentException.class, () -> new SimpleEnergyStorage(1, EnergyUnits.MAX_RATE + 1, 1));
		assertThrows(IllegalArgumentException.class,
				() -> new SimpleEnergyStorage(1, 1, 1, 0, EnergyUnits.PPM, StorageMode.BOTH));
	}
}
