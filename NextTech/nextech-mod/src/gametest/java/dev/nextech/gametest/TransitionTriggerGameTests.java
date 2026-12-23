package dev.nextech.gametest;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.automation.Automation;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.CircuitBreakerBlockEntity;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.PowerSwitchBlock;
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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Switch and breaker triggers: an automation starts when a power switch opens or closes, or a
 * circuit breaker trips or resets, as the energy grid applies it (never on load, never on an
 * unchanged state); a switch state set by an automation's own action is not an event; physical
 * redstone loops stay within the event limits.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class TransitionTriggerGameTests {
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

	private static Runnable bound(GameTestHelper helper, BlockPos relative, AtomicReference<DeviceId> out) {
		return () -> {
			Optional<DeviceId> id = helper.getBlockEntity(relative, DeviceHostBlockEntity.class).deviceId();
			check(helper, id.isPresent(), "host at " + relative + " not bound yet");
			check(helper, energy().nodeAt(helper.getLevel(), helper.absolutePos(relative)).isPresent()
					|| !(helper.getBlockEntity(relative, DeviceHostBlockEntity.class) instanceof dev.nextech.mod.content.energy.EnergyDeviceBlockEntity),
					"host at " + relative + " not in the grid yet");
			out.set(id.get());
		};
	}

	private static void owned(GameTestHelper helper, BlockPos pos, Block block, UUID owner) {
		helper.setBlock(pos, block);
		helper.getBlockEntity(pos, DeviceHostBlockEntity.class).setPendingOwner(owner);
	}

	private static Automation watch(UUID owner, Automation.Mode mode, DeviceId source, Automation.Change change, DeviceId target, Automation.Action act) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, mode, 0, 10, true, Automation.State.SCHEDULED, -1, 0, -1, "",
				Optional.of(Automation.Trigger.transition(source, change)), Optional.of(act));
	}

	private static Automation get(UUID id) {
		return automations().find(id).orElseThrow();
	}

	private static int runs(AtomicReference<UUID> id) {
		return get(id.get()).runs();
	}

	private static void cleanup(UUID owner) {
		automations().of(owner).forEach(a -> automations().delete(a.id()));
	}

	private static boolean closed(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(PowerSwitchBlock.CLOSED);
	}

	private static boolean tripped(GameTestHelper helper, AtomicReference<DeviceId> breaker) {
		return energy().breakerState(breaker.get(), CircuitBreakerBlockEntity.STATE).tripped();
	}

	private static LaptopBlockEntity laptop(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockEntity(pos, LaptopBlockEntity.class);
	}

	private static Runnable on(GameTestHelper helper, BlockPos pos) {
		return () -> {
			laptop(helper, pos).setCharge(LaptopBlockEntity.CAPACITY);
			check(helper, laptop(helper, pos).switchOn(), "laptop starts");
		};
	}

	private static List<String> inbox(GameTestHelper helper, BlockPos pos) {
		return laptop(helper, pos).state().inbox().stream().map(LaptopState.Mail::text).toList();
	}

	private static String counts(AtomicReference<UUID> any, AtomicReference<UUID> open, AtomicReference<UUID> close) {
		return "any " + runs(any) + ", open " + runs(open) + ", close " + runs(close);
	}

	private static Runnable expect(GameTestHelper helper, AtomicReference<UUID> any, AtomicReference<UUID> open, AtomicReference<UUID> close,
			int a, int o, int c, String what) {
		return () -> check(helper, runs(any) == a && runs(open) == o && runs(close) == c, what + ": " + counts(any, open, close));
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

	// ------------------------------------------------------------------ power switch

	@GameTest(maxTicks = 600, environment = "nextech-gametest:isolated_transition_triggers")
	public void aSwitchTriggerFiresOnRealTransitionsByHandAndRedstone(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos sw = new BlockPos(1, 1, 1);
		BlockPos input = new BlockPos(1, 1, 0);
		BlockPos lap = new BlockPos(4, 1, 4);
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<DeviceId> l = new AtomicReference<>();
		AtomicReference<UUID> any = new AtomicReference<>();
		AtomicReference<UUID> open = new AtomicReference<>();
		AtomicReference<UUID> close = new AtomicReference<>();
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		owned(helper, lap, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, sw, s))
				.thenWaitUntil(bound(helper, lap, l))
				.thenWaitUntil(on(helper, lap))
				.thenExecute(() -> {
					Automation a = watch(me, Automation.Mode.ON_SWITCH, s.get(), Automation.Change.ANY, l.get(), Automation.Action.message("Switch changed"));
					Automation o = watch(me, Automation.Mode.ON_SWITCH, s.get(), Automation.Change.OPEN, l.get(), Automation.Action.message("Switch opened"));
					Automation c = watch(me, Automation.Mode.ON_SWITCH, s.get(), Automation.Change.CLOSE, l.get(), Automation.Action.message("Switch closed"));
					any.set(a.id());
					open.set(o.id());
					close.set(c.id());
					List.of(a, o, c).forEach(automations()::put);
				})
				.thenIdle(5)
				.thenExecute(expect(helper, any, open, close, 0, 0, 0, "loading and placing are no transition"))
				// by hand: closes
				.thenExecute(() -> helper.useBlock(sw, helper.makeMockPlayer(GameType.SURVIVAL)))
				.thenWaitUntil(expect(helper, any, open, close, 1, 0, 1, "closed by hand"))
				.thenExecute(() -> check(helper, inbox(helper, lap).containsAll(List.of("Switch changed", "Switch closed"))
						&& !inbox(helper, lap).contains("Switch opened"), "the laptop got the two alerts: " + inbox(helper, lap)))
				.thenIdle(25) // past the one-run-per-second gap
				// by hand: opens
				.thenExecute(() -> helper.useBlock(sw, helper.makeMockPlayer(GameType.SURVIVAL)))
				.thenWaitUntil(expect(helper, any, open, close, 2, 1, 1, "opened by hand"))
				.thenIdle(25)
				// unchanged: the setter, a /setblock-like state write and a redstone mode with no input change nothing
				.thenExecute(() -> {
					check(helper, !PowerSwitchBlock.setClosed(helper.getLevel(), helper.absolutePos(sw), false), "already open");
					helper.setBlock(sw, helper.getBlockState(sw).setValue(PowerSwitchBlock.CLOSED, false));
					check(helper, PowerSwitchBlock.setRedstone(helper.getLevel(), helper.absolutePos(sw), RedstoneControl.ON_WHEN_POWERED), "follows redstone");
				})
				.thenIdle(25)
				.thenExecute(expect(helper, any, open, close, 2, 1, 1, "an unchanged state fires nothing"))
				// redstone: a signal closes it, its end opens it
				.thenExecute(() -> helper.setBlock(input, Blocks.REDSTONE_BLOCK))
				.thenWaitUntil(expect(helper, any, open, close, 3, 1, 2, "closed by redstone"))
				.thenIdle(25)
				.thenExecute(() -> helper.setBlock(input, Blocks.AIR))
				.thenWaitUntil(expect(helper, any, open, close, 4, 2, 2, "opened by redstone"))
				.thenIdle(25)
				.thenExecute(() -> {
					check(helper, !closed(helper, sw), "open");
					check(helper, get(any.get()).last().equals("message delivered (replaced its earlier copy)"), "recorded: " + get(any.get()).last());
					List<String> mail = inbox(helper, lap);
					check(helper, mail.size() == 3, "one copy of each alert: " + mail);
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ circuit breaker

	@GameTest(maxTicks = 700, environment = "nextech-gametest:isolated_transition_triggers")
	public void aBreakerTriggerFiresOnTripAndResetOnly(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos breaker = new BlockPos(2, 1, 1);
		BlockPos battery = new BlockPos(4, 1, 1);
		List<BlockPos> extra = List.of(new BlockPos(1, 2, 1), new BlockPos(1, 0, 1), new BlockPos(1, 1, 0));
		BlockPos lap = new BlockPos(4, 1, 5);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> l = new AtomicReference<>();
		AtomicReference<UUID> any = new AtomicReference<>();
		AtomicReference<UUID> trip = new AtomicReference<>();
		AtomicReference<UUID> reset = new AtomicReference<>();
		// four generators (512 FE/t) into a breaker and a battery that takes it all: an overload
		helper.setBlock(new BlockPos(1, 1, 1), EnergyContent.REINFORCED_CABLE);
		TestPower.generator(helper, new BlockPos(0, 1, 1));
		extra.forEach(p -> TestPower.generator(helper, p));
		owned(helper, breaker, EnergyContent.CIRCUIT_BREAKER, me);
		helper.setBlock(new BlockPos(3, 1, 1), EnergyContent.REINFORCED_CABLE);
		helper.setBlock(battery, EnergyContent.BATTERY);
		owned(helper, lap, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, breaker, b))
				.thenWaitUntil(bound(helper, lap, l))
				.thenWaitUntil(on(helper, lap))
				.thenExecute(() -> {
					Automation a = watch(me, Automation.Mode.ON_BREAKER, b.get(), Automation.Change.ANY, l.get(), Automation.Action.message("Breaker changed"));
					Automation t = watch(me, Automation.Mode.ON_BREAKER, b.get(), Automation.Change.OPEN, l.get(), Automation.Action.message("Breaker tripped"));
					Automation r = watch(me, Automation.Mode.ON_BREAKER, b.get(), Automation.Change.CLOSE, l.get(), Automation.Action.message("Breaker reset"));
					any.set(a.id());
					trip.set(t.id());
					reset.set(r.id());
					List.of(a, t, r).forEach(automations()::put);
				})
				// the energy system trips it (sustained overload)
				.thenWaitUntil(() -> check(helper, tripped(helper, b), "tripped by the overload"))
				.thenWaitUntil(expect(helper, any, trip, reset, 1, 1, 0, "the trip fired"))
				.thenExecute(() -> extra.forEach(p -> helper.setBlock(p, Blocks.AIR))) // no more overload after a reset
				.thenIdle(60)
				.thenExecute(expect(helper, any, trip, reset, 1, 1, 0, "staying tripped fires nothing more"))
				// a player resets it (use)
				.thenExecute(() -> helper.useBlock(breaker, helper.makeMockPlayer(GameType.SURVIVAL)))
				.thenWaitUntil(expect(helper, any, trip, reset, 2, 1, 1, "reset by hand"))
				.thenIdle(25)
				.thenExecute(() -> check(helper, energy().resetBreaker(b.get()) == EnergyWorld.ActionResult.UNCHANGED, "resetting a closed breaker: unchanged"))
				.thenIdle(25)
				.thenExecute(expect(helper, any, trip, reset, 2, 1, 1, "an unchanged reset fires nothing"))
				// tripped by hand (sneak-use), then reset by the command's path
				.thenExecute(() -> {
					Player p = helper.makeMockPlayer(GameType.SURVIVAL);
					p.setShiftKeyDown(true);
					helper.useBlock(breaker, p);
				})
				.thenWaitUntil(expect(helper, any, trip, reset, 3, 2, 1, "tripped by hand"))
				.thenIdle(25)
				.thenExecute(() -> check(helper, energy().resetBreaker(b.get()) == EnergyWorld.ActionResult.DONE, "reset (as /nextech energy breaker)"))
				.thenWaitUntil(expect(helper, any, trip, reset, 4, 2, 2, "reset by command"))
				.thenExecute(() -> {
					check(helper, inbox(helper, lap).size() == 3, "one copy of each alert: " + inbox(helper, lap));
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ every action, several watchers, own changes

	@GameTest(maxTicks = 800, environment = "nextech-gametest:isolated_transition_triggers")
	public void everyActionRunsFromBothTriggersAndOwnChangesStartNothing(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos sw = new BlockPos(1, 1, 3); // the watched switch
		BlockPos brk = new BlockPos(3, 1, 3); // the watched breaker (tripped and reset by hand)
		BlockPos out = new BlockPos(5, 1, 3); // a switch the actions set
		BlockPos gen = new BlockPos(1, 1, 6);
		BlockPos bat = new BlockPos(3, 1, 6);
		BlockPos lap = new BlockPos(5, 1, 6);
		BlockPos input = new BlockPos(1, 1, 1);
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos receiver = new BlockPos(5, 1, 1);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1));
		Map<String, AtomicReference<DeviceId>> id = new java.util.HashMap<>();
		for (String k : List.of("sw", "brk", "out", "gen", "bat", "lap", "in", "rx")) {
			id.put(k, new AtomicReference<>());
		}
		List<UUID> bySwitch = new ArrayList<>();
		List<UUID> byBreaker = new ArrayList<>();
		AtomicReference<UUID> fromOut = new AtomicReference<>();
		AtomicLong own = new AtomicLong();
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		owned(helper, brk, EnergyContent.CIRCUIT_BREAKER, me);
		owned(helper, out, EnergyContent.POWER_SWITCH, me);
		owned(helper, gen, EnergyContent.GENERATOR, me);
		helper.getBlockEntity(gen, GeneratorBlockEntity.class).addFuel(100_000);
		owned(helper, bat, EnergyContent.BATTERY, me);
		owned(helper, lap, NetworkContent.LAPTOP, me);
		TestPower.generator(helper, input.below());
		owned(helper, input, NetworkContent.TERMINAL, me);
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.below());
		TestPower.generator(helper, receiver.below());
		owned(helper, receiver, NetworkContent.TERMINAL, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, sw, id.get("sw")))
				.thenWaitUntil(bound(helper, brk, id.get("brk")))
				.thenWaitUntil(bound(helper, out, id.get("out")))
				.thenWaitUntil(bound(helper, gen, id.get("gen")))
				.thenWaitUntil(bound(helper, bat, id.get("bat")))
				.thenWaitUntil(bound(helper, lap, id.get("lap")))
				.thenWaitUntil(bound(helper, input, id.get("in")))
				.thenWaitUntil(bound(helper, receiver, id.get("rx")))
				.thenWaitUntil(on(helper, lap))
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(gen, GeneratorBlockEntity.class).ready()
						&& helper.getBlockEntity(bat, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).isPresent(), "ready"))
				.thenExecute(() -> {
					helper.getBlockEntity(input, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					helper.getBlockEntity(receiver, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					cells.forEach(c -> cell(helper, c));
				})
				.thenWaitUntil(() -> check(helper, engine().route(id.get("in").get(), id.get("rx").get()).reachable(), "network"))
				.thenExecute(() -> {
					// the six actions, from the switch closing
					List<Automation> s = List.of(
							watch(me, Automation.Mode.ON_SWITCH, id.get("sw").get(), Automation.Change.CLOSE, id.get("in").get(), Automation.Action.PULSE),
							watch(me, Automation.Mode.ON_SWITCH, id.get("sw").get(), Automation.Change.CLOSE, id.get("out").get(),
									new Automation.Action(Automation.ActionKind.SWITCH, true)),
							watch(me, Automation.Mode.ON_SWITCH, id.get("sw").get(), Automation.Change.CLOSE, id.get("gen").get(),
									new Automation.Action(Automation.ActionKind.GENERATOR, false)),
							watch(me, Automation.Mode.ON_SWITCH, id.get("sw").get(), Automation.Change.CLOSE, id.get("bat").get(),
									Automation.Action.battery(StorageMode.INPUT_ONLY)),
							// "on while powered" with no input also disables it: the two generator actions agree, whatever their order
							watch(me, Automation.Mode.ON_SWITCH, id.get("sw").get(), Automation.Change.CLOSE, id.get("gen").get(),
									Automation.Action.redstone(RedstoneControl.ON_WHEN_POWERED)),
							watch(me, Automation.Mode.ON_SWITCH, id.get("sw").get(), Automation.Change.CLOSE, id.get("lap").get(),
									Automation.Action.message("Switch closed")));
					// and from the breaker tripping
					List<Automation> b = List.of(
							watch(me, Automation.Mode.ON_BREAKER, id.get("brk").get(), Automation.Change.OPEN, id.get("in").get(), Automation.Action.PULSE),
							watch(me, Automation.Mode.ON_BREAKER, id.get("brk").get(), Automation.Change.OPEN, id.get("out").get(),
									new Automation.Action(Automation.ActionKind.SWITCH, false)),
							watch(me, Automation.Mode.ON_BREAKER, id.get("brk").get(), Automation.Change.OPEN, id.get("gen").get(),
									new Automation.Action(Automation.ActionKind.GENERATOR, true)),
							watch(me, Automation.Mode.ON_BREAKER, id.get("brk").get(), Automation.Change.OPEN, id.get("bat").get(),
									Automation.Action.battery(StorageMode.DISABLED)),
							watch(me, Automation.Mode.ON_BREAKER, id.get("brk").get(), Automation.Change.OPEN, id.get("gen").get(),
									Automation.Action.redstone(RedstoneControl.IGNORE)),
							watch(me, Automation.Mode.ON_BREAKER, id.get("brk").get(), Automation.Change.OPEN, id.get("lap").get(),
									Automation.Action.message("Breaker tripped")));
					// watches the switch the actions set: an action's own change is no event
					Automation f = watch(me, Automation.Mode.ON_SWITCH, id.get("out").get(), Automation.Change.ANY, id.get("lap").get(),
							Automation.Action.message("Out changed"));
					fromOut.set(f.id());
					s.forEach(a -> bySwitch.add(a.id()));
					b.forEach(a -> byBreaker.add(a.id()));
					s.forEach(automations()::put);
					b.forEach(automations()::put);
					automations().put(f);
					own.set(automations().ownTransitions());
					PowerSwitchBlock.setClosed(helper.getLevel(), helper.absolutePos(sw), true);
				})
				.thenWaitUntil(() -> check(helper, bySwitch.stream().allMatch(x -> get(x).runs() == 1), "every switch automation ran"))
				.thenIdle(5)
				.thenExecute(() -> {
					for (UUID x : bySwitch) {
						check(helper, !get(x).last().startsWith("skipped"), get(x).act().kind() + ": " + get(x).last());
					}
					check(helper, closed(helper, out), "SWITCH: the other switch closed");
					check(helper, !helper.getBlockEntity(gen, GeneratorBlockEntity.class).isEnabled()
							&& helper.getBlockState(gen).getValue(RedstoneControl.PROPERTY) == RedstoneControl.ON_WHEN_POWERED, "GENERATOR and REDSTONE");
					check(helper, helper.getBlockEntity(bat, BatteryBlockEntity.class).mode() == StorageMode.INPUT_ONLY, "BATTERY");
					check(helper, inbox(helper, lap).contains("Switch closed"), "MESSAGE");
					check(helper, get(bySwitch.getFirst()).last().startsWith("sent to"), "PULSE: " + get(bySwitch.getFirst()).last());
					// several automations on one source: all ran in the same tick, in id order (the laptop got them in that order)
					long tick = get(bySwitch.getFirst()).lastRun();
					check(helper, bySwitch.stream().allMatch(x -> get(x).lastRun() == tick), "the same tick");
					check(helper, get(fromOut.get()).runs() == 0 && automations().ownTransitions() == own.get() + 1,
							"the switch closed by an action started nothing (" + (automations().ownTransitions() - own.get()) + " own)");
					Player p = helper.makeMockPlayer(GameType.SURVIVAL);
					p.setShiftKeyDown(true);
					helper.useBlock(brk, p); // trips it
				})
				.thenWaitUntil(() -> check(helper, byBreaker.stream().allMatch(x -> get(x).runs() == 1), "every breaker automation ran"))
				.thenIdle(5)
				.thenExecute(() -> {
					for (UUID x : byBreaker) {
						check(helper, !get(x).last().startsWith("skipped"), get(x).act().kind() + ": " + get(x).last());
					}
					check(helper, !closed(helper, out) && helper.getBlockEntity(gen, GeneratorBlockEntity.class).isEnabled()
							&& helper.getBlockState(gen).getValue(RedstoneControl.PROPERTY) == RedstoneControl.IGNORE
							&& helper.getBlockEntity(bat, BatteryBlockEntity.class).mode() == StorageMode.DISABLED
							&& inbox(helper, lap).contains("Breaker tripped"), "every action from the breaker trip");
					check(helper, get(fromOut.get()).runs() == 0, "opened by an action: still nothing");
					check(helper, bySwitch.stream().allMatch(x -> get(x).runs() == 1), "the switch automations did not run again");
					// a person opening the action-closed switch again is a real event
					helper.useBlock(out, helper.makeMockPlayer(GameType.SURVIVAL));
				})
				.thenWaitUntil(() -> check(helper, get(fromOut.get()).runs() == 1, "a hand on the same switch fires"))
				.thenExecute(() -> {
					cleanup(me);
					cells.forEach(c -> uncell(helper, c));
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

	// ------------------------------------------------------------------ a physical redstone loop stays within the limits

	/**
	 * A loop built by the player: the switch's closing makes a terminal send a 30-tick pulse whose
	 * receiver powers the same switch ("on while powered"), so the switch closes and opens again and
	 * again. These are real redstone transitions, so they are events, but the automation runs at most
	 * once a second (the existing event gap); disabling it ends the loop.
	 */
	@GameTest(maxTicks = 600, environment = "nextech-gametest:isolated_transition_loop")
	public void aRedstoneLoopIsHeldToOneRunASecond(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos input = new BlockPos(1, 1, 1);
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos receiver = new BlockPos(5, 1, 1);
		BlockPos sw = new BlockPos(6, 1, 1); // powered by the receiving terminal's pulse
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1));
		AtomicReference<DeviceId> in = new AtomicReference<>();
		AtomicReference<DeviceId> rx = new AtomicReference<>();
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<UUID> loop = new AtomicReference<>();
		AtomicLong start = new AtomicLong();
		AtomicLong cooling = new AtomicLong();
		AtomicInteger transitions = new AtomicInteger();
		TestPower.generator(helper, input.below());
		owned(helper, input, NetworkContent.TERMINAL, me);
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.below());
		TestPower.generator(helper, receiver.below());
		owned(helper, receiver, NetworkContent.TERMINAL, me);
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, input, in))
				.thenWaitUntil(bound(helper, receiver, rx))
				.thenWaitUntil(bound(helper, sw, s))
				.thenExecute(() -> {
					helper.getBlockEntity(input, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					helper.getBlockEntity(receiver, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					cells.forEach(c -> cell(helper, c));
					PowerSwitchBlock.setRedstone(helper.getLevel(), helper.absolutePos(sw), RedstoneControl.ON_WHEN_POWERED);
				})
				.thenWaitUntil(() -> check(helper, engine().route(in.get(), rx.get()).reachable(), "network"))
				.thenExecute(() -> {
					Automation a = new Automation(UUID.randomUUID(), me, "test", in.get(), 3, Automation.Mode.ON_SWITCH, 0, 30, true,
							Automation.State.SCHEDULED, -1, 0, -1, "", Optional.of(Automation.Trigger.transition(s.get(), Automation.Change.ANY)),
							Optional.empty()); // a pulse on channel 3
					loop.set(a.id());
					automations().put(a);
					start.set(automations().now());
					cooling.set(automations().coolingEvents());
					helper.useBlock(sw, helper.makeMockPlayer(GameType.SURVIVAL)); // a hand starts it
				})
				.thenExecute(() -> transitions.set(0))
				.thenIdle(200)
				.thenExecute(() -> {
					Automation a = get(loop.get());
					long ticks = automations().now() - start.get();
					check(helper, a.runs() >= 3, "it is a real loop: " + a.runs() + " runs (" + a.last() + ")");
					check(helper, a.runs() <= ticks / Automation.EVENT_GAP + 1, a.runs() + " runs in " + ticks + " ticks: more than one a second");
					check(helper, automations().coolingEvents() > cooling.get(), "the transitions inside the gap were dropped, not queued");
					check(helper, automations().queuedEvents() == 0, "nothing piles up: " + automations().queuedEvents());
					// switched off, it stops
					automations().setEnabled(a.id(), false);
				})
				.thenIdle(60)
				.thenExecute(() -> {
					int runs = get(loop.get()).runs();
					helper.setBlock(sw, helper.getBlockState(sw)); // nothing
					check(helper, runs == get(loop.get()).runs(), "off: no more runs");
				})
				.thenIdle(40)
				.thenExecute(() -> {
					cleanup(me);
					cells.forEach(c -> uncell(helper, c));
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ the editor, permissions and identity

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_transition_triggers")
	public void theEditorOffersOnlyTheRightSourcesAndChecksThemAgain(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos sw = new BlockPos(1, 1, 1);
		BlockPos brk = new BlockPos(3, 1, 1);
		BlockPos foreign = new BlockPos(5, 1, 1);
		BlockPos lap = new BlockPos(1, 1, 5);
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> f = new AtomicReference<>();
		AtomicReference<DeviceId> l = new AtomicReference<>();
		AtomicReference<UUID> theirs = new AtomicReference<>();
		AtomicReference<UUID> old = new AtomicReference<>();
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		owned(helper, brk, EnergyContent.CIRCUIT_BREAKER, me);
		owned(helper, foreign, EnergyContent.POWER_SWITCH, stranger.getUUID());
		owned(helper, lap, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, sw, s))
				.thenWaitUntil(bound(helper, brk, b))
				.thenWaitUntil(bound(helper, foreign, f))
				.thenWaitUntil(bound(helper, lap, l))
				.thenWaitUntil(on(helper, lap))
				.thenExecute(() -> {
					LaptopApp app = LaptopApps.find(RedstoneAutomationApp.ID).orElseThrow();
					AppSession session = new AppSession(owner, laptop(helper, lap), RedstoneAutomationApp.ID);
					app.act(session, "new", Map.of());
					app.act(session, "action:MESSAGE", Map.of());
					app.act(session, "target:" + l.get().uuid(), Map.of());
					app.act(session, "mode:ON_SWITCH", Map.of());
					String picker = text(app.view(session));
					check(helper, picker.contains("Pick the power switch to watch") && picker.split("\\[Use]").length - 1 == 1,
							"only the owner's switch:\n" + picker);
					app.act(session, "source:" + b.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "a breaker is no switch");
					app.act(session, "source:" + UUID.randomUUID(), Map.of());
					check(helper, !session.feedbackOk(), "a forged id is refused");
					app.act(session, "source:" + f.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "another player's switch is refused");
					app.act(session, "source:" + s.get().uuid(), Map.of());
					app.act(session, "change:FLICKER", Map.of());
					check(helper, !session.feedbackOk(), "an unknown filter is refused");
					app.act(session, "change:OPEN", Map.of());
					String edit = text(app.view(session));
					check(helper, edit.contains("When it opens") && edit.contains("[Opens-]") && edit.contains("[Switch-]"), "the filter:\n" + edit);
					app.act(session, "save", Map.of("text", "Door switch opened"));
					check(helper, session.feedbackOk(), "saved: " + session.feedback());
					Automation a = automations().of(me).getFirst();
					check(helper, a.mode() == Automation.Mode.ON_SWITCH && a.trigger().orElseThrow().equals(Automation.Trigger.transition(s.get(),
							Automation.Change.OPEN)), "stored: " + a);
					String list = text(app.view(new AppSession(owner, laptop(helper, lap), RedstoneAutomationApp.ID)));
					check(helper, list.contains("when Power Switch") && list.contains(" opens"), "listed with source and filter:\n" + list);
					// the breaker trigger offers breakers only, with its own words
					app.act(session, "edit:" + a.id(), Map.of());
					check(helper, text(app.view(session)).contains("[Opens-]"), "editing shows the filter");
					app.act(session, "mode:ON_BREAKER", Map.of());
					String breakers = text(app.view(session));
					check(helper, breakers.contains("Pick the circuit breaker to watch") && breakers.split("\\[Use]").length - 1 == 1, "breakers:\n" + breakers);
					app.act(session, "source:" + s.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "a switch is no breaker");
					app.act(session, "source:" + b.get().uuid(), Map.of());
					app.act(session, "change:CLOSE", Map.of());
					check(helper, text(app.view(session)).contains("When it resets") && text(app.view(session)).contains("[Resets-]"), "breaker words");
					app.act(session, "save", Map.of("text", "Breaker reset"));
					check(helper, get(a.id()).mode() == Automation.Mode.ON_BREAKER && automations().of(me).size() == 1, "edited in place: " + get(a.id()));
					// a stranger cannot watch the owner's switch
					AppSession their = new AppSession(stranger, laptop(helper, lap), RedstoneAutomationApp.ID);
					app.act(their, "new", Map.of());
					app.act(their, "mode:ON_SWITCH", Map.of());
					app.act(their, "source:" + s.get().uuid(), Map.of());
					check(helper, !their.feedbackOk(), "a stranger cannot watch it");
					cleanup(me);
					// stored anyway (as if the switch changed hands): checked again when the event runs
					Automation x = watch(stranger.getUUID(), Automation.Mode.ON_SWITCH, s.get(), Automation.Change.ANY, f.get(),
							new Automation.Action(Automation.ActionKind.SWITCH, true));
					theirs.set(x.id());
					automations().put(x);
					// and one on the switch that is about to be replaced
					Automation y = watch(me, Automation.Mode.ON_SWITCH, s.get(), Automation.Change.ANY, l.get(), Automation.Action.message("Old switch"));
					old.set(y.id());
					automations().put(y);
					helper.useBlock(sw, helper.makeMockPlayer(GameType.SURVIVAL));
				})
				.thenWaitUntil(() -> check(helper, get(theirs.get()).runs() == 1 && get(old.get()).runs() == 1, "both ran"))
				.thenExecute(() -> {
					check(helper, get(theirs.get()).last().equals("skipped: its owner may no longer configure the source") && !closed(helper, foreign),
							"unauthorized source: skipped: " + get(theirs.get()).last());
					// replaced: the new switch has a new id; toggling it is nobody's event
					helper.setBlock(sw, Blocks.AIR);
					owned(helper, sw, EnergyContent.POWER_SWITCH, me);
				})
				.thenWaitUntil(() -> check(helper, energy().nodeAt(helper.getLevel(), helper.absolutePos(sw)).isPresent()
						&& !energy().nodeAt(helper.getLevel(), helper.absolutePos(sw)).get().id().equals(s.get()), "a new switch"))
				.thenIdle(25)
				.thenExecute(() -> helper.useBlock(sw, helper.makeMockPlayer(GameType.SURVIVAL)))
				.thenIdle(25)
				.thenExecute(() -> {
					check(helper, get(old.get()).runs() == 1 && get(theirs.get()).runs() == 1, "the replacement fires no old trigger");
					cleanup(me);
					cleanup(stranger.getUUID());
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ unloaded sources, reloads and restarts

	@GameTest(maxTicks = 400, environment = "nextech-gametest:chunk_isolated_transition_trigger")
	public void noEventIsInventedOrReplayedOnUnloadReloadOrRestart(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos sw = new BlockPos(2, 1, 2);
		BlockPos brk = new BlockPos(4, 1, 2);
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<UUID> onSwitch = new AtomicReference<>();
		AtomicReference<UUID> onBreaker = new AtomicReference<>();
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		owned(helper, brk, EnergyContent.CIRCUIT_BREAKER, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, sw, s))
				.thenWaitUntil(bound(helper, brk, b))
				.thenExecute(() -> {
					// a closed switch and a tripped breaker before anyone watches them
					PowerSwitchBlock.setClosed(helper.getLevel(), helper.absolutePos(sw), true);
					check(helper, energy().tripBreaker(b.get()) == EnergyWorld.ActionResult.DONE, "tripped");
				})
				.thenIdle(5)
				.thenExecute(() -> {
					Automation x = watch(me, Automation.Mode.ON_SWITCH, s.get(), Automation.Change.ANY, s.get(),
							Automation.Action.redstone(RedstoneControl.IGNORE));
					Automation y = watch(me, Automation.Mode.ON_BREAKER, b.get(), Automation.Change.ANY, s.get(),
							Automation.Action.redstone(RedstoneControl.IGNORE));
					onSwitch.set(x.id());
					onBreaker.set(y.id());
					automations().put(x);
					automations().put(y);
					// unloaded and loaded again: the grid rebuilds both nodes in their saved states, which is no transition
					// each device's own chunk (they may lie in two chunks, depending on where the test is placed)
					devices().chunkUnloaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(sw)));
					if (!helper.getLevel().getChunkAt(helper.absolutePos(brk)).getPos().equals(helper.getLevel().getChunkAt(helper.absolutePos(sw)).getPos())) {
						devices().chunkUnloaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(brk)));
					}
					// what the device manager's live listener reports on a real unload: the grid drops both nodes
					energy().markDirty(s.get());
					energy().markDirty(b.get());
				})
				.thenWaitUntil(() -> check(helper, devices().find(s.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT))
						&& energy().node(s.get()).isEmpty() && energy().node(b.get()).isEmpty(), "dormant, out of the grid"))
				.thenExecute(() -> {
					// an event that reaches a dormant source's automation is skipped, never deferred
					automations().switchChanged(s.get(), false);
				})
				.thenIdle(3)
				.thenExecute(() -> check(helper, get(onSwitch.get()).runs() == 1 && get(onSwitch.get()).last().equals("skipped: source unloaded"),
						"dormant: skipped: " + get(onSwitch.get()).last()))
				.thenIdle(25) // past the one-run-per-second gap, so an invented reload event could not hide in it
				.thenExecute(() -> {
					devices().chunkLoaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(sw)));
					if (!helper.getLevel().getChunkAt(helper.absolutePos(brk)).getPos().equals(helper.getLevel().getChunkAt(helper.absolutePos(sw)).getPos())) {
						devices().chunkLoaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(brk)));
					}
					energy().markDirty(s.get());
					energy().markDirty(b.get());
				})
				.thenWaitUntil(() -> check(helper, devices().find(s.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE))
						&& energy().node(s.get()).isPresent() && energy().node(b.get()).isPresent(), "loaded again: new nodes, saved states"))
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, get(onSwitch.get()).runs() == 1 && get(onBreaker.get()).runs() == 0, "reloading fired nothing: "
							+ get(onSwitch.get()).runs() + "/" + get(onBreaker.get()).runs());
					check(helper, closed(helper, sw) && tripped(helper, b), "states kept");
					// a queued event is memory only: a restart drops it, nothing is replayed
					automations().breakerChanged(b.get(), false);
					Automations.stop();
					Automations.start(helper.getLevel().getServer());
				})
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, get(onBreaker.get()).runs() == 0 && automations().queuedEvents() == 0, "not replayed after the restart");
					check(helper, energy().resetBreaker(b.get()) == EnergyWorld.ActionResult.DONE, "reset");
				})
				.thenWaitUntil(() -> check(helper, get(onBreaker.get()).runs() == 1, "a real transition after the restart fires"))
				.thenExecute(() -> {
					check(helper, !get(onBreaker.get()).last().startsWith("skipped"), "ran: " + get(onBreaker.get()).last());
					cleanup(me);
				})
				.thenSucceed();
	}
}
