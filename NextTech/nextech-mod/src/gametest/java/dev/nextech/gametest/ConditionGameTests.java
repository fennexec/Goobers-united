package dev.nextech.gametest;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.automation.Automation;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.automation.Condition;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.CircuitBreakerBlockEntity;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.PowerSwitchBlock;
import dev.nextech.mod.content.energy.PresenceSensorBlock;
import dev.nextech.mod.content.energy.RedstoneControl;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.LaptopState;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.TerminalBlockEntity;
import dev.nextech.mod.content.network.TerminalState;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.laptop.RedstoneAutomationApp;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Conditional actions: an automation's optional condition (a switch's state, a battery's charge, a
 * presence sensor's reading) is read when the action is about to run, immediately or when a delay
 * ends; false or unavailable skips the action with its reason; read only.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class ConditionGameTests {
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

	private static NetworkEngine engine() {
		return NexTechRuntime.network().orElseThrow().engine();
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

	private static Automation once(UUID owner, DeviceId target, Automation.Action act, long delay, Condition c) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, Automation.Mode.ONCE, 0, 10, true, Automation.State.SCHEDULED, now() + 2, 0, -1,
				"", Optional.empty(), Optional.of(act), delay, Optional.ofNullable(c));
	}

	private static Automation.Action close(boolean on) {
		return new Automation.Action(Automation.ActionKind.SWITCH, on);
	}

	private static boolean closed(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(PowerSwitchBlock.CLOSED);
	}

	private static void setClosed(GameTestHelper helper, BlockPos pos, boolean value) {
		PowerSwitchBlock.setClosed(helper.getLevel(), helper.absolutePos(pos), value);
	}

	private static void charge(GameTestHelper helper, BlockPos pos, long fe) {
		((SimpleEnergyStorage) helper.getBlockEntity(pos, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow())
				.restore(fe, 0);
	}

	/** Runs a one-shot now and waits for its result. */
	private static Runnable run(UUID owner, AtomicReference<DeviceId> target, Automation.Action act, long delay, java.util.function.Supplier<Condition> c,
			AtomicReference<UUID> out) {
		return () -> {
			Automation a = once(owner, target.get(), act, delay, c.get());
			out.set(a.id());
			automations().put(a);
		};
	}

	private static Runnable finished(GameTestHelper helper, AtomicReference<UUID> id) {
		return () -> check(helper, find(id.get()).map(a -> a.state() != Automation.State.SCHEDULED
				&& !a.last().startsWith("action waits")).orElse(false), "finished: " + last(id));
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

	// ------------------------------------------------------------------ switch, battery, presence: true, false, unavailable

	@GameTest(maxTicks = 900, environment = "nextech-gametest:isolated_conditions")
	public void eachConditionIsReadWhenTheActionRuns(GameTestHelper helper) {
		ServerPlayer p = helper.makeMockServerPlayerInLevel();
		UUID me = p.getUUID();
		BlockPos out = new BlockPos(5, 1, 1);
		BlockPos cs = new BlockPos(1, 1, 1);
		BlockPos bat = new BlockPos(3, 1, 1);
		BlockPos sensor = new BlockPos(1, 1, 5);
		BlockPos gen = sensor.east();
		AtomicReference<DeviceId> o = new AtomicReference<>();
		AtomicReference<DeviceId> c = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<UUID> a = new AtomicReference<>();
		p.setPos(p.getX() + 500, p.getY(), p.getZ());
		owned(helper, out, EnergyContent.POWER_SWITCH, me);
		owned(helper, cs, EnergyContent.POWER_SWITCH, me);
		owned(helper, bat, EnergyContent.BATTERY, me);
		TestPower.generator(helper, gen);
		owned(helper, sensor, EnergyContent.PRESENCE_SENSOR, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, out, o))
				.thenWaitUntil(bound(helper, cs, c))
				.thenWaitUntil(bound(helper, bat, b))
				.thenWaitUntil(bound(helper, sensor, s))
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(bat, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE)
						.isPresent() && helper.getBlockState(sensor).getValue(PresenceSensorBlock.ACTIVE), "ready"))
				.thenExecute(() -> devices().states().put(s.get(), dev.nextech.mod.content.energy.PresenceSensorState.SPEC,
						new dev.nextech.mod.content.energy.PresenceSensorState(2)))
				// no condition: as before
				.thenExecute(run(me, o, close(true), 0, () -> null, a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("switch turned on") && closed(helper, out), "no condition: " + last(a));
					setClosed(helper, out, false);
				})
				// switch closed? (it is open)
				.thenExecute(run(me, o, close(true), 0, () -> new Condition(Condition.Kind.SWITCH_CLOSED, c.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					Automation x = find(a.get()).orElseThrow();
					check(helper, x.last().equals("skipped: condition not met (switch open)") && x.state() == Automation.State.MISSED && !closed(helper, out),
							"false: skipped, missed: " + x.last());
					check(helper, !closed(helper, cs), "reading the condition did not touch its switch");
				})
				.thenExecute(run(me, o, close(true), 0, () -> new Condition(Condition.Kind.SWITCH_OPEN, c.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("switch turned on") && closed(helper, out), "switch open? true: " + last(a));
					setClosed(helper, cs, true);
					setClosed(helper, out, false);
				})
				.thenExecute(run(me, o, close(true), 0, () -> new Condition(Condition.Kind.SWITCH_CLOSED, c.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("switch turned on"), "switch closed? true: " + last(a));
					setClosed(helper, out, false);
				})
				.thenExecute(run(me, o, close(true), 0, () -> new Condition(Condition.Kind.SWITCH_OPEN, c.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("skipped: condition not met (switch closed)"), "switch open? false: " + last(a));
					charge(helper, bat, 20_000); // exactly 20 %
				})
				// battery boundaries at exactly 20 % and one FE below
				.thenExecute(run(me, o, close(true), 0, () -> new Condition(Condition.Kind.BATTERY_AT_LEAST, b.get(), 20), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("switch turned on"), "20 % is at least 20 %: " + last(a));
					setClosed(helper, out, false);
				})
				.thenExecute(run(me, o, close(true), 0, () -> new Condition(Condition.Kind.BATTERY_BELOW, b.get(), 20), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("skipped: condition not met (battery 20%)"), "20 % is not below 20 %: " + last(a));
					charge(helper, bat, 19_999);
				})
				.thenExecute(run(me, o, close(true), 0, () -> new Condition(Condition.Kind.BATTERY_BELOW, b.get(), 20), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("switch turned on"), "19.999 % is below 20 %: " + last(a));
					setClosed(helper, out, false);
				})
				.thenExecute(run(me, o, close(true), 0, () -> new Condition(Condition.Kind.BATTERY_AT_LEAST, b.get(), 20), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> check(helper, last(a).equals("skipped: condition not met (battery 19%)"), "and not at least: " + last(a)))
				// presence: nobody, then someone
				.thenExecute(run(me, o, close(true), 0, () -> new Condition(Condition.Kind.PRESENCE_SOMEONE, s.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> check(helper, last(a).equals("skipped: condition not met (nobody there)"), "someone? no: " + last(a)))
				.thenExecute(run(me, o, close(true), 0, () -> new Condition(Condition.Kind.PRESENCE_NOBODY, s.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("switch turned on"), "nobody? yes: " + last(a));
					setClosed(helper, out, false);
					Vec3 centre = Vec3.atCenterOf(helper.absolutePos(sensor));
					p.setPos(centre.x + 1, centre.y, centre.z);
				})
				.thenWaitUntil(() -> check(helper, helper.getBlockState(sensor).getValue(PresenceSensorBlock.PRESENT), "seen"))
				.thenExecute(run(me, o, close(true), 0, () -> new Condition(Condition.Kind.PRESENCE_SOMEONE, s.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("switch turned on"), "someone? yes: " + last(a));
					setClosed(helper, out, false);
					helper.setBlock(gen, Blocks.AIR); // the sensor loses power
				})
				.thenWaitUntil(() -> check(helper, !helper.getBlockState(sensor).getValue(PresenceSensorBlock.ACTIVE), "sensor off"))
				.thenExecute(run(me, o, close(true), 0, () -> new Condition(Condition.Kind.PRESENCE_NOBODY, s.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("skipped: condition unavailable (sensor off or not reading yet)") && !closed(helper, out),
							"an unpowered sensor is unavailable, not \"nobody\": " + last(a));
					p.setPos(p.getX() + 500, p.getY(), p.getZ());
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ read when a delay ends, not when it fires

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_conditions")
	public void aDelayedActionReadsItsConditionWhenTheDelayEnds(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos out1 = new BlockPos(1, 1, 1);
		BlockPos out2 = new BlockPos(3, 1, 1);
		BlockPos cs = new BlockPos(5, 1, 1);
		BlockPos hand = new BlockPos(1, 1, 4);
		AtomicReference<DeviceId> o1 = new AtomicReference<>();
		AtomicReference<DeviceId> o2 = new AtomicReference<>();
		AtomicReference<DeviceId> c = new AtomicReference<>();
		AtomicReference<DeviceId> h = new AtomicReference<>();
		AtomicReference<UUID> stillTrue = new AtomicReference<>();
		AtomicReference<UUID> becameTrue = new AtomicReference<>();
		AtomicReference<UUID> watcher = new AtomicReference<>();
		AtomicReference<UUID> edited = new AtomicReference<>();
		owned(helper, out1, EnergyContent.POWER_SWITCH, me);
		owned(helper, out2, EnergyContent.POWER_SWITCH, me);
		owned(helper, cs, EnergyContent.POWER_SWITCH, me);
		owned(helper, hand, EnergyContent.POWER_SWITCH, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, out1, o1))
				.thenWaitUntil(bound(helper, out2, o2))
				.thenWaitUntil(bound(helper, cs, c))
				.thenWaitUntil(bound(helper, hand, h))
				.thenExecute(() -> setClosed(helper, cs, true)) // true when they fire
				.thenIdle(5)
				.thenExecute(() -> {
					// a watcher of the condition's switch: reading the condition must not look like a change to it
					Automation w = new Automation(UUID.randomUUID(), me, "test", h.get(), 0, Automation.Mode.ON_SWITCH, 0, 10, true,
							Automation.State.SCHEDULED, -1, 0, -1, "", Optional.of(Automation.Trigger.transition(c.get(), Automation.Change.ANY)),
							Optional.of(Automation.Action.redstone(RedstoneControl.IGNORE)));
					watcher.set(w.id());
					automations().put(w);
				})
				.thenIdle(5)
				.thenExecute(() -> {
					Automation x = once(me, o1.get(), close(true), 40, new Condition(Condition.Kind.SWITCH_CLOSED, c.get(), 0));
					Automation y = once(me, o2.get(), close(true), 40, new Condition(Condition.Kind.SWITCH_OPEN, c.get(), 0));
					Automation z = once(me, o2.get(), close(true), 60, new Condition(Condition.Kind.SWITCH_CLOSED, c.get(), 0));
					stillTrue.set(x.id());
					becameTrue.set(y.id());
					edited.set(z.id());
					List.of(x, y, z).forEach(automations()::put);
				})
				.thenWaitUntil(() -> check(helper, find(stillTrue.get()).map(Automation::runs).orElse(0) == 1
						&& find(becameTrue.get()).map(Automation::runs).orElse(0) == 1, "fired"))
				.thenExecute(() -> {
					check(helper, last(stillTrue).startsWith("action waits") && last(becameTrue).startsWith("action waits"),
							"both wait, whatever the condition is now: " + last(stillTrue) + " / " + last(becameTrue));
					setClosed(helper, cs, false); // it changes during the wait
					// an edit still cancels a conditional delayed action
					Automation z = find(edited.get()).orElseThrow();
					automations().put(z.withCondition(Optional.of(new Condition(Condition.Kind.SWITCH_OPEN, c.get(), 0))));
					check(helper, automations().pending().stream().noneMatch(pa -> pa.automation().equals(edited.get())), "the edit cancelled it");
				})
				.thenWaitUntil(finished(helper, stillTrue))
				.thenWaitUntil(finished(helper, becameTrue))
				.thenExecute(() -> {
					check(helper, last(stillTrue).startsWith("skipped: condition not met (switch open) (delayed")
							&& find(stillTrue.get()).orElseThrow().state() == Automation.State.MISSED && !closed(helper, out1),
							"true at the trigger, false at the end: skipped, missed: " + last(stillTrue));
					check(helper, last(becameTrue).startsWith("switch turned on (delayed") && closed(helper, out2),
							"false at the trigger, true at the end: it runs: " + last(becameTrue));
					check(helper, find(watcher.get()).orElseThrow().runs() == 1, "the watcher saw the one real change, nothing from the readings");
				})
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, !last(edited).contains("delayed"), "the edited one's old action never ran: " + last(edited));
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ unavailable sources: removed, replaced, not yours, wrong type

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_conditions")
	public void anUnavailableSourceIsNeverTrue(GameTestHelper helper) {
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = UUID.randomUUID();
		BlockPos out = new BlockPos(1, 1, 1);
		BlockPos cs = new BlockPos(3, 1, 1);
		BlockPos theirs = new BlockPos(5, 1, 1);
		BlockPos bat = new BlockPos(1, 1, 4);
		AtomicReference<DeviceId> o = new AtomicReference<>();
		AtomicReference<DeviceId> c = new AtomicReference<>();
		AtomicReference<DeviceId> t = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<UUID> a = new AtomicReference<>();
		owned(helper, out, EnergyContent.POWER_SWITCH, me);
		owned(helper, cs, EnergyContent.POWER_SWITCH, me);
		owned(helper, theirs, EnergyContent.POWER_SWITCH, stranger.getUUID());
		owned(helper, bat, EnergyContent.BATTERY, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, out, o))
				.thenWaitUntil(bound(helper, cs, c))
				.thenWaitUntil(bound(helper, theirs, t))
				.thenWaitUntil(bound(helper, bat, b))
				.thenExecute(() -> setClosed(helper, theirs, true))
				// another player's switch (closed): not the owner's to read
				.thenExecute(run(me, o, close(true), 0, () -> new Condition(Condition.Kind.SWITCH_CLOSED, t.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> check(helper, last(a).equals("skipped: condition unavailable (source not its owner's)") && !closed(helper, out),
						"not yours: " + last(a)))
				// a switch condition naming a battery: the wrong type
				.thenExecute(run(me, o, close(true), 0, () -> new Condition(Condition.Kind.SWITCH_OPEN, b.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> check(helper, last(a).equals("skipped: condition unavailable (source missing)"), "wrong type: " + last(a)))
				// a forged id
				.thenExecute(run(me, o, close(true), 0, () -> new Condition(Condition.Kind.SWITCH_OPEN, new DeviceId(UUID.randomUUID()), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("skipped: condition unavailable (source missing)"), "forged: " + last(a));
					// replaced: a new switch (new id) at the same place, closed; the condition names the old one
					helper.setBlock(cs, Blocks.AIR);
					owned(helper, cs, EnergyContent.POWER_SWITCH, me);
				})
				.thenIdle(5)
				.thenExecute(() -> setClosed(helper, cs, true))
				.thenExecute(run(me, o, close(true), 0, () -> new Condition(Condition.Kind.SWITCH_CLOSED, c.get(), 0), a))
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("skipped: condition unavailable (source missing)") && !closed(helper, out),
							"the replacement is not substituted: " + last(a));
					cleanup(me);
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 300, environment = "nextech-gametest:chunk_isolated_condition")
	public void anUnloadedSourceIsUnavailableAndNotLoaded(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos cs = new BlockPos(2, 1, 2);
		BlockPos out = new BlockPos(2, 1, 5);
		AtomicReference<DeviceId> c = new AtomicReference<>();
		AtomicReference<DeviceId> o = new AtomicReference<>();
		AtomicReference<UUID> a = new AtomicReference<>();
		owned(helper, cs, EnergyContent.POWER_SWITCH, me);
		owned(helper, out, EnergyContent.POWER_SWITCH, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, cs, c))
				.thenWaitUntil(bound(helper, out, o))
				.thenExecute(() -> {
					// the condition holds (open), but its switch leaves the loaded world (as its chunk unloading would
					// do; only this one, so the target stays): unavailable is never true
					devices().hostUnloaded(helper.getLevel(), helper.getBlockEntity(cs, DeviceHostBlockEntity.class));
					Automation x = once(me, o.get(), close(true), 0, new Condition(Condition.Kind.SWITCH_OPEN, c.get(), 0));
					a.set(x.id());
					automations().put(x);
				})
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					check(helper, last(a).equals("skipped: condition unavailable (source unloaded)"), "unavailable: " + last(a));
					check(helper, !closed(helper, out), "the action was not done");
					check(helper, devices().find(c.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "not loaded for it");
					devices().queueHost(helper.getBlockEntity(cs, DeviceHostBlockEntity.class));
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ every action and every trigger with a condition

	@GameTest(maxTicks = 800, environment = "nextech-gametest:isolated_condition_actions")
	public void everyActionAndTriggerTakesACondition(GameTestHelper helper) {
		ServerPlayer p = helper.makeMockServerPlayerInLevel();
		UUID me = p.getUUID();
		BlockPos cs = new BlockPos(1, 1, 3); // the condition: closed
		BlockPos no = new BlockPos(1, 1, 7); // a condition that is false (open)
		BlockPos out = new BlockPos(5, 1, 3);
		BlockPos gen = new BlockPos(1, 1, 5);
		BlockPos bat = new BlockPos(3, 1, 5);
		BlockPos lap = new BlockPos(5, 1, 5);
		BlockPos brk = new BlockPos(3, 1, 3);
		BlockPos trig = new BlockPos(3, 1, 7); // a switch whose closing triggers
		BlockPos input = new BlockPos(1, 1, 1);
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos receiver = new BlockPos(5, 1, 1);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1));
		Map<String, AtomicReference<DeviceId>> id = new HashMap<>();
		for (String k : List.of("cs", "no", "out", "gen", "bat", "lap", "brk", "trig", "in", "rx")) {
			id.put(k, new AtomicReference<>());
		}
		List<UUID> yes = new ArrayList<>();
		List<UUID> nope = new ArrayList<>();
		Map<String, UUID> triggers = new HashMap<>();
		owned(helper, cs, EnergyContent.POWER_SWITCH, me);
		owned(helper, no, EnergyContent.POWER_SWITCH, me);
		owned(helper, out, EnergyContent.POWER_SWITCH, me);
		owned(helper, gen, EnergyContent.GENERATOR, me);
		helper.getBlockEntity(gen, GeneratorBlockEntity.class).addFuel(100_000);
		owned(helper, bat, EnergyContent.BATTERY, me);
		owned(helper, lap, NetworkContent.LAPTOP, me);
		owned(helper, brk, EnergyContent.CIRCUIT_BREAKER, me);
		owned(helper, trig, EnergyContent.POWER_SWITCH, me);
		TestPower.generator(helper, input.below());
		owned(helper, input, NetworkContent.TERMINAL, me);
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.below());
		TestPower.generator(helper, receiver.below());
		owned(helper, receiver, NetworkContent.TERMINAL, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, cs, id.get("cs")))
				.thenWaitUntil(bound(helper, no, id.get("no")))
				.thenWaitUntil(bound(helper, out, id.get("out")))
				.thenWaitUntil(bound(helper, gen, id.get("gen")))
				.thenWaitUntil(bound(helper, bat, id.get("bat")))
				.thenWaitUntil(bound(helper, lap, id.get("lap")))
				.thenWaitUntil(bound(helper, brk, id.get("brk")))
				.thenWaitUntil(bound(helper, trig, id.get("trig")))
				.thenWaitUntil(bound(helper, input, id.get("in")))
				.thenWaitUntil(bound(helper, receiver, id.get("rx")))
				.thenWaitUntil(() -> {
					helper.getBlockEntity(lap, LaptopBlockEntity.class).setCharge(LaptopBlockEntity.CAPACITY);
					check(helper, helper.getBlockEntity(lap, LaptopBlockEntity.class).switchOn() && helper.getBlockEntity(gen, GeneratorBlockEntity.class).ready()
							&& helper.getBlockEntity(bat, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).isPresent()
							&& energy().node(id.get("brk").get()).isPresent(), "ready");
				})
				.thenExecute(() -> {
					setClosed(helper, cs, true);
					helper.getBlockEntity(input, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					helper.getBlockEntity(receiver, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					cells.forEach(cc -> cell(helper, cc));
				})
				.thenWaitUntil(() -> check(helper, engine().route(id.get("in").get(), id.get("rx").get()).reachable(), "network"))
				.thenExecute(() -> {
					Condition holds = new Condition(Condition.Kind.SWITCH_CLOSED, id.get("cs").get(), 0);
					Condition fails = new Condition(Condition.Kind.SWITCH_CLOSED, id.get("no").get(), 0);
					List<Automation.Action> actions = List.of(Automation.Action.PULSE, close(true), new Automation.Action(Automation.ActionKind.GENERATOR, false),
							Automation.Action.battery(StorageMode.OUTPUT_ONLY), Automation.Action.redstone(RedstoneControl.ON_WHEN_POWERED),
							Automation.Action.message("Conditional"), new Automation.Action(Automation.ActionKind.BREAKER, false));
					List<String> targets = List.of("in", "out", "gen", "bat", "gen", "lap", "brk");
					for (int i = 0; i < actions.size(); i++) {
						Automation x = once(me, id.get(targets.get(i)).get(), actions.get(i), 0, fails);
						nope.add(x.id());
						automations().put(x);
					}
				})
				.thenWaitUntil(() -> check(helper, nope.stream().allMatch(x -> find(x).map(Automation::runs).orElse(0) == 1), "the false ones ran"))
				.thenExecute(() -> {
					for (UUID x : nope) {
						check(helper, find(x).orElseThrow().last().equals("skipped: condition not met (switch open)"), "false: " + find(x).orElseThrow().last());
					}
					check(helper, !closed(helper, out) && helper.getBlockEntity(gen, GeneratorBlockEntity.class).isEnabled()
							&& helper.getBlockEntity(bat, BatteryBlockEntity.class).mode() == StorageMode.BOTH
							&& !energy().breakerState(id.get("brk").get(), CircuitBreakerBlockEntity.STATE).tripped()
							&& helper.getBlockEntity(lap, LaptopBlockEntity.class).state().inbox().isEmpty(), "nothing was done");
					Condition holds = new Condition(Condition.Kind.SWITCH_CLOSED, id.get("cs").get(), 0);
					List<Automation.Action> actions = List.of(Automation.Action.PULSE, close(true), new Automation.Action(Automation.ActionKind.GENERATOR, false),
							Automation.Action.battery(StorageMode.OUTPUT_ONLY), Automation.Action.redstone(RedstoneControl.ON_WHEN_POWERED),
							Automation.Action.message("Conditional"), new Automation.Action(Automation.ActionKind.BREAKER, false));
					List<String> targets = List.of("in", "out", "gen", "bat", "gen", "lap", "brk");
					for (int i = 0; i < actions.size(); i++) {
						Automation x = once(me, id.get(targets.get(i)).get(), actions.get(i), 0, holds);
						yes.add(x.id());
						automations().put(x);
					}
				})
				.thenWaitUntil(() -> check(helper, yes.stream().allMatch(x -> find(x).map(Automation::runs).orElse(0) == 1), "the true ones ran"))
				.thenExecute(() -> {
					for (UUID x : yes) {
						check(helper, !find(x).orElseThrow().last().startsWith("skipped"), "true: " + find(x).orElseThrow().last());
					}
					check(helper, closed(helper, out) && !helper.getBlockEntity(gen, GeneratorBlockEntity.class).isEnabled()
							&& helper.getBlockEntity(bat, BatteryBlockEntity.class).mode() == StorageMode.OUTPUT_ONLY
							&& energy().breakerState(id.get("brk").get(), CircuitBreakerBlockEntity.STATE).tripped()
							&& helper.getBlockEntity(lap, LaptopBlockEntity.class).state().inbox().stream().map(LaptopState.Mail::text).anyMatch("Conditional"::equals),
							"every action was done");
					cleanup(me);
					// every trigger type with a condition that holds: each sends its own message
					Condition holds = new Condition(Condition.Kind.SWITCH_CLOSED, id.get("cs").get(), 0);
					DeviceId l = id.get("lap").get();
					List<Automation> list = List.of(
							new Automation(UUID.randomUUID(), me, "test", l, 0, Automation.Mode.REPEAT, 200, 10, true, Automation.State.SCHEDULED, now() + 2, 0, -1,
									"", Optional.empty(), Optional.of(Automation.Action.message("T-repeat")), 0, Optional.of(holds)),
							new Automation(UUID.randomUUID(), me, "test", l, 0, Automation.Mode.ON_SIGNAL, 0, 10, true, Automation.State.SCHEDULED, -1, 0, -1, "",
									Optional.of(new Automation.Trigger(id.get("rx").get(), 3, 50, Automation.Direction.FALLING)),
									Optional.of(Automation.Action.message("T-signal")), 0, Optional.of(holds)),
							new Automation(UUID.randomUUID(), me, "test", l, 0, Automation.Mode.ON_BATTERY, 0, 10, true, Automation.State.SCHEDULED, -1, 0, -1, "",
									Optional.of(new Automation.Trigger(id.get("bat").get(), 0, 25, Automation.Direction.FALLING)),
									Optional.of(Automation.Action.message("T-battery")), 0, Optional.of(holds)),
							new Automation(UUID.randomUUID(), me, "test", l, 0, Automation.Mode.ON_SWITCH, 0, 10, true, Automation.State.SCHEDULED, -1, 0, -1, "",
									Optional.of(Automation.Trigger.transition(id.get("trig").get(), Automation.Change.CLOSE)),
									Optional.of(Automation.Action.message("T-switch")), 0, Optional.of(holds)),
							new Automation(UUID.randomUUID(), me, "test", l, 0, Automation.Mode.ON_BREAKER, 0, 10, true, Automation.State.SCHEDULED, -1, 0, -1, "",
									Optional.of(Automation.Trigger.transition(id.get("brk").get(), Automation.Change.CLOSE)),
									Optional.of(Automation.Action.message("T-breaker")), 0, Optional.of(holds)));
					list.forEach(x -> triggers.put(x.act().text(), x.id()));
					list.forEach(automations()::put);
					charge(helper, bat, 50_000);
				})
				.thenIdle(5)
				.thenExecute(() -> {
					helper.setBlock(new BlockPos(0, 1, 1), Blocks.REDSTONE_BLOCK); // a signal
					charge(helper, bat, 10_000); // the battery falls below 25 %
					setClosed(helper, trig, true); // a switch closes
					energy().resetBreaker(id.get("brk").get()); // the breaker resets
				})
				.thenWaitUntil(() -> check(helper, triggers.values().stream().allMatch(x -> find(x).map(Automation::runs).orElse(0) >= 1),
						"every trigger fired: " + triggers.keySet()))
				.thenExecute(() -> {
					List<String> mail = helper.getBlockEntity(lap, LaptopBlockEntity.class).state().inbox().stream().map(LaptopState.Mail::text).toList();
					check(helper, mail.containsAll(List.of("T-repeat", "T-signal", "T-battery", "T-switch", "T-breaker")), "each ran: " + mail);
					helper.setBlock(new BlockPos(0, 1, 1), Blocks.AIR);
					cleanup(me);
					cells.forEach(cc -> uncell(helper, cc));
				})
				.thenSucceed();
	}

	private static void cell(GameTestHelper helper, BlockPos relative) {
		BlockPos p = helper.absolutePos(relative);
		CableService.Result result = NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(helper.getLevel())
				.place(new CablePos(p.getX(), p.getY(), p.getZ()), null);
		check(helper, result.done(), "cable at " + relative + ": " + result.message());
	}

	private static void uncell(GameTestHelper helper, BlockPos relative) {
		BlockPos p = helper.absolutePos(relative);
		NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(helper.getLevel())
				.remove(new CablePos(p.getX(), p.getY(), p.getZ()));
	}

	// ------------------------------------------------------------------ the editor

	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_conditions")
	public void theEditorSetsAConditionFromAllowedDevicesOnly(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos out = new BlockPos(1, 1, 1);
		BlockPos cs = new BlockPos(3, 1, 1);
		BlockPos theirs = new BlockPos(5, 1, 1);
		BlockPos bat = new BlockPos(1, 1, 4);
		BlockPos lap = new BlockPos(5, 1, 4);
		AtomicReference<DeviceId> o = new AtomicReference<>();
		AtomicReference<DeviceId> c = new AtomicReference<>();
		AtomicReference<DeviceId> t = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		owned(helper, out, EnergyContent.POWER_SWITCH, me);
		owned(helper, cs, EnergyContent.POWER_SWITCH, me);
		owned(helper, theirs, EnergyContent.POWER_SWITCH, stranger.getUUID());
		owned(helper, bat, EnergyContent.BATTERY, me);
		owned(helper, lap, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, out, o))
				.thenWaitUntil(bound(helper, cs, c))
				.thenWaitUntil(bound(helper, theirs, t))
				.thenWaitUntil(bound(helper, bat, b))
				.thenWaitUntil(bound(helper, lap, new AtomicReference<>()))
				.thenExecute(() -> {
					LaptopApp app = LaptopApps.find(RedstoneAutomationApp.ID).orElseThrow();
					AppSession session = new AppSession(owner, helper.getBlockEntity(lap, LaptopBlockEntity.class), RedstoneAutomationApp.ID);
					app.act(session, "new", Map.of());
					app.act(session, "action:SWITCH", Map.of());
					app.act(session, "target:" + o.get().uuid(), Map.of());
					String edit = text(app.view(session));
					check(helper, edit.contains("If always (no condition) [Condition]"), "no condition by default:\n" + edit);
					app.act(session, "cond:open", Map.of());
					app.act(session, "ctype:RAINING", Map.of());
					check(helper, !session.feedbackOk(), "an unknown condition type is refused");
					app.act(session, "ctype:SWITCH", Map.of());
					String picker = text(app.view(session));
					check(helper, picker.contains("Pick the device to check") && picker.split("\\[Use]").length - 1 == 2, "only the owner's two switches:\n" + picker);
					app.act(session, "csource:" + t.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "another player's switch is refused");
					app.act(session, "csource:" + b.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "a battery is no switch");
					app.act(session, "csource:" + UUID.randomUUID(), Map.of());
					check(helper, !session.feedbackOk(), "a forged id is refused");
					app.act(session, "csource:" + c.get().uuid(), Map.of());
					app.act(session, "cstate:BATTERY_BELOW", Map.of());
					check(helper, !session.feedbackOk(), "a battery state for a switch condition is refused");
					app.act(session, "cstate:SWITCH_OPEN", Map.of());
					String view = text(app.view(session));
					check(helper, view.contains("Must be open") && view.contains("[Open-]"), "the state:\n" + view);
					app.act(session, "cond:done", Map.of());
					check(helper, text(app.view(session)).contains("If Power Switch") && text(app.view(session)).contains(" is open"), "summarised on the edit page");
					app.act(session, "save", Map.of("time", "100"));
					check(helper, session.feedbackOk(), "saved: " + session.feedback());
					Automation a = automations().of(me).getFirst();
					check(helper, a.condition().equals(Optional.of(new Condition(Condition.Kind.SWITCH_OPEN, c.get(), 0))), "stored: " + a.condition());
					String list = text(app.view(new AppSession(owner, helper.getBlockEntity(lap, LaptopBlockEntity.class), RedstoneAutomationApp.ID)));
					check(helper, list.contains("if Power Switch") && list.contains(" is open"), "listed:\n" + list);
					// a battery condition and its percentage
					app.act(session, "edit:" + a.id(), Map.of());
					app.act(session, "cond:open", Map.of());
					app.act(session, "ctype:BATTERY", Map.of());
					app.act(session, "csource:" + b.get().uuid(), Map.of());
					for (String bad : new String[] {"0", "101", "abc", ""}) {
						app.act(session, "cpercent", Map.of("percent", bad));
						check(helper, !session.feedbackOk(), "percent \"" + bad + "\" refused");
					}
					app.act(session, "cpercent", Map.of("percent", "35"));
					app.act(session, "cstate:BATTERY_BELOW", Map.of());
					app.act(session, "cond:done", Map.of());
					app.act(session, "save", Map.of("time", "100"));
					check(helper, automations().find(a.id()).orElseThrow().condition().equals(Optional.of(new Condition(Condition.Kind.BATTERY_BELOW, b.get(), 35))),
							"stored: " + automations().find(a.id()).orElseThrow().condition());
					// none again
					app.act(session, "edit:" + a.id(), Map.of());
					app.act(session, "cond:open", Map.of());
					app.act(session, "ctype:NONE", Map.of());
					app.act(session, "cond:done", Map.of());
					app.act(session, "save", Map.of("time", "100"));
					check(helper, automations().find(a.id()).orElseThrow().condition().isEmpty(), "back to none");
					// a stranger cannot use the owner's switch as a condition
					AppSession their = new AppSession(stranger, helper.getBlockEntity(lap, LaptopBlockEntity.class), RedstoneAutomationApp.ID);
					app.act(their, "new", Map.of());
					app.act(their, "cond:open", Map.of());
					app.act(their, "ctype:SWITCH", Map.of());
					app.act(their, "csource:" + c.get().uuid(), Map.of());
					check(helper, !their.feedbackOk(), "a stranger cannot read the owner's switch");
					cleanup(me);
				})
				.thenSucceed();
	}
}
