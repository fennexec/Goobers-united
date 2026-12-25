package dev.nextech.mod.content.energy;

import dev.nextech.api.device.DeviceId;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GeneratorStateTest {
	static final DeviceId G = new DeviceId(new UUID(5, 9));

	@Test
	void fuelSurvivesASaveAndReload() {
		DeviceStateSavedData store = DeviceStateSavedData.parse(new CompoundTag());
		store.put(G, GeneratorState.SPEC, new GeneratorState(123_456));
		assertEquals(123_456, DeviceStateSavedData.parse(store.write()).get(G, GeneratorState.SPEC).fuel());
	}

	@Test
	void theEnabledFlagSurvivesAndOlderDataIsEnabled() {
		DeviceStateSavedData store = DeviceStateSavedData.parse(new CompoundTag());
		store.put(G, GeneratorState.SPEC, new GeneratorState(5_000, false));
		GeneratorState back = DeviceStateSavedData.parse(store.write()).get(G, GeneratorState.SPEC);
		assertEquals(new GeneratorState(5_000, false), back);
		// data from before the flag: only fuel
		CompoundTag raw = new CompoundTag();
		net.minecraft.nbt.ListTag states = new net.minecraft.nbt.ListTag();
		CompoundTag entry = new CompoundTag();
		entry.putString("id", G.toString());
		entry.putString("type", GeneratorState.SPEC.deviceType().toString());
		entry.putInt("version", 1);
		CompoundTag data = new CompoundTag();
		data.putLong("fuel", 777);
		entry.put("data", data);
		states.add(entry);
		raw.put("states", states);
		assertEquals(new GeneratorState(777, true), DeviceStateSavedData.parse(raw).get(G, GeneratorState.SPEC));
	}

	@Test
	void aBigGeneratorsCellSurvivesASaveAndReload() {
		DeviceStateSavedData store = DeviceStateSavedData.parse(new CompoundTag());
		GeneratorState cell = new GeneratorState(9_000, true, true, java.util.Optional.of(new UUID(7, 7)));
		store.put(G, GeneratorState.SPEC, cell);
		assertEquals(cell, DeviceStateSavedData.parse(store.write()).get(G, GeneratorState.SPEC));
	}

	@Test
	void aNewOrPreFuelGeneratorIsEmpty() {
		// generators from 0.1.0-alpha.1 have no state: they start empty and need fuel
		assertEquals(0, DeviceStateSavedData.parse(new CompoundTag()).get(G, GeneratorState.SPEC).fuel());
	}

	@Test
	void fuelIsClampedToTheStore() {
		assertEquals(0, new GeneratorState(-5).fuel());
		assertEquals(GeneratorBlockEntity.MAX_FUEL, new GeneratorState(Long.MAX_VALUE).fuel());
	}

	@Test
	void coalIsWorthAThousandTicksOfFullOutput() {
		assertEquals(1000, 1600 * GeneratorBlockEntity.FE_PER_BURN_TICK / GeneratorBlockEntity.OUTPUT);
	}
}
