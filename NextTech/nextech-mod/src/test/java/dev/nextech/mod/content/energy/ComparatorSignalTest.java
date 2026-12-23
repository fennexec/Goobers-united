package dev.nextech.mod.content.energy;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ComparatorSignalTest {
	@Test
	void zeroOnlyWhenEmptyFifteenOnlyWhenFull() {
		assertEquals(0, EnergyDeviceBlock.comparatorSignal(0, 100_000));
		assertEquals(1, EnergyDeviceBlock.comparatorSignal(1, 100_000), "any charge reads at least 1");
		assertEquals(8, EnergyDeviceBlock.comparatorSignal(50_000, 100_000));
		assertEquals(14, EnergyDeviceBlock.comparatorSignal(99_999, 100_000), "not full: at most 14");
		assertEquals(15, EnergyDeviceBlock.comparatorSignal(100_000, 100_000));
		assertEquals(0, EnergyDeviceBlock.comparatorSignal(5, 0), "no capacity");
		int last = 0;
		for (long fe = 0; fe <= 100_000; fe += 997) {
			int s = EnergyDeviceBlock.comparatorSignal(fe, 100_000);
			assertEquals(true, s >= last && s <= 14 || fe == 100_000, "monotonic at " + fe);
			last = s;
		}
	}
}
