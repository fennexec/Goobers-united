package dev.nextech.mod.content.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.core.service.AccessLevel;
import dev.nextech.core.service.ServiceAccess;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerStateTest {
	static final DeviceId S = new DeviceId(new UUID(5, 1));
	static final UUID LAPTOP = new UUID(6, 1);
	static final UUID OTHER = new UUID(6, 2);

	private static ServerState reload(ServerState state) {
		DeviceStateSavedData store = DeviceStateSavedData.parse(new CompoundTag());
		store.put(S, ServerState.SPEC, state);
		return DeviceStateSavedData.parse(store.write()).get(S, ServerState.SPEC);
	}

	private static ServerState fromFile(CompoundTag data) {
		return fromFile(1, data);
	}

	private static ServerState fromFile(int version, CompoundTag data) {
		CompoundTag entry = new CompoundTag();
		entry.putString("id", S.toString());
		entry.putString("type", ServerState.SPEC.deviceType().toString());
		entry.putInt("version", version);
		entry.put("data", data);
		ListTag states = new ListTag();
		states.add(entry);
		CompoundTag file = new CompoundTag();
		file.putInt("schema_version", 1);
		file.put("states", states);
		return DeviceStateSavedData.parse(file).get(S, ServerState.SPEC);
	}

	private static CompoundTag grant(String laptop, String level) {
		CompoundTag g = new CompoundTag();
		g.putString("laptop", laptop);
		g.putString("name", "desk");
		g.putString("level", level);
		return g;
	}

	@Test
	void aNewServerIsUnnamedListedAndClosed() {
		ServerState state = DeviceStateSavedData.parse(new CompoundTag()).get(S, ServerState.SPEC);
		assertEquals(ServerState.DEFAULT, state);
		assertTrue(state.discoverable());
		assertEquals(AccessLevel.NONE, state.access().level(LAPTOP, false));
		assertEquals(2, ServerState.SPEC.version());
	}

	@Test
	void survivesASaveAndReload() {
		ServiceAccess access = ServiceAccess.EMPTY.ask(LAPTOP, "desk", false, 10).access().approve(LAPTOP, AccessLevel.VIEW).orElseThrow()
				.ask(OTHER, "lab", false, 20).access();
		ServerState state = ServerState.DEFAULT.withName("Base server").withDiscoverable(false).withAccess(access);
		ServerState reloaded = reload(state);
		assertEquals(state, reloaded);
		assertEquals(AccessLevel.VIEW, reloaded.access().level(LAPTOP, false));
		assertEquals(20, reloaded.access().request(OTHER).orElseThrow().asked());
	}

	@Test
	void malformedEntriesAreDroppedAloneNotTheWholeState() {
		CompoundTag data = new CompoundTag();
		data.putString("name", "Base");
		ListTag grants = new ListTag();
		grants.add(grant(LAPTOP.toString(), "VIEW"));
		grants.add(grant("not-a-uuid", "VIEW"));
		grants.add(grant(OTHER.toString(), "NONE"));
		grants.add(grant(OTHER.toString(), "ROOT"));
		grants.add(grant(LAPTOP.toString().toUpperCase(), "VIEW"));
		grants.add(grant(LAPTOP.toString(), "CONTROL")); // repeated laptop: the first grant wins
		data.put("grants", grants);
		ListTag requests = new ListTag();
		CompoundTag r = new CompoundTag();
		r.putString("laptop", OTHER.toString());
		requests.add(r); // no time: dropped
		CompoundTag ok = new CompoundTag();
		ok.putString("laptop", OTHER.toString());
		ok.putLong("asked", 5);
		requests.add(ok);
		data.put("requests", requests);
		ServerState state = fromFile(data);
		assertEquals("Base", state.name());
		assertEquals(List.of(LAPTOP), state.grants().stream().map(ServiceAccess.Grant::laptop).toList());
		assertEquals(AccessLevel.VIEW, state.access().level(LAPTOP, false));
		assertEquals(List.of(OTHER), state.requests().stream().map(ServiceAccess.AccessRequest::laptop).toList());
	}

	@Test
	void namesAreCleaned() {
		assertEquals("aBase", ServerState.cleanName("  §aBa\nse "), "the formatting sign and control characters go");
		assertEquals(ServerState.MAX_NAME, ServerState.cleanName("x".repeat(100)).length());
		assertEquals("", ServerState.cleanName(null));
	}

	// ------------------------------------------------------------------ M11.3: grant levels and control points (schema 2)

	private static CompoundTag control(String id, String target, String capability) {
		CompoundTag c = new CompoundTag();
		c.putString("id", id);
		c.putString("target", target);
		c.putString("capability", capability);
		c.putString("name", "Switch");
		return c;
	}

	@Test
	void controlPointsAndControlGrantsSurviveASave() {
		ServiceAccess access = ServiceAccess.EMPTY.ask(LAPTOP, "desk", false, 1).access().approve(LAPTOP, AccessLevel.CONTROL).orElseThrow();
		List<dev.nextech.core.service.ControlPoint> points = List.of(
				new dev.nextech.core.service.ControlPoint(new UUID(7, 1), new UUID(8, 1), dev.nextech.core.service.ControlCapability.SWITCH, "Power Switch"),
				new dev.nextech.core.service.ControlPoint(new UUID(7, 2), new UUID(8, 2), dev.nextech.core.service.ControlCapability.BATTERY_MODE, "Battery"));
		ServerState state = ServerState.DEFAULT.withName("Plant").withAccess(access).withControls(points);
		ServerState back = reload(state);
		assertEquals(state, back);
		assertEquals(AccessLevel.CONTROL, back.access().level(LAPTOP, false));
		assertEquals(points, back.controls());
	}

	@Test
	void schemaOneServersLoadWithNoControlsAndKeepEverythingElse() {
		CompoundTag data = new CompoundTag();
		data.putString("name", "Base");
		data.putBoolean("discoverable", false);
		ListTag grants = new ListTag();
		grants.add(grant(LAPTOP.toString(), "VIEW"));
		data.put("grants", grants);
		ListTag requests = new ListTag();
		CompoundTag r = new CompoundTag();
		r.putString("laptop", OTHER.toString());
		r.putLong("asked", 9);
		requests.add(r);
		data.put("requests", requests);
		ServerState state = fromFile(1, data);
		assertEquals("Base", state.name());
		assertTrue(!state.discoverable());
		assertEquals(AccessLevel.VIEW, state.access().level(LAPTOP, false));
		assertEquals(List.of(OTHER), state.requests().stream().map(ServiceAccess.AccessRequest::laptop).toList());
		assertTrue(state.controls().isEmpty());
		assertEquals(state, reload(state), "saved as schema 2");
	}

	@Test
	void malformedControlPointsAreDroppedAloneAndTheLimitHolds() {
		CompoundTag data = new CompoundTag();
		data.putString("name", "Base");
		ListTag list = new ListTag();
		list.add(control(new UUID(7, 1).toString(), new UUID(8, 1).toString(), "switch"));
		list.add(control("bad", new UUID(8, 2).toString(), "switch"));
		list.add(control(new UUID(7, 3).toString(), new UUID(8, 3).toString(), "laser"));
		list.add(control(new UUID(7, 4).toString(), new UUID(8, 1).toString(), "switch")); // same device and capability
		for (int i = 10; i < 40; i++) {
			list.add(control(new UUID(7, i).toString(), new UUID(8, i).toString(), "breaker"));
		}
		data.put("controls", list);
		ServerState state = fromFile(2, data);
		assertEquals(dev.nextech.core.service.ControlPoint.MAX_POINTS, state.controls().size());
		assertEquals(new UUID(7, 1), state.controls().getFirst().id());
		assertEquals("Base", state.name(), "the rest is kept");
	}

	// ------------------------------------------------------------------ M11.4: fail closed on data it cannot read

	private static CompoundTag file(int version, net.minecraft.nbt.Tag data) {
		CompoundTag entry = new CompoundTag();
		entry.putString("id", S.toString());
		entry.putString("type", ServerState.SPEC.deviceType().toString());
		entry.putInt("version", version);
		entry.put("data", data);
		ListTag states = new ListTag();
		states.add(entry);
		CompoundTag f = new CompoundTag();
		f.putInt("schema_version", 1);
		f.put("states", states);
		return f;
	}

	@Test
	void aNewerOrUnreadableServerStateServesNothingAndIsKeptUntouched() {
		CompoundTag newer = new CompoundTag();
		newer.putString("name", "From the future");
		ListTag grants = new ListTag();
		grants.add(grant(LAPTOP.toString(), "CONTROL"));
		newer.put("grants", grants);
		for (CompoundTag f : List.of(file(ServerState.SPEC.version() + 1, newer), file(2, net.minecraft.nbt.StringTag.valueOf("truncated")))) {
			DeviceStateSavedData store = DeviceStateSavedData.parse(f);
			ServerState state = store.get(S, ServerState.SPEC);
			assertEquals(ServerState.DEFAULT, state, "unreadable: the defaults, so no grant and no control point");
			assertEquals(AccessLevel.NONE, state.access().level(LAPTOP, false));
			CompoundTag written = store.write();
			assertEquals(f.getListOrEmpty("states").getCompoundOrEmpty(0), written.getListOrEmpty("states").getCompoundOrEmpty(0),
					"the stored entry is written back untouched");
			store.put(S, ServerState.SPEC, ServerState.DEFAULT.withName("New"));
			assertEquals(1, store.quarantineSize(), "overwriting it keeps the old data in quarantine");
		}
	}

	@Test
	void aSchemaOneControlGrantStaysControl() {
		CompoundTag data = new CompoundTag();
		ListTag grants = new ListTag();
		grants.add(grant(LAPTOP.toString(), "CONTROL"));
		grants.add(grant(OTHER.toString(), "VIEW"));
		data.put("grants", grants);
		ServerState state = fromFile(1, data);
		assertEquals(AccessLevel.CONTROL, state.access().level(LAPTOP, false));
		assertEquals(AccessLevel.VIEW, state.access().level(OTHER, false));
		assertTrue(state.controls().isEmpty(), "but nothing is exposed: CONTROL alone does nothing");
	}
}
