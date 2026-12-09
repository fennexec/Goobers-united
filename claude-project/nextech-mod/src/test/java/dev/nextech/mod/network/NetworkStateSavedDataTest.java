package dev.nextech.mod.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.AccessAction;
import dev.nextech.api.network.AccessList;
import dev.nextech.api.network.AccessRule;
import dev.nextech.api.network.AccessSelector;
import dev.nextech.api.network.AddressMode;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Ipv4Subnet;
import dev.nextech.api.network.LanGroupMode;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.WirelessNetworkConfig;
import dev.nextech.core.data.Migration;
import dev.nextech.core.data.MigrationChain;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.NetworkSnapshot;
import dev.nextech.core.network.RestoreReport;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;

import static dev.nextech.api.network.NetworkConfigResult.OK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** M4.5: the world-save form of the network configuration ({@code nextech_network.dat}). */
class NetworkStateSavedDataTest {
	static final BiConsumer<String, CompoundTag> NO_BACKUP = (reason, tag) -> { };

	static DeviceId id(int n) {
		return new DeviceId(new UUID(0x5A5AL, n));
	}

	static InterfaceRef port(DeviceId device, int index) {
		return new InterfaceRef(device, index);
	}

	static Ipv4Address ip(String text) {
		return Ipv4Address.parse(text);
	}

	/** An engine with every kind of durable configuration. */
	static NetworkEngine sample() {
		NetworkEngine engine = new NetworkEngine();
		DeviceId router = id(1);
		DeviceId uplink = id(2);
		DeviceId laptop = id(10);
		DeviceId fixed = id(11);
		DeviceId camera = id(12);
		assertEquals(OK, engine.register(router, NetworkRole.ROUTER, List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(0), InterfaceSpec.wired(1),
				InterfaceSpec.accessPoint(0))));
		assertEquals(OK, engine.register(uplink, NetworkRole.ROUTER, List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(1))));
		assertEquals(OK, engine.register(laptop, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wirelessClient())));
		assertEquals(OK, engine.register(fixed, NetworkRole.ENDPOINT));
		assertEquals(OK, engine.register(camera, NetworkRole.ENDPOINT));
		for (DeviceId id : List.of(router, uplink, laptop, fixed, camera)) {
			assertEquals(OK, engine.setOnline(id, true));
		}
		assertEquals(OK, engine.setLanGroupSubnet(new LanGroupRef(uplink, 1), Ipv4Subnet.parse("10.20.0.0/16")));
		assertEquals(OK, engine.setLanGroupTransit(new LanGroupRef(uplink, 0)));
		assertEquals(OK, engine.connect(port(router, 2), port(uplink, 0)));
		assertEquals(OK, engine.connect(port(fixed, 0), port(router, 0)));
		assertEquals(OK, engine.connect(port(camera, 0), port(router, 1)));
		assertEquals(OK, engine.setConnectionEnabled(port(camera, 0), false));
		assertEquals(OK, engine.setWirelessNetwork(port(router, 3), WirelessNetworkConfig.secured("Home", "hunter22")));
		assertEquals(OK, engine.associate(port(laptop, 1), port(router, 3), "hunter22"));
		assertEquals(OK, engine.setStatic(fixed, ip("192.168.1.50")));
		assertEquals(OK, engine.setInterfaceEnabled(port(laptop, 0), false));
		assertEquals(OK, engine.setEnabled(camera, false));
		assertEquals(OK, engine.setAccessList(fixed, new AccessList(AccessAction.DENY, List.of(
				new AccessRule(AccessAction.ALLOW, AccessSelector.device(laptop), AccessSelector.ANY, Optional.of(NamespacedId.of("test", "ping"))),
				new AccessRule(AccessAction.DENY, AccessSelector.subnet(Ipv4Subnet.parse("10.0.0.0/8")), AccessSelector.device(fixed), Optional.empty())))));
		engine.verify();
		return engine;
	}

	/** Writes an engine's configuration through the codec, loads it into a fresh engine, and saves that. */
	static CompoundTag save(NetworkEngine engine) {
		NetworkStateSavedData loaded = NetworkStateSavedData.parse(encode(engine.snapshot()), NO_BACKUP);
		assertEquals(0, loaded.quarantineSize());
		assertEquals(List.of(), loaded.attach(new NetworkEngine()).issues());
		return loaded.write();
	}

	static CompoundTag encode(NetworkSnapshot snapshot) {
		NetworkStateNbt.Extras extras = new NetworkStateNbt.Extras();
		CompoundTag tag = new CompoundTag();
		tag.putInt("schema_version", NetworkStateSavedData.SCHEMA_VERSION);
		tag.putLong("next_sequence", snapshot.nextSequence());
		ListTag devices = new ListTag();
		snapshot.devices().forEach(d -> devices.add(NetworkStateNbt.encodeDevice(d, extras)));
		ListTag wired = new ListTag();
		snapshot.wired().forEach(w -> wired.add(NetworkStateNbt.encodeWired(w, extras)));
		ListTag associations = new ListTag();
		snapshot.associations().forEach(a -> associations.add(NetworkStateNbt.encodeAssociation(a, extras)));
		tag.put("devices", devices);
		tag.put("wired", wired);
		tag.put("associations", associations);
		return tag;
	}

	static NetworkEngine load(CompoundTag raw) {
		NetworkEngine engine = new NetworkEngine();
		NetworkStateSavedData.parse(raw, NO_BACKUP).attach(engine);
		engine.verify();
		return engine;
	}

	@Test
	void everythingDurableSurvivesSaveAndLoad() {
		NetworkEngine original = sample();
		NetworkSnapshot expected = original.snapshot();
		CompoundTag saved = save(original);
		NetworkEngine restored = load(saved);
		assertEquals(expected, restored.snapshot());
		assertEquals(saved, NetworkStateSavedData.parse(saved, NO_BACKUP).write(), "load then save writes the same compound");
		// Spot checks of the stored form.
		CompoundTag fixed = deviceTag(saved, id(11));
		assertEquals("STATIC", fixed.getStringOr("address_mode", ""));
		assertEquals("192.168.1.50", fixed.getStringOr("static_address", ""));
		assertEquals("192.168.1.50", fixed.getStringOr("reserved", ""));
		assertTrue(fixed.contains("access"));
		CompoundTag uplink = deviceTag(saved, id(2));
		assertEquals("10.20.0.0/16", uplink.getListOrEmpty("groups").getCompoundOrEmpty(1).getStringOr("subnet", ""));
		assertFalse(deviceTag(saved, id(10)).contains("access"), "allow-all is not written");
		assertEquals(3, saved.getListOrEmpty("wired").size());
		assertEquals(1, saved.getListOrEmpty("associations").size());
		assertFalse(saved.toString().contains("queue"), "nothing about messages is stored");
	}

	@Test
	void theSavedDataWritesTheLiveEngine() {
		NetworkStateSavedData data = NetworkStateSavedData.empty();
		NetworkEngine engine = new NetworkEngine();
		assertEquals(0, data.attach(engine).devices());
		assertEquals(OK, engine.register(id(1), NetworkRole.ROUTER));
		CompoundTag written = data.write();
		assertEquals(1, written.getListOrEmpty("devices").size(), "configuration made after attaching is saved");
		assertEquals(engine.snapshot(), load(written).snapshot());
	}

	static CompoundTag deviceTag(CompoundTag raw, DeviceId id) {
		for (Tag t : raw.getListOrEmpty("devices")) {
			CompoundTag tag = (CompoundTag) t;
			if (tag.getStringOr("id", "").equals(id.toString())) {
				return tag;
			}
		}
		throw new AssertionError("no device " + id);
	}

	@Test
	void unknownKeysAreKeptAtEveryLevel() {
		CompoundTag raw = encode(sample().snapshot());
		raw.putString("future_top", "t");
		CompoundTag device = deviceTag(raw, id(1));
		device.putInt("future_device", 7);
		device.getListOrEmpty("interfaces").getCompoundOrEmpty(3).putString("future_iface", "i");
		device.getListOrEmpty("groups").getCompoundOrEmpty(0).putString("future_group", "g");
		raw.getListOrEmpty("wired").getCompoundOrEmpty(0).putString("future_cable", "c");
		raw.getListOrEmpty("associations").getCompoundOrEmpty(0).putLong("future_assoc", 9L);
		NetworkStateSavedData data = NetworkStateSavedData.parse(raw, NO_BACKUP);
		assertEquals(0, data.quarantineSize());
		data.attach(new NetworkEngine());
		CompoundTag written = data.write();
		assertEquals("t", written.getStringOr("future_top", ""));
		CompoundTag again = deviceTag(written, id(1));
		assertEquals(7, again.getIntOr("future_device", 0));
		assertEquals("i", again.getListOrEmpty("interfaces").getCompoundOrEmpty(3).getStringOr("future_iface", ""));
		assertEquals("g", again.getListOrEmpty("groups").getCompoundOrEmpty(0).getStringOr("future_group", ""));
		assertEquals("c", written.getListOrEmpty("wired").getCompoundOrEmpty(0).getStringOr("future_cable", ""));
		assertEquals(9L, written.getListOrEmpty("associations").getCompoundOrEmpty(0).getLongOr("future_assoc", 0));
	}

	@Test
	void corruptContentIsQuarantinedAndTheRestIsKept() {
		CompoundTag raw = encode(sample().snapshot());
		ListTag devices = raw.getListOrEmpty("devices");
		devices.add(StringTag.valueOf("not a compound"));
		CompoundTag noId = deviceTag(raw, id(12)).copy();
		noId.remove("id");
		devices.add(noId);
		CompoundTag badRole = deviceTag(raw, id(12)).copy();
		badRole.putString("id", id(50).toString());
		badRole.putString("role", "TOASTER");
		devices.add(badRole);
		CompoundTag duplicate = deviceTag(raw, id(12)).copy(); // rejected by the restore, not the codec
		devices.add(duplicate);
		deviceTag(raw, id(11)).putString("remembered", "999.1.1.1"); // optional value: dropped alone
		deviceTag(raw, id(2)).getListOrEmpty("groups").getCompoundOrEmpty(1).putString("subnet", "garbage");
		deviceTag(raw, id(11)).getCompoundOrEmpty("access").putString("default", "MAYBE");
		CompoundTag badCable = new CompoundTag();
		badCable.putString("a", "nope");
		raw.getListOrEmpty("wired").add(badCable);
		CompoundTag staleCable = raw.getListOrEmpty("wired").getCompoundOrEmpty(0).copy(); // same ends again
		raw.getListOrEmpty("wired").add(staleCable);

		NetworkStateSavedData data = NetworkStateSavedData.parse(raw, NO_BACKUP);
		// codec: 3 devices, 1 remembered address, 1 subnet, 1 access list, 1 cable
		assertEquals(7, data.quarantineSize());
		NetworkEngine engine = new NetworkEngine();
		RestoreReport report = data.attach(engine);
		engine.verify();
		assertEquals(5, report.devices(), "the five good devices survive");
		// restore: the duplicate device and the second cable on the same interfaces
		assertEquals(2, report.issues(RestoreReport.Action.REJECTED).size(), report.issues().toString());
		assertEquals(9, data.quarantineSize());
		assertEquals(AddressMode.STATIC, engine.info(id(11)).orElseThrow().mode(), "the rest of that device was kept");
		assertEquals(Optional.of(new AccessList(AccessAction.DENY, List.of())), engine.accessList(id(11)), "an unreadable access list fails closed");
		LanGroupRef broken = new LanGroupRef(id(2), 1);
		assertEquals(LanGroupMode.SUBNET, engine.lanGroup(broken).orElseThrow().mode());
		assertTrue(engine.lanGroup(broken).orElseThrow().automaticSubnet(), "an unreadable subnet is replaced by an automatic one");
		// The quarantine survives a save and a load.
		CompoundTag written = data.write();
		assertEquals(9, written.getListOrEmpty("quarantine").size());
		assertEquals(9, NetworkStateSavedData.parse(written, NO_BACKUP).quarantineSize());
		// Loading and saving the repaired file again adds nothing: repairs do not recur (M4.6 review).
		CompoundTag again = written;
		for (int i = 0; i < 3; i++) {
			NetworkStateSavedData reloaded = NetworkStateSavedData.parse(again, NO_BACKUP);
			assertEquals(List.of(), reloaded.attach(new NetworkEngine()).issues());
			again = reloaded.write();
			assertEquals(9, reloaded.quarantineSize());
		}
	}

	@Test
	void missingDataStartsEmptyAndMissingFieldsTakeDefaults() {
		NetworkStateSavedData nothing = NetworkStateSavedData.parse(new CompoundTag(), NO_BACKUP);
		assertEquals(NetworkSnapshot.EMPTY.devices(), nothing.loaded().devices());
		assertEquals(0, nothing.quarantineSize());
		NetworkEngine engine = new NetworkEngine();
		assertEquals(0, nothing.attach(engine).devices());
		CompoundTag minimal = new CompoundTag();
		minimal.putString("id", id(3).toString());
		minimal.putString("role", "ENDPOINT");
		CompoundTag iface = new CompoundTag();
		iface.putString("kind", "WIRED");
		ListTag interfaces = new ListTag();
		interfaces.add(iface);
		minimal.put("interfaces", interfaces);
		ListTag devices = new ListTag();
		devices.add(minimal);
		CompoundTag raw = new CompoundTag();
		raw.putInt("schema_version", 1);
		raw.put("devices", devices);
		NetworkEngine loaded = load(raw);
		var info = loaded.info(id(3)).orElseThrow();
		assertTrue(info.enabled());
		assertEquals(AddressMode.AUTOMATIC, info.mode());
		assertEquals(Optional.of(AccessList.ALLOW_ALL), loaded.accessList(id(3)));
		assertTrue(info.interfaces().getFirst().enabled());
	}

	@Test
	void aNewerSchemaIsBackedUpAndLoadedBestEffort() {
		CompoundTag raw = encode(sample().snapshot());
		raw.putInt("schema_version", 99);
		raw.putString("added_in_v99", "x");
		List<String> backups = new ArrayList<>();
		NetworkStateSavedData data = NetworkStateSavedData.parse(raw, (reason, tag) -> backups.add(reason));
		assertEquals(List.of("future-v99"), backups);
		NetworkEngine engine = new NetworkEngine();
		assertEquals(5, data.attach(engine).devices());
		assertEquals("x", data.write().getStringOr("added_in_v99", ""), "unknown fields are kept");
	}

	@Test
	void anUnsupportedOldSchemaIsQuarantinedWhole() {
		CompoundTag raw = encode(sample().snapshot());
		raw.putInt("schema_version", 0);
		List<String> backups = new ArrayList<>();
		NetworkStateSavedData data = NetworkStateSavedData.parse(raw, (reason, tag) -> backups.add(reason));
		assertEquals(List.of("pre-migration-v0"), backups, "the original is backed up first");
		assertEquals(1, data.quarantineSize(), "kept, not discarded");
		assertEquals(0, data.attach(new NetworkEngine()).devices());
		CompoundTag kept = data.write().getListOrEmpty("quarantine").getCompoundOrEmpty(0).getCompoundOrEmpty("data");
		assertEquals(5, kept.getListOrEmpty("devices").size(), "the whole original is in the quarantine");
	}

	@Test
	void olderSchemasAreMigratedThroughTheChain() {
		// Version 1 is the first real schema; this exercises the migration path with a test step that
		// reads a hypothetical version 0, which called the cable list "cables" and had no next_sequence.
		MigrationChain<CompoundTag> chain = MigrationChain.<CompoundTag>builder(NetworkStateSavedData.NAME, 1)
				.add(new Migration<>(0, "rename cables to wired", tag -> {
					tag.put("wired", tag.getListOrEmpty("cables"));
					tag.remove("cables");
					return tag;
				})).build();
		NetworkSnapshot expected = sample().snapshot();
		CompoundTag raw = encode(expected);
		raw.putInt("schema_version", 0);
		raw.put("cables", raw.getListOrEmpty("wired"));
		raw.remove("wired");
		List<String> backups = new ArrayList<>();
		NetworkStateSavedData data = NetworkStateSavedData.parse(raw, (reason, tag) -> backups.add(reason), chain);
		assertEquals(List.of("pre-migration-v0"), backups);
		assertEquals(0, data.quarantineSize());
		NetworkEngine engine = new NetworkEngine();
		data.attach(engine);
		assertEquals(expected, engine.snapshot(), "cables survived the migration");
		assertEquals(NetworkStateSavedData.SCHEMA_VERSION, data.write().getIntOr("schema_version", -1));
		assertFalse(data.write().contains("cables"));
	}
}
