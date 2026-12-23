package dev.nextech.gametest;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.automation.Automation;
import dev.nextech.mod.automation.AutomationSavedData;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.ElectricLampBlock;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.GeneratorState;
import dev.nextech.mod.content.energy.PowerSwitchBlock;
import dev.nextech.mod.content.energy.RedstoneControl;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.TerminalBlockEntity;
import dev.nextech.mod.content.network.TerminalState;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.DeviceManagerApp;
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

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Automations that set how a power switch or generator follows redstone: through the same setter as
 * sneak-use and the Device Manager (the current input applies at once, later changes act as before);
 * from every trigger; the target checked by id, type, load and permission at every run; stored in
 * the automation data (schema 5).
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class RedstoneActionGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static Automations automations() {
		return Automations.get().orElseThrow();
	}

	private static DeviceManager devices() {
		return NexTechRuntime.devices().orElseThrow();
	}

	private static NetworkEngine engine() {
		return NexTechRuntime.network().orElseThrow().engine();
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

	/** An owned generator with fuel (added when it binds). */
	private static void ownedGenerator(GameTestHelper helper, BlockPos pos, UUID owner) {
		owned(helper, pos, EnergyContent.GENERATOR, owner);
		generator(helper, pos).addFuel(500_000);
	}

	private static Automation once(UUID owner, DeviceId target, RedstoneControl mode, long at) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, Automation.Mode.ONCE, 0, 10, true, Automation.State.SCHEDULED, at, 0, -1, "",
				Optional.empty(), Optional.of(Automation.Action.redstone(mode)));
	}

	private static Automation event(UUID owner, Automation.Mode mode, Automation.Trigger trigger, DeviceId target, RedstoneControl set) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, mode, 0, 10, true, Automation.State.SCHEDULED, -1, 0, -1, "",
				Optional.of(trigger), Optional.of(Automation.Action.redstone(set)));
	}

	private static Automation get(UUID id) {
		return automations().find(id).orElseThrow();
	}

	private static RedstoneControl mode(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(RedstoneControl.PROPERTY);
	}

	private static boolean closed(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(PowerSwitchBlock.CLOSED);
	}

	private static GeneratorBlockEntity generator(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockEntity(pos, GeneratorBlockEntity.class);
	}

	private static boolean enabled(GameTestHelper helper, BlockPos pos) {
		return generator(helper, pos).isEnabled();
	}

	private static boolean lit(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(ElectricLampBlock.LIT);
	}

	private static void signal(GameTestHelper helper, BlockPos pos, boolean on) {
		helper.setBlock(pos, on ? Blocks.REDSTONE_BLOCK : Blocks.AIR);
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
		return out.toString();
	}

	/** Runs a one-shot redstone-mode automation 3 ticks from now; remembers its id. */
	private static Runnable setBy(UUID owner, AtomicReference<DeviceId> target, RedstoneControl mode, AtomicReference<UUID> id) {
		return () -> {
			Automation a = once(owner, target.get(), mode, automations().now() + 3);
			id.set(a.id());
			automations().put(a);
		};
	}

	private static Runnable ran(GameTestHelper helper, AtomicReference<UUID> id, String result) {
		return () -> {
			Automation a = get(id.get());
			check(helper, a.state() == Automation.State.DONE && a.last().equals(result), "expected \"" + result + "\": " + a.state() + " " + a.last());
		};
	}

	// ------------------------------------------------------------------ the three modes, on a switch and a generator

	@GameTest(maxTicks = 900, environment = "nextech-gametest:isolated_redstone_actions")
	public void redstoneActionsSetEachModeOnASwitchAndAGenerator(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos supply = new BlockPos(0, 1, 1);
		BlockPos sw = new BlockPos(1, 1, 1);
		BlockPos lamp = new BlockPos(2, 1, 1);
		BlockPos swInput = new BlockPos(1, 1, 0);
		BlockPos gen = new BlockPos(5, 1, 3);
		BlockPos genInput = new BlockPos(6, 1, 3);
		BlockPos laptop = new BlockPos(1, 1, 5);
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<DeviceId> g = new AtomicReference<>();
		AtomicReference<UUID> a = new AtomicReference<>();
		AtomicLong fuel = new AtomicLong();
		TestPower.generator(helper, supply);
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		ownedGenerator(helper, gen, me); // nothing draws from it: an idle generator keeps its fuel
		owned(helper, laptop, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, sw, s))
				.thenWaitUntil(bound(helper, gen, g))
				.thenWaitUntil(bound(helper, laptop, new AtomicReference<>()))
				.thenWaitUntil(() -> check(helper, generator(helper, gen).ready(), "generator ready"))
				// the default is untouched: a signal does nothing
				.thenExecute(() -> {
					signal(helper, swInput, true);
					signal(helper, genInput, true);
				})
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, mode(helper, sw) == RedstoneControl.IGNORE && !closed(helper, sw), "default: the switch ignores redstone");
					check(helper, mode(helper, gen) == RedstoneControl.IGNORE && enabled(helper, gen), "default: the generator ignores redstone");
					signal(helper, swInput, false);
					signal(helper, genInput, false);
					// closed by hand, input off: "on while powered" opens it at once
					PowerSwitchBlock.setClosed(helper.getLevel(), helper.absolutePos(sw), true);
				})
				.thenWaitUntil(() -> check(helper, lit(helper, lamp), "closed by hand: lit"))
				// ON WHILE POWERED, switch
				.thenExecute(setBy(me, s, RedstoneControl.ON_WHEN_POWERED, a))
				.thenWaitUntil(ran(helper, a, "redstone set to on while powered (switch off)"))
				.thenExecute(() -> check(helper, mode(helper, sw) == RedstoneControl.ON_WHEN_POWERED && !closed(helper, sw),
						"set, and the current input (off) applied at once"))
				.thenWaitUntil(() -> check(helper, !lit(helper, lamp), "the lamp goes dark"))
				.thenExecute(() -> signal(helper, swInput, true))
				.thenWaitUntil(() -> check(helper, closed(helper, sw) && lit(helper, lamp), "a later signal closes it"))
				.thenExecute(() -> signal(helper, swInput, false))
				.thenWaitUntil(() -> check(helper, !closed(helper, sw), "and its end opens it"))
				// the same mode again: idempotent, and recorded as such
				.thenExecute(setBy(me, s, RedstoneControl.ON_WHEN_POWERED, a))
				.thenWaitUntil(ran(helper, a, "redstone already on while powered (switch off)"))
				// OFF WHILE POWERED, switch, with the input on
				.thenExecute(() -> {
					signal(helper, swInput, true);
				})
				.thenIdle(3)
				.thenExecute(() -> check(helper, closed(helper, sw), "on while powered: closed by the signal"))
				.thenExecute(setBy(me, s, RedstoneControl.OFF_WHEN_POWERED, a))
				.thenWaitUntil(ran(helper, a, "redstone set to off while powered (switch off)"))
				.thenExecute(() -> check(helper, !closed(helper, sw), "the signal is on: opened at once"))
				.thenExecute(() -> signal(helper, swInput, false))
				.thenWaitUntil(() -> check(helper, closed(helper, sw) && lit(helper, lamp), "signal off: closed"))
				// IGNORE, switch: redstone no longer acts
				.thenExecute(setBy(me, s, RedstoneControl.IGNORE, a))
				.thenWaitUntil(ran(helper, a, "redstone set to ignored (switch on)"))
				.thenExecute(() -> signal(helper, swInput, true))
				.thenIdle(5)
				.thenExecute(() -> check(helper, closed(helper, sw), "ignored: a signal leaves it closed"))
				.thenExecute(() -> signal(helper, swInput, false))
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, closed(helper, sw) && mode(helper, sw) == RedstoneControl.IGNORE, "ignored: so does its end");
					fuel.set(generator(helper, gen).fuel());
				})
				// ON WHILE POWERED, generator, no input: disabled at once
				.thenExecute(setBy(me, g, RedstoneControl.ON_WHEN_POWERED, a))
				.thenWaitUntil(ran(helper, a, "redstone set to on while powered (generator disabled)"))
				.thenExecute(() -> check(helper, !enabled(helper, gen) && !devices().states().get(g.get(), GeneratorState.SPEC).enabled(),
						"disabled at once, and stored"))
				.thenExecute(() -> signal(helper, genInput, true))
				.thenWaitUntil(() -> check(helper, enabled(helper, gen), "a signal enables it"))
				// OFF WHILE POWERED, generator, input on: disabled at once
				.thenExecute(setBy(me, g, RedstoneControl.OFF_WHEN_POWERED, a))
				.thenWaitUntil(ran(helper, a, "redstone set to off while powered (generator disabled)"))
				.thenExecute(() -> signal(helper, genInput, false))
				.thenWaitUntil(() -> check(helper, enabled(helper, gen), "signal off: enabled"))
				// IGNORE, generator
				.thenExecute(setBy(me, g, RedstoneControl.IGNORE, a))
				.thenWaitUntil(ran(helper, a, "redstone set to ignored (generator enabled)"))
				.thenExecute(() -> signal(helper, genInput, true))
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, enabled(helper, gen), "ignored: a signal leaves it enabled");
					check(helper, generator(helper, gen).fuel() == fuel.get(), "the fuel is untouched: " + fuel.get() + " -> " + generator(helper, gen).fuel());
					check(helper, devices().find(g.get()).flatMap(DeviceInfo::owner).equals(Optional.of(me))
							&& devices().find(s.get()).flatMap(DeviceInfo::owner).equals(Optional.of(me)), "identity and owner unchanged");
					// the automation list shows the action and the device's mode now
					LaptopBlockEntity lap = helper.getBlockEntity(laptop, LaptopBlockEntity.class);
					automations().put(new Automation(UUID.randomUUID(), me, "test", s.get(), 0, Automation.Mode.REPEAT, 1000, 10, true,
							Automation.State.SCHEDULED, automations().now() + 1000, 0, -1, "", Optional.empty(),
							Optional.of(Automation.Action.redstone(RedstoneControl.OFF_WHEN_POWERED))));
					String list = text(LaptopApps.find(RedstoneAutomationApp.ID).orElseThrow().view(new AppSession(owner, lap, RedstoneAutomationApp.ID)));
					check(helper, list.contains("redstone: off while powered (now ignored)") && list.contains("(now ignored)"), "the list shows it:\n" + list);
					// the Device Manager's own buttons still work, on the same setting
					AppSession dm = new AppSession(owner, lap, DeviceManagerApp.ID);
					LaptopApps.find(DeviceManagerApp.ID).orElseThrow().act(dm, "open:" + s.get().uuid(), Map.of());
					LaptopApps.find(DeviceManagerApp.ID).orElseThrow().act(dm, "rs:ON_WHEN_POWERED", Map.of());
					check(helper, dm.feedbackOk() && mode(helper, sw) == RedstoneControl.ON_WHEN_POWERED, "set by hand in the Device Manager");
					String again = text(LaptopApps.find(RedstoneAutomationApp.ID).orElseThrow().view(new AppSession(owner, lap, RedstoneAutomationApp.ID)));
					check(helper, again.contains("(now on while powered)"), "the automation list shows the manual change:\n" + again);
					String page = text(LaptopApps.find(DeviceManagerApp.ID).orElseThrow().view(dm));
					check(helper, page.contains("Redstone on while powered") && page.contains("[On-]"), "the Device Manager shows it:\n" + page);
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ triggers

	@GameTest(maxTicks = 700, environment = "nextech-gametest:isolated_redstone_actions")
	public void everyTriggerCanSetARedstoneMode(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos byRepeat = new BlockPos(1, 1, 5); // a switch set by a repeating schedule
		BlockPos byBattery = new BlockPos(3, 1, 5); // a generator set when a battery runs low
		BlockPos bySignal = new BlockPos(5, 1, 5); // a switch set by a received signal
		BlockPos watched = new BlockPos(3, 1, 3);
		BlockPos input = new BlockPos(1, 1, 1);
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos source = new BlockPos(5, 1, 1);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1));
		AtomicReference<DeviceId> r = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<DeviceId> w = new AtomicReference<>();
		AtomicReference<DeviceId> in = new AtomicReference<>();
		AtomicReference<DeviceId> src = new AtomicReference<>();
		AtomicReference<UUID> rep = new AtomicReference<>();
		AtomicReference<UUID> low = new AtomicReference<>();
		AtomicReference<UUID> sig = new AtomicReference<>();
		AtomicReference<UUID> listen = new AtomicReference<>();
		owned(helper, byRepeat, EnergyContent.POWER_SWITCH, me);
		ownedGenerator(helper, byBattery, me);
		owned(helper, bySignal, EnergyContent.POWER_SWITCH, me);
		owned(helper, watched, EnergyContent.BATTERY, me);
		TestPower.generator(helper, input.below());
		owned(helper, input, NetworkContent.TERMINAL, me);
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.below());
		TestPower.generator(helper, source.below());
		owned(helper, source, NetworkContent.TERMINAL, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, byRepeat, r))
				.thenWaitUntil(bound(helper, byBattery, b))
				.thenWaitUntil(bound(helper, bySignal, s))
				.thenWaitUntil(bound(helper, watched, w))
				.thenWaitUntil(bound(helper, input, in))
				.thenWaitUntil(bound(helper, source, src))
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(watched, BatteryBlockEntity.class).capabilities()
						.get(NexTechCapabilities.ENERGY_STORAGE).isPresent() && generator(helper, byBattery).ready(), "ready"))
				.thenExecute(() -> {
					charge(helper, watched, 50_000);
					helper.getBlockEntity(input, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					helper.getBlockEntity(source, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					cells.forEach(c -> cell(helper, c));
					PowerSwitchBlock.setClosed(helper.getLevel(), helper.absolutePos(byRepeat), true);
					PowerSwitchBlock.setClosed(helper.getLevel(), helper.absolutePos(bySignal), true);
					Automation x = new Automation(UUID.randomUUID(), me, "test", r.get(), 0, Automation.Mode.REPEAT, Automation.MIN_INTERVAL, 10, true,
							Automation.State.SCHEDULED, automations().now() + 2, 0, -1, "", Optional.empty(),
							Optional.of(Automation.Action.redstone(RedstoneControl.ON_WHEN_POWERED)));
					Automation l = event(me, Automation.Mode.ON_BATTERY, new Automation.Trigger(w.get(), 0, 25, Automation.Direction.FALLING), b.get(),
							RedstoneControl.ON_WHEN_POWERED);
					Automation g = event(me, Automation.Mode.ON_SIGNAL, new Automation.Trigger(src.get(), 3, 50, Automation.Direction.FALLING), s.get(),
							RedstoneControl.OFF_WHEN_POWERED);
					// also listens on the receiving terminal: only the real signal starts it, never a mode change
					Automation li = event(me, Automation.Mode.ON_SIGNAL, new Automation.Trigger(src.get(), 3, 50, Automation.Direction.FALLING), r.get(),
							RedstoneControl.ON_WHEN_POWERED);
					rep.set(x.id());
					low.set(l.id());
					sig.set(g.id());
					listen.set(li.id());
					List.of(x, l, g, li).forEach(automations()::put);
				})
				// repeating: set (input off: opened at once), then "already" on every later run
				.thenWaitUntil(() -> check(helper, get(rep.get()).runs() >= 2, "the repeat ran twice"))
				.thenExecute(() -> {
					check(helper, mode(helper, byRepeat) == RedstoneControl.ON_WHEN_POWERED && !closed(helper, byRepeat), "repeat: set and applied");
					check(helper, get(rep.get()).last().equals("redstone already on while powered (switch off)"), "repeating is idempotent: " + get(rep.get()).last());
					check(helper, get(listen.get()).runs() == 0, "setting a mode is no signal: nothing else runs");
				})
				// battery threshold: the generator then runs only on a signal
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, get(low.get()).runs() == 0 && enabled(helper, byBattery), "no crossing yet");
					charge(helper, watched, 20_000);
				})
				.thenWaitUntil(() -> check(helper, mode(helper, byBattery) == RedstoneControl.ON_WHEN_POWERED && !enabled(helper, byBattery),
						"battery low: the generator follows redstone (no signal: disabled)"))
				.thenIdle(30)
				.thenExecute(() -> check(helper, get(low.get()).runs() == 1
						&& get(low.get()).last().equals("redstone set to on while powered (generator disabled)"), "once: " + get(low.get())))
				// a received signal
				.thenWaitUntil(() -> check(helper, engine().route(in.get(), src.get()).reachable(), "network"))
				.thenExecute(() -> helper.setBlock(new BlockPos(0, 1, 1), Blocks.REDSTONE_BLOCK))
				.thenWaitUntil(() -> check(helper, mode(helper, bySignal) == RedstoneControl.OFF_WHEN_POWERED, "a received signal sets the mode"))
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, get(sig.get()).runs() == 1 && get(sig.get()).last().equals("redstone set to off while powered (switch on)")
							&& closed(helper, bySignal), "once, applied (no input: closed): " + get(sig.get()));
					check(helper, get(listen.get()).runs() == 1, "the signal itself started the listener once: " + get(listen.get()).runs());
					helper.setBlock(new BlockPos(0, 1, 1), Blocks.AIR);
					cleanup(me);
					cells.forEach(c -> uncell(helper, c));
				})
				.thenSucceed();
	}

	private static void charge(GameTestHelper helper, BlockPos pos, long fe) {
		((SimpleEnergyStorage) helper.getBlockEntity(pos, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow())
				.restore(fe, 0);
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

	// ------------------------------------------------------------------ the editor, permissions and identity

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_redstone_actions")
	public void theEditorOffersOnlySwitchesAndGeneratorsTheOwnerMayConfigure(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos sw = new BlockPos(2, 1, 2);
		BlockPos gen = new BlockPos(4, 1, 2);
		BlockPos bat = new BlockPos(6, 1, 2);
		BlockPos foreign = new BlockPos(2, 1, 4);
		BlockPos laptop = new BlockPos(1, 1, 6);
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<DeviceId> g = new AtomicReference<>();
		AtomicReference<DeviceId> bt = new AtomicReference<>();
		AtomicReference<DeviceId> f = new AtomicReference<>();
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		ownedGenerator(helper, gen, me);
		owned(helper, bat, EnergyContent.BATTERY, me);
		owned(helper, foreign, EnergyContent.POWER_SWITCH, stranger.getUUID());
		owned(helper, laptop, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, sw, s))
				.thenWaitUntil(bound(helper, gen, g))
				.thenWaitUntil(bound(helper, bat, bt))
				.thenWaitUntil(bound(helper, foreign, f))
				.thenWaitUntil(bound(helper, laptop, new AtomicReference<>()))
				.thenIdle(3)
				.thenExecute(() -> {
					LaptopApp app = LaptopApps.find(RedstoneAutomationApp.ID).orElseThrow();
					LaptopBlockEntity lap = helper.getBlockEntity(laptop, LaptopBlockEntity.class);
					AppSession session = new AppSession(owner, lap, RedstoneAutomationApp.ID);
					app.act(session, "new", Map.of());
					app.act(session, "action:REDSTONE", Map.of());
					String picker = text(app.view(session));
					check(helper, picker.contains("Pick the switch, generator or machine") && picker.contains("Power Switch") && picker.contains("Generator")
							&& picker.contains("(now ignored)") && !picker.contains("Battery "), "the picker lists switches and generators with their mode:\n" + picker);
					check(helper, picker.split("\\[Use]").length - 1 == 2, "only the player's own switch and generator:\n" + picker);
					app.act(session, "target:" + bt.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "a battery is the wrong type");
					app.act(session, "target:" + UUID.randomUUID(), Map.of());
					check(helper, !session.feedbackOk(), "a forged id is refused");
					app.act(session, "target:" + f.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "another player's switch is refused");
					app.act(session, "target:" + s.get().uuid(), Map.of());
					app.act(session, "rmode:TOGGLE", Map.of());
					check(helper, !session.feedbackOk(), "an unknown mode is refused");
					app.act(session, "rmode:ON_WHEN_POWERED", Map.of());
					String edit = text(app.view(session));
					check(helper, edit.contains("Set on while powered (now ignored)") && edit.contains("[On-]") && edit.contains("[Ignore]"), "the three modes and the current one:\n" + edit);
					app.act(session, "save", Map.of("time", "100"));
					check(helper, session.feedbackOk(), "saved: " + session.feedback());
					Automation a = automations().of(me).getFirst();
					check(helper, a.target().equals(s.get()) && a.act().equals(Automation.Action.redstone(RedstoneControl.ON_WHEN_POWERED)), "stored: " + a);
					// edit it: the action and mode come back; a generator is a valid target too
					app.act(session, "edit:" + a.id(), Map.of());
					check(helper, text(app.view(session)).contains("[On-]"), "editing shows the saved mode");
					app.act(session, "pick:TARGET", Map.of());
					app.act(session, "target:" + g.get().uuid(), Map.of());
					app.act(session, "rmode:OFF_WHEN_POWERED", Map.of());
					app.act(session, "save", Map.of("time", "100"));
					Automation e = get(a.id());
					check(helper, e.target().equals(g.get()) && e.act().redstone() == RedstoneControl.OFF_WHEN_POWERED && automations().of(me).size() == 1,
							"edited in place: " + e);
					// switching the action to another kind keeps the generator only where it fits
					app.act(session, "edit:" + a.id(), Map.of());
					app.act(session, "action:BATTERY", Map.of());
					check(helper, text(app.view(session)).contains("Pick the battery to set"), "a battery action drops the generator");
					app.act(session, "back", Map.of());
					// a stranger cannot target the owner's switch
					AppSession theirs = new AppSession(stranger, lap, RedstoneAutomationApp.ID);
					app.act(theirs, "new", Map.of());
					app.act(theirs, "action:REDSTONE", Map.of());
					app.act(theirs, "target:" + s.get().uuid(), Map.of());
					check(helper, !theirs.feedbackOk(), "a stranger cannot target the owner's switch");
					cleanup(me);
					// stored automations are checked again when they run: unauthorized, and the wrong type
					automations().put(once(stranger.getUUID(), s.get(), RedstoneControl.ON_WHEN_POWERED, automations().now() + 3));
					automations().put(once(me, bt.get(), RedstoneControl.ON_WHEN_POWERED, automations().now() + 3));
				})
				.thenIdle(10)
				.thenExecute(() -> {
					Automation x = automations().of(stranger.getUUID()).getFirst();
					check(helper, x.state() == Automation.State.MISSED && x.last().equals("skipped: its owner may no longer configure the target")
							&& mode(helper, sw) == RedstoneControl.IGNORE, "unauthorized: skipped: " + x);
					Automation y = automations().of(me).getFirst();
					check(helper, y.state() == Automation.State.MISSED && y.last().equals("skipped: target missing"), "a battery is no target: " + y);
					cleanup(stranger.getUUID());
					cleanup(me);
					// a replaced switch (new id) never inherits the target
					automations().put(once(me, s.get(), RedstoneControl.ON_WHEN_POWERED, automations().now() + 5));
					helper.setBlock(sw, Blocks.AIR);
					owned(helper, sw, EnergyContent.POWER_SWITCH, me);
				})
				.thenIdle(15)
				.thenExecute(() -> {
					Automation x = automations().of(me).getFirst();
					check(helper, x.state() == Automation.State.MISSED && x.last().equals("skipped: target missing") && mode(helper, sw) == RedstoneControl.IGNORE,
							"the replacement keeps its own mode: " + x);
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ persistence and unloaded targets

	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_redstone_action_restart")
	public void aRedstoneActionSurvivesASaveAndAServiceRestart(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos gen = new BlockPos(2, 1, 2);
		AtomicReference<DeviceId> g = new AtomicReference<>();
		AtomicReference<UUID> a = new AtomicReference<>();
		ownedGenerator(helper, gen, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, gen, g))
				.thenExecute(() -> {
					Automation x = once(me, g.get(), RedstoneControl.ON_WHEN_POWERED, automations().now() + 40);
					a.set(x.id());
					automations().put(x);
					AutomationSavedData data = helper.getLevel().getServer().overworld().getDataStorage().computeIfAbsent(AutomationSavedData.TYPE);
					check(helper, AutomationSavedData.parse(data.write()).find(x.id()).equals(x), "written and read back");
					Automations.stop();
					Automations.start(helper.getLevel().getServer());
					check(helper, automations().find(x.id()).map(Automation::act).equals(Optional.of(Automation.Action.redstone(RedstoneControl.ON_WHEN_POWERED))),
							"reloaded with its action");
				})
				.thenWaitUntil(() -> check(helper, mode(helper, gen) == RedstoneControl.ON_WHEN_POWERED && !enabled(helper, gen), "and runs after the restart"))
				.thenExecute(() -> {
					check(helper, get(a.get()).last().equals("redstone set to on while powered (generator disabled)"), "recorded: " + get(a.get()).last());
					cleanup(me);
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 300, environment = "nextech-gametest:chunk_isolated_redstone_action")
	public void anUnloadedSwitchIsSkippedNotLoaded(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos sw = new BlockPos(2, 1, 2);
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<UUID> a = new AtomicReference<>();
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, sw, s))
				.thenExecute(() -> {
					devices().chunkUnloaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(sw)));
					Automation x = once(me, s.get(), RedstoneControl.ON_WHEN_POWERED, automations().now() + 2);
					a.set(x.id());
					automations().put(x);
				})
				.thenIdle(8)
				.thenExecute(() -> {
					Automation x = get(a.get());
					check(helper, x.state() == Automation.State.MISSED && x.last().equals("skipped: target unloaded"), "skipped: " + x);
					check(helper, devices().find(s.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "not loaded for it");
					check(helper, mode(helper, sw) == RedstoneControl.IGNORE, "its mode is unchanged");
					devices().chunkLoaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(sw)));
				})
				.thenWaitUntil(() -> check(helper, devices().find(s.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE)), "reloaded"))
				.thenIdle(2)
				.thenExecute(() -> {
					check(helper, mode(helper, sw) == RedstoneControl.IGNORE && get(a.get()).runs() == 1, "a missed one-shot does not run later");
					cleanup(me);
				})
				.thenSucceed();
	}
}
