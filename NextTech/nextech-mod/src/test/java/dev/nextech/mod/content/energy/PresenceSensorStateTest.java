package dev.nextech.mod.content.energy;

import dev.nextech.api.device.DeviceId;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PresenceSensorStateTest {
	@Test
	void theRadiusRoundTripsWithinItsBoundsAndDefaults() {
		DeviceStateSavedData store = DeviceStateSavedData.parse(new CompoundTag());
		DeviceId id = new DeviceId(UUID.randomUUID());
		assertEquals(8, store.get(id, PresenceSensorState.SPEC).radius(), "a new sensor: 8 blocks");
		store.put(id, PresenceSensorState.SPEC, new PresenceSensorState(20));
		assertEquals(20, DeviceStateSavedData.parse(store.write()).get(id, PresenceSensorState.SPEC).radius());
		assertTrue(PresenceSensorState.valid(1) && PresenceSensorState.valid(32));
		assertFalse(PresenceSensorState.valid(0) || PresenceSensorState.valid(33) || PresenceSensorState.valid(-5));
		CompoundTag bad = new CompoundTag();
		bad.putInt("radius", 500);
		assertTrue(PresenceSensorState.CODEC.parse(NbtOps.INSTANCE, bad).result().isEmpty(), "out of bounds: does not decode (the default applies)");
		CompoundTag tag = (CompoundTag) PresenceSensorState.CODEC.encodeStart(NbtOps.INSTANCE, new PresenceSensorState(5)).getOrThrow();
		assertEquals(1, tag.keySet().size(), "only the radius is stored: no players, counts or history");
	}
}
