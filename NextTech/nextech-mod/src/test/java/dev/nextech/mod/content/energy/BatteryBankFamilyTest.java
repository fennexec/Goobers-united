package dev.nextech.mod.content.energy;

import dev.nextech.api.energy.EnergyUnits;
import dev.nextech.core.energy.StorageBankFamily;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The battery bank family (core) must describe the real battery (docs/BATTERY_BANKS.md §6.1, §12 A 4a).
 * {@code CAPACITY} and {@code RATE} are compile-time constants, so the block entity class is not loaded.
 */
class BatteryBankFamilyTest {
	@Test
	void familyMatchesTheBatteryConstants() {
		assertEquals(BatteryBlockEntity.CAPACITY, StorageBankFamily.BATTERY.maxCellCapacity());
		assertEquals(BatteryBlockEntity.RATE, StorageBankFamily.BATTERY.cellRate());
		assertEquals(512, BatteryBlockEntity.RATE);
		assertEquals(100_000, BatteryBlockEntity.CAPACITY);
		assertEquals(32_768, StorageBankFamily.BATTERY.bankMaxRate());
		assertTrue(StorageBankFamily.BATTERY.bankMaxRate() <= EnergyUnits.MAX_RATE);
		assertTrue(64 * BatteryBlockEntity.CAPACITY <= EnergyUnits.MAX_ENERGY);
	}
}
