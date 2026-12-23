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
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.ElectricLampBlock;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.GeneratorBlock;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.GeneratorState;
import dev.nextech.mod.content.energy.PowerSwitchBlock;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.TerminalBlockEntity;
import dev.nextech.mod.content.network.TerminalState;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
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

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Automations acting on energy devices: power switches turned on and off through the switch's own
 * path, generators enabled and disabled (no output, no fuel burned, fuel kept), from schedules,
 * signals and battery thresholds; targets checked by id at every run.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class DirectActionGameTests {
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

	private static Automation once(UUID owner, DeviceId target, Automation.ActionKind kind, boolean on, long at) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, Automation.Mode.ONCE, 0, 10, true, Automation.State.SCHEDULED, at, 0, -1, "",
				Optional.empty(), Optional.of(new Automation.Action(kind, on)));
	}

	private static Automation event(UUID owner, Automation.Mode mode, Automation.Trigger trigger, DeviceId target, Automation.ActionKind kind, boolean on) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, mode, 0, 10, true, Automation.State.SCHEDULED, -1, 0, -1, "",
				Optional.of(trigger), Optional.of(new Automation.Action(kind, on)));
	}

	private static Automation get(UUID id) {
		return automations().find(id).orElseThrow();
	}

	private static boolean closed(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(PowerSwitchBlock.CLOSED);
	}

	private static boolean lit(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(ElectricLampBlock.LIT);
	}

	private static void cleanup(UUID owner) {
		automations().of(owner).forEach(a -> automations().delete(a.id()));
	}

	// ------------------------------------------------------------------ power switch

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_actions")
	public void automationsTurnAPowerSwitchOnAndOff(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		BlockPos gen = new BlockPos(1, 1, 1);
		BlockPos sw = new BlockPos(2, 1, 1);
		BlockPos lamp = new BlockPos(3, 1, 1);
		BlockPos laptop = new BlockPos(1, 1, 4);
		BlockPos terminal = new BlockPos(4, 1, 4);
		BlockPos foreign = new BlockPos(6, 1, 6);
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<DeviceId> t = new AtomicReference<>();
		AtomicReference<DeviceId> f = new AtomicReference<>();
		AtomicReference<UUID> a1 = new AtomicReference<>();
		AtomicReference<UUID> a2 = new AtomicReference<>();
		TestPower.generator(helper, gen);
		owned(helper, sw, EnergyContent.POWER_SWITCH, owner.getUUID()); // placed open
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		owned(helper, laptop, NetworkContent.LAPTOP, owner.getUUID());
		owned(helper, terminal, NetworkContent.TERMINAL, owner.getUUID());
		owned(helper, foreign, EnergyContent.POWER_SWITCH, stranger.getUUID());
		helper.startSequence()
				.thenWaitUntil(bound(helper, sw, s))
				.thenWaitUntil(bound(helper, terminal, t))
				.thenWaitUntil(bound(helper, foreign, f))
				.thenWaitUntil(bound(helper, laptop, new AtomicReference<>()))
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, !closed(helper, sw) && !lit(helper, lamp), "open switch: the lamp is dark");
					Automation a = once(owner.getUUID(), s.get(), Automation.ActionKind.SWITCH, true, automations().now() + 5);
					a1.set(a.id());
					automations().put(a);
				})
				.thenWaitUntil(() -> check(helper, lit(helper, lamp), "turned on by the automation: the grid carries power to the lamp"))
				.thenExecute(() -> {
					Automation a = get(a1.get());
					check(helper, closed(helper, sw) && a.state() == Automation.State.DONE && a.last().equals("switch turned on"), "recorded: " + a);
					Automation again = once(owner.getUUID(), s.get(), Automation.ActionKind.SWITCH, true, automations().now() + 2);
					a2.set(again.id());
					automations().put(again);
				})
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, get(a2.get()).last().equals("switch already on") && get(a2.get()).state() == Automation.State.DONE,
							"the actual result is recorded: " + get(a2.get()).last());
					automations().put(once(owner.getUUID(), s.get(), Automation.ActionKind.SWITCH, false, automations().now() + 2));
				})
				.thenWaitUntil(() -> check(helper, !closed(helper, sw) && !lit(helper, lamp), "turned off: the lamp goes dark"))
				.thenExecute(() -> {
					// two automations on one switch in one tick: they run in id order, the last one wins, every time
					long at = automations().now() + 3;
					Automation on = once(owner.getUUID(), s.get(), Automation.ActionKind.SWITCH, true, at);
					Automation off = once(owner.getUUID(), s.get(), Automation.ActionKind.SWITCH, false, at);
					automations().put(on);
					automations().put(off);
					a1.set(List.of(on, off).stream().max(Comparator.comparing(Automation::id)).orElseThrow().id());
				})
				.thenIdle(8)
				.thenExecute(() -> {
					boolean expected = get(a1.get()).act().on();
					check(helper, closed(helper, sw) == expected, "the automation with the larger id ran last and decides: " + expected);
					// app: wrong device kinds, forged ids and another player's switch are refused
					cleanup(owner.getUUID());
					LaptopApp app = LaptopApps.find(RedstoneAutomationApp.ID).orElseThrow();
					AppSession session = new AppSession(owner, helper.getBlockEntity(laptop, LaptopBlockEntity.class), RedstoneAutomationApp.ID);
					app.act(session, "new", Map.of());
					app.act(session, "action:SWITCH", Map.of());
					app.act(session, "target:" + t.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "a terminal is not a power switch");
					app.act(session, "target:" + UUID.randomUUID(), Map.of());
					check(helper, !session.feedbackOk(), "a forged id is refused");
					app.act(session, "target:" + f.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "another player's switch is refused");
					app.act(session, "action:FLY", Map.of());
					check(helper, !session.feedbackOk(), "an unknown action is refused");
					app.act(session, "target:" + s.get().uuid(), Map.of());
					app.act(session, "state:off", Map.of());
					app.act(session, "save", Map.of("time", "100"));
					check(helper, session.feedbackOk(), "saved: " + session.feedback());
					Automation made = automations().of(owner.getUUID()).getFirst();
					check(helper, made.target().equals(s.get()) && made.act().equals(new Automation.Action(Automation.ActionKind.SWITCH, false))
							&& made.mode() == Automation.Mode.REPEAT, "stored as chosen: " + made);
					StringBuilder text = new StringBuilder();
					for (AppView.Line line : app.view(session).lines()) {
						line.spans().forEach(x -> text.append(x.text()));
					}
					check(helper, text.toString().contains("Power Switch") && text.toString().contains(": turn off"), "listed with its action: " + text);
					// a replaced switch (new id) is never acted on
					cleanup(owner.getUUID());
					automations().put(once(owner.getUUID(), s.get(), Automation.ActionKind.SWITCH, true, automations().now() + 5));
					helper.setBlock(sw, Blocks.AIR);
					owned(helper, sw, EnergyContent.POWER_SWITCH, owner.getUUID());
				})
				.thenIdle(15)
				.thenExecute(() -> {
					Automation a = automations().of(owner.getUUID()).getFirst();
					check(helper, a.state() == Automation.State.MISSED && a.last().equals("skipped: target missing") && !closed(helper, sw),
							"the replacement stays open: " + a);
					cleanup(owner.getUUID());
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ generator

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_actions")
	public void automationsDisableAndEnableAGenerator(GameTestHelper helper) {
		UUID owner = UUID.randomUUID();
		BlockPos gen = new BlockPos(1, 1, 1);
		BlockPos lamp = new BlockPos(3, 1, 1);
		AtomicReference<DeviceId> g = new AtomicReference<>();
		AtomicLong fuel = new AtomicLong();
		owned(helper, gen, EnergyContent.GENERATOR, owner);
		helper.getBlockEntity(gen, GeneratorBlockEntity.class).addFuel(100_000);
		helper.setBlock(new BlockPos(2, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.startSequence()
				.thenWaitUntil(bound(helper, gen, g))
				.thenWaitUntil(() -> check(helper, lit(helper, lamp), "fuelled and enabled: the lamp is lit"))
				.thenExecute(() -> automations().put(once(owner, g.get(), Automation.ActionKind.GENERATOR, false, automations().now() + 3)))
				.thenWaitUntil(() -> check(helper, !lit(helper, lamp) && !helper.getBlockState(gen).getValue(GeneratorBlock.ACTIVE),
						"disabled: no output, the lamp goes dark"))
				.thenExecute(() -> {
					GeneratorBlockEntity ge = helper.getBlockEntity(gen, GeneratorBlockEntity.class);
					check(helper, !ge.isEnabled() && !devices().states().get(g.get(), GeneratorState.SPEC).enabled(), "the disabled state is stored");
					check(helper, automations().of(owner).getFirst().last().equals("generator disabled"), "recorded");
					fuel.set(ge.fuel());
				})
				.thenIdle(20)
				.thenExecute(() -> {
					GeneratorBlockEntity ge = helper.getBlockEntity(gen, GeneratorBlockEntity.class);
					check(helper, ge.fuel() == fuel.get(), "a disabled generator burns no fuel: " + fuel.get() + " -> " + ge.fuel());
					check(helper, ge.addFuel(8_000) == 8_000 && ge.fuel() == fuel.get() + 8_000, "and still takes fuel");
					fuel.set(ge.fuel());
					cleanup(owner);
					automations().put(once(owner, g.get(), Automation.ActionKind.GENERATOR, true, automations().now() + 3));
				})
				.thenWaitUntil(() -> check(helper, lit(helper, lamp), "enabled again: the lamp lights"))
				.thenIdle(10)
				.thenExecute(() -> {
					GeneratorBlockEntity ge = helper.getBlockEntity(gen, GeneratorBlockEntity.class);
					check(helper, ge.isEnabled() && ge.fuel() < fuel.get(), "it burns fuel again: " + ge.fuel());
					check(helper, automations().of(owner).getFirst().last().equals("generator enabled"), "recorded");
					cleanup(owner);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ event triggers with direct actions

	@GameTest(maxTicks = 600, environment = "nextech-gametest:isolated_actions")
	public void batteryAndSignalTriggersDriveGeneratorsAndSwitches(GameTestHelper helper) {
		UUID owner = UUID.randomUUID();
		BlockPos battery = new BlockPos(1, 1, 5);
		BlockPos gen = new BlockPos(3, 1, 5); // not connected to the battery: the test sets the charge
		BlockPos sw = new BlockPos(5, 1, 5);
		BlockPos input = new BlockPos(1, 1, 1);
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos source = new BlockPos(5, 1, 1);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1));
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> g = new AtomicReference<>();
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<DeviceId> in = new AtomicReference<>();
		AtomicReference<DeviceId> src = new AtomicReference<>();
		AtomicReference<UUID> low = new AtomicReference<>();
		AtomicReference<UUID> high = new AtomicReference<>();
		AtomicReference<UUID> signal = new AtomicReference<>();
		owned(helper, battery, EnergyContent.BATTERY, owner);
		owned(helper, gen, EnergyContent.GENERATOR, owner);
		owned(helper, sw, EnergyContent.POWER_SWITCH, owner);
		TestPower.generator(helper, input.below());
		owned(helper, input, NetworkContent.TERMINAL, owner);
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.below());
		TestPower.generator(helper, source.below());
		owned(helper, source, NetworkContent.TERMINAL, owner);
		helper.startSequence()
				.thenWaitUntil(bound(helper, battery, b))
				.thenWaitUntil(bound(helper, gen, g))
				.thenWaitUntil(bound(helper, sw, s))
				.thenWaitUntil(bound(helper, input, in))
				.thenWaitUntil(bound(helper, source, src))
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(battery, BatteryBlockEntity.class).capabilities()
						.get(NexTechCapabilities.ENERGY_STORAGE).isPresent(), "battery storage"))
				.thenExecute(() -> {
					helper.getBlockEntity(gen, GeneratorBlockEntity.class).setEnabled(false);
					charge(helper, battery, 50_000);
					helper.getBlockEntity(input, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					helper.getBlockEntity(source, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					PowerSwitchBlock.setClosed(helper.getLevel(), helper.absolutePos(sw), true);
					cells.forEach(c -> cell(helper, c));
					Automation l = event(owner, Automation.Mode.ON_BATTERY, new Automation.Trigger(b.get(), 0, 25, Automation.Direction.FALLING), g.get(),
							Automation.ActionKind.GENERATOR, true);
					Automation h = event(owner, Automation.Mode.ON_BATTERY, new Automation.Trigger(b.get(), 0, 80, Automation.Direction.RISING), g.get(),
							Automation.ActionKind.GENERATOR, false);
					Automation x = event(owner, Automation.Mode.ON_SIGNAL, new Automation.Trigger(src.get(), 3, 50, Automation.Direction.FALLING), s.get(),
							Automation.ActionKind.SWITCH, false);
					low.set(l.id());
					high.set(h.id());
					signal.set(x.id());
					automations().put(l);
					automations().put(h);
					automations().put(x);
				})
				.thenWaitUntil(() -> check(helper, engine().route(in.get(), src.get()).reachable(), "network"))
				.thenExecute(() -> charge(helper, battery, 20_000)) // below 25%
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(gen, GeneratorBlockEntity.class).isEnabled(), "battery low: the backup generator is enabled"))
				.thenExecute(() -> check(helper, get(low.get()).last().equals("generator enabled"), "recorded: " + get(low.get()).last()))
				.thenIdle(25)
				.thenExecute(() -> charge(helper, battery, 85_000)) // above 80%
				.thenWaitUntil(() -> check(helper, !helper.getBlockEntity(gen, GeneratorBlockEntity.class).isEnabled(), "battery full: disabled again"))
				.thenExecute(() -> {
					check(helper, get(low.get()).runs() == 1 && get(high.get()).runs() == 1, "each once: no loop through the generator");
					helper.setBlock(new BlockPos(0, 1, 1), Blocks.REDSTONE_BLOCK); // a pulse into the input terminal: the source receives it
				})
				.thenWaitUntil(() -> check(helper, !closed(helper, sw), "a received signal turns the switch off"))
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, get(signal.get()).runs() == 1 && get(signal.get()).last().equals("switch turned off"), "once: " + get(signal.get()));
					check(helper, get(low.get()).runs() == 1 && get(high.get()).runs() == 1, "switch changes start no automation");
					helper.setBlock(new BlockPos(0, 1, 1), Blocks.AIR);
					cleanup(owner);
					cells.forEach(c -> uncell(helper, c));
				})
				.thenSucceed();
	}

	private static void charge(GameTestHelper helper, BlockPos battery, long fe) {
		((SimpleEnergyStorage) helper.getBlockEntity(battery, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow())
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

	// ------------------------------------------------------------------ unloaded targets

	@GameTest(maxTicks = 300, environment = "nextech-gametest:chunk_isolated_generator_action")
	public void anUnloadedGeneratorIsSkippedAndKeepsItsStateAndFuel(GameTestHelper helper) {
		UUID owner = UUID.randomUUID();
		BlockPos gen = new BlockPos(2, 1, 2);
		AtomicReference<DeviceId> g = new AtomicReference<>();
		AtomicLong fuel = new AtomicLong();
		owned(helper, gen, EnergyContent.GENERATOR, owner);
		helper.getBlockEntity(gen, GeneratorBlockEntity.class).addFuel(50_000);
		helper.startSequence()
				.thenWaitUntil(bound(helper, gen, g))
				.thenWaitUntil(() -> check(helper, devices().find(g.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE)), "active"))
				.thenExecute(() -> {
					GeneratorBlockEntity ge = helper.getBlockEntity(gen, GeneratorBlockEntity.class);
					check(helper, ge.setEnabled(false), "disabled");
					fuel.set(ge.fuel());
					automations().put(once(owner, g.get(), Automation.ActionKind.GENERATOR, true, automations().now() + 5));
					devices().chunkUnloaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(gen)));
				})
				.thenIdle(15)
				.thenExecute(() -> {
					Automation a = automations().of(owner).getFirst();
					check(helper, a.state() == Automation.State.MISSED && a.last().equals("skipped: target unloaded"), "skipped: " + a);
					check(helper, devices().find(g.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "and not loaded for it");
					GeneratorState stored = devices().states().get(g.get(), GeneratorState.SPEC);
					check(helper, !stored.enabled() && stored.fuel() == fuel.get(), "its stored state is untouched: " + stored);
					devices().chunkLoaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(gen)));
				})
				.thenWaitUntil(() -> check(helper, devices().find(g.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE)), "reloaded"))
				.thenIdle(3)
				.thenExecute(() -> {
					GeneratorBlockEntity ge = helper.getBlockEntity(gen, GeneratorBlockEntity.class);
					check(helper, !ge.isEnabled() && ge.fuel() == fuel.get(), "still disabled with its fuel after the reload: " + ge.fuel());
					cleanup(owner);
				})
				.thenSucceed();
	}
}
