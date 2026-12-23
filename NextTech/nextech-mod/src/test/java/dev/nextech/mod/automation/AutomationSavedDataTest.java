package dev.nextech.mod.automation;

import dev.nextech.api.device.DeviceId;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AutomationSavedDataTest {
	static Automation sample(UUID id) {
		return new Automation(id, new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 3, Automation.Mode.REPEAT, 40, 20, true,
				Automation.State.SCHEDULED, 1234, 2, 1194, "sent to 1 terminal", java.util.Optional.empty(), java.util.Optional.empty());
	}

	@Test
	void automationsSurviveASaveAndReload() {
		CompoundTag raw = new CompoundTag();
		ListTag list = new ListTag();
		Automation a = sample(new UUID(9, 9));
		list.add(Automation.CODEC.encodeStart(NbtOps.INSTANCE, a).getOrThrow());
		raw.put("automations", list);
		AutomationSavedData data = AutomationSavedData.parse(raw);
		assertEquals(1, data.all().size());
		assertEquals(a, AutomationSavedData.parse(data.write()).all().getFirst());
	}

	@Test
	void malformedEntriesAreKeptAsideNotRun() {
		CompoundTag raw = new CompoundTag();
		ListTag list = new ListTag();
		Automation good = sample(new UUID(9, 9));
		list.add(Automation.CODEC.encodeStart(NbtOps.INSTANCE, good).getOrThrow());
		list.add(Automation.CODEC.encodeStart(NbtOps.INSTANCE, good).getOrThrow()); // duplicate id
		CompoundTag badChannel = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, sample(new UUID(8, 8))).getOrThrow();
		badChannel.putInt("channel", 99);
		list.add(badChannel);
		CompoundTag tooFast = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, sample(new UUID(7, 7))).getOrThrow();
		tooFast.putLong("interval", 1);
		list.add(tooFast);
		list.add(new CompoundTag()); // nothing at all
		raw.put("automations", list);
		AutomationSavedData data = AutomationSavedData.parse(raw);
		assertEquals(1, data.all().size());
		assertEquals(4, data.quarantined());
		AutomationSavedData again = AutomationSavedData.parse(data.write());
		assertEquals(1, again.all().size());
		assertEquals(4, again.quarantined(), "kept aside entries stay in the file");
	}

	@Test
	void eventTriggersSurviveAndVersionOneDataStillReads() {
		Automation battery = new Automation(new UUID(6, 6), new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 2, Automation.Mode.ON_BATTERY, 0, 10,
				true, Automation.State.SCHEDULED, -1, 0, -1, "", java.util.Optional.of(new Automation.Trigger(new DeviceId(new UUID(5, 5)), 0, 25,
				Automation.Direction.RISING)), java.util.Optional.empty());
		CompoundTag raw = new CompoundTag();
		ListTag list = new ListTag();
		list.add(Automation.CODEC.encodeStart(NbtOps.INSTANCE, battery).getOrThrow());
		// a version 1 entry (no trigger field), as 0.1 builds wrote it
		CompoundTag v1 = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, sample(new UUID(9, 9))).getOrThrow();
		v1.remove("trigger");
		list.add(v1);
		raw.put("automations", list);
		raw.putInt("schema_version", 1);
		AutomationSavedData data = AutomationSavedData.parse(AutomationSavedData.parse(raw).write());
		assertEquals(2, data.all().size());
		assertEquals(0, data.quarantined());
		assertEquals(battery, data.find(new UUID(6, 6)));
		assertEquals(sample(new UUID(9, 9)), data.find(new UUID(9, 9)));
		assertEquals(AutomationSavedData.SCHEMA_VERSION, data.write().getIntOr("schema_version", -1));
	}

	@Test
	void anEventAutomationWithoutATriggerOrWithBadValuesIsKeptAside() {
		CompoundTag raw = new CompoundTag();
		ListTag list = new ListTag();
		CompoundTag noTrigger = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, sample(new UUID(1, 1))).getOrThrow();
		noTrigger.putString("mode", "ON_SIGNAL");
		noTrigger.putLong("next", -1);
		list.add(noTrigger);
		Automation bad = new Automation(new UUID(2, 2), new UUID(1, 2), "", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.ON_BATTERY, 0, 10, true,
				Automation.State.SCHEDULED, -1, 0, -1, "", java.util.Optional.of(new Automation.Trigger(new DeviceId(new UUID(5, 5)), 0, 25,
				Automation.Direction.FALLING)), java.util.Optional.empty());
		CompoundTag badThreshold = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, bad).getOrThrow();
		badThreshold.getCompoundOrEmpty("trigger").putInt("threshold", 100);
		list.add(badThreshold);
		raw.put("automations", list);
		AutomationSavedData data = AutomationSavedData.parse(raw);
		assertEquals(0, data.all().size());
		assertEquals(2, data.quarantined());
	}

	@Test
	void actionsSurviveAndOlderEntriesArePulses() {
		Automation gen = new Automation(new UUID(4, 4), new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.ON_BATTERY, 0, 10,
				true, Automation.State.SCHEDULED, -1, 0, -1, "", java.util.Optional.of(new Automation.Trigger(new DeviceId(new UUID(5, 5)), 0, 25,
				Automation.Direction.FALLING)), java.util.Optional.of(new Automation.Action(Automation.ActionKind.GENERATOR, true)));
		CompoundTag raw = new CompoundTag();
		ListTag list = new ListTag();
		list.add(Automation.CODEC.encodeStart(NbtOps.INSTANCE, gen).getOrThrow());
		CompoundTag v2 = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, sample(new UUID(9, 9))).getOrThrow(); // no "action"
		list.add(v2);
		CompoundTag badKind = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, gen).getOrThrow();
		badKind.putString("id", new UUID(8, 8).toString());
		badKind.getCompoundOrEmpty("action").putString("kind", "LAUNCH_ROCKET");
		list.add(badKind);
		raw.put("automations", list);
		raw.putInt("schema_version", 2);
		AutomationSavedData data = AutomationSavedData.parse(AutomationSavedData.parse(raw).write());
		assertEquals(2, data.all().size());
		assertEquals(1, data.quarantined(), "an unknown action kind is kept aside, never run");
		assertEquals(gen, data.find(new UUID(4, 4)));
		assertEquals(Automation.Action.PULSE, data.find(new UUID(9, 9)).act(), "an entry from before actions is a pulse");
		assertEquals(16, AutomationSavedData.SCHEMA_VERSION);
	}

	@Test
	void batteryActionsSurviveAndBadModesNeverRun() {
		CompoundTag raw = new CompoundTag();
		ListTag list = new ListTag();
		java.util.List<Automation> made = new java.util.ArrayList<>();
		int n = 0;
		for (dev.nextech.core.energy.StorageMode mode : dev.nextech.core.energy.StorageMode.values()) {
			Automation a = new Automation(new UUID(20, n++), new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.REPEAT, 200, 10,
					true, Automation.State.SCHEDULED, 400, 0, -1, "", java.util.Optional.empty(), java.util.Optional.of(Automation.Action.battery(mode)));
			made.add(a);
			list.add(Automation.CODEC.encodeStart(NbtOps.INSTANCE, a).getOrThrow());
		}
		// written by schema 3: a generator action without battery_mode, and a pulse without any action
		CompoundTag v3 = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, new Automation(new UUID(30, 1), new UUID(1, 2), "Alex",
				new DeviceId(new UUID(3, 4)), 0, Automation.Mode.REPEAT, 200, 10, true, Automation.State.SCHEDULED, 400, 0, -1, "",
				java.util.Optional.empty(), java.util.Optional.of(new Automation.Action(Automation.ActionKind.GENERATOR, false)))).getOrThrow();
		v3.getCompoundOrEmpty("action").remove("battery_mode");
		list.add(v3);
		CompoundTag badMode = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, made.getFirst()).getOrThrow();
		badMode.putString("id", new UUID(40, 1).toString());
		badMode.getCompoundOrEmpty("action").putString("battery_mode", "OVERCHARGE");
		list.add(badMode);
		raw.put("automations", list);
		raw.putInt("schema_version", 3);
		AutomationSavedData data = AutomationSavedData.parse(AutomationSavedData.parse(raw).write());
		for (Automation a : made) {
			assertEquals(a, data.find(a.id()), "a battery action keeps its mode: " + a.act().battery());
		}
		assertEquals(new Automation.Action(Automation.ActionKind.GENERATOR, false), data.find(new UUID(30, 1)).act(), "schema 3 data reads unchanged");
		assertNull(data.find(new UUID(40, 1)));
		assertEquals(1, data.quarantined(), "an invalid battery mode is kept aside, never run");
		assertEquals(AutomationSavedData.SCHEMA_VERSION, AutomationSavedData.parse(raw).write().getIntOr("schema_version", 0));
	}

	@Test
	void redstoneActionsSurviveAndBadModesNeverRun() {
		CompoundTag raw = new CompoundTag();
		ListTag list = new ListTag();
		java.util.List<Automation> made = new java.util.ArrayList<>();
		int n = 0;
		for (dev.nextech.mod.content.energy.RedstoneControl mode : dev.nextech.mod.content.energy.RedstoneControl.values()) {
			Automation a = new Automation(new UUID(50, n++), new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.REPEAT, 200, 10,
					true, Automation.State.SCHEDULED, 400, 0, -1, "", java.util.Optional.empty(), java.util.Optional.of(Automation.Action.redstone(mode)));
			made.add(a);
			CompoundTag tag = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, a).getOrThrow();
			assertEquals(mode.name(), tag.getCompoundOrEmpty("action").getStringOr("redstone_mode", ""), "stored by name");
			list.add(tag);
		}
		// written by schema 4: a battery and a switch action; neither gains a redstone_mode when written again
		Automation v4battery = new Automation(new UUID(60, 1), new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.REPEAT, 200, 10,
				true, Automation.State.SCHEDULED, 400, 0, -1, "", java.util.Optional.empty(),
				java.util.Optional.of(Automation.Action.battery(dev.nextech.core.energy.StorageMode.INPUT_ONLY)));
		Automation v4switch = new Automation(new UUID(60, 2), new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.ONCE, 0, 10,
				true, Automation.State.SCHEDULED, 400, 0, -1, "", java.util.Optional.empty(),
				java.util.Optional.of(new Automation.Action(Automation.ActionKind.SWITCH, false)));
		for (Automation a : java.util.List.of(v4battery, v4switch)) {
			CompoundTag tag = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, a).getOrThrow();
			assertEquals(java.util.Optional.empty(), tag.getCompoundOrEmpty("action").getString("redstone_mode"), "no redstone_mode for " + a.act().kind());
			list.add(tag);
		}
		// a redstone action without its mode is not guessed (not IGNORE): kept aside
		CompoundTag noMode = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, made.get(1)).getOrThrow();
		noMode.putString("id", new UUID(70, 1).toString());
		noMode.getCompoundOrEmpty("action").remove("redstone_mode");
		list.add(noMode);
		CompoundTag badMode = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, made.get(1)).getOrThrow();
		badMode.putString("id", new UUID(70, 2).toString());
		badMode.getCompoundOrEmpty("action").putString("redstone_mode", "TOGGLE");
		list.add(badMode);
		CompoundTag lowerCase = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, made.get(1)).getOrThrow();
		lowerCase.putString("id", new UUID(70, 3).toString());
		lowerCase.getCompoundOrEmpty("action").putString("redstone_mode", "on_when_powered");
		list.add(lowerCase);
		raw.put("automations", list);
		raw.putInt("schema_version", 4);
		AutomationSavedData data = AutomationSavedData.parse(AutomationSavedData.parse(raw).write());
		for (Automation a : made) {
			assertEquals(a, data.find(a.id()), "a redstone action keeps its mode: " + a.act().redstone());
		}
		assertEquals(v4battery, data.find(v4battery.id()), "schema 4 battery action reads unchanged");
		assertEquals(v4switch, data.find(v4switch.id()), "schema 4 switch action reads unchanged");
		assertNull(data.find(new UUID(70, 1)));
		assertNull(data.find(new UUID(70, 2)));
		assertNull(data.find(new UUID(70, 3)));
		assertEquals(3, data.quarantined(), "a missing or unknown redstone mode is kept aside, never run");
		assertEquals(AutomationSavedData.SCHEMA_VERSION, AutomationSavedData.parse(raw).write().getIntOr("schema_version", 0));
	}

	@Test
	void messageActionsSurviveAndBadTextsNeverRun() {
		CompoundTag raw = new CompoundTag();
		ListTag list = new ListTag();
		Automation alarm = new Automation(new UUID(80, 1), new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.ON_SIGNAL, 0, 10,
				true, Automation.State.SCHEDULED, -1, 0, -1, "", java.util.Optional.of(new Automation.Trigger(new DeviceId(new UUID(5, 5)), 2, 50,
				Automation.Direction.FALLING)), java.util.Optional.of(Automation.Action.message("Someone is at the door")));
		CompoundTag tag = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, alarm).getOrThrow();
		assertEquals("Someone is at the door", tag.getCompoundOrEmpty("action").getStringOr("text", ""));
		assertEquals(java.util.Optional.empty(), tag.getCompoundOrEmpty("action").getString("redstone_mode"), "only its own field");
		list.add(tag);
		// a redstone action (schema 5) is written without a text, and reads unchanged
		Automation v5 = new Automation(new UUID(80, 2), new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.REPEAT, 200, 10,
				true, Automation.State.SCHEDULED, 400, 0, -1, "", java.util.Optional.empty(),
				java.util.Optional.of(Automation.Action.redstone(dev.nextech.mod.content.energy.RedstoneControl.OFF_WHEN_POWERED)));
		CompoundTag v5tag = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, v5).getOrThrow();
		assertEquals(java.util.Optional.empty(), v5tag.getCompoundOrEmpty("action").getString("text"));
		list.add(v5tag);
		// no text, an empty one, a too long one, formatting codes, a newline: kept aside, never run
		String[] bad = {null, "", "x".repeat(Automation.MAX_MESSAGE + 1), "\u00a7cRed alert", "two\nlines", " padded "};
		for (int n = 0; n < bad.length; n++) {
			CompoundTag b = tag.copy();
			b.putString("id", new UUID(90, n).toString());
			if (bad[n] == null) {
				b.getCompoundOrEmpty("action").remove("text");
			} else {
				b.getCompoundOrEmpty("action").putString("text", bad[n]);
			}
			list.add(b);
		}
		raw.put("automations", list);
		raw.putInt("schema_version", 5);
		AutomationSavedData data = AutomationSavedData.parse(AutomationSavedData.parse(raw).write());
		assertEquals(alarm, data.find(alarm.id()));
		assertEquals(v5, data.find(v5.id()), "schema 5 data reads unchanged");
		assertEquals(bad.length, data.quarantined(), "every bad text is kept aside");
		assertEquals(2, data.all().size());
		assertEquals(AutomationSavedData.SCHEMA_VERSION, AutomationSavedData.parse(raw).write().getIntOr("schema_version", 0));
		// the rules, also for automations made in code
		assertNull(alarm.problem());
		assertNotNull(new Automation(new UUID(80, 3), new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.REPEAT, 200, 10,
				true, Automation.State.SCHEDULED, 400, 0, -1, "", java.util.Optional.empty(), java.util.Optional.of(Automation.Action.message(""))).problem());
		assertEquals(true, Automation.validMessage("x".repeat(Automation.MAX_MESSAGE)));
	}

	@Test
	void switchAndBreakerTriggersSurviveAndBadFiltersNeverRun() {
		CompoundTag raw = new CompoundTag();
		ListTag list = new ListTag();
		java.util.List<Automation> made = new java.util.ArrayList<>();
		int n = 0;
		for (Automation.Mode mode : java.util.List.of(Automation.Mode.ON_SWITCH, Automation.Mode.ON_BREAKER)) {
			for (Automation.Change change : Automation.Change.values()) {
				Automation a = new Automation(new UUID(100, n++), new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 0, mode, 0, 10, true,
						Automation.State.SCHEDULED, -1, 0, -1, "", java.util.Optional.of(Automation.Trigger.transition(new DeviceId(new UUID(5, 5)), change)),
						java.util.Optional.of(Automation.Action.message("Changed")));
				assertNull(a.problem());
				made.add(a);
				CompoundTag tag = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, a).getOrThrow();
				assertEquals(change.name(), tag.getCompoundOrEmpty("trigger").getStringOr("change", ""), "stored by name");
				list.add(tag);
			}
		}
		// a battery trigger (schema 6) is written without a change and reads unchanged
		Automation v6 = new Automation(new UUID(110, 1), new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.ON_BATTERY, 0, 10,
				true, Automation.State.SCHEDULED, -1, 0, -1, "", java.util.Optional.of(new Automation.Trigger(new DeviceId(new UUID(5, 5)), 0, 25,
				Automation.Direction.FALLING)), java.util.Optional.empty());
		CompoundTag v6tag = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, v6).getOrThrow();
		assertEquals(java.util.Optional.empty(), v6tag.getCompoundOrEmpty("trigger").getString("change"));
		list.add(v6tag);
		// no filter, an unknown filter, an unknown trigger type: kept aside, never run
		CompoundTag noChange = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, made.getFirst()).getOrThrow();
		noChange.putString("id", new UUID(120, 1).toString());
		noChange.getCompoundOrEmpty("trigger").remove("change");
		list.add(noChange);
		CompoundTag badChange = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, made.getFirst()).getOrThrow();
		badChange.putString("id", new UUID(120, 2).toString());
		badChange.getCompoundOrEmpty("trigger").putString("change", "FLICKER");
		list.add(badChange);
		CompoundTag badMode = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, made.getFirst()).getOrThrow();
		badMode.putString("id", new UUID(120, 3).toString());
		badMode.putString("mode", "ON_LAMP");
		list.add(badMode);
		raw.put("automations", list);
		raw.putInt("schema_version", 6);
		AutomationSavedData data = AutomationSavedData.parse(AutomationSavedData.parse(raw).write());
		for (Automation a : made) {
			assertEquals(a, data.find(a.id()), a.mode() + " " + a.trigger().orElseThrow().change());
		}
		assertEquals(v6, data.find(v6.id()), "schema 6 data reads unchanged");
		assertEquals(3, data.quarantined(), "a missing or unknown filter or trigger type is kept aside");
		assertEquals(AutomationSavedData.SCHEMA_VERSION, AutomationSavedData.parse(raw).write().getIntOr("schema_version", 0));
		// the filter matches the transition
		assertEquals(true, Automation.Change.OPEN.matches(false));
		assertEquals(false, Automation.Change.OPEN.matches(true));
		assertEquals(true, Automation.Change.CLOSE.matches(true));
		assertEquals(true, Automation.Change.ANY.matches(false) && Automation.Change.ANY.matches(true));
	}

	@Test
	void breakerActionsSurvive() {
		CompoundTag raw = new CompoundTag();
		ListTag list = new ListTag();
		java.util.List<Automation> made = new java.util.ArrayList<>();
		for (boolean reset : new boolean[] {true, false}) {
			Automation a = new Automation(new UUID(130, reset ? 1 : 0), new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.ON_BREAKER,
					0, 10, true, Automation.State.SCHEDULED, -1, 0, -1, "", java.util.Optional.of(Automation.Trigger.transition(new DeviceId(new UUID(5, 5)),
					Automation.Change.OPEN)), java.util.Optional.of(new Automation.Action(Automation.ActionKind.BREAKER, reset)));
			assertNull(a.problem());
			made.add(a);
			CompoundTag tag = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, a).getOrThrow();
			assertEquals("BREAKER", tag.getCompoundOrEmpty("action").getStringOr("kind", ""));
			assertEquals(java.util.Optional.empty(), tag.getCompoundOrEmpty("action").getString("redstone_mode"));
			assertEquals(java.util.Optional.empty(), tag.getCompoundOrEmpty("action").getString("text"));
			list.add(tag);
		}
		raw.put("automations", list);
		raw.putInt("schema_version", 7);
		AutomationSavedData data = AutomationSavedData.parse(AutomationSavedData.parse(raw).write());
		for (Automation a : made) {
			assertEquals(a, data.find(a.id()), "reset " + a.act().on());
		}
		assertEquals(0, data.quarantined());
		assertEquals(AutomationSavedData.SCHEMA_VERSION, AutomationSavedData.parse(raw).write().getIntOr("schema_version", 0));
	}

	@Test
	void presenceTriggersSurviveAndNeedAFilter() {
		CompoundTag raw = new CompoundTag();
		ListTag list = new ListTag();
		java.util.List<Automation> made = new java.util.ArrayList<>();
		int n = 0;
		for (Automation.Change change : Automation.Change.values()) {
			Automation a = new Automation(new UUID(140, n++), new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.ON_PRESENCE, 0, 10,
					true, Automation.State.SCHEDULED, -1, 0, -1, "", java.util.Optional.of(Automation.Trigger.transition(new DeviceId(new UUID(5, 5)), change)),
					java.util.Optional.of(Automation.Action.message("Someone at the door")));
			assertNull(a.problem());
			made.add(a);
			list.add(Automation.CODEC.encodeStart(NbtOps.INSTANCE, a).getOrThrow());
		}
		CompoundTag noFilter = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, made.getFirst()).getOrThrow();
		noFilter.putString("id", new UUID(150, 1).toString());
		noFilter.getCompoundOrEmpty("trigger").remove("change");
		list.add(noFilter);
		raw.put("automations", list);
		raw.putInt("schema_version", 8);
		AutomationSavedData data = AutomationSavedData.parse(AutomationSavedData.parse(raw).write());
		for (Automation a : made) {
			assertEquals(a, data.find(a.id()));
		}
		assertNull(data.find(new UUID(150, 1)));
		assertEquals(1, data.quarantined(), "a presence trigger without a filter is kept aside");
		assertEquals(AutomationSavedData.SCHEMA_VERSION, AutomationSavedData.parse(raw).write().getIntOr("schema_version", 0));
		assertEquals(true, Automation.Mode.ON_PRESENCE.event() && Automation.Mode.ON_PRESENCE.transition());
	}

	@Test
	void delaysAndPendingActionsSurviveAndBadOnesNeverRun() {
		Automation delayed = sample(new UUID(160, 1)).withDelay(600);
		assertNull(delayed.problem());
		assertNotNull(sample(new UUID(160, 2)).withDelay(-1).problem(), "a negative delay is refused");
		assertNotNull(sample(new UUID(160, 2)).withDelay(Automation.MAX_DELAY + 1).problem(), "above an hour is refused");
		assertNull(sample(new UUID(160, 2)).withDelay(Automation.MAX_DELAY).problem());
		// schema 9 data (no delay) reads as delay 0
		CompoundTag old = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, sample(new UUID(160, 3))).getOrThrow();
		old.remove("delay");
		assertEquals(0, Automation.CODEC.parse(NbtOps.INSTANCE, old).getOrThrow().delay(), "older data: no delay");
		CompoundTag tooLong = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, delayed).getOrThrow();
		assertEquals(600, tooLong.getLongOr("delay", -1));
		tooLong.putLong("delay", Automation.MAX_DELAY + 5);
		tooLong.putString("id", new UUID(160, 4).toString());
		// pending actions: a good one, and corrupt ones
		PendingAction good = new PendingAction(7, delayed.id(), delayed.owner(), 1000, 1600, delayed.target(), delayed.action(), delayed.channel(),
				delayed.pulse());
		assertNull(good.problem());
		assertTrue(good.matches(delayed));
		assertTrue(good.matches(delayed.withDelay(0)), "it compares the target and action, not the delay");
		CompoundTag goodTag = (CompoundTag) PendingAction.CODEC.encodeStart(NbtOps.INSTANCE, good).getOrThrow();
		CompoundTag early = goodTag.copy();
		early.putLong("seq", 8);
		early.putLong("due", 900); // due before it fired
		CompoundTag far = goodTag.copy();
		far.putLong("seq", 9);
		far.putLong("due", 1000 + Automation.MAX_DELAY + 1);
		CompoundTag orphan = goodTag.copy();
		orphan.putLong("seq", 10);
		orphan.putString("automation", new UUID(170, 1).toString());
		CompoundTag duplicate = goodTag.copy();
		CompoundTag garbage = new CompoundTag();
		garbage.putString("seq", "lots");
		ListTag automations = new ListTag();
		automations.add(Automation.CODEC.encodeStart(NbtOps.INSTANCE, delayed).getOrThrow());
		automations.add(tooLong);
		ListTag pending = new ListTag();
		for (CompoundTag t : new CompoundTag[] {goodTag, early, far, orphan, duplicate, garbage}) {
			pending.add(t);
		}
		CompoundTag raw = new CompoundTag();
		raw.putInt("schema_version", 10);
		raw.put("automations", automations);
		raw.put("pending", pending);
		raw.putLong("next_seq", 8);
		AutomationSavedData data = AutomationSavedData.parse(AutomationSavedData.parse(raw).write());
		assertEquals(java.util.List.of(good), data.pending(), "only the valid pending action is kept, unchanged");
		assertNull(data.find(new UUID(160, 4)), "a delay above the limit is quarantined");
		assertEquals(6, data.quarantined(), "too long a delay, early, far, orphan, duplicate and garbage are kept aside");
		assertEquals(AutomationSavedData.SCHEMA_VERSION, AutomationSavedData.parse(raw).write().getIntOr("schema_version", 0));
		assertTrue(AutomationSavedData.parse(raw).write().getLongOr("next_seq", 0) >= 8, "numbers are never reused");
	}

	@Test
	void rulesMatchTheLimits() {
		assertNull(sample(new UUID(1, 1)).problem());
		Automation slow = new Automation(new UUID(1, 1), new UUID(1, 2), "", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.REPEAT,
				Automation.MAX_INTERVAL + 1, 10, true, Automation.State.SCHEDULED, 5, 0, -1, "", java.util.Optional.empty(), java.util.Optional.empty());
		assertNotNull(slow.problem());
		Automation longPulse = new Automation(new UUID(1, 1), new UUID(1, 2), "", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.ONCE,
				0, 201, true, Automation.State.SCHEDULED, 5, 0, -1, "", java.util.Optional.empty(), java.util.Optional.empty());
		assertNotNull(longPulse.problem());
	}

	@Test
	void bankActionsSurviveAndOlderBatteryActionsStayPerCell() {
		CompoundTag raw = new CompoundTag();
		ListTag list = new ListTag();
		List<Automation> made = new ArrayList<>();
		int n = 0;
		for (dev.nextech.core.energy.StorageMode mode : dev.nextech.core.energy.StorageMode.values()) {
			Automation a = new Automation(new UUID(80, n++), new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.REPEAT, 200, 10,
					true, Automation.State.SCHEDULED, 400, 0, -1, "", java.util.Optional.empty(), java.util.Optional.of(Automation.Action.bank(mode)));
			made.add(a);
			list.add(Automation.CODEC.encodeStart(NbtOps.INSTANCE, a).getOrThrow());
		}
		// written by schema 13: a per-cell battery action; read by schema 14 it stays BATTERY (never a bank action)
		Automation v13 = new Automation(new UUID(81, 1), new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.REPEAT, 200, 10,
				true, Automation.State.SCHEDULED, 400, 0, -1, "", java.util.Optional.empty(),
				java.util.Optional.of(Automation.Action.battery(dev.nextech.core.energy.StorageMode.OUTPUT_ONLY)));
		list.add(Automation.CODEC.encodeStart(NbtOps.INSTANCE, v13).getOrThrow());
		// an unknown kind is kept aside, never guessed
		CompoundTag unknown = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, made.getFirst()).getOrThrow();
		unknown.putString("id", new UUID(82, 1).toString());
		unknown.getCompoundOrEmpty("action").putString("kind", "BATTERY_GROUP");
		list.add(unknown);
		raw.put("automations", list);
		raw.putInt("schema_version", 13);
		AutomationSavedData data = AutomationSavedData.parse(AutomationSavedData.parse(raw).write());
		for (Automation a : made) {
			assertEquals(a, data.find(a.id()), "a bank action keeps its kind and mode");
			assertEquals(Automation.ActionKind.BATTERY_BANK, data.find(a.id()).act().kind());
		}
		assertEquals(Automation.ActionKind.BATTERY, data.find(new UUID(81, 1)).act().kind(), "older battery actions stay per cell");
		assertEquals(v13, data.find(new UUID(81, 1)));
		assertNull(data.find(new UUID(82, 1)));
		assertEquals(1, data.quarantined());
		assertEquals(16, AutomationSavedData.SCHEMA_VERSION);
	}

	@Test
	void featureAutomationsSurviveASaveAndBadOnesAreKeptAside() {
		dev.nextech.api.device.DeviceId door = new dev.nextech.api.device.DeviceId(new UUID(9, 1));
		FeatureRef lock = new FeatureRef("lock", "open");
		Automation a = new Automation(new UUID(9, 9), new UUID(9, 2), "o", door, 0, Automation.Mode.ON_FEATURE, 0, 10, true, Automation.State.SCHEDULED, -1, 0, -1, "",
				java.util.Optional.of(Automation.Trigger.feature(door, new FeatureRef("tank", ""), 30, Automation.Direction.RISING)),
				java.util.Optional.of(Automation.Action.feature(lock)), 0, java.util.Optional.of(new Condition(Condition.Kind.FEATURE_IS, java.util.Optional.of(door), 0,
						java.util.Optional.of(lock))), java.util.Optional.of(new Condition(Condition.Kind.FEATURE_BELOW, java.util.Optional.of(door), 5,
						java.util.Optional.of(new FeatureRef("tank", "")))));
		CompoundTag saved = new CompoundTag();
		net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
		CompoundTag good = (CompoundTag) Automation.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, a).getOrThrow();
		list.add(good); // its device type is registered nowhere here: the mod that adds it is not installed
		String[][] broken = {{"trigger", "feature"}, {"action", "feature"}, {"condition", "feature"}};
		for (int i = 0; i < broken.length; i++) {
			CompoundTag bad = good.copy();
			bad.putString("id", new UUID(9, 10 + i).toString());
			bad.getCompoundOrEmpty(broken[i][0]).remove(broken[i][1]);
			list.add(bad);
		}
		saved.put("automations", list);
		AutomationSavedData data = AutomationSavedData.parse(saved);
		assertEquals(java.util.List.of(a), data.all(), "read as written");
		assertEquals(3, data.quarantined(), "without its feature it is kept aside, never run");
	}
}
