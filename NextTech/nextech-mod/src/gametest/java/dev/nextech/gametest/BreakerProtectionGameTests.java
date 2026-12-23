package dev.nextech.gametest;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.automation.Automation;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.CircuitBreakerBlockEntity;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.RedstoneControl;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import dev.nextech.mod.energy.BreakerConfig;
import dev.nextech.mod.energy.BreakerState;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.DeviceManagerApp;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Configurable breaker protection: a per-breaker trip threshold, manual or automatic reset, the
 * automatic reset's delay, its load re-check and its bounded attempts (then a lockout), kept with the
 * breaker's trip state; set in the Devices app by its owner or an operator.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class BreakerProtectionGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static Automations automations() {
		return Automations.get().orElseThrow();
	}

	private static DeviceManager devices() {
		return NexTechRuntime.devices().orElseThrow();
	}

	private static EnergyWorld energy() {
		return NexTechRuntime.energy().orElseThrow();
	}

	private static Runnable bound(GameTestHelper helper, BlockPos relative, AtomicReference<DeviceId> out) {
		return () -> {
			Optional<DeviceId> id = helper.getBlockEntity(relative, DeviceHostBlockEntity.class).deviceId();
			check(helper, id.isPresent(), "host at " + relative + " not bound yet");
			out.set(id.get());
		};
	}

	private static Runnable inGrid(GameTestHelper helper, AtomicReference<DeviceId> id) {
		return () -> check(helper, energy().node(id.get()).isPresent(), "not in the grid yet");
	}

	private static void owned(GameTestHelper helper, BlockPos pos, Block block, UUID owner) {
		helper.setBlock(pos, block);
		helper.getBlockEntity(pos, DeviceHostBlockEntity.class).setPendingOwner(owner);
	}

	private static BreakerState state(AtomicReference<DeviceId> b) {
		return energy().breakerState(b.get(), CircuitBreakerBlockEntity.STATE);
	}

	private static long now() {
		return automations().now();
	}

	private static String text(AppView view) {
		StringBuilder out = new StringBuilder(view.title()).append('\n');
		for (AppView.Line line : view.lines()) {
			line.spans().forEach(s -> out.append(s.text()));
			line.buttons().forEach(b -> out.append(" [").append(b.label()).append(b.enabled() ? "" : "-").append(']'));
			out.append('\n');
		}
		view.fields().forEach(f -> out.append("field ").append(f.id()).append('=').append(f.value()).append('\n'));
		return out.toString();
	}

	/**
	 * Generators (128 FE/t each) into the breaker, then a battery that takes all they give. The first
	 * is west of the cable, the others around it.
	 *
	 * @return the generators other than the first (remove them to lower the load to 128 FE/t)
	 */
	private static List<BlockPos> circuit(GameTestHelper helper, BlockPos breaker, UUID owner, int generators) {
		BlockPos cable = breaker.west();
		List<BlockPos> extra = List.of(cable.above(), cable.below(), cable.north()).subList(0, generators - 1);
		helper.setBlock(cable, EnergyContent.REINFORCED_CABLE);
		TestPower.generator(helper, cable.west());
		extra.forEach(p -> TestPower.generator(helper, p));
		owned(helper, breaker, EnergyContent.CIRCUIT_BREAKER, owner);
		helper.setBlock(breaker.east(), EnergyContent.REINFORCED_CABLE);
		helper.setBlock(breaker.east(2), EnergyContent.BATTERY);
		return extra;
	}

	private static Automation watcher(UUID owner, DeviceId breaker, Automation.Change change, DeviceId target) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, Automation.Mode.ON_BREAKER, 0, 10, true, Automation.State.SCHEDULED, -1, 0,
				-1, "", Optional.of(Automation.Trigger.transition(breaker, change)), Optional.of(Automation.Action.redstone(RedstoneControl.IGNORE)));
	}

	private static void cleanup(UUID owner) {
		automations().of(owner).forEach(a -> automations().delete(a.id()));
	}

	// ------------------------------------------------------------------ the Devices app: threshold, policy, validation, permission

	@GameTest(maxTicks = 900, environment = "nextech-gametest:isolated_breaker_protection")
	public void theDevicesAppConfiguresProtectionForItsOwnerOnly(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos breaker = new BlockPos(2, 1, 2);
		BlockPos lap = new BlockPos(2, 1, 6);
		BlockPos gen = new BlockPos(6, 1, 6);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> g = new AtomicReference<>();
		AtomicReference<AppSession> session = new AtomicReference<>();
		LaptopApp dm = LaptopApps.find(DeviceManagerApp.ID).orElseThrow();
		List<BlockPos> extra = circuit(helper, breaker, me, 2); // 256 FE/t: below the default 512
		owned(helper, lap, NetworkContent.LAPTOP, me);
		owned(helper, gen, EnergyContent.GENERATOR, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, breaker, b))
				.thenWaitUntil(bound(helper, gen, g))
				.thenWaitUntil(bound(helper, lap, new AtomicReference<>()))
				.thenWaitUntil(inGrid(helper, b))
				.thenIdle(60)
				.thenExecute(() -> {
					check(helper, !state(b).tripped() && state(b).config().isEmpty(), "256 FE/t under the default 512: closed, no settings yet");
					session.set(new AppSession(owner, helper.getBlockEntity(lap, LaptopBlockEntity.class), DeviceManagerApp.ID));
					dm.act(session.get(), "open:" + b.get().uuid(), Map.of());
					String page = text(dm.view(session.get()));
					check(helper, page.contains("Trips at 512 FE/t for 20 ticks (server default)") && page.contains("Reset manual")
							&& (page.contains("Load 256 FE/t") || page.contains("Load not measured")) && page.contains("[Settings]")
							&& !page.contains("field "), "the default page:\n" + page);
					dm.act(session.get(), "brk:settings", Map.of());
					String form = text(dm.view(session.get()));
					check(helper, form.contains("field threshold=512") && form.contains("field delay=200") && form.contains("field retries=3")
							&& form.contains("[Done]") && form.contains("[Manual-]"), "the settings view:\n" + form);
					// malformed and out-of-range settings are refused and change nothing
					List<Map<String, String>> bad = List.of(
							Map.of("threshold", "15", "delay", "200", "retries", "3"), Map.of("threshold", "1025", "delay", "200", "retries", "3"),
							Map.of("threshold", "abc", "delay", "200", "retries", "3"), Map.of("threshold", "", "delay", "200", "retries", "3"),
							Map.of("threshold", "300", "delay", "19", "retries", "3"), Map.of("threshold", "300", "delay", "72001", "retries", "3"),
							Map.of("threshold", "300", "delay", "200", "retries", "0"), Map.of("threshold", "300", "delay", "200", "retries", "11"),
							Map.of("threshold", "300"));
					for (Map<String, String> fields : bad) {
						dm.act(session.get(), "brk:set", fields);
						check(helper, !session.get().feedbackOk() && state(b).config().isEmpty(), "refused " + fields + ": " + session.get().feedback());
					}
					dm.act(session.get(), "brk:policy:SOMETIMES", Map.of());
					check(helper, !session.get().feedbackOk() && state(b).config().isEmpty(), "an unknown policy is refused");
					// a stranger reads, but cannot change
					AppSession theirs = new AppSession(stranger, helper.getBlockEntity(lap, LaptopBlockEntity.class), DeviceManagerApp.ID);
					dm.act(theirs, "open:" + b.get().uuid(), Map.of());
					check(helper, text(dm.view(theirs)).contains("[Settings-]"), "the stranger's Settings button is off");
					dm.act(theirs, "brk:settings", Map.of());
					check(helper, !theirs.feedbackOk() && !text(dm.view(theirs)).contains("field threshold"), "no form for a stranger");
					dm.act(theirs, "brk:set", Map.of("threshold", "100", "delay", "40", "retries", "2"));
					check(helper, !theirs.feedbackOk() && state(b).config().isEmpty(), "a stranger's settings are refused");
					dm.act(theirs, "brk:policy:AUTO", Map.of());
					check(helper, !theirs.feedbackOk() && state(b).config().isEmpty(), "a stranger's policy is refused");
					// forged ids and the wrong device type
					AppSession forged = new AppSession(owner, helper.getBlockEntity(lap, LaptopBlockEntity.class), DeviceManagerApp.ID);
					dm.act(forged, "open:" + UUID.randomUUID(), Map.of());
					dm.act(forged, "brk:set", Map.of("threshold", "100", "delay", "40", "retries", "2"));
					check(helper, !forged.feedbackOk(), "no breaker behind a forged id");
					dm.act(forged, "open:" + g.get().uuid(), Map.of());
					dm.act(forged, "brk:set", Map.of("threshold", "100", "delay", "40", "retries", "2"));
					check(helper, !forged.feedbackOk() && forged.feedback().contains("does not have that setting"), "a generator: " + forged.feedback());
					// the owner lowers the threshold below the load: it trips by overload
					dm.act(session.get(), "brk:set", Map.of("threshold", "200", "delay", "40", "retries", "2"));
					check(helper, session.get().feedbackOk() && state(b).config().equals(Optional.of(new BreakerConfig(200, false, 40, 2))),
							"saved: " + session.get().feedback() + " " + state(b));
					check(helper, text(dm.view(session.get())).contains("Trips at 200 FE/t for 20 ticks") && !text(dm.view(session.get())).contains("field "),
							"back on the page after saving");
					check(helper, energy().node(b.get()).map(n -> energy().breakerSettings(n).tripThreshold()).orElse(0L) == 200, "the grid has 200");
				})
				.thenWaitUntil(() -> check(helper, state(b).tripped() && state(b).reason() == BreakerState.Reason.OVERLOAD && state(b).load() == 256,
						"256 FE/t >= 200: tripped by overload: " + state(b)))
				// manual policy: it stays tripped
				.thenIdle(100)
				.thenExecute(() -> {
					check(helper, state(b).tripped() && state(b).resetAt() == -1, "manual: still tripped, nothing planned");
					dm.act(session.get(), "brk:policy:AUTO", Map.of());
					check(helper, session.get().feedbackOk() && state(b).resetAt() == now() + 40, "automatic: an attempt in 40 ticks: " + state(b));
					String page = text(dm.view(session.get()));
					check(helper, page.contains("Reset automatic after 2 s, 2 attempts") && page.contains("Next automatic attempt in 2 s (0 of 2 used)")
							&& page.contains("Load none (open)") && page.contains("Trips at 200 FE/t"), "the page:\n" + page);
				})
				// the overload remains (256 FE/t could cross): each attempt is deferred, then it locks out
				.thenWaitUntil(() -> check(helper, state(b).lockedOut(), "locked out: " + state(b)))
				.thenExecute(() -> {
					check(helper, state(b).tripped() && state(b).attempts() == 2, "two attempts, both deferred: " + state(b));
					check(helper, text(dm.view(session.get())).contains("LOCKED OUT after 2 automatic attempts"), "the page shows the lockout");
					helper.setBlock(extra.getFirst(), Blocks.AIR); // 128 FE/t now: safe, but locked out waits for a hand
				})
				.thenIdle(100)
				.thenExecute(() -> {
					check(helper, state(b).tripped() && state(b).lockedOut(), "locked out until a hand resets it");
					dm.act(session.get(), "brk:reset", Map.of());
					check(helper, !state(b).tripped() && !state(b).lockedOut() && state(b).attempts() == 0
							&& state(b).config().equals(Optional.of(new BreakerConfig(200, true, 40, 2))), "reset by hand: a fresh start, settings kept");
				})
				.thenIdle(60)
				.thenExecute(() -> check(helper, !state(b).tripped(), "128 FE/t < 200: stays closed"))
				.thenSucceed();
	}

	// ------------------------------------------------------------------ automatic reset: waits for the load, resets once

	@GameTest(maxTicks = 600, environment = "nextech-gametest:isolated_breaker_protection")
	public void anAutomaticResetWaitsForTheOverloadToEndThenResetsOnce(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos breaker = new BlockPos(2, 1, 2);
		BlockPos sw = new BlockPos(2, 1, 6);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<UUID> any = new AtomicReference<>();
		AtomicReference<UUID> resets = new AtomicReference<>();
		AtomicLong trippedAt = new AtomicLong();
		List<BlockPos> extra = circuit(helper, breaker, me, 4); // 512 FE/t
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, breaker, b))
				.thenWaitUntil(bound(helper, sw, s))
				.thenWaitUntil(inGrid(helper, b))
				.thenExecute(() -> {
					check(helper, energy().configureBreaker(b.get(), new BreakerConfig(512, true, 40, 5)) == EnergyWorld.ActionResult.DONE, "configured");
					check(helper, energy().configureBreaker(b.get(), new BreakerConfig(512, true, 40, 5)) == EnergyWorld.ActionResult.UNCHANGED, "same again");
					Automation a = watcher(me, b.get(), Automation.Change.ANY, s.get());
					Automation r = watcher(me, b.get(), Automation.Change.CLOSE, s.get());
					any.set(a.id());
					resets.set(r.id());
					automations().put(a);
					automations().put(r);
				})
				.thenWaitUntil(() -> check(helper, state(b).tripped(), "tripped by the overload"))
				.thenExecute(() -> {
					trippedAt.set(state(b).trippedAt());
					check(helper, state(b).resetAt() == trippedAt.get() + 40, "the attempt planned after the delay: " + state(b));
				})
				.thenWaitUntil(() -> check(helper, state(b).attempts() == 1, "the first attempt came"))
				.thenExecute(() -> {
					check(helper, state(b).tripped() && state(b).resetAt() >= trippedAt.get() + 80, "512 FE/t could still cross: deferred: " + state(b));
					check(helper, automations().find(any.get()).orElseThrow().runs() == 1, "a deferral is no transition: only the trip fired");
					extra.forEach(p -> helper.setBlock(p, Blocks.AIR)); // 128 FE/t now
				})
				.thenWaitUntil(() -> check(helper, !state(b).tripped(), "reset automatically once the overload ended"))
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, state(b).attempts() == 2 && state(b).lastAutoReset() >= 0 && state(b).resetAt() == -1, "counted: " + state(b));
					check(helper, automations().find(any.get()).orElseThrow().runs() == 2 && automations().find(resets.get()).orElseThrow().runs() == 1,
							"one trip and one reset event, no duplicates: " + automations().find(any.get()).orElseThrow().runs() + "/"
									+ automations().find(resets.get()).orElseThrow().runs());
				})
				.thenIdle(60)
				.thenExecute(() -> {
					check(helper, !state(b).tripped(), "128 FE/t: stays closed");
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ the bounded retry: an overload the estimate cannot see

	/**
	 * A charged battery feeds a lamp (32 FE/t) through a breaker set to 16 FE/t. The estimate counts no
	 * battery output, so each attempt closes the breaker; the real load trips it again 20 ticks later.
	 * After its two attempts it locks out instead of cycling for ever.
	 */
	@GameTest(maxTicks = 600, environment = "nextech-gametest:isolated_breaker_retry")
	public void aRepeatedOverloadUsesItsAttemptsThenLocksOut(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos bat = new BlockPos(1, 1, 2);
		BlockPos breaker = new BlockPos(2, 1, 2);
		BlockPos lamp = new BlockPos(3, 1, 2);
		BlockPos sw = new BlockPos(2, 1, 6);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<UUID> resets = new AtomicReference<>();
		helper.setBlock(bat, EnergyContent.BATTERY);
		owned(helper, breaker, EnergyContent.CIRCUIT_BREAKER, me);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, breaker, b))
				.thenWaitUntil(bound(helper, sw, s))
				.thenWaitUntil(inGrid(helper, b))
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(bat, BatteryBlockEntity.class).capabilities()
						.get(NexTechCapabilities.ENERGY_STORAGE).isPresent(), "storage"))
				.thenExecute(() -> {
					((SimpleEnergyStorage) helper.getBlockEntity(bat, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE)
							.orElseThrow()).restore(200_000, 0);
					check(helper, energy().configureBreaker(b.get(), new BreakerConfig(16, true, 20, 2)) == EnergyWorld.ActionResult.DONE, "configured");
					Automation r = watcher(me, b.get(), Automation.Change.CLOSE, s.get());
					resets.set(r.id());
					automations().put(r);
				})
				.thenWaitUntil(() -> check(helper, state(b).lockedOut(), "locked out after its attempts: " + state(b)))
				.thenExecute(() -> {
					check(helper, state(b).tripped() && state(b).attempts() == 2, "two automatic resets, then the lockout: " + state(b));
					check(helper, automations().find(resets.get()).orElseThrow().runs() == 2, "each automatic reset was one event: "
							+ automations().find(resets.get()).orElseThrow().runs());
				})
				.thenIdle(120)
				.thenExecute(() -> {
					check(helper, state(b).tripped() && state(b).lockedOut() && state(b).attempts() == 2, "no endless cycle: " + state(b));
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ a pending reset across unloads; nothing while dormant

	@GameTest(maxTicks = 600, environment = "nextech-gametest:chunk_isolated_breaker_protection")
	public void aPendingResetSurvivesUnloadsAndNothingResetsWhileDormant(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos breaker = new BlockPos(3, 1, 3);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<BreakerState> pending = new AtomicReference<>();
		List<BlockPos> extra = circuit(helper, breaker, me, 4);
		Runnable unload = () -> {
			devices().chunkUnloaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(breaker)));
			energy().markDirty(b.get()); // as the live listener reports a real unload: the grid drops the node
		};
		Runnable load = () -> {
			devices().chunkLoaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(breaker)));
			energy().markDirty(b.get());
		};
		helper.startSequence()
				.thenWaitUntil(bound(helper, breaker, b))
				.thenWaitUntil(inGrid(helper, b))
				.thenExecute(() -> check(helper, energy().configureBreaker(b.get(), new BreakerConfig(512, true, 100, 3)) == EnergyWorld.ActionResult.DONE,
						"configured"))
				.thenWaitUntil(() -> check(helper, state(b).tripped() && state(b).resetAt() > 0, "tripped, an attempt planned"))
				.thenExecute(() -> {
					pending.set(state(b));
					// the stored form holds the plan: written and read as on disk
					DeviceStateSavedData data = helper.getLevel().getServer().overworld().getDataStorage().computeIfAbsent(DeviceStateSavedData.TYPE);
					check(helper, DeviceStateSavedData.parse(data.write()).get(b.get(), CircuitBreakerBlockEntity.STATE).equals(pending.get()),
							"the pending reset is saved");
					unload.run();
				})
				.thenWaitUntil(() -> check(helper, energy().node(b.get()).isEmpty()
						&& devices().find(b.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "dormant, out of the grid"))
				.thenIdle(10)
				.thenExecute(load)
				.thenWaitUntil(inGrid(helper, b))
				.thenExecute(() -> check(helper, state(b).equals(pending.get()) && now() < pending.get().resetAt(),
						"loaded again before its time: still tripped, the same plan, no early reset"))
				.thenExecute(() -> {
					extra.forEach(p -> helper.setBlock(p, Blocks.AIR));
					unload.run();
				})
				.thenWaitUntil(() -> check(helper, energy().node(b.get()).isEmpty(), "dormant again"))
				.thenWaitUntil(() -> check(helper, now() > pending.get().resetAt() + 20, "past the planned attempt"))
				.thenExecute(() -> {
					check(helper, state(b).equals(pending.get()), "dormant: not reset, not touched: " + state(b));
					check(helper, devices().find(b.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "not loaded for it");
					load.run();
				})
				.thenWaitUntil(() -> check(helper, !state(b).tripped(), "loaded: the due attempt re-checks the load (128 FE/t) and resets"))
				.thenExecute(() -> check(helper, state(b).attempts() == 1 && state(b).config().equals(pending.get().config()), "counted, settings kept"))
				.thenSucceed();
	}

	// ------------------------------------------------------------------ automation: a Breaker reset ends a lockout; loop policy kept

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_breaker_protection")
	public void anAutomationResetEndsALockoutAndStartsNothing(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos breaker = new BlockPos(2, 1, 2);
		BlockPos sw = new BlockPos(2, 1, 6);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<UUID> any = new AtomicReference<>();
		AtomicReference<UUID> act = new AtomicReference<>();
		List<BlockPos> extra = circuit(helper, breaker, me, 4);
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, breaker, b))
				.thenWaitUntil(bound(helper, sw, s))
				.thenWaitUntil(inGrid(helper, b))
				.thenExecute(() -> {
					energy().configureBreaker(b.get(), new BreakerConfig(512, true, 20, 1));
					Automation a = watcher(me, b.get(), Automation.Change.ANY, s.get());
					any.set(a.id());
					automations().put(a);
				})
				.thenWaitUntil(() -> check(helper, state(b).lockedOut(), "one attempt, deferred: locked out"))
				.thenExecute(() -> {
					check(helper, automations().find(any.get()).orElseThrow().runs() == 1, "only the trip fired");
					extra.forEach(p -> helper.setBlock(p, Blocks.AIR));
					Automation x = new Automation(UUID.randomUUID(), me, "test", b.get(), 0, Automation.Mode.ONCE, 0, 10, true, Automation.State.SCHEDULED,
							now() + 25, 0, -1, "", Optional.empty(), Optional.of(new Automation.Action(Automation.ActionKind.BREAKER, true)));
					act.set(x.id());
					automations().put(x);
				})
				.thenWaitUntil(() -> check(helper, automations().find(act.get()).orElseThrow().state() == Automation.State.DONE, "the action ran"))
				.thenIdle(25)
				.thenExecute(() -> {
					check(helper, automations().find(act.get()).orElseThrow().last().equals("breaker reset"), "recorded");
					check(helper, !state(b).tripped() && !state(b).lockedOut() && state(b).attempts() == 0, "an automation's reset is a hand's: " + state(b));
					check(helper, automations().find(any.get()).orElseThrow().runs() == 1, "its own reset started nothing (loop policy kept)");
					cleanup(me);
				})
				.thenSucceed();
	}
}
