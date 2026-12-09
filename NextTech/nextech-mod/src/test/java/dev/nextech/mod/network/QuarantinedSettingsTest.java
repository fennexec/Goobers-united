package dev.nextech.mod.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.core.network.NetworkAdmission;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.ReconfigurePlan;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static dev.nextech.api.network.NetworkConfigResult.OK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** M5.1: schema 2 of {@code nextech_network.dat} and the bounded store of quarantined settings. */
class QuarantinedSettingsTest {
	int nextId = 1;

	DeviceId fresh() {
		return new DeviceId(new UUID(0x51L, nextId++));
	}

	/**
	 * Registers a bridge with 64 ports whose ports 1..cabled are cabled to endpoints; if
	 * {@code disableLast}, the last cabled port is disabled. Planning it down to one port sets aside
	 * {@code cabled} cables (plus one interface).
	 */
	DeviceId bridge(NetworkEngine engine, int cabled, boolean disableLast) {
		DeviceId bridge = fresh();
		List<InterfaceSpec> ports = new ArrayList<>();
		for (int i = 0; i < 64; i++) {
			ports.add(InterfaceSpec.wired());
		}
		assertEquals(OK, engine.register(bridge, NetworkRole.BRIDGE, ports));
		for (int i = 1; i <= cabled; i++) {
			DeviceId host = fresh();
			assertEquals(OK, engine.register(host, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired())));
			assertEquals(OK, engine.connect(new InterfaceRef(bridge, i), new InterfaceRef(host, 0)));
		}
		if (disableLast) {
			assertEquals(OK, engine.setInterfaceEnabled(new InterfaceRef(bridge, cabled), false));
		}
		return bridge;
	}

	static ReconfigurePlan shrink(NetworkEngine engine, DeviceId bridge) {
		ReconfigurePlan plan = engine.planReconfigure(bridge, NetworkRole.BRIDGE, List.of(InterfaceSpec.wired()));
		assertEquals(ReconfigurePlan.Status.CHANGE, plan.status());
		return plan;
	}

	@Test
	void aSchemaOneFileMigratesToSchemaTwoWithEverythingKept() {
		NetworkEngine original = NetworkStateSavedDataTest.sample();
		CompoundTag raw = NetworkStateSavedDataTest.encode(original.snapshot());
		raw.putInt("schema_version", 1);
		raw.remove("quarantined_settings");
		List<String> backups = new ArrayList<>();
		NetworkStateSavedData data = NetworkStateSavedData.parse(raw, (reason, tag) -> backups.add(reason));
		assertEquals(List.of("pre-migration-v1"), backups, "the schema 1 original is backed up first");
		assertTrue(data.isDirty(), "written back as schema 2");
		assertEquals(0, data.quarantineSize());
		NetworkEngine engine = new NetworkEngine();
		assertTrue(data.attach(engine).issues().isEmpty());
		assertEquals(original.snapshot(), engine.snapshot(), "configuration unchanged by the migration");
		CompoundTag written = data.write();
		assertEquals(2, written.getIntOr("schema_version", -1));
		assertTrue(written.getList("quarantined_settings").isPresent());
		assertEquals(0, written.getListOrEmpty("quarantined_settings").size());
		// Reading the migrated file again: no further migration, same configuration.
		backups.clear();
		NetworkStateSavedData again = NetworkStateSavedData.parse(written, (reason, tag) -> backups.add(reason));
		assertEquals(List.of(), backups);
		assertFalse(again.isDirty());
		NetworkEngine second = new NetworkEngine();
		again.attach(second);
		assertEquals(original.snapshot(), second.snapshot());
	}

	@Test
	void reservedSettingsAreStoredOnCommitAndSurviveASaveAndLoad() {
		NetworkEngine engine = new NetworkEngine();
		DeviceId bridge = bridge(engine, 3, true);
		NetworkStateSavedData data = NetworkStateSavedData.empty();
		data.clock(() -> 1234);
		data.attach(new NetworkEngine());
		ReconfigurePlan plan = shrink(engine, bridge);
		assertEquals(4, plan.quarantine().size(), "one disabled interface and three cables");
		NetworkAdmission.Reservation reservation = data.settings().reserve(plan).orElseThrow();
		assertEquals(4, data.settings().pending());
		assertEquals(0, data.settings().size(), "nothing stored before commit");
		assertFalse(data.isDirty());
		reservation.commit();
		reservation.commit(); // a second commit does nothing
		reservation.cancel();
		assertEquals(0, data.settings().pending());
		assertEquals(4, data.settings().size());
		assertEquals(4, data.settings().size(bridge));
		assertTrue(data.isDirty());

		CompoundTag first = data.write().getListOrEmpty("quarantined_settings").getCompoundOrEmpty(0);
		assertEquals(bridge.toString(), first.getStringOr("device", ""));
		assertEquals("INTERFACE", first.getStringOr("scope", ""));
		assertEquals(3, first.getIntOr("index", -1));
		assertEquals("reconfigure", first.getStringOr("cause", ""));
		assertEquals(1234, first.getLongOr("game_time", -1));
		assertEquals(1, first.getLongOr("seq", -1));
		assertTrue(first.getStringOr("from", "").startsWith("BRIDGE [WIRED/0"));
		assertEquals("BRIDGE [WIRED/0]", first.getStringOr("to", ""));
		assertFalse(first.getCompoundOrEmpty("original").getBooleanOr("enabled", true));

		NetworkStateSavedData loaded = NetworkStateSavedData.parse(data.write(), NetworkStateSavedDataTest.NO_BACKUP);
		assertEquals(4, loaded.settings().size());
		assertEquals(0, loaded.quarantineSize());
		assertEquals(data.write().getListOrEmpty("quarantined_settings"), loaded.write().getListOrEmpty("quarantined_settings"));
		// The same settings again (for example the same change after a restart) are not stored twice.
		loaded.settings().reserve(plan).orElseThrow().commit();
		assertEquals(4, loaded.settings().size());
		// New ones continue the sequence.
		DeviceId other = bridge(engine, 1, false);
		loaded.settings().reserve(shrink(engine, other)).orElseThrow().commit();
		assertEquals(5, loaded.settings().size());
		assertEquals(5, loaded.write().getListOrEmpty("quarantined_settings").getCompoundOrEmpty(4).getLongOr("seq", -1));
	}

	@Test
	void aCancelledReservationStoresNothing() {
		NetworkEngine engine = new NetworkEngine();
		NetworkStateSavedData data = NetworkStateSavedData.empty();
		data.settings().reserve(shrink(engine, bridge(engine, 2, false))).orElseThrow().cancel();
		assertEquals(0, data.settings().size());
		assertEquals(0, data.settings().pending());
		assertFalse(data.isDirty());
	}

	@Test
	void thePerDeviceLimitCountsPendingReservationsAndNeverEvicts() {
		NetworkEngine engine = new NetworkEngine();
		QuarantinedSettingsStore store = new QuarantinedSettingsStore(() -> 0, () -> {
		});
		DeviceId big = bridge(engine, 63, true); // 64 settings: exactly the limit
		NetworkAdmission.Reservation held = store.reserve(shrink(engine, big)).orElseThrow();
		assertEquals(64, store.pending());
		// Another plan for the same device with new settings no longer fits while the first is pending.
		assertEquals(OK, engine.setInterfaceEnabled(new InterfaceRef(big, 1), false));
		ReconfigurePlan more = shrink(engine, big);
		assertTrue(store.reserve(more).isEmpty(), "would exceed 64 for the device");
		held.commit();
		assertEquals(64, store.size(big));
		assertTrue(store.reserve(more).isEmpty(), "still full: nothing is evicted");
		assertEquals(64, store.size(big));
		// Settings already stored need no room.
		assertTrue(store.reserve(shrinkWithout(engine, big)).isPresent());
		// Another device is unaffected.
		assertTrue(store.reserve(shrink(engine, bridge(engine, 1, false))).isPresent());
	}

	/** Re-enables port 1 so the plan is the one already stored. */
	private static ReconfigurePlan shrinkWithout(NetworkEngine engine, DeviceId bridge) {
		assertEquals(OK, engine.setInterfaceEnabled(new InterfaceRef(bridge, 1), true));
		return shrink(engine, bridge);
	}

	@Test
	void theGlobalLimitCountsPendingReservationsAndNeverEvicts() {
		NetworkEngine engine = new NetworkEngine();
		QuarantinedSettingsStore store = new QuarantinedSettingsStore(() -> 0, () -> {
		});
		List<NetworkAdmission.Reservation> held = new ArrayList<>();
		for (int i = 0; i < 64; i++) {
			held.add(store.reserve(shrink(engine, bridge(engine, 63, true))).orElseThrow());
		}
		assertEquals(QuarantinedSettingsStore.MAX_TOTAL, store.pending());
		ReconfigurePlan one = shrink(engine, bridge(engine, 1, false));
		assertTrue(store.reserve(one).isEmpty(), "pending reservations fill the store");
		held.getFirst().cancel();
		NetworkAdmission.Reservation fits = store.reserve(one).orElseThrow();
		fits.commit();
		held.subList(1, held.size()).forEach(NetworkAdmission.Reservation::commit);
		assertEquals(63 * 64 + 1, store.size());
		assertTrue(store.reserve(shrink(engine, bridge(engine, 63, true))).isEmpty(), "64 more do not fit");
		assertEquals(63 * 64 + 1, store.size(), "nothing was evicted");
	}

	@Test
	void malformedEntriesAreQuarantinedAndValidOnesKept() {
		NetworkEngine engine = new NetworkEngine();
		NetworkStateSavedData data = NetworkStateSavedData.empty();
		data.settings().reserve(shrink(engine, bridge(engine, 1, false))).orElseThrow().commit();
		CompoundTag raw = data.write();
		ListTag list = raw.getListOrEmpty("quarantined_settings");
		list.add(StringTag.valueOf("not a compound"));
		CompoundTag badScope = list.getCompoundOrEmpty(0).copy();
		badScope.putString("scope", "NOPE");
		list.add(badScope);
		CompoundTag noOriginal = list.getCompoundOrEmpty(0).copy();
		noOriginal.remove("original");
		list.add(noOriginal);
		CompoundTag withExtra = list.getCompoundOrEmpty(0).copy();
		withExtra.putString("added_later", "kept");
		withExtra.putLong("seq", 7);
		list.add(withExtra);
		NetworkStateSavedData loaded = NetworkStateSavedData.parse(raw, NetworkStateSavedDataTest.NO_BACKUP);
		assertEquals(2, loaded.settings().size(), "the valid entries, unknown keys included");
		assertEquals(3, loaded.quarantineSize(), "the invalid ones go to the general quarantine, not dropped");
		assertTrue(loaded.isDirty());
		assertEquals("kept", loaded.write().getListOrEmpty("quarantined_settings").getCompoundOrEmpty(1).getStringOr("added_later", ""));
		NetworkEngine other = new NetworkEngine();
		loaded.settings().reserve(shrink(other, bridge(other, 1, false))).orElseThrow().commit();
		assertEquals(8, loaded.write().getListOrEmpty("quarantined_settings").getCompoundOrEmpty(2).getLongOr("seq", -1),
				"the sequence continues after the highest loaded");
	}

	@Test
	void aFailedOrRefusedReconfigurationThroughAdmissionLeavesTheFileUnchanged() {
		NetworkEngine engine = new NetworkEngine();
		DeviceId bridge = bridge(engine, 2, false);
		NetworkStateSavedData data = NetworkStateSavedData.empty();
		ReconfigurePlan plan = shrink(engine, bridge);
		Optional<NetworkAdmission.Reservation> reservation = data.settings().reserve(plan);
		CompoundTag before = data.write();
		reservation.orElseThrow().cancel();
		assertEquals(before, data.write());
		assertFalse(data.isDirty());
	}

	@Test
	void aCommitThatFailsPartwayLeavesTheStoreAsBefore() {
		NetworkEngine engine = new NetworkEngine();
		boolean[] fail = {true};
		QuarantinedSettingsStore store = new QuarantinedSettingsStore(() -> 0, () -> {
			if (fail[0]) {
				throw new IllegalStateException("dirty flag failed");
			}
		});
		DeviceId bridge = bridge(engine, 3, false);
		NetworkAdmission.Reservation reservation = store.reserve(shrink(engine, bridge)).orElseThrow();
		ListTag before = store.toTag();
		org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, reservation::commit);
		assertEquals(before, store.toTag(), "no entry kept");
		assertEquals(0, store.size());
		assertEquals(0, store.size(bridge));
		assertEquals(3, store.pending(), "still reserved until cancelled");
		reservation.cancel();
		assertEquals(0, store.pending());
		// The same settings can be stored later, with the sequence starting where it was.
		fail[0] = false;
		store.reserve(shrink(engine, bridge)).orElseThrow().commit();
		assertEquals(3, store.size());
		assertEquals(1, store.toTag().getCompoundOrEmpty(0).getLongOr("seq", -1));
	}

	@Test
	void theFileIsMarkedDirtyOnlyWhenItsContentWouldChange() {
		NetworkEngine engine = new NetworkEngine();
		DeviceId router = fresh();
		DeviceId host = fresh();
		assertEquals(OK, engine.register(router, NetworkRole.ROUTER, List.of(InterfaceSpec.wired())));
		assertEquals(OK, engine.register(host, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired())));
		NetworkStateSavedData data = NetworkStateSavedData.parse(NetworkStateSavedDataTest.encode(engine.snapshot()), NetworkStateSavedDataTest.NO_BACKUP);
		NetworkEngine live = new NetworkEngine();
		data.attach(live);
		assertFalse(data.markDirtyIfContentChanged(), "just restored: nothing to write");
		assertFalse(data.isDirty());
		// Runtime only: online, offline, and a refused reconfiguration (no quarantine room).
		assertEquals(OK, live.setOnline(router, true));
		assertEquals(OK, live.setOnline(host, true));
		assertEquals(OK, live.connect(new InterfaceRef(host, 0), new InterfaceRef(router, 0)));
		assertTrue(data.markDirtyIfContentChanged(), "a cable and a reservation are configuration");
		data.write();
		data.setDirty(false);
		long changes = live.changeCount();
		assertEquals(OK, live.setOnline(host, false));
		assertEquals(OK, live.setOnline(host, true));
		assertTrue(live.changeCount() != changes, "the change counter moved");
		assertFalse(data.markDirtyIfContentChanged(), "going offline and back changes nothing in the file");
		assertFalse(data.isDirty());
		ReconfigurePlan plan = live.planReconfigure(host, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wirelessClient()));
		NetworkAdmission.Reservation reservation = data.settings().reserve(plan).orElseThrow();
		assertEquals(dev.nextech.core.network.ReconfigureResult.Status.FAILED, live.commitReconfigure(plan, () -> {
			throw new IllegalStateException("store failed");
		}).status());
		reservation.cancel();
		assertFalse(data.markDirtyIfContentChanged(), "a failed reconfiguration leaves the file as it was");
		assertFalse(data.isDirty());
		assertTrue(live.commitReconfigure(live.planReconfigure(host, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wirelessClient())),
				data.settings().reserve(plan).orElseThrow()::commit).applied());
		assertTrue(data.isDirty(), "stored settings mark the file dirty at once");
		assertTrue(data.markDirtyIfContentChanged(), "and so does the applied change");
	}
}
