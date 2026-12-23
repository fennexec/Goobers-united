package dev.nextech.mod.automation;

import dev.nextech.api.device.DeviceId;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConditionTest {
	private static final DeviceId SOURCE = new DeviceId(new UUID(7, 7));

	private static Automation with(UUID id, Optional<Condition> c) {
		return new Automation(id, new UUID(1, 2), "Alex", new DeviceId(new UUID(3, 4)), 0, Automation.Mode.REPEAT, 200, 10, true,
				Automation.State.SCHEDULED, 400, 0, -1, "", Optional.empty(), Optional.of(Automation.Action.message("Hello")), 0, c);
	}

	@Test
	void batteryBoundariesAreExact() {
		Condition atLeast = new Condition(Condition.Kind.BATTERY_AT_LEAST, SOURCE, 20);
		Condition below = new Condition(Condition.Kind.BATTERY_BELOW, SOURCE, 20);
		assertTrue(atLeast.batteryHolds(20_000, 100_000), "exactly 20 % is at least 20 %");
		assertFalse(atLeast.batteryHolds(19_999, 100_000));
		assertTrue(below.batteryHolds(19_999, 100_000));
		assertFalse(below.batteryHolds(20_000, 100_000), "exactly 20 % is not below 20 %");
		Condition full = new Condition(Condition.Kind.BATTERY_AT_LEAST, SOURCE, 100);
		assertTrue(full.batteryHolds(100_000, 100_000) && !full.batteryHolds(99_999, 100_000), "100 %: only full");
		assertTrue(new Condition(Condition.Kind.BATTERY_AT_LEAST, SOURCE, 1).batteryHolds(1_000, 100_000));
		assertFalse(new Condition(Condition.Kind.BATTERY_AT_LEAST, SOURCE, 1).batteryHolds(999, 100_000));
	}

	@Test
	void thresholdsAreChecked() {
		assertNull(new Condition(Condition.Kind.BATTERY_BELOW, SOURCE, 1).problem());
		assertNull(new Condition(Condition.Kind.BATTERY_BELOW, SOURCE, 100).problem());
		assertNotNull(new Condition(Condition.Kind.BATTERY_BELOW, SOURCE, 0).problem());
		assertNotNull(new Condition(Condition.Kind.BATTERY_AT_LEAST, SOURCE, 101).problem());
		assertNull(new Condition(Condition.Kind.SWITCH_OPEN, SOURCE, 0).problem());
		assertNotNull(new Condition(Condition.Kind.PRESENCE_SOMEONE, SOURCE, 5).problem(), "only batteries take a percentage");
		assertNotNull(with(new UUID(1, 1), Optional.of(new Condition(Condition.Kind.BATTERY_BELOW, SOURCE, 0))).problem(), "the automation refuses it too");
	}

	@Test
	void fuelBoundariesAndTheDayNightBoundary() {
		long max = dev.nextech.mod.content.energy.GeneratorBlockEntity.MAX_FUEL;
		Condition atLeast = new Condition(Condition.Kind.FUEL_AT_LEAST, SOURCE, 25);
		Condition below = new Condition(Condition.Kind.FUEL_BELOW, SOURCE, 25);
		assertTrue(atLeast.percentHolds(max / 4, max) && !below.percentHolds(max / 4, max), "exactly 25 %");
		assertTrue(!atLeast.percentHolds(max / 4 - 1, max) && below.percentHolds(max / 4 - 1, max), "one FE below");
		assertTrue(below.percentHolds(0, max) && !atLeast.percentHolds(0, max), "empty is 0 %");
		assertTrue(new Condition(Condition.Kind.FUEL_AT_LEAST, SOURCE, 100).percentHolds(max, max), "full is 100 %");
		// day: time of day 0 to 11,999; night 12,000 to 23,999; whole days wrap
		assertTrue(Condition.isDay(java.util.OptionalLong.empty(), 0));
		assertTrue(Condition.isDay(java.util.OptionalLong.empty(), 11_999));
		assertFalse(Condition.isDay(java.util.OptionalLong.empty(), 12_000));
		assertFalse(Condition.isDay(java.util.OptionalLong.empty(), 23_999));
		assertTrue(Condition.isDay(java.util.OptionalLong.empty(), 24_000), "the next day");
		assertFalse(Condition.isDay(java.util.OptionalLong.empty(), 24_000 * 5 + 12_500));
		// a dimension with a fixed time uses it, not the level's clock (the Nether: 18,000; the End: 6,000)
		assertFalse(Condition.isDay(java.util.OptionalLong.of(18_000), 1_000), "the Nether is night");
		assertTrue(Condition.isDay(java.util.OptionalLong.of(6_000), 13_000), "the End is day");
		// the time kinds have no device; the device kinds need one
		assertNull(Condition.time(true).problem());
		assertNotNull(new Condition(Condition.Kind.DAY, SOURCE, 0).problem(), "a time condition with a device");
		assertNotNull(new Condition(Condition.Kind.BREAKER_TRIPPED, Optional.empty(), 0).problem(), "a breaker condition without one");
		assertNotNull(new Condition(Condition.Kind.FUEL_BELOW, SOURCE, 0).problem());
		assertNotNull(new Condition(Condition.Kind.FUEL_BELOW, SOURCE, 101).problem());
		assertNotNull(new Condition(Condition.Kind.BREAKER_CLOSED, SOURCE, 5).problem());
	}

	@Test
	void newKindsMalformedAreQuarantined() {
		ListTag list = new ListTag();
		Automation night = with(new UUID(40, 1), Optional.of(Condition.time(false)));
		CompoundTag tag = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, night).getOrThrow();
		assertFalse(tag.getCompoundOrEmpty("condition").contains("source"), "no device stored for the time of day");
		list.add(tag);
		CompoundTag dayWithDevice = tag.copy();
		dayWithDevice.putString("id", new UUID(40, 2).toString());
		dayWithDevice.getCompoundOrEmpty("condition").putString("source", new UUID(9, 9).toString());
		CompoundTag fuelNoPercent = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE,
				with(new UUID(40, 3), Optional.of(new Condition(Condition.Kind.FUEL_BELOW, SOURCE, 20)))).getOrThrow();
		fuelNoPercent.getCompoundOrEmpty("condition").remove("threshold");
		CompoundTag breakerNoDevice = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE,
				with(new UUID(40, 4), Optional.of(new Condition(Condition.Kind.BREAKER_TRIPPED, SOURCE, 0)))).getOrThrow();
		breakerNoDevice.getCompoundOrEmpty("condition").remove("source");
		list.add(dayWithDevice);
		list.add(fuelNoPercent);
		list.add(breakerNoDevice);
		CompoundTag raw = new CompoundTag();
		raw.put("automations", list);
		raw.putInt("schema_version", 11);
		AutomationSavedData data = AutomationSavedData.parse(AutomationSavedData.parse(raw).write());
		assertEquals(night, data.find(night.id()));
		assertEquals(3, data.quarantined(), "a time condition with a device, fuel without a percentage, a breaker without a device");
		assertEquals(AutomationSavedData.SCHEMA_VERSION, AutomationSavedData.parse(raw).write().getIntOr("schema_version", 0));
	}

	@Test
	void conditionsSurviveOlderDataHasNoneAndBadOnesAreQuarantined() {
		ListTag list = new ListTag();
		java.util.List<Automation> made = new java.util.ArrayList<>();
		int n = 0;
		for (Condition.Kind kind : Condition.Kind.values()) {
			Condition cond = kind.needsSource() ? new Condition(kind, Optional.of(SOURCE), kind.percent() ? 35 : 0,
					!kind.family().equals("FEATURE") ? Optional.empty() : Optional.of(new FeatureRef("x", kind.percent() ? "" : "on"))) : Condition.time(kind == Condition.Kind.DAY);
			Automation a = with(new UUID(10, n++), Optional.of(cond));
			made.add(a);
			list.add(Automation.CODEC.encodeStart(NbtOps.INSTANCE, a).getOrThrow());
		}
		// written by schema 10: no condition at all
		CompoundTag v10 = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, with(new UUID(20, 1), Optional.empty())).getOrThrow();
		assertFalse(v10.contains("condition"), "no condition: nothing written");
		list.add(v10);
		CompoundTag base = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, made.getFirst()).getOrThrow();
		CompoundTag unknown = base.copy();
		unknown.putString("id", new UUID(30, 1).toString());
		unknown.getCompoundOrEmpty("condition").putString("kind", "RAINING");
		CompoundTag badPercent = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, made.get(2)).getOrThrow();
		badPercent.putString("id", new UUID(30, 2).toString());
		badPercent.getCompoundOrEmpty("condition").putInt("threshold", 150);
		CompoundTag noSource = base.copy();
		noSource.putString("id", new UUID(30, 3).toString());
		noSource.getCompoundOrEmpty("condition").remove("source");
		CompoundTag garbage = base.copy();
		garbage.putString("id", new UUID(30, 4).toString());
		garbage.putString("condition", "yes");
		for (CompoundTag t : new CompoundTag[] {unknown, badPercent, noSource, garbage}) {
			list.add(t);
		}
		CompoundTag raw = new CompoundTag();
		raw.put("automations", list);
		raw.putInt("schema_version", 10);
		AutomationSavedData data = AutomationSavedData.parse(AutomationSavedData.parse(raw).write());
		for (Automation a : made) {
			assertEquals(a, data.find(a.id()), a.condition().orElseThrow().kind().name());
		}
		assertEquals(Optional.empty(), data.find(new UUID(20, 1)).condition(), "schema 10 data: no condition");
		assertEquals(4, data.quarantined(), "an unknown kind, a bad percentage, no source, garbage: kept aside, never run without it");
		assertEquals(AutomationSavedData.SCHEMA_VERSION, AutomationSavedData.parse(raw).write().getIntOr("schema_version", 0));
	}

	private static Automation with2(UUID id, Optional<Condition> first, Optional<Condition> second) {
		return with(id, first).withAndCondition(second);
	}

	@Test
	void twoConditionsRoundTripAndOlderDataHasNoSecond() {
		Condition night = Condition.time(false);
		Condition fuel = new Condition(Condition.Kind.FUEL_BELOW, SOURCE, 40);
		Automation both = with2(new UUID(40, 1), Optional.of(night), Optional.of(fuel));
		Automation secondOnly = with2(new UUID(40, 2), Optional.empty(), Optional.of(new Condition(Condition.Kind.SWITCH_OPEN, SOURCE, 0)));
		Automation one = with(new UUID(40, 3), Optional.of(night));
		Automation none = with(new UUID(40, 4), Optional.empty());
		assertEquals(java.util.List.of(night, fuel), both.conditions(), "in order: if, then and if");
		assertEquals(1, secondOnly.conditions().size());
		assertTrue(none.conditions().isEmpty());
		ListTag list = new ListTag();
		for (Automation a : new Automation[] {both, secondOnly, one, none}) {
			CompoundTag tag = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, a).getOrThrow();
			assertEquals(a.andCondition().isPresent(), tag.contains("and_condition"), "and_condition written only when set");
			assertEquals(a, Automation.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow(), "round trip");
			list.add(tag);
		}
		CompoundTag raw = new CompoundTag();
		raw.put("automations", list);
		raw.putInt("schema_version", AutomationSavedData.SCHEMA_VERSION);
		AutomationSavedData data = AutomationSavedData.parse(AutomationSavedData.parse(raw).write());
		for (Automation a : new Automation[] {both, secondOnly, one, none}) {
			assertEquals(a, data.find(a.id()));
		}
		assertEquals(0, data.quarantined());
		// written by schema 12 (one condition or none, no and_condition): read unchanged, no second condition
		CompoundTag v12 = new CompoundTag();
		ListTag old = new ListTag();
		old.add(Automation.CODEC.encodeStart(NbtOps.INSTANCE, one).getOrThrow());
		old.add(Automation.CODEC.encodeStart(NbtOps.INSTANCE, none).getOrThrow());
		v12.put("automations", old);
		v12.putInt("schema_version", 12);
		AutomationSavedData migrated = AutomationSavedData.parse(v12);
		assertEquals(one, migrated.find(one.id()));
		assertEquals(Optional.of(night), migrated.find(one.id()).condition());
		assertEquals(Optional.empty(), migrated.find(one.id()).andCondition(), "old data: no second condition");
		assertEquals(none, migrated.find(none.id()));
		assertEquals(0, migrated.quarantined());
		assertEquals(16, migrated.write().getIntOr("schema_version", 0));
	}

	@Test
	void aMalformedSecondConditionIsQuarantinedNeverDropped() {
		Automation good = with2(new UUID(50, 1), Optional.of(Condition.time(true)), Optional.of(new Condition(Condition.Kind.BATTERY_AT_LEAST, SOURCE, 20)));
		CompoundTag base = (CompoundTag) Automation.CODEC.encodeStart(NbtOps.INSTANCE, good).getOrThrow();
		ListTag list = new ListTag();
		list.add(base.copy());
		String[] what = {"unknown kind", "bad percentage", "no source", "time with a device", "garbage"};
		for (int k = 0; k < what.length; k++) {
			CompoundTag t = base.copy();
			t.putString("id", new UUID(51, k).toString());
			CompoundTag c = t.getCompoundOrEmpty("and_condition");
			switch (k) {
				case 0 -> c.putString("kind", "RAINING");
				case 1 -> c.putInt("threshold", 0);
				case 2 -> c.remove("source");
				case 3 -> {
					c.putString("kind", "NIGHT");
					c.putInt("threshold", 0);
				}
				default -> t.putString("and_condition", "yes");
			}
			list.add(t);
		}
		CompoundTag raw = new CompoundTag();
		raw.put("automations", list);
		raw.putInt("schema_version", 13);
		AutomationSavedData data = AutomationSavedData.parse(AutomationSavedData.parse(raw).write());
		assertEquals(good, data.find(good.id()), "the valid one is kept");
		for (int k = 0; k < what.length; k++) {
			assertNull(data.find(new UUID(51, k)), what[k] + ": never loaded without its second condition");
		}
		assertEquals(what.length, data.quarantined(), "kept aside, not discarded");
		// the automation refuses a bad second condition as well
		assertNotNull(with2(new UUID(52, 1), Optional.empty(), Optional.of(new Condition(Condition.Kind.FUEL_AT_LEAST, SOURCE, 101))).problem());
		assertNotNull(with2(new UUID(52, 2), Optional.empty(), Optional.of(new Condition(Condition.Kind.DAY, SOURCE, 0))).problem());
	}
}
