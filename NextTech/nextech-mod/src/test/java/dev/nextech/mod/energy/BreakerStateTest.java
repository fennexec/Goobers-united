package dev.nextech.mod.energy;

import dev.nextech.api.id.NamespacedId;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.Optional;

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
	void automaticResetPlansAttemptsCountsThemAndLocksOut() {
		BreakerConfig auto = new BreakerConfig(512, true, 100, 2);
		BreakerState configured = BreakerState.CLOSED.withConfig(auto, 0);
		BreakerState tripped = configured.trippedByOverload(1000, 600);
		assertEquals(1100, tripped.resetAt(), "the first attempt after the delay");
		assertFalse(tripped.attemptDue(1099));
		assertTrue(tripped.attemptDue(1100));
		// the overload remains at the attempt: counted, next one after the delay
		BreakerState deferred = tripped.deferred(1100);
		assertTrue(deferred.tripped() && deferred.attempts() == 1 && deferred.resetAt() == 1200 && !deferred.lockedOut());
		// it is gone at the next attempt: closed, counted, the episode goes on
		BreakerState reset = deferred.resetAutomatically(1200);
		assertTrue(!reset.tripped() && reset.attempts() == 2 && reset.lastAutoReset() == 1200 && reset.config().equals(Optional.of(auto)));
		// a trip soon after: the attempts are used up: locked out, nothing planned
		BreakerState locked = reset.trippedByOverload(1300, 600);
		assertTrue(locked.lockedOut() && locked.resetAt() == -1 && locked.tripped());
		assertFalse(locked.attemptDue(1_000_000));
		// a trip after a stable minute: a new episode
		BreakerState fresh = reset.trippedByOverload(1200 + BreakerState.STABLE_TICKS + 1, 600);
		assertTrue(!fresh.lockedOut() && fresh.attempts() == 0 && fresh.resetAt() > 0);
		// by hand: everything starts again, the settings stay
		assertEquals(BreakerState.CLOSED.withConfig(auto, 0), locked.resetByHand());
		BreakerState hand = locked.resetByHand().trippedByHand(2000);
		assertTrue(hand.reason() == BreakerState.Reason.MANUAL && hand.resetAt() == -1 && hand.config().equals(Optional.of(auto)));
		assertFalse(hand.attemptDue(1_000_000), "manual trips never reset by themselves");
		// manual policy: an overload trip waits for a hand
		BreakerState manual = BreakerState.CLOSED.withConfig(auto.withAutoReset(false), 0).trippedByOverload(1000, 600);
		assertTrue(manual.resetAt() == -1 && !manual.lockedOut());
		// switching a tripped breaker to automatic plans an attempt from now; to manual cancels it
		assertEquals(5100, manual.withConfig(auto, 5000).resetAt());
		assertEquals(-1, tripped.withConfig(auto.withAutoReset(false), 1050).resetAt());
		// a higher retry limit gives a locked-out breaker its remaining attempts
		BreakerState unlocked = locked.withConfig(auto.withTiming(100, 5), 1400);
		assertTrue(!unlocked.lockedOut() && unlocked.resetAt() == 1500);
	}

	@Test
	void schemaOneDataReadsUnchangedAndIsWrittenAsTwo() {
		dev.nextech.api.device.DeviceId id = new dev.nextech.api.device.DeviceId(java.util.UUID.randomUUID());
		CompoundTag entry = new CompoundTag();
		entry.putString("id", id.toString());
		entry.putString("type", TYPE.toString());
		entry.putInt("version", 1);
		entry.put("data", tag(true, "overload", 10, 600));
		ListTag states = new ListTag();
		states.add(entry);
		CompoundTag raw = new CompoundTag();
		raw.putInt("schema_version", 1);
		raw.put("states", states);
		DeviceStateSavedData store = DeviceStateSavedData.parse(raw);
		BreakerState read = store.get(id, BreakerState.spec(TYPE));
		assertEquals(BreakerState.overload(10, 600), read, "the trip is kept");
		assertTrue(read.config().isEmpty() && read.resetAt() == -1 && !read.lockedOut(), "no settings: the server default applies");
		assertEquals(BreakerConfig.serverDefault(), read.settings());
		assertEquals(512, read.settings().threshold(), "the existing default threshold");
		assertFalse(read.settings().autoReset(), "manual, as the server's default");
		CompoundTag written = (CompoundTag) store.write().getListOrEmpty("states").getFirst();
		assertEquals(2, written.getIntOr("version", 0), "migrated to schema 2");
	}

	@Test
	void settingsAndResetProgressRoundTripAndBadOnesAreRejected() {
		DeviceStateSavedData store = DeviceStateSavedData.parse(new CompoundTag());
		dev.nextech.api.device.DeviceId id = new dev.nextech.api.device.DeviceId(java.util.UUID.randomUUID());
		var spec = BreakerState.spec(TYPE);
		BreakerState pending = BreakerState.CLOSED.withConfig(new BreakerConfig(300, true, 400, 4), 0).trippedByOverload(1000, 350).deferred(1400);
		store.put(id, spec, pending);
		assertEquals(pending, DeviceStateSavedData.parse(store.write()).get(id, spec), "a pending reset survives a save");
		// a bad config is ignored (the defaults protect), the trip is kept
		CompoundTag badConfig = tag(true, "overload", 10, 600);
		CompoundTag config = new CompoundTag();
		config.putLong("threshold", 5);
		config.putBoolean("auto_reset", true);
		config.putInt("delay", 100);
		config.putInt("retries", 3);
		badConfig.put("config", config);
		BreakerState lenient = BreakerState.CODEC.parse(NbtOps.INSTANCE, badConfig).getOrThrow();
		assertTrue(lenient.tripped() && lenient.config().isEmpty(), "threshold 5: settings dropped, trip kept");
		// inconsistent automatic reset state is rejected
		CompoundTag closedPending = tag(false, "none", -1, 0);
		closedPending.putLong("reset_at", 50);
		CompoundTag manualLocked = tag(true, "manual", 10, 0);
		manualLocked.putBoolean("locked_out", true);
		CompoundTag lockedPending = tag(true, "overload", 10, 600);
		lockedPending.putBoolean("locked_out", true);
		lockedPending.putLong("reset_at", 50);
		CompoundTag tooMany = tag(true, "overload", 10, 600);
		tooMany.putInt("attempts", 99);
		for (CompoundTag bad : new CompoundTag[]{closedPending, manualLocked, lockedPending, tooMany}) {
			assertFalse(decodes(bad), "must reject " + bad);
		}
		// the settings' bounds
		assertTrue(new BreakerConfig(16, true, 20, 1).problem() == null && new BreakerConfig(1_000_000_000L, false, 72_000, 10).problem() == null);
		for (BreakerConfig bad : new BreakerConfig[]{new BreakerConfig(15, true, 20, 1), new BreakerConfig(16, true, 19, 1),
				new BreakerConfig(16, true, 72_001, 1), new BreakerConfig(16, true, 20, 0), new BreakerConfig(16, true, 20, 11)}) {
			assertFalse(bad.problem() == null, "must reject " + bad);
		}
		assertEquals(1024, new BreakerConfig(5000, false, 20, 1).effectiveThreshold(), "never above the capacity: it always protects");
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
