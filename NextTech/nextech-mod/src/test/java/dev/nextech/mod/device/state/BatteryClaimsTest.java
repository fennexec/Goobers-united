package dev.nextech.mod.device.state;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.mod.device.state.BatteryClaims.Claim;
import dev.nextech.mod.device.state.BatteryClaims.State;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Claim records in the device state file (docs/BATTERY_BANKS.md §3.2, §3.3). */
class BatteryClaimsTest {
	static final NamespacedId BATTERY = NamespacedId.of("nextech", "battery");
	static final DeviceLocation HERE = new DeviceLocation(NamespacedId.of("minecraft", "overworld"), 1, 64, -3);

	static Claim issued(UUID id, long stored, StorageMode mode) {
		return new Claim(id, State.ISSUED, stored, 17, mode, BATTERY, new DeviceId(UUID.randomUUID()), HERE, UUID.randomUUID(), 100, null, null, null);
	}

	static DeviceStateSavedData reload(DeviceStateSavedData data) {
		return DeviceStateSavedData.parse(data.write());
	}

	@Test
	void issuedAndRedeemedClaimsSurviveARestart() {
		DeviceStateSavedData data = DeviceStateSavedData.parse(new CompoundTag());
		UUID a = UUID.randomUUID();
		UUID b = UUID.randomUUID();
		data.claims().issue(issued(a, 71_000, StorageMode.INPUT_ONLY));
		data.claims().issue(issued(b, 5, StorageMode.BOTH));
		DeviceId dest = new DeviceId(UUID.randomUUID());
		data.claims().redeem(b, dest, HERE, 200);
		BatteryClaims r = reload(data).claims();
		assertEquals(issued(a, 71_000, StorageMode.INPUT_ONLY).stored(), r.get(a).orElseThrow().stored());
		assertEquals(State.ISSUED, r.get(a).orElseThrow().state());
		assertEquals(StorageMode.INPUT_ONLY, r.get(a).orElseThrow().mode());
		assertEquals(17, r.get(a).orElseThrow().remainder());
		Claim tomb = r.get(b).orElseThrow();
		assertEquals(State.REDEEMED, tomb.state());
		assertEquals(dest, tomb.redeemedBy());
		assertEquals(HERE, tomb.redeemedLocation());
		assertEquals(200L, tomb.redeemedAt());
		assertEquals(5, tomb.stored(), "tombstones keep their values for the audit trail");
		assertEquals(data.claims().get(a), r.get(a), "exact round trip");
		assertEquals(data.claims().get(b), r.get(b));
		assertEquals(0, r.quarantineSize());
		assertEquals(BatteryClaims.SCHEMA_VERSION, data.write().getIntOr("claims_schema", -1));
	}

	@Test
	void aClaimIsRedeemedOnceAndIssuedOnce() {
		BatteryClaims c = DeviceStateSavedData.parse(new CompoundTag()).claims();
		UUID id = UUID.randomUUID();
		c.issue(issued(id, 10, StorageMode.BOTH));
		assertThrows(IllegalStateException.class, () -> c.issue(issued(id, 99, StorageMode.BOTH)), "ids are not reused");
		c.redeem(id, new DeviceId(UUID.randomUUID()), HERE, 1);
		assertThrows(IllegalStateException.class, () -> c.redeem(id, new DeviceId(UUID.randomUUID()), HERE, 2), "only once");
		assertThrows(IllegalStateException.class, () -> c.redeem(UUID.randomUUID(), new DeviceId(UUID.randomUUID()), HERE, 2), "unknown");
	}

	@Test
	void malformedAndDuplicateRecordsAreQuarantinedNotDropped() {
		DeviceStateSavedData good = DeviceStateSavedData.parse(new CompoundTag());
		UUID ok = UUID.randomUUID();
		good.claims().issue(issued(ok, 1_000, StorageMode.BOTH));
		CompoundTag raw = good.write();
		ListTag list = raw.getListOrEmpty("claims").copy();
		CompoundTag dup = list.getCompoundOrEmpty(0).copy();
		dup.putLong("stored", 99_999);
		list.add(dup); // same id twice
		CompoundTag badMode = list.getCompoundOrEmpty(0).copy();
		badMode.putString("id", UUID.randomUUID().toString());
		badMode.putString("mode", "TURBO");
		list.add(badMode);
		CompoundTag negative = list.getCompoundOrEmpty(0).copy();
		negative.putString("id", UUID.randomUUID().toString());
		negative.putLong("stored", -5);
		list.add(negative);
		CompoundTag halfRedeemed = list.getCompoundOrEmpty(0).copy();
		halfRedeemed.putString("id", UUID.randomUUID().toString());
		halfRedeemed.putString("state", "REDEEMED"); // no redeemed_by
		list.add(halfRedeemed);
		list.add(StringTag.valueOf("garbage"));
		raw.put("claims", list);
		DeviceStateSavedData loaded = DeviceStateSavedData.parse(raw);
		BatteryClaims c = loaded.claims();
		assertEquals(1, c.all().size(), "only the good record is live");
		assertEquals(1_000, c.get(ok).orElseThrow().stored(), "the first copy wins; the duplicate is evidence");
		assertEquals(5, c.quarantineSize());
		// quarantine survives a restart with its raw data
		DeviceStateSavedData again = reload(loaded);
		assertEquals(5, again.claims().quarantineSize());
		assertEquals("garbage", again.claims().quarantined(4).get("data").asString().orElseThrow());
		assertEquals(1, again.claims().all().size());
	}

	@Test
	void purgeDeletesAndTombstonesOtherwiseStayForever() {
		DeviceStateSavedData data = DeviceStateSavedData.parse(new CompoundTag());
		BatteryClaims c = data.claims();
		UUID a = UUID.randomUUID();
		c.issue(issued(a, 10, StorageMode.BOTH));
		c.redeem(a, new DeviceId(UUID.randomUUID()), HERE, 5);
		for (int i = 0; i < 3; i++) {
			data = reload(data);
		}
		assertTrue(data.claims().get(a).isPresent(), "tombstones are not pruned");
		assertEquals(State.REDEEMED, data.claims().purge(a).orElseThrow().state());
		assertFalse(reload(data).claims().get(a).isPresent());
		assertTrue(data.claims().purge(a).isEmpty());
	}

	@Test
	void restoreFromQuarantineIsOnceAndKeepsTheEvidence() {
		DeviceStateSavedData data = DeviceStateSavedData.parse(new CompoundTag());
		UUID lost = UUID.randomUUID();
		CompoundTag broken = new CompoundTag();
		broken.putString("id", lost.toString());
		broken.putString("state", "ISSUED");
		broken.putString("stored", "sixty thousand"); // wrong type: malformed
		CompoundTag raw = data.write();
		ListTag list = new ListTag();
		list.add(broken);
		list.add(StringTag.valueOf("no id at all"));
		raw.put("claims", list);
		BatteryClaims c = DeviceStateSavedData.parse(raw).claims();
		assertEquals(2, c.quarantineSize());
		Claim restored = c.restore(0, 60_000, StorageMode.OUTPUT_ONLY, HERE, 9);
		assertEquals(lost, restored.id(), "keeps the id items carry, so they can redeem it");
		assertEquals(State.ISSUED, restored.state());
		assertEquals(60_000, restored.stored());
		assertEquals(lost.toString(), c.quarantined(0).getStringOr("restored_as", ""), "the entry stays, marked");
		assertEquals(2, c.quarantineSize());
		assertThrows(IllegalArgumentException.class, () -> c.restore(0, 60_000, StorageMode.OUTPUT_ONLY, HERE, 9), "not twice");
		Claim fresh = c.restore(1, 1, StorageMode.BOTH, HERE, 9);
		assertFalse(fresh.id().equals(lost), "no usable id: a new one");
		assertThrows(IllegalArgumentException.class, () -> c.restore(5, 1, StorageMode.BOTH, HERE, 9));
	}

	@Test
	void claimValuesAreValidated() {
		DeviceId src = new DeviceId(UUID.randomUUID());
		assertThrows(IllegalArgumentException.class,
				() -> new Claim(UUID.randomUUID(), State.ISSUED, -1, 0, StorageMode.BOTH, BATTERY, src, HERE, null, 0, null, null, null));
		assertThrows(IllegalArgumentException.class,
				() -> new Claim(UUID.randomUUID(), State.REDEEMED, 1, 0, StorageMode.BOTH, BATTERY, src, HERE, null, 0, null, null, null));
		assertThrows(IllegalArgumentException.class,
				() -> new Claim(UUID.randomUUID(), State.ISSUED, 1, 0, StorageMode.BOTH, BATTERY, src, HERE, null, 0, src, HERE, 3L));
	}
}
