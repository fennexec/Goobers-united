package dev.nextech.mod.device.persist;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.device.OrphanReason;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.core.device.DeviceRegistry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeviceRegistrySavedDataTest {
	static final NamespacedId TYPE = NamespacedId.of("nextech", "diagnostic_device");
	static final NamespacedId OVERWORLD = NamespacedId.of("minecraft", "overworld");

	static DeviceRecord record(long n, int x, DeviceStatus status, OrphanReason reason) {
		return new DeviceRecord(new DeviceId(new UUID(5, n)), TYPE, new DeviceLocation(OVERWORLD, x, 64, 0),
				n % 2 == 0 ? new UUID(6, n) : null, status, reason, 100 + n, 200 + n);
	}

	static DeviceRegistry registry() {
		return new DeviceRegistry(UUID::randomUUID, () -> 0, e -> { });
	}

	@Test
	void recordNbtRoundTripPreservesUnknownKeys() {
		DeviceRecord r = record(2, 7, DeviceStatus.ORPHANED, OrphanReason.HOST_LOST);
		CompoundTag extra = new CompoundTag();
		extra.putString("future_field", "keep");
		CompoundTag tag = DeviceRecordNbt.encode(r, extra);
		DeviceRecordNbt.Decoded decoded = DeviceRecordNbt.decode(tag);
		assertEquals(r, decoded.record());
		assertEquals("keep", decoded.extra().getStringOr("future_field", ""));
	}

	@Test
	void invalidEntriesAreRejectedWithReason() {
		CompoundTag good = DeviceRecordNbt.encode(record(1, 0, DeviceStatus.DORMANT, null), null);
		for (String key : new String[] {"id", "type", "dim", "x", "status", "created"}) {
			CompoundTag broken = good.copy();
			broken.remove(key);
			IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> DeviceRecordNbt.decode(broken), key);
			assertTrue(e.getMessage().contains(key), e.getMessage());
		}
		CompoundTag badUuid = good.copy();
		badUuid.putString("id", "not-a-uuid");
		assertThrows(IllegalArgumentException.class, () -> DeviceRecordNbt.decode(badUuid));
		CompoundTag badStatus = good.copy();
		badStatus.putString("status", "EXPLODED");
		assertThrows(IllegalArgumentException.class, () -> DeviceRecordNbt.decode(badStatus));
		CompoundTag orphanWithoutReason = good.copy();
		orphanWithoutReason.putString("status", "ORPHANED");
		assertThrows(IllegalArgumentException.class, () -> DeviceRecordNbt.decode(orphanWithoutReason));
	}

	@Test
	void corruptFileContentIsQuarantinedNotDiscarded() {
		ListTag devices = new ListTag();
		devices.add(DeviceRecordNbt.encode(record(1, 0, DeviceStatus.ACTIVE, null), null));
		devices.add(DeviceRecordNbt.encode(record(1, 9, DeviceStatus.DORMANT, null), null)); // duplicate id
		devices.add(DeviceRecordNbt.encode(record(3, 0, DeviceStatus.DORMANT, null), null)); // same location as #1
		CompoundTag broken = DeviceRecordNbt.encode(record(4, 4, DeviceStatus.DORMANT, null), null);
		broken.putString("id", "garbage");
		devices.add(broken);
		devices.add(StringTag.valueOf("not a compound"));
		CompoundTag raw = new CompoundTag();
		raw.putInt("schema_version", DeviceRegistrySavedData.SCHEMA_VERSION);
		raw.put("devices", devices);

		List<String> backups = new ArrayList<>();
		DeviceRegistrySavedData data = DeviceRegistrySavedData.parse(raw, (reason, tag) -> backups.add(reason));
		assertEquals(3, data.pendingRecordCount(), "three entries parse; two are malformed");
		assertEquals(2, data.quarantineSize());
		assertTrue(backups.isEmpty(), "current schema needs no backup");

		DeviceRegistry registry = registry();
		DeviceRegistry.LoadReport report = data.attach(registry);
		assertEquals(2, registry.size());
		assertEquals(1, report.rejected().size());
		assertEquals(3, data.quarantineSize(), "duplicate id quarantined at attach");
		assertEquals(DeviceStatus.DORMANT, registry.get(new DeviceId(new UUID(5, 1))).orElseThrow().status(), "ACTIVE loads as DORMANT");
		assertEquals(OrphanReason.REGISTRY_CONFLICT, registry.get(new DeviceId(new UUID(5, 3))).orElseThrow().orphanCause());

		// quarantine survives a save/load cycle
		CompoundTag saved = data.write();
		assertEquals(3, saved.getListOrEmpty("quarantine").size());
		DeviceRegistrySavedData reloaded = DeviceRegistrySavedData.parse(saved, (r, t) -> { });
		assertEquals(3, reloaded.quarantineSize());
		assertEquals(2, reloaded.pendingRecordCount());
	}

	@Test
	void futureSchemaIsBackedUpAndLoadedBestEffort() {
		CompoundTag raw = new CompoundTag();
		raw.putInt("schema_version", 99);
		ListTag devices = new ListTag();
		devices.add(DeviceRecordNbt.encode(record(1, 0, DeviceStatus.DORMANT, null), null));
		raw.put("devices", devices);
		List<String> backups = new ArrayList<>();
		DeviceRegistrySavedData data = DeviceRegistrySavedData.parse(raw, (reason, tag) -> backups.add(reason));
		assertEquals(List.of("future-v99"), backups);
		assertEquals(1, data.pendingRecordCount());
	}

	@Test
	void olderUnsupportedSchemaIsQuarantinedWholeAfterBackup() {
		CompoundTag raw = new CompoundTag();
		raw.putInt("schema_version", 0);
		raw.put("devices", new ListTag());
		List<String> backups = new ArrayList<>();
		DeviceRegistrySavedData data = DeviceRegistrySavedData.parse(raw, (reason, tag) -> backups.add(reason));
		assertEquals(List.of("pre-migration-v0"), backups);
		assertEquals(1, data.quarantineSize());
		assertEquals(0, data.pendingRecordCount());
	}

	@Test
	void savedOutputIsSortedAndRoundTrips() {
		CompoundTag raw = new CompoundTag();
		ListTag input = new ListTag();
		input.add(DeviceRecordNbt.encode(record(9, 1, DeviceStatus.DORMANT, null), null));
		input.add(DeviceRecordNbt.encode(record(2, 2, DeviceStatus.DORMANT, null), null));
		raw.put("devices", input);
		DeviceRegistry source = registry();
		DeviceRegistrySavedData data = DeviceRegistrySavedData.parse(raw, (r, t) -> { });
		data.attach(source);
		CompoundTag saved = data.write();
		ListTag devices = saved.getListOrEmpty("devices");
		assertEquals(new UUID(5, 2).toString(), devices.getCompoundOrEmpty(0).getStringOr("id", ""));
		assertEquals(DeviceRegistrySavedData.SCHEMA_VERSION, saved.getIntOr("schema_version", -1));
		DeviceRegistry target = registry();
		DeviceRegistrySavedData.parse(saved, (r, t) -> { }).attach(target);
		assertEquals(source.snapshot(), target.snapshot());
	}
}
