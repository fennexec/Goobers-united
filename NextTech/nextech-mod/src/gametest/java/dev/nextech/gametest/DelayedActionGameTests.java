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
import dev.nextech.mod.automation.AutomationSavedData;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.automation.PendingAction;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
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
 * Delayed automation actions: an automation's trigger fires, its action waits (a saved pending action,
 * game time) and then runs through the usual checks; edits, switching off and deleting cancel what
 * waits; limits, ordering, restarts and loop prevention.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class DelayedActionGameTests {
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

	private static Automation get(UUID id) {
		return automations().find(id).orElseThrow();
	}

	private static Automation once(UUID owner, DeviceId target, Automation.Action act, long at, long delay) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, Automation.Mode.ONCE, 0, 10, true, Automation.State.SCHEDULED, at, 0, -1, "",
				Optional.empty(), Optional.of(act), delay);
	}

	private static Automation event(UUID owner, Automation.Mode mode, Automation.Trigger trigger, DeviceId target, Automation.Action act, long delay) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, mode, 0, 10, true, Automation.State.SCHEDULED, -1, 0, -1, "",
				Optional.of(trigger), Optional.of(act), delay);
	}

	private static Automation.Action close(boolean on) {
		return new Automation.Action(Automation.ActionKind.SWITCH, on);
	}

	private static boolean closed(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(PowerSwitchBlock.CLOSED);
	}

	private static List<String> inbox(GameTestHelper helper, BlockPos lap) {
		return helper.getBlockEntity(lap, LaptopBlockEntity.class).state().inbox().stream().map(LaptopState.Mail::text).toList();
	}

	private static Runnable laptopOn(GameTestHelper helper, BlockPos lap) {
		return () -> {
			helper.getBlockEntity(lap, LaptopBlockEntity.class).setCharge(LaptopBlockEntity.CAPACITY);
			check(helper, helper.getBlockEntity(lap, LaptopBlockEntity.class).switchOn(), "laptop on");
		};
	}

	private static long pendingOf(UUID a) {
		return automations().pending().stream().filter(p -> p.automation().equals(a)).count();
	}

	/** The tick a delayed result says it ran at, or -1. */
	private static long ranAt(Automation a) {
		int i = a.last().indexOf("(delayed, at tick ");
		return i < 0 ? -1 : Long.parseLong(a.last().substring(i + 18, a.last().length() - 1));
	}

	private static void cleanup(UUID owner) {
		automations().of(owner).forEach(a -> automations().delete(a.id()));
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

	private static String text(AppView view) {
		StringBuilder out = new StringBuilder(view.title()).append('\n');
		for (AppView.Line line : view.lines()) {
			line.spans().forEach(s -> out.append(s.text()));
			line.buttons().forEach(b -> out.append(" [").append(b.label()).append(b.enabled() ? "" : "-").append(']'));
			out.append('\n');
		}
		return out.toString();
	}

	// ------------------------------------------------------------------ timing, and every action type

	@GameTest(maxTicks = 600, environment = "nextech-gametest:isolated_delayed_actions")
	public void aDelayedActionRunsAtItsTickAndEveryActionCanWait(GameTestHelper helper) {
		ServerPlayer p = helper.makeMockServerPlayerInLevel();
		UUID me = p.getUUID();
		BlockPos sw = new BlockPos(1, 1, 3);
		BlockPos out = new BlockPos(5, 1, 3);
		BlockPos gen = new BlockPos(1, 1, 5);
		BlockPos bat = new BlockPos(3, 1, 5);
		BlockPos lap = new BlockPos(5, 1, 5);
		BlockPos brk = new BlockPos(3, 1, 3);
		BlockPos input = new BlockPos(1, 1, 1);
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos receiver = new BlockPos(5, 1, 1);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1));
		Map<String, AtomicReference<DeviceId>> id = new HashMap<>();
		for (String k : List.of("sw", "out", "gen", "bat", "lap", "brk", "in", "rx")) {
			id.put(k, new AtomicReference<>());
		}
		AtomicReference<UUID> timed = new AtomicReference<>();
		AtomicLong fired = new AtomicLong();
		List<UUID> all = new ArrayList<>();
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		owned(helper, out, EnergyContent.POWER_SWITCH, me);
		owned(helper, gen, EnergyContent.GENERATOR, me);
		helper.getBlockEntity(gen, GeneratorBlockEntity.class).addFuel(100_000);
		owned(helper, bat, EnergyContent.BATTERY, me);
		owned(helper, lap, NetworkContent.LAPTOP, me);
		owned(helper, brk, EnergyContent.CIRCUIT_BREAKER, me);
		TestPower.generator(helper, input.below());
		owned(helper, input, NetworkContent.TERMINAL, me);
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.below());
		TestPower.generator(helper, receiver.below());
		owned(helper, receiver, NetworkContent.TERMINAL, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, sw, id.get("sw")))
				.thenWaitUntil(bound(helper, out, id.get("out")))
				.thenWaitUntil(bound(helper, gen, id.get("gen")))
				.thenWaitUntil(bound(helper, bat, id.get("bat")))
				.thenWaitUntil(bound(helper, lap, id.get("lap")))
				.thenWaitUntil(bound(helper, brk, id.get("brk")))
				.thenWaitUntil(bound(helper, input, id.get("in")))
				.thenWaitUntil(bound(helper, receiver, id.get("rx")))
				.thenWaitUntil(laptopOn(helper, lap))
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(gen, GeneratorBlockEntity.class).ready()
						&& helper.getBlockEntity(bat, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).isPresent()
						&& energy().node(id.get("brk").get()).isPresent(), "ready"))
				.thenExecute(() -> {
					helper.getBlockEntity(input, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					helper.getBlockEntity(receiver, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					cells.forEach(c -> cell(helper, c));
				})
				.thenWaitUntil(() -> check(helper, engine().route(id.get("in").get(), id.get("rx").get()).reachable(), "network"))
				.thenExecute(() -> {
					// the exact tick: fires at T, runs at T + 40
					Automation a = once(me, id.get("sw").get(), close(true), now() + 3, 40);
					timed.set(a.id());
					automations().put(a);
				})
				.thenWaitUntil(() -> check(helper, get(timed.get()).runs() == 1, "fired"))
				.thenExecute(() -> {
					Automation a = get(timed.get());
					fired.set(a.lastRun());
					Optional<PendingAction> waiting = automations().pending().stream().filter(x -> x.automation().equals(a.id())).findFirst();
					check(helper, waiting.isPresent(), "its action waits: " + a.state() + " " + a.last() + ", pending " + automations().pending().size());
					PendingAction w = waiting.orElseThrow();
					check(helper, w.due() == fired.get() + 40 && a.state() == Automation.State.DONE && a.last().equals("action waits until tick " + w.due()),
							"waiting: " + w + " / " + a);
					check(helper, !closed(helper, sw), "not yet");
				})
				.thenWaitUntil(() -> check(helper, now() >= fired.get() + 39, "almost"))
				.thenExecute(() -> check(helper, now() > fired.get() + 39 || !closed(helper, sw), "no early run"))
				.thenWaitUntil(() -> check(helper, closed(helper, sw), "ran"))
				.thenExecute(() -> {
					Automation a = get(timed.get());
					check(helper, ranAt(a) == fired.get() + 40 && a.last().startsWith("switch turned on (delayed"), "at its tick: " + a.last());
					check(helper, pendingOf(a.id()) == 0, "nothing left waiting");
					// every action type, 20 ticks after one shared trigger time
					long at = now() + 3;
					List<Automation> list = List.of(
							once(me, id.get("in").get(), Automation.Action.PULSE, at, 20),
							once(me, id.get("out").get(), close(true), at, 20),
							once(me, id.get("gen").get(), new Automation.Action(Automation.ActionKind.GENERATOR, false), at, 20),
							once(me, id.get("bat").get(), Automation.Action.battery(StorageMode.OUTPUT_ONLY), at, 20),
							once(me, id.get("gen").get(), Automation.Action.redstone(RedstoneControl.ON_WHEN_POWERED), at, 20),
							once(me, id.get("lap").get(), Automation.Action.message("Delayed hello"), at, 20),
							once(me, id.get("brk").get(), new Automation.Action(Automation.ActionKind.BREAKER, false), at, 20));
					list.forEach(x -> all.add(x.id()));
					list.forEach(automations()::put);
				})
				.thenWaitUntil(() -> check(helper, all.stream().allMatch(x -> ranAt(get(x)) > 0), "all ran after their delay"))
				.thenExecute(() -> {
					for (UUID x : all) {
						Automation a = get(x);
						check(helper, !a.last().startsWith("skipped") && a.state() == Automation.State.DONE, a.act().kind() + ": " + a.last());
						check(helper, ranAt(a) == a.lastRun() + 20, a.act().kind() + " ran 20 ticks after it fired: " + a.lastRun() + " -> " + ranAt(a));
					}
					check(helper, get(all.getFirst()).last().startsWith("sent to "), "PULSE: " + get(all.getFirst()).last());
					check(helper, closed(helper, out), "SWITCH");
					check(helper, !helper.getBlockEntity(gen, GeneratorBlockEntity.class).isEnabled()
							&& helper.getBlockState(gen).getValue(RedstoneControl.PROPERTY) == RedstoneControl.ON_WHEN_POWERED, "GENERATOR, REDSTONE");
					check(helper, helper.getBlockEntity(bat, BatteryBlockEntity.class).mode() == StorageMode.OUTPUT_ONLY, "BATTERY");
					check(helper, inbox(helper, lap).contains("Delayed hello"), "MESSAGE");
					check(helper, energy().breakerState(id.get("brk").get(), CircuitBreakerBlockEntity.STATE).tripped(), "BREAKER");
					cleanup(me);
					cells.forEach(c -> uncell(helper, c));
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ every trigger type

	@GameTest(maxTicks = 700, environment = "nextech-gametest:isolated_delayed_triggers")
	public void everyTriggerCanDelayItsAction(GameTestHelper helper) {
		ServerPlayer p = helper.makeMockServerPlayerInLevel();
		UUID me = p.getUUID();
		BlockPos lap = new BlockPos(5, 1, 6);
		BlockPos sw = new BlockPos(1, 1, 4);
		BlockPos brk = new BlockPos(3, 1, 4);
		BlockPos bat = new BlockPos(5, 1, 4);
		BlockPos sensor = new BlockPos(1, 1, 7);
		BlockPos input = new BlockPos(1, 1, 1);
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos receiver = new BlockPos(5, 1, 1);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1));
		Map<String, AtomicReference<DeviceId>> id = new HashMap<>();
		for (String k : List.of("lap", "sw", "brk", "bat", "s", "in", "rx")) {
			id.put(k, new AtomicReference<>());
		}
		Map<String, UUID> auto = new HashMap<>();
		p.setPos(p.getX() + 500, p.getY(), p.getZ());
		owned(helper, lap, NetworkContent.LAPTOP, me);
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		owned(helper, brk, EnergyContent.CIRCUIT_BREAKER, me);
		owned(helper, bat, EnergyContent.BATTERY, me);
		TestPower.generator(helper, sensor.east());
		owned(helper, sensor, EnergyContent.PRESENCE_SENSOR, me);
		TestPower.generator(helper, input.below());
		owned(helper, input, NetworkContent.TERMINAL, me);
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.below());
		TestPower.generator(helper, receiver.below());
		owned(helper, receiver, NetworkContent.TERMINAL, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, lap, id.get("lap")))
				.thenWaitUntil(bound(helper, sw, id.get("sw")))
				.thenWaitUntil(bound(helper, brk, id.get("brk")))
				.thenWaitUntil(bound(helper, bat, id.get("bat")))
				.thenWaitUntil(bound(helper, sensor, id.get("s")))
				.thenWaitUntil(bound(helper, input, id.get("in")))
				.thenWaitUntil(bound(helper, receiver, id.get("rx")))
				.thenWaitUntil(laptopOn(helper, lap))
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(bat, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE)
						.isPresent() && energy().node(id.get("brk").get()).isPresent() && energy().node(id.get("sw").get()).isPresent()
						&& helper.getBlockState(sensor).getValue(PresenceSensorBlock.ACTIVE), "ready"))
				.thenExecute(() -> {
					((SimpleEnergyStorage) helper.getBlockEntity(bat, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE)
							.orElseThrow()).restore(50_000, 0);
					helper.getBlockEntity(input, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					helper.getBlockEntity(receiver, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					cells.forEach(c -> cell(helper, c));
					DeviceId l = id.get("lap").get();
					Automation rep = new Automation(UUID.randomUUID(), me, "test", l, 0, Automation.Mode.REPEAT, Automation.MIN_INTERVAL, 10, true,
							Automation.State.SCHEDULED, now() + 2, 0, -1, "", Optional.empty(), Optional.of(Automation.Action.message("Repeat")), 50);
					List<Automation> list = List.of(rep,
							event(me, Automation.Mode.ON_SIGNAL, new Automation.Trigger(id.get("rx").get(), 3, 50, Automation.Direction.FALLING), l,
									Automation.Action.message("Signal"), 30),
							event(me, Automation.Mode.ON_BATTERY, new Automation.Trigger(id.get("bat").get(), 0, 25, Automation.Direction.FALLING), l,
									Automation.Action.message("Battery"), 30),
							event(me, Automation.Mode.ON_SWITCH, Automation.Trigger.transition(id.get("sw").get(), Automation.Change.CLOSE), l,
									Automation.Action.message("Switch"), 30),
							event(me, Automation.Mode.ON_BREAKER, Automation.Trigger.transition(id.get("brk").get(), Automation.Change.OPEN), l,
									Automation.Action.message("Breaker"), 30),
							event(me, Automation.Mode.ON_PRESENCE, Automation.Trigger.transition(id.get("s").get(), Automation.Change.CLOSE), l,
									Automation.Action.message("Presence"), 30));
					for (Automation a : list) {
						auto.put(a.act().text(), a.id());
						automations().put(a);
					}
				})
				// a repeating trigger (every 20 ticks) with a 50-tick delay: several actions of one automation wait at once
				.thenWaitUntil(() -> check(helper, pendingOf(auto.get("Repeat")) >= 2, "several waiting for the repeat"))
				.thenExecute(() -> check(helper, !inbox(helper, lap).contains("Repeat"), "none ran yet"))
				.thenWaitUntil(() -> check(helper, engine().route(id.get("in").get(), id.get("rx").get()).reachable(), "network"))
				.thenExecute(() -> {
					automations().delete(auto.get("Repeat"));
					helper.setBlock(new BlockPos(0, 1, 1), Blocks.REDSTONE_BLOCK); // signal
					((SimpleEnergyStorage) helper.getBlockEntity(bat, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE)
							.orElseThrow()).restore(10_000, 0); // battery falls below 25 %
					PowerSwitchBlock.setClosed(helper.getLevel(), helper.absolutePos(sw), true); // switch closes
					energy().tripBreaker(id.get("brk").get()); // breaker trips
					Vec3 c = Vec3.atCenterOf(helper.absolutePos(sensor));
					p.setPos(c.x + 1, c.y, c.z); // someone arrives
				})
				.thenWaitUntil(() -> check(helper, List.of("Signal", "Battery", "Switch", "Breaker", "Presence").stream()
						.allMatch(t -> get(auto.get(t)).runs() == 1), "every trigger fired"))
				.thenExecute(() -> {
					List<String> mail = inbox(helper, lap);
					check(helper, List.of("Signal", "Battery", "Switch", "Breaker", "Presence").stream().noneMatch(mail::contains),
							"nothing ran when they fired: " + mail);
				})
				.thenWaitUntil(() -> check(helper, inbox(helper, lap).containsAll(List.of("Signal", "Battery", "Switch", "Breaker", "Presence")),
						"each ran after its delay: " + inbox(helper, lap)))
				.thenExecute(() -> {
					for (String t : List.of("Signal", "Battery", "Switch", "Breaker", "Presence")) {
						Automation a = get(auto.get(t));
						check(helper, ranAt(a) == a.lastRun() + 30, t + ": 30 ticks after its trigger: " + a.lastRun() + " -> " + a.last());
					}
					check(helper, automations().pending().stream().noneMatch(x -> x.automation().equals(auto.get("Repeat"))),
							"deleting the repeat cancelled what it had waiting");
					check(helper, !inbox(helper, lap).contains("Repeat"), "and none of it ran");
					helper.setBlock(new BlockPos(0, 1, 1), Blocks.AIR);
					p.setPos(p.getX() + 500, p.getY(), p.getZ());
					cleanup(me);
					cells.forEach(c -> uncell(helper, c));
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ edit, switch off, delete; the target at run time

	@GameTest(maxTicks = 600, environment = "nextech-gametest:isolated_delayed_actions")
	public void editsCancelWaitingActionsAndTargetsAreCheckedWhenTheyRun(GameTestHelper helper) {
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = UUID.randomUUID();
		BlockPos a1 = new BlockPos(1, 1, 1);
		BlockPos a2 = new BlockPos(3, 1, 1);
		BlockPos a3 = new BlockPos(5, 1, 1);
		BlockPos a4 = new BlockPos(1, 1, 4);
		AtomicReference<DeviceId> s1 = new AtomicReference<>();
		AtomicReference<DeviceId> s2 = new AtomicReference<>();
		AtomicReference<DeviceId> s3 = new AtomicReference<>();
		AtomicReference<DeviceId> s4 = new AtomicReference<>();
		AtomicReference<UUID> edited = new AtomicReference<>();
		AtomicReference<UUID> disabled = new AtomicReference<>();
		AtomicReference<UUID> deleted = new AtomicReference<>();
		AtomicReference<UUID> replaced = new AtomicReference<>();
		AtomicReference<UUID> unauthorized = new AtomicReference<>();
		AtomicLong cancelled = new AtomicLong();
		owned(helper, a1, EnergyContent.POWER_SWITCH, me);
		owned(helper, a2, EnergyContent.POWER_SWITCH, me);
		owned(helper, a3, EnergyContent.POWER_SWITCH, me);
		owned(helper, a4, EnergyContent.POWER_SWITCH, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, a1, s1))
				.thenWaitUntil(bound(helper, a2, s2))
				.thenWaitUntil(bound(helper, a3, s3))
				.thenWaitUntil(bound(helper, a4, s4))
				.thenExecute(() -> {
					long at = now() + 3;
					Automation e = new Automation(UUID.randomUUID(), me, "test", s1.get(), 0, Automation.Mode.REPEAT, 200, 10, true,
							Automation.State.SCHEDULED, at, 0, -1, "", Optional.empty(), Optional.of(close(true)), 60);
					Automation d = once(me, s2.get(), close(true), at, 60);
					Automation x = once(me, s3.get(), close(true), at, 60);
					Automation r = once(me, s4.get(), close(true), at, 40);
					Automation u = once(stranger.getUUID(), s2.get(), close(false), at, 20); // not the stranger's switch
					edited.set(e.id());
					disabled.set(d.id());
					deleted.set(x.id());
					replaced.set(r.id());
					unauthorized.set(u.id());
					List.of(e, d, x, r, u).forEach(automations()::put);
					cancelled.set(automations().cancelledPending());
				})
				.thenWaitUntil(() -> check(helper, List.of(edited, disabled, deleted, replaced, unauthorized).stream().allMatch(i -> get(i.get()).runs() == 1),
						"all fired"))
				.thenExecute(() -> {
					check(helper, automations().pending().size() >= 5, "five waiting");
					// edited to another target: the old action never runs, not even against the new target
					Automation e = get(edited.get());
					automations().put(new Automation(e.id(), e.owner(), e.ownerName(), s3.get(), e.channel(), e.mode(), e.interval(), e.pulse(), true,
							Automation.State.SCHEDULED, now() + 200, e.runs(), e.lastRun(), e.last(), e.trigger(), e.action(), e.delay()));
					// switched off, deleted
					automations().setEnabled(disabled.get(), false);
					automations().delete(deleted.get());
					check(helper, pendingOf(edited.get()) == 0 && pendingOf(disabled.get()) == 0 && pendingOf(deleted.get()) == 0,
							"edit, off and delete remove what waited");
					check(helper, automations().cancelledPending() == cancelled.get() + 3, "counted as cancelled");
					// the replacement of a target: a new switch with a new id
					helper.setBlock(a4, Blocks.AIR);
					owned(helper, a4, EnergyContent.POWER_SWITCH, me);
				})
				.thenIdle(70)
				.thenExecute(() -> {
					check(helper, !closed(helper, a1) && !closed(helper, a2) && !closed(helper, a3), "the cancelled actions never ran");
					Automation r = get(replaced.get());
					check(helper, r.state() == Automation.State.MISSED && r.last().startsWith("skipped: target missing (delayed"), "replaced target: " + r.last());
					check(helper, !closed(helper, a4), "the replacement was not touched");
					Automation u = get(unauthorized.get());
					check(helper, u.state() == Automation.State.MISSED && u.last().startsWith("skipped: its owner may no longer configure the target"),
							"unauthorized at run time: " + u.last());
					cleanup(me);
					cleanup(stranger.getUUID());
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ order, per-tick budget

	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_delayed_order")
	public void dueActionsRunInOrderWithinThePerTickBudget(GameTestHelper helper) {
		List<UUID> owners = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
		DeviceId nobody = new DeviceId(UUID.randomUUID()); // no such device: every run is a quick "skipped", still a run
		List<UUID> first = new ArrayList<>();
		List<UUID> second = new ArrayList<>();
		AtomicLong t = new AtomicLong();
		helper.startSequence()
				.thenExecute(() -> {
					t.set(now() + 3);
					// 32 fire at T (22 ticks), 10 at T + 1 (21 ticks): 42 are due at T + 22
					for (int i = 0; i < 42; i++) {
						Automation a = once(owners.get(i % 3), nobody, close(true), i < 32 ? t.get() : t.get() + 1, i < 32 ? 22 : 21);
						(i < 32 ? first : second).add(a.id());
						automations().put(a);
					}
				})
				.thenWaitUntil(() -> check(helper, now() > t.get() + 24, "past the due tick"))
				.thenExecute(() -> {
					List<Automation> all = new ArrayList<>();
					first.forEach(i -> all.add(get(i)));
					second.forEach(i -> all.add(get(i)));
					long due = t.get() + 22;
					long atDue = all.stream().filter(a -> ranAt(a) == due).count();
					long next = all.stream().filter(a -> ranAt(a) == due + 1).count();
					check(helper, atDue == Automations.MAX_PER_TICK && next == 10, "32 on the due tick, the rest the next: " + atDue + " / " + next);
					check(helper, all.stream().allMatch(a -> a.state() == Automation.State.MISSED && a.last().startsWith("skipped: target missing")),
							"each checked its (missing) target");
					// the order: those that fired first (lower numbers) ran first
					check(helper, first.stream().allMatch(i -> ranAt(get(i)) == due), "the first 32 (fired first) ran on the due tick");
					owners.forEach(DelayedActionGameTests::cleanup);
				})
				.thenSucceed();
	}

	/**
	 * The per-owner limit, in the world: one owner's 16 repeating automations (every 20 ticks, an hour's
	 * delay) reach 64 waiting actions and no more. (The world-wide limit is checked by the same method,
	 * tested in AutomationLimitsTest: filling a shared test world to 1,024 would refuse the other tests'
	 * delayed actions running at the same time.)
	 */
	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_delayed_limits")
	public void thePerOwnerLimitHolds(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		DeviceId nobody = new DeviceId(UUID.randomUUID());
		helper.startSequence()
				.thenExecute(() -> {
					for (int i = 0; i < 16; i++) {
						automations().put(new Automation(UUID.randomUUID(), me, "test", nobody, 0, Automation.Mode.REPEAT, Automation.MIN_INTERVAL, 10, true,
								Automation.State.SCHEDULED, now() + 2 + (i % 4), 0, -1, "", Optional.empty(), Optional.of(close(true)), Automation.MAX_DELAY));
					}
				})
				.thenWaitUntil(() -> check(helper, automations().pending().stream().filter(p -> p.owner().equals(me)).count()
						== Automations.MAX_PENDING_PER_OWNER, "the owner reached its limit"))
				.thenIdle(45)
				.thenExecute(() -> {
					long n = automations().pending().stream().filter(p -> p.owner().equals(me)).count();
					check(helper, n == Automations.MAX_PENDING_PER_OWNER, "never more than " + Automations.MAX_PENDING_PER_OWNER + ": " + n);
					check(helper, automations().of(me).stream()
							.anyMatch(a -> a.last().equals("skipped: its owner has " + Automations.MAX_PENDING_PER_OWNER + " delayed actions waiting")),
							"the per-owner limit is reported");
					cleanup(me);
					check(helper, automations().pending().stream().noneMatch(p -> p.owner().equals(me)), "deleting them cancelled all");
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ restart, unloaded targets

	@GameTest(maxTicks = 400, environment = "nextech-gametest:chunk_isolated_delayed_action")
	public void waitingActionsSurviveARestartAndSkipUnloadedTargets(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos sw = new BlockPos(2, 1, 2);
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<UUID> kept = new AtomicReference<>();
		AtomicReference<PendingAction> before = new AtomicReference<>();
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, sw, s))
				.thenExecute(() -> {
					Automation k = once(me, s.get(), close(true), now() + 2, 60);
					kept.set(k.id());
					automations().put(k);
				})
				.thenWaitUntil(() -> check(helper, get(kept.get()).runs() == 1, "fired"))
				.thenExecute(() -> {
					Optional<PendingAction> w = automations().pending().stream().filter(p -> p.automation().equals(kept.get())).findFirst();
					check(helper, w.isPresent(), "waiting: " + get(kept.get()).last());
					before.set(w.orElseThrow());
					// written and read as on disk, then the service restarts from it
					AutomationSavedData data = helper.getLevel().getServer().overworld().getDataStorage().computeIfAbsent(AutomationSavedData.TYPE);
					check(helper, AutomationSavedData.parse(data.write()).pending().contains(before.get()), "the waiting action is saved");
					Automations.stop();
					Automations.start(helper.getLevel().getServer());
					check(helper, automations().pending().contains(before.get()), "reloaded with the same tick: the wait is not reset");
				})
				.thenWaitUntil(() -> check(helper, closed(helper, sw), "the kept one ran after the restart"))
				.thenExecute(() -> {
					check(helper, before.get() != null && ranAt(get(kept.get())) == before.get().due(), "at its saved tick: " + get(kept.get()).last());
					String result = get(kept.get()).last();
					Automations.stop();
					Automations.start(helper.getLevel().getServer());
					check(helper, automations().pending().isEmpty(), "done actions are not saved: nothing to replay");
					PowerSwitchBlock.setClosed(helper.getLevel(), helper.absolutePos(sw), false);
					helper.runAfterDelay(30, () -> check(helper, !closed(helper, sw) && get(kept.get()).last().equals(result), "not replayed"));
				})
				.thenIdle(35)
				.thenExecute(() -> cleanup(me))
				.thenSucceed();
	}

	@GameTest(maxTicks = 300, environment = "nextech-gametest:chunk_isolated_delayed_unloaded")
	public void aDelayedActionSkipsAnUnloadedTargetWithoutLoadingIt(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos far = new BlockPos(2, 1, 2);
		AtomicReference<DeviceId> f = new AtomicReference<>();
		AtomicReference<UUID> away = new AtomicReference<>();
		owned(helper, far, EnergyContent.POWER_SWITCH, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, far, f))
				.thenExecute(() -> {
					Automation w = once(me, f.get(), close(true), now() + 2, 30);
					away.set(w.id());
					automations().put(w);
				})
				.thenWaitUntil(() -> check(helper, get(away.get()).runs() == 1, "fired while loaded"))
				.thenExecute(() -> devices().chunkUnloaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(far))))
				.thenWaitUntil(() -> check(helper, ranAt(get(away.get())) > 0, "its time came"))
				.thenExecute(() -> {
					Automation w = get(away.get());
					check(helper, w.state() == Automation.State.MISSED && w.last().startsWith("skipped: target unloaded"), "skipped, not loaded: " + w.last());
					check(helper, devices().find(f.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "still dormant");
					check(helper, !closed(helper, far), "not touched");
					devices().chunkLoaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(far)));
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ loop prevention and rate limits

	@GameTest(maxTicks = 600, environment = "nextech-gametest:isolated_delayed_loops")
	public void delayedActionsKeepTheLoopRulesAndTheEventGap(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos sw = new BlockPos(1, 1, 4);
		BlockPos brk = new BlockPos(3, 1, 4);
		BlockPos hand = new BlockPos(5, 1, 4);
		BlockPos input = new BlockPos(1, 1, 1);
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos receiver = new BlockPos(5, 1, 1);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1));
		Map<String, AtomicReference<DeviceId>> id = new HashMap<>();
		for (String k : List.of("sw", "brk", "hand", "in", "rx")) {
			id.put(k, new AtomicReference<>());
		}
		Map<String, UUID> w = new HashMap<>();
		AtomicLong cooling = new AtomicLong();
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		owned(helper, brk, EnergyContent.CIRCUIT_BREAKER, me);
		owned(helper, hand, EnergyContent.POWER_SWITCH, me);
		TestPower.generator(helper, input.below());
		owned(helper, input, NetworkContent.TERMINAL, me);
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.below());
		TestPower.generator(helper, receiver.below());
		owned(helper, receiver, NetworkContent.TERMINAL, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, sw, id.get("sw")))
				.thenWaitUntil(bound(helper, brk, id.get("brk")))
				.thenWaitUntil(bound(helper, hand, id.get("hand")))
				.thenWaitUntil(bound(helper, input, id.get("in")))
				.thenWaitUntil(bound(helper, receiver, id.get("rx")))
				.thenWaitUntil(() -> check(helper, energy().node(id.get("brk").get()).isPresent() && energy().node(id.get("sw").get()).isPresent(), "grid"))
				.thenExecute(() -> {
					helper.getBlockEntity(input, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					helper.getBlockEntity(receiver, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					cells.forEach(c -> cell(helper, c));
				})
				.thenWaitUntil(() -> check(helper, engine().route(id.get("in").get(), id.get("rx").get()).reachable(), "network"))
				.thenExecute(() -> {
					DeviceId h = id.get("hand").get();
					Automation.Action idle = Automation.Action.redstone(RedstoneControl.IGNORE);
					// watchers of what the delayed actions change
					List<Automation> watchers = List.of(
							event(me, Automation.Mode.ON_SWITCH, Automation.Trigger.transition(id.get("sw").get(), Automation.Change.ANY), h, idle, 0),
							event(me, Automation.Mode.ON_BREAKER, Automation.Trigger.transition(id.get("brk").get(), Automation.Change.ANY), h, idle, 0),
							event(me, Automation.Mode.ON_SIGNAL, new Automation.Trigger(id.get("rx").get(), 3, 50, Automation.Direction.FALLING), h, idle, 0));
					w.put("switch", watchers.get(0).id());
					w.put("breaker", watchers.get(1).id());
					w.put("signal", watchers.get(2).id());
					watchers.forEach(automations()::put);
					// the delayed actions
					automations().put(once(me, id.get("sw").get(), close(true), now() + 2, 25));
					automations().put(once(me, id.get("brk").get(), new Automation.Action(Automation.ActionKind.BREAKER, false), now() + 2, 25));
					automations().put(once(me, id.get("in").get(), Automation.Action.PULSE, now() + 2, 25));
				})
				.thenIdle(60)
				.thenExecute(() -> {
					check(helper, closed(helper, sw) && energy().breakerState(id.get("brk").get(), CircuitBreakerBlockEntity.STATE).tripped(),
							"the delayed switch and breaker actions ran");
					check(helper, get(w.get("switch")).runs() == 0, "a delayed switch action is still the automation's own change: no event");
					check(helper, get(w.get("breaker")).runs() == 0, "a delayed breaker action too");
					check(helper, get(w.get("signal")).runs() == 0, "a delayed pulse is still an automation signal: no event");
					// the event gap counts from the trigger: rapid hand toggles queue at most one delayed action per second
					Automation g = event(me, Automation.Mode.ON_SWITCH, Automation.Trigger.transition(id.get("hand").get(), Automation.Change.ANY),
							id.get("sw").get(), close(false), 200);
					w.put("gap", g.id());
					automations().put(g);
					cooling.set(automations().coolingEvents());
				})
				.thenExecute(() -> helper.useBlock(hand, helper.makeMockPlayer(GameType.SURVIVAL)))
				.thenIdle(4)
				.thenExecute(() -> helper.useBlock(hand, helper.makeMockPlayer(GameType.SURVIVAL)))
				.thenIdle(4)
				.thenExecute(() -> helper.useBlock(hand, helper.makeMockPlayer(GameType.SURVIVAL)))
				.thenIdle(10)
				.thenExecute(() -> {
					check(helper, pendingOf(w.get("gap")) == 1, "one waiting, not three: " + pendingOf(w.get("gap")));
					check(helper, automations().coolingEvents() >= cooling.get() + 2, "the others fell in the gap");
					cleanup(me);
					cells.forEach(c -> uncell(helper, c));
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ the editor

	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_delayed_actions")
	public void theEditorSetsAndShowsADelayAndRefusesBadOnes(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos sw = new BlockPos(1, 1, 1);
		BlockPos lap = new BlockPos(1, 1, 4);
		AtomicReference<DeviceId> s = new AtomicReference<>();
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		owned(helper, lap, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, sw, s))
				.thenWaitUntil(bound(helper, lap, new AtomicReference<>()))
				.thenExecute(() -> {
					LaptopApp app = LaptopApps.find(RedstoneAutomationApp.ID).orElseThrow();
					AppSession session = new AppSession(owner, helper.getBlockEntity(lap, LaptopBlockEntity.class), RedstoneAutomationApp.ID);
					app.act(session, "new", Map.of());
					app.act(session, "action:SWITCH", Map.of());
					app.act(session, "target:" + s.get().uuid(), Map.of());
					String edit = text(app.view(session));
					check(helper, edit.contains("Delay no delay (at once)") && edit.contains("[−-]") && edit.contains("[+]"), "no delay by default:\n" + edit);
					app.act(session, "delay:600", Map.of());
					check(helper, text(app.view(session)).contains("Delay 30 s (600 t)"), "30 s");
					for (String bad : new String[] {"delay:-1", "delay:72001", "delay:abc", "delay:"}) {
						app.act(session, bad, Map.of());
						check(helper, !session.feedbackOk() && text(app.view(session)).contains("Delay 30 s (600 t)"), "refused " + bad);
					}
					app.act(session, "save", Map.of("time", "100"));
					check(helper, session.feedbackOk(), "saved: " + session.feedback());
					Automation a = automations().of(me).getFirst();
					check(helper, a.delay() == 600, "stored: " + a.delay());
					String list = text(app.view(new AppSession(owner, helper.getBlockEntity(lap, LaptopBlockEntity.class), RedstoneAutomationApp.ID)));
					check(helper, list.contains("every 100 t (5 s), then 30 s"), "listed with its delay:\n" + list);
					app.act(session, "edit:" + a.id(), Map.of());
					check(helper, text(app.view(session)).contains("Delay 30 s (600 t)"), "editing shows it");
					app.act(session, "delay:0", Map.of());
					app.act(session, "save", Map.of("time", "100"));
					check(helper, get(a.id()).delay() == 0, "back to no delay");
					cleanup(me);
				})
				.thenSucceed();
	}
}
