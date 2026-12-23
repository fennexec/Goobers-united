package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.automation.Automation;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.automation.Condition;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.PowerSwitchBlock;
import dev.nextech.mod.content.energy.RedstoneControl;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.laptop.RedstoneAutomationApp;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * The added condition sources: a circuit breaker tripped/closed, a generator's stored fuel at
 * least/below a percentage, and day/night where the automation's target is; read when the action is
 * about to run; unavailable never true.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class ExpandedConditionGameTests {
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

	private static long now() {
		return automations().now();
	}

	private static Runnable bound(GameTestHelper helper, BlockPos relative, AtomicReference<DeviceId> out) {
		return () -> {
			Optional<DeviceId> id = helper.getBlockEntity(relative, DeviceHostBlockEntity.class).deviceId();
			check(helper, id.isPresent(), "host at " + relative + " not bound yet");
			out.set(id.get());
		};
	}

	private static Runnable inGrid(GameTestHelper helper, AtomicReference<DeviceId> id) {
		return () -> check(helper, energy().node(id.get()).isPresent(), "in the grid");
	}

	private static void owned(GameTestHelper helper, BlockPos pos, Block block, UUID owner) {
		helper.setBlock(pos, block);
		helper.getBlockEntity(pos, DeviceHostBlockEntity.class).setPendingOwner(owner);
	}

	private static Optional<Automation> find(UUID id) {
		return id == null ? Optional.empty() : automations().find(id);
	}

	private static String last(AtomicReference<UUID> id) {
		return find(id.get()).map(Automation::last).orElse("(gone)");
	}

	private static Automation once(UUID owner, DeviceId target, long delay, Condition c) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, Automation.Mode.ONCE, 0, 10, true, Automation.State.SCHEDULED, now() + 2, 0, -1,
				"", Optional.empty(), Optional.of(new Automation.Action(Automation.ActionKind.SWITCH, true)), delay, Optional.ofNullable(c));
	}

	private static Runnable run(UUID owner, AtomicReference<DeviceId> target, long delay, Supplier<Condition> c, AtomicReference<UUID> out) {
		return () -> {
			Automation a = once(owner, target.get(), delay, c.get());
			out.set(a.id());
			automations().put(a);
		};
	}

	private static Runnable finished(GameTestHelper helper, AtomicReference<UUID> id) {
		return () -> check(helper, find(id.get()).map(a -> a.state() != Automation.State.SCHEDULED && !a.last().startsWith("action waits")).orElse(false),
				"finished: " + last(id));
	}

	private static boolean closed(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(PowerSwitchBlock.CLOSED);
	}

	private static void open(GameTestHelper helper, BlockPos pos) {
		PowerSwitchBlock.setClosed(helper.getLevel(), helper.absolutePos(pos), false);
	}

	private static GeneratorBlockEntity generator(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockEntity(pos, GeneratorBlockEntity.class);
	}

	private static void cleanup(UUID owner) {
		automations().of(owner).forEach(a -> automations().delete(a.id()));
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

	// ------------------------------------------------------------------ breaker

	@GameTest(maxTicks = 500, environment = "nextech-gametest:isolated_expanded_conditions")
	public void breakerConditionsReadItsTripState(GameTestHelper helper) {
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = UUID.randomUUID();
		BlockPos out = new BlockPos(1, 1, 1);
		BlockPos brk = new BlockPos(3, 1, 1);
		BlockPos theirs = new BlockPos(5, 1, 1);
		BlockPos hand = new BlockPos(1, 1, 4);
		AtomicReference<DeviceId> o = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> t = new AtomicReference<>();
		AtomicReference<DeviceId> h = new AtomicReference<>();
		AtomicReference<UUID> a = new AtomicReference<>();
		AtomicReference<UUID> watcher = new AtomicReference<>();
		owned(helper, out, EnergyContent.POWER_SWITCH, me);
		owned(helper, brk, EnergyContent.CIRCUIT_BREAKER, me);
		owned(helper, theirs, EnergyContent.CIRCUIT_BREAKER, stranger.getUUID());
		owned(helper, hand, EnergyContent.POWER_SWITCH, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, out, o))
				.thenWaitUntil(bound(helper, brk, b))
				.thenWaitUntil(bound(helper, theirs, t))
				.thenWaitUntil(bound(helper, hand, h))
				.thenWaitUntil(inGrid(helper, b))
				.thenWaitUntil(inGrid(helper, t))
				.thenExecute(() -> {
					// a watcher of the breaker: reading the condition must not look like a trip or reset
					Automation w = new Automation(UUID.randomUUID(), me, "test", h.get(), 0, Automation.Mode.ON_BREAKER, 0, 10, true,
							Automation.State.SCHEDULED, -1, 0, -1, "", Optional.of(Automation.Trigger.transition(b.get(), Automation.Change.ANY)),
							Optional.of(Automation.Action.redstone(RedstoneControl.IGNORE)));
					watcher.set(w.id());
					automations().put(w);
				})
				.thenExecute(run(me, o, 0, () -> new Condition(Condition.Kind.BREAKER_TRIPPED, b.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("skipped: condition not met (breaker closed)") && !closed(helper, out)
							&& find(a.get()).orElseThrow().state() == Automation.State.MISSED, "tripped? no: skipped, missed: " + last(a));
				})
				.thenExecute(run(me, o, 0, () -> new Condition(Condition.Kind.BREAKER_CLOSED, b.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("switch turned on"), "closed? yes: " + last(a));
					open(helper, out);
					check(helper, energy().tripBreaker(b.get()) == EnergyWorld.ActionResult.DONE, "tripped");
				})
				.thenIdle(25) // past the watcher's gap
				.thenExecute(run(me, o, 0, () -> new Condition(Condition.Kind.BREAKER_TRIPPED, b.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("switch turned on"), "tripped? yes: " + last(a));
					open(helper, out);
				})
				.thenExecute(run(me, o, 0, () -> new Condition(Condition.Kind.BREAKER_CLOSED, b.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("skipped: condition not met (breaker tripped)"), "closed? no: " + last(a));
					check(helper, energy().breakerState(b.get(), dev.nextech.mod.content.energy.CircuitBreakerBlockEntity.STATE).tripped(),
							"reading it changed nothing");
					check(helper, find(watcher.get()).orElseThrow().runs() == 1, "the watcher saw only the one real trip");
				})
				// another player's breaker: unavailable, not closed
				.thenExecute(run(me, o, 0, () -> new Condition(Condition.Kind.BREAKER_CLOSED, t.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("skipped: condition unavailable (source not its owner's)") && !closed(helper, out), "not yours: " + last(a));
					// replaced: a new breaker (new id, closed) at the same place
					helper.setBlock(brk, Blocks.AIR);
					owned(helper, brk, EnergyContent.CIRCUIT_BREAKER, me);
				})
				.thenIdle(5)
				.thenExecute(run(me, o, 0, () -> new Condition(Condition.Kind.BREAKER_CLOSED, b.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("skipped: condition unavailable (source missing)") && !closed(helper, out), "replaced: " + last(a));
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ generator fuel

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_expanded_conditions")
	public void fuelConditionsReadStoredFuel(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos out = new BlockPos(1, 1, 1);
		BlockPos quarter = new BlockPos(3, 1, 1);
		BlockPos less = new BlockPos(5, 1, 1);
		BlockPos empty = new BlockPos(1, 1, 4);
		BlockPos bat = new BlockPos(3, 1, 4);
		AtomicReference<DeviceId> o = new AtomicReference<>();
		AtomicReference<DeviceId> q = new AtomicReference<>();
		AtomicReference<DeviceId> l = new AtomicReference<>();
		AtomicReference<DeviceId> e = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<UUID> a = new AtomicReference<>();
		owned(helper, out, EnergyContent.POWER_SWITCH, me);
		owned(helper, quarter, EnergyContent.GENERATOR, me);
		owned(helper, less, EnergyContent.GENERATOR, me);
		owned(helper, empty, EnergyContent.GENERATOR, me);
		owned(helper, bat, EnergyContent.BATTERY, me);
		long max = GeneratorBlockEntity.MAX_FUEL;
		helper.startSequence()
				.thenWaitUntil(bound(helper, out, o))
				.thenWaitUntil(bound(helper, quarter, q))
				.thenWaitUntil(bound(helper, less, l))
				.thenWaitUntil(bound(helper, empty, e))
				.thenWaitUntil(bound(helper, bat, b))
				.thenWaitUntil(() -> check(helper, generator(helper, quarter).ready() && generator(helper, less).ready() && generator(helper, empty).ready(),
						"ready"))
				.thenExecute(() -> {
					// nothing draws from them (no consumer next to them): the stored fuel stays exact
					generator(helper, quarter).addFuel(max / 4);
					generator(helper, less).addFuel(max / 4 - 1);
					check(helper, generator(helper, quarter).fuel() == max / 4 && generator(helper, less).fuel() == max / 4 - 1, "exact fuel");
				})
				.thenExecute(run(me, o, 0, () -> new Condition(Condition.Kind.FUEL_AT_LEAST, q.get(), 25), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("switch turned on"), "exactly 25 % is at least 25 %: " + last(a));
					open(helper, out);
				})
				.thenExecute(run(me, o, 0, () -> new Condition(Condition.Kind.FUEL_BELOW, q.get(), 25), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> check(helper, last(a).equals("skipped: condition not met (fuel 25%)"), "and not below: " + last(a)))
				.thenExecute(run(me, o, 0, () -> new Condition(Condition.Kind.FUEL_AT_LEAST, l.get(), 25), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> check(helper, last(a).equals("skipped: condition not met (fuel 24%)"), "one FE less is not at least: " + last(a)))
				.thenExecute(run(me, o, 0, () -> new Condition(Condition.Kind.FUEL_BELOW, e.get(), 1), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("switch turned on"), "an empty generator is 0 %: below 1 %: " + last(a));
					open(helper, out);
					generator(helper, quarter).setEnabled(false);
				})
				.thenExecute(run(me, o, 0, () -> new Condition(Condition.Kind.FUEL_AT_LEAST, q.get(), 25), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("switch turned on") && !generator(helper, quarter).isEnabled(),
							"a disabled generator still has its fuel: " + last(a));
					check(helper, generator(helper, quarter).fuel() == max / 4, "reading it changed nothing");
					open(helper, out);
				})
				// a battery named as a generator: unavailable
				.thenExecute(run(me, o, 0, () -> new Condition(Condition.Kind.FUEL_BELOW, b.get(), 50), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("skipped: condition unavailable (source missing)") && !closed(helper, out), "wrong type: " + last(a));
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ day and night

	@GameTest(maxTicks = 200, environment = "nextech-gametest:isolated_expanded_conditions")
	public void dayAndNightAreReadWhereTheTargetIs(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos dayOut = new BlockPos(1, 1, 1);
		BlockPos nightOut = new BlockPos(3, 1, 1);
		AtomicReference<DeviceId> d = new AtomicReference<>();
		AtomicReference<DeviceId> n = new AtomicReference<>();
		AtomicReference<UUID> day = new AtomicReference<>();
		AtomicReference<UUID> night = new AtomicReference<>();
		owned(helper, dayOut, EnergyContent.POWER_SWITCH, me);
		owned(helper, nightOut, EnergyContent.POWER_SWITCH, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, dayOut, d))
				.thenWaitUntil(bound(helper, nightOut, n))
				.thenExecute(() -> {
					// both at the same tick: exactly one holds (the world's clock is not changed here: other tests share it)
					Automation x = once(me, d.get(), 0, Condition.time(true));
					Automation y = once(me, n.get(), 0, Condition.time(false));
					day.set(x.id());
					night.set(y.id());
					automations().put(x);
					automations().put(y);
				})
				.thenWaitUntil(finished(helper, day))
				.thenWaitUntil(finished(helper, night))
				.thenExecute(() -> {
					// a few ticks after they ran: the same half of the day (a boundary is crossed once in 12,000 ticks)
					boolean isDay = Condition.isDay(helper.getLevel().dimensionType().fixedTime(), helper.getLevel().getDayTime());
					String dayResult = last(day);
					String nightResult = last(night);
					check(helper, isDay ? dayResult.equals("switch turned on") && nightResult.equals("skipped: condition not met (day)")
							: nightResult.equals("switch turned on") && dayResult.equals("skipped: condition not met (night)"),
							"the target's level is " + (isDay ? "day" : "night") + ": " + dayResult + " / " + nightResult);
					check(helper, closed(helper, dayOut) == isDay && closed(helper, nightOut) == !isDay, "exactly one switch closed");
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ read when a delay ends

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_expanded_conditions")
	public void delayedActionsReadTheNewConditionsWhenTheyRun(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos out1 = new BlockPos(1, 1, 1);
		BlockPos out2 = new BlockPos(3, 1, 1);
		BlockPos brk = new BlockPos(5, 1, 1);
		BlockPos gen = new BlockPos(1, 1, 4);
		AtomicReference<DeviceId> o1 = new AtomicReference<>();
		AtomicReference<DeviceId> o2 = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> g = new AtomicReference<>();
		AtomicReference<UUID> onTrip = new AtomicReference<>();
		AtomicReference<UUID> onFuel = new AtomicReference<>();
		owned(helper, out1, EnergyContent.POWER_SWITCH, me);
		owned(helper, out2, EnergyContent.POWER_SWITCH, me);
		owned(helper, brk, EnergyContent.CIRCUIT_BREAKER, me);
		owned(helper, gen, EnergyContent.GENERATOR, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, out1, o1))
				.thenWaitUntil(bound(helper, out2, o2))
				.thenWaitUntil(bound(helper, brk, b))
				.thenWaitUntil(bound(helper, gen, g))
				.thenWaitUntil(inGrid(helper, b))
				.thenWaitUntil(() -> check(helper, generator(helper, gen).ready(), "ready"))
				.thenExecute(() -> {
					// both false when they fire (closed breaker, empty generator), true when the delay ends
					Automation x = once(me, o1.get(), 40, new Condition(Condition.Kind.BREAKER_TRIPPED, b.get(), 0));
					Automation y = once(me, o2.get(), 40, new Condition(Condition.Kind.FUEL_AT_LEAST, g.get(), 50));
					onTrip.set(x.id());
					onFuel.set(y.id());
					automations().put(x);
					automations().put(y);
				})
				.thenWaitUntil(() -> check(helper, find(onTrip.get()).map(Automation::runs).orElse(0) == 1
						&& find(onFuel.get()).map(Automation::runs).orElse(0) == 1, "fired"))
				.thenExecute(() -> {
					check(helper, last(onTrip).startsWith("action waits") && last(onFuel).startsWith("action waits"), "both wait");
					energy().tripBreaker(b.get());
					generator(helper, gen).addFuel(GeneratorBlockEntity.MAX_FUEL / 2);
				})
				.thenWaitUntil(finished(helper, onTrip))
				.thenWaitUntil(finished(helper, onFuel))
				.thenExecute(() -> {
					check(helper, last(onTrip).startsWith("switch turned on (delayed") && closed(helper, out1), "tripped during the wait: " + last(onTrip));
					check(helper, last(onFuel).startsWith("switch turned on (delayed") && closed(helper, out2), "fuelled during the wait: " + last(onFuel));
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ unloaded sources

	@GameTest(maxTicks = 300, environment = "nextech-gametest:chunk_isolated_expanded_condition")
	public void unloadedBreakersAndGeneratorsAreUnavailable(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos brk = new BlockPos(2, 1, 2);
		BlockPos gen = new BlockPos(4, 1, 2);
		BlockPos out = new BlockPos(2, 1, 5);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> g = new AtomicReference<>();
		AtomicReference<DeviceId> o = new AtomicReference<>();
		AtomicReference<UUID> a1 = new AtomicReference<>();
		AtomicReference<UUID> a2 = new AtomicReference<>();
		owned(helper, brk, EnergyContent.CIRCUIT_BREAKER, me);
		owned(helper, gen, EnergyContent.GENERATOR, me);
		owned(helper, out, EnergyContent.POWER_SWITCH, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, brk, b))
				.thenWaitUntil(bound(helper, gen, g))
				.thenWaitUntil(bound(helper, out, o))
				.thenExecute(() -> {
					// both would hold (closed breaker, empty generator below 50 %), but both leave the loaded world
					// (as their chunk unloading would do to each; only these two, the target stays)
					devices().hostUnloaded(helper.getLevel(), helper.getBlockEntity(brk, DeviceHostBlockEntity.class));
					devices().hostUnloaded(helper.getLevel(), helper.getBlockEntity(gen, DeviceHostBlockEntity.class));
				})
				.thenExecute(run(me, o, 0, () -> new Condition(Condition.Kind.BREAKER_CLOSED, b.get(), 0), a1))
				.thenWaitUntil(finished(helper, a1))
				.thenExecute(run(me, o, 0, () -> new Condition(Condition.Kind.FUEL_BELOW, g.get(), 50), a2))
				.thenWaitUntil(finished(helper, a2))
				.thenExecute(() -> {
					check(helper, last(a1).equals("skipped: condition unavailable (source unloaded)"), "breaker: " + last(a1));
					check(helper, last(a2).equals("skipped: condition unavailable (source unloaded)"), "generator: " + last(a2));
					check(helper, !closed(helper, out), "nothing done");
					check(helper, devices().find(b.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT))
							&& devices().find(g.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "not loaded for it");
					devices().queueHost(helper.getBlockEntity(brk, DeviceHostBlockEntity.class));
					devices().queueHost(helper.getBlockEntity(gen, DeviceHostBlockEntity.class));
				})
				.thenWaitUntil(() -> check(helper, devices().find(b.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE)), "back"))
				.thenExecute(() -> cleanup(me))
				.thenSucceed();
	}

	// ------------------------------------------------------------------ the editor

	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_expanded_conditions")
	public void theEditorOffersBreakersGeneratorsAndTime(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos out = new BlockPos(1, 1, 1);
		BlockPos brk = new BlockPos(3, 1, 1);
		BlockPos theirs = new BlockPos(5, 1, 1);
		BlockPos gen = new BlockPos(1, 1, 4);
		BlockPos lap = new BlockPos(5, 1, 4);
		AtomicReference<DeviceId> o = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> t = new AtomicReference<>();
		AtomicReference<DeviceId> g = new AtomicReference<>();
		owned(helper, out, EnergyContent.POWER_SWITCH, me);
		owned(helper, brk, EnergyContent.CIRCUIT_BREAKER, me);
		owned(helper, theirs, EnergyContent.CIRCUIT_BREAKER, stranger.getUUID());
		owned(helper, gen, EnergyContent.GENERATOR, me);
		owned(helper, lap, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, out, o))
				.thenWaitUntil(bound(helper, brk, b))
				.thenWaitUntil(bound(helper, theirs, t))
				.thenWaitUntil(bound(helper, gen, g))
				.thenWaitUntil(bound(helper, lap, new AtomicReference<>()))
				.thenExecute(() -> {
					LaptopApp app = LaptopApps.find(RedstoneAutomationApp.ID).orElseThrow();
					AppSession session = new AppSession(owner, helper.getBlockEntity(lap, LaptopBlockEntity.class), RedstoneAutomationApp.ID);
					app.act(session, "new", Map.of());
					app.act(session, "action:SWITCH", Map.of());
					app.act(session, "target:" + o.get().uuid(), Map.of());
					app.act(session, "cond:open", Map.of());
					String view = text(app.view(session));
					check(helper, view.contains("[Breaker]") && view.contains("[Generator]") && view.contains("[Time]"), "the added choices:\n" + view);
					// breaker: only the owner's breakers
					app.act(session, "ctype:BREAKER", Map.of());
					String picker = text(app.view(session));
					check(helper, picker.contains("Pick the device to check") && picker.split("\\[Use]").length - 1 == 1, "only the owner's breaker:\n" + picker);
					app.act(session, "csource:" + t.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "another player's breaker is refused");
					app.act(session, "csource:" + g.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "a generator is no breaker");
					app.act(session, "csource:" + b.get().uuid(), Map.of());
					app.act(session, "cpercent", Map.of("percent", "50"));
					check(helper, !session.feedbackOk(), "a breaker takes no percentage");
					app.act(session, "cstate:BREAKER_CLOSED", Map.of());
					check(helper, text(app.view(session)).contains("Must be closed") && text(app.view(session)).contains("[Closed-]"), "breaker state");
					app.act(session, "cstate:FUEL_BELOW", Map.of());
					check(helper, !session.feedbackOk(), "a fuel state for a breaker condition is refused");
					// generator: its percentage
					app.act(session, "ctype:GENERATOR", Map.of());
					app.act(session, "csource:" + g.get().uuid(), Map.of());
					for (String bad : new String[] {"0", "101", "x"}) {
						app.act(session, "cpercent", Map.of("percent", bad));
						check(helper, !session.feedbackOk(), "percent \"" + bad + "\" refused");
					}
					app.act(session, "cpercent", Map.of("percent", "30"));
					app.act(session, "cstate:FUEL_BELOW", Map.of());
					String fuel = text(app.view(session));
					check(helper, fuel.contains("Fuel below 30%") && fuel.contains("field percent=30"), "the fuel condition:\n" + fuel);
					// time: no device
					app.act(session, "ctype:TIME", Map.of());
					String time = text(app.view(session));
					check(helper, time.contains("Must be night") && !time.contains("Device ") && !time.contains("Pick the device"), "no device for time:\n" + time);
					app.act(session, "csource:" + b.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "a device for a time condition is refused");
					app.act(session, "cstate:DAY", Map.of());
					app.act(session, "cond:done", Map.of());
					check(helper, text(app.view(session)).contains("If it is day"), "summarised");
					app.act(session, "save", Map.of("time", "100"));
					check(helper, session.feedbackOk(), "saved: " + session.feedback());
					Automation a = automations().of(me).getFirst();
					check(helper, a.condition().equals(Optional.of(Condition.time(true))), "stored: " + a.condition());
					String list = text(app.view(new AppSession(owner, helper.getBlockEntity(lap, LaptopBlockEntity.class), RedstoneAutomationApp.ID)));
					check(helper, list.contains("if it is day"), "listed:\n" + list);
					// a generator condition saved
					app.act(session, "edit:" + a.id(), Map.of());
					app.act(session, "cond:open", Map.of());
					app.act(session, "ctype:GENERATOR", Map.of());
					app.act(session, "csource:" + g.get().uuid(), Map.of());
					app.act(session, "cpercent", Map.of("percent", "15"));
					app.act(session, "cstate:FUEL_BELOW", Map.of());
					app.act(session, "cond:done", Map.of());
					app.act(session, "save", Map.of("time", "100"));
					check(helper, automations().find(a.id()).orElseThrow().condition().equals(Optional.of(new Condition(Condition.Kind.FUEL_BELOW, g.get(), 15))),
							"stored: " + automations().find(a.id()).orElseThrow().condition());
					String list2 = text(app.view(new AppSession(owner, helper.getBlockEntity(lap, LaptopBlockEntity.class), RedstoneAutomationApp.ID)));
					check(helper, list2.contains("if Generator") && list2.contains("fuel below 15%"), "listed:\n" + list2);
					// a stranger cannot read the owner's breaker
					AppSession their = new AppSession(stranger, helper.getBlockEntity(lap, LaptopBlockEntity.class), RedstoneAutomationApp.ID);
					app.act(their, "new", Map.of());
					app.act(their, "cond:open", Map.of());
					app.act(their, "ctype:BREAKER", Map.of());
					app.act(their, "csource:" + b.get().uuid(), Map.of());
					check(helper, !their.feedbackOk(), "a stranger cannot read the owner's breaker");
					cleanup(me);
				})
				.thenSucceed();
	}
}
