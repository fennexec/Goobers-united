package dev.nextech.mod.energy;

import dev.nextech.api.id.NamespacedId;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BreakerStateTest {
	private static final NamespacedId TYPE = NamespacedId.of("nextech", "circuit_breaker");

	@Test
	void roundTripsThroughTheDeviceStateStore() {
		DeviceStateSavedData store = DeviceStateSavedData.parse(new CompoundTag());
		dev.nextech.api.device.DeviceId id = new dev.nextech.api.device.DeviceId(java.util.UUID.randomUUID());
		var spec = BreakerState.spec(TYPE);
		assertEquals(BreakerState.CLOSED, store.get(id, spec), "missing state means closed");
		store.put(id, spec, BreakerState.overload(1234, 640));
		DeviceStateSavedData reloaded = DeviceStateSavedData.parse(store.write());
		assertEquals(BreakerState.overload(1234, 640), reloaded.get(id, spec));
		store.put(id, spec, BreakerState.manual(99));
		assertEquals(BreakerState.manual(99), DeviceStateSavedData.parse(store.write()).get(id, spec));
	}

	@Test
	void rejectsInconsistentValues() {
		assertTrue(decodes(BreakerState.CODEC.encodeStart(NbtOps.INSTANCE, BreakerState.CLOSED).getOrThrow()));
		CompoundTag closedWithReason = tag(false, "overload", -1, 0);
		CompoundTag trippedWithoutReason = tag(true, "none", 10, 0);
		CompoundTag negativeTime = tag(true, "manual", -5, 0);
		CompoundTag negativeLoad = tag(true, "overload", 10, -1);
		CompoundTag manualWithLoad = tag(true, "manual", 10, 7);
		CompoundTag unknownReason = tag(true, "lightning", 10, 0);
		for (CompoundTag bad : new CompoundTag[]{closedWithReason, trippedWithoutReason, negativeTime, negativeLoad, manualWithLoad, unknownReason}) {
			assertFalse(decodes(bad), "must reject " + bad);
		}
		assertTrue(decodes(tag(true, "overload", 10, 600)));
	}

	@Test
	void corruptStoredStateFallsBackToClosedAndIsKept() {
		dev.nextech.api.device.DeviceId id = new dev.nextech.api.device.DeviceId(java.util.UUID.randomUUID());
		CompoundTag entry = new CompoundTag();
		entry.putString("id", id.toString());
		entry.putString("type", TYPE.toString());
		entry.putInt("version", 1);
		entry.put("data", tag(true, "none", 10, 0));
		ListTag states = new ListTag();
		states.add(entry);
		CompoundTag raw = new CompoundTag();
		raw.putInt("schema_version", 1);
		raw.put("states", states);
		DeviceStateSavedData store = DeviceStateSavedData.parse(raw);
		assertEquals(BreakerState.CLOSED, store.get(id, BreakerState.spec(TYPE)));
		assertEquals(1, store.size(), "the undecodable entry is kept, not dropped");
	}

	@Test
	void automaticResetIsDeterministicAndOnlyForOverload() {
		BreakerState overload = BreakerState.overload(1000, 600);
		assertFalse(overload.autoResetDue(1099, 100));
		assertTrue(overload.autoResetDue(1100, 100));
		assertTrue(overload.autoResetDue(5000, 100));
		assertFalse(overload.autoResetDue(5000, 0), "0 disables automatic reset");
		assertFalse(BreakerState.manual(1000).autoResetDue(5000, 100), "manual trips never reset automatically");
		assertFalse(BreakerState.CLOSED.autoResetDue(5000, 100));
	}

	private static boolean decodes(Tag tag) {
		return BreakerState.CODEC.parse(NbtOps.INSTANCE, tag).result().isPresent();
	}

	private static CompoundTag tag(boolean tripped, String reason, long at, long load) {
		CompoundTag t = new CompoundTag();
		t.putBoolean("tripped", tripped);
		t.putString("reason", reason);
		t.putLong("tripped_at", at);
		t.putLong("load", load);
		return t;
	}
}
