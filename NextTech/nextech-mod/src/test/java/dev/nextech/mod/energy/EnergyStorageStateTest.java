package dev.nextech.mod.energy;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import dev.nextech.mod.device.state.DeviceStateSpec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EnergyStorageStateTest {
	static final NamespacedId TYPE = NamespacedId.of("test", "battery");
	static final DeviceStateSpec<EnergyStorageState> SPEC = EnergyStorageState.spec(TYPE);
	static final DeviceId ID = new DeviceId(new UUID(7, 7));

	@Test
	void storageSurvivesTheDeviceStateStore() {
		SimpleEnergyStorage battery = new SimpleEnergyStorage(10_000, 100, 100, 900_000, 1_000_000, StorageMode.BOTH);
		battery.charge(55); // 49.5 FE: 49 stored + 500000 micro-FE remainder
		DeviceStateSavedData store = DeviceStateSavedData.parse(new CompoundTag());
		store.put(ID, SPEC, EnergyStorageState.of(battery));
		CompoundTag saved = store.write();

		DeviceStateSavedData loaded = DeviceStateSavedData.parse(saved);
		SimpleEnergyStorage restored = new SimpleEnergyStorage(10_000, 100, 100, 900_000, 1_000_000, StorageMode.BOTH);
		loaded.get(ID, SPEC).applyTo(restored, "test");
		assertEquals(battery.stored(), restored.stored());
		assertEquals(battery.chargeRemainder(), restored.chargeRemainder());
	}

	@Test
	void theModeSurvivesAndOlderDataIsNormal() {
		SimpleEnergyStorage battery = new SimpleEnergyStorage(10_000, 100, 100, 1_000_000, 1_000_000, StorageMode.BOTH);
		battery.restore(4_000, 0);
		battery.setMode(StorageMode.INPUT_ONLY);
		EnergyStorageState state = EnergyStorageState.of(battery);
		net.minecraft.nbt.Tag tag = EnergyStorageState.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, state).getOrThrow();
		EnergyStorageState back = EnergyStorageState.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, tag).getOrThrow();
		assertEquals(state, back);
		SimpleEnergyStorage fresh = new SimpleEnergyStorage(10_000, 100, 100, 1_000_000, 1_000_000, StorageMode.BOTH);
		back.applyTo(fresh, "test");
		assertEquals(StorageMode.INPUT_ONLY, fresh.mode());
		assertEquals(0, fresh.dischargeLimit(), "charge only: it gives nothing");
		// data from before modes: stored and remainder only
		net.minecraft.nbt.CompoundTag old = new net.minecraft.nbt.CompoundTag();
		old.putLong("stored", 123);
		assertEquals(StorageMode.BOTH, EnergyStorageState.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, old).getOrThrow().mode());
	}

	@Test
	void invalidStateFailsToDecodeAndIsNotTrusted() {
		CompoundTag bad = new CompoundTag();
		bad.putLong("stored", -50);
		assertTrue(EnergyStorageState.CODEC.parse(NbtOps.INSTANCE, bad).isError());
		CompoundTag badRemainder = new CompoundTag();
		badRemainder.putLong("stored", 5);
		badRemainder.putLong("remainder", 1_000_000);
		assertTrue(EnergyStorageState.CODEC.parse(NbtOps.INSTANCE, badRemainder).isError());
		Tag ok = EnergyStorageState.CODEC.encodeStart(NbtOps.INSTANCE, new EnergyStorageState(5, 3)).getOrThrow();
		assertEquals(new EnergyStorageState(5, 3), EnergyStorageState.CODEC.parse(NbtOps.INSTANCE, ok).getOrThrow());
	}

	@Test
	void excessEnergyIsReportedWhenCapacityShrank() {
		SimpleEnergyStorage small = new SimpleEnergyStorage(100, 10, 10);
		assertEquals(400, new EnergyStorageState(500, 0).applyTo(small, "test"));
		assertEquals(100, small.stored());
	}
}
