package dev.nextech.gametest;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.energy.EnergyStorage;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.core.energy.StorageMode;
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
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.TerminalBlockEntity;
import dev.nextech.mod.content.network.TerminalState;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.DeviceManagerApp;
import dev.nextech.mod.laptop.EnergyApp;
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
 * Automations that set a battery's mode: through the battery's own setter, so the grid honours it;
 * from every trigger; the target checked by id, type, load and permission at every run; stored in
 * the automation data (schema 4).
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class BatteryActionGameTests {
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

	private static Automation once(UUID owner, DeviceId target, StorageMode mode, long at) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, Automation.Mode.ONCE, 0, 10, true, Automation.State.SCHEDULED, at, 0, -1, "",
				Optional.empty(), Optional.of(Automation.Action.battery(mode)));
	}

	private static Automation event(UUID owner, Automation.Mode mode, Automation.Trigger trigger, DeviceId target, StorageMode set) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, mode, 0, 10, true, Automation.State.SCHEDULED, -1, 0, -1, "",
				Optional.of(trigger), Optional.of(Automation.Action.battery(set)));
	}

	private static Automation get(UUID id) {
		return automations().find(id).orElseThrow();
	}

	private static BatteryBlockEntity battery(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockEntity(pos, BatteryBlockEntity.class);
	}

	private static StorageMode mode(GameTestHelper helper, BlockPos pos) {
		return battery(helper, pos).mode();
	}

	private static long stored(GameTestHelper helper, BlockPos pos) {
		return battery(helper, pos).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).map(EnergyStorage::stored).orElse(-1L);
	}

	private static void charge(GameTestHelper helper, BlockPos pos, long fe) {
		((SimpleEnergyStorage) battery(helper, pos).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow()).restore(fe, 0);
	}

	private static boolean lit(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(ElectricLampBlock.LIT);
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

	/** Runs a one-shot battery automation 3 ticks from now; remembers its id. */
	private static Runnable setBy(UUID owner, AtomicReference<DeviceId> target, StorageMode mode, AtomicReference<UUID> id) {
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

	// ------------------------------------------------------------------ the four modes, on the real grid

	@GameTest(maxTicks = 700, environment = "nextech-gametest:isolated_battery_actions")
	public void batteryActionsSetEachModeAndTheGridFollows(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos gen = new BlockPos(1, 1, 1);
		BlockPos bat = new BlockPos(3, 1, 2);
		BlockPos lamp = new BlockPos(4, 1, 1);
		BlockPos laptop = new BlockPos(1, 1, 5);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<UUID> a = new AtomicReference<>();
		AtomicLong mark = new AtomicLong();
		TestPower.generator(helper, gen);
		helper.setBlock(new BlockPos(2, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(new BlockPos(3, 1, 1), EnergyContent.COPPER_CABLE);
		owned(helper, bat, EnergyContent.BATTERY, me);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		owned(helper, laptop, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, bat, b))
				.thenWaitUntil(bound(helper, laptop, new AtomicReference<>()))
				.thenWaitUntil(() -> check(helper, stored(helper, bat) > 0, "normal: it charges from the surplus"))
				// CHARGE ONLY: takes surplus, gives none
				.thenExecute(setBy(me, b, StorageMode.INPUT_ONLY, a))
				.thenWaitUntil(ran(helper, a, "battery set to charge only"))
				.thenExecute(() -> {
					check(helper, mode(helper, bat) == StorageMode.INPUT_ONLY
							&& devices().states().get(b.get(), BatteryBlockEntity.STATE).mode() == StorageMode.INPUT_ONLY, "set and stored");
					mark.set(stored(helper, bat));
				})
				.thenIdle(10)
				.thenExecute(() -> {
					check(helper, stored(helper, bat) > mark.get(), "charge only still accepts surplus: " + mark.get() + " -> " + stored(helper, bat));
					// the other apps show what the automation did
					LaptopBlockEntity lap = helper.getBlockEntity(laptop, LaptopBlockEntity.class);
					AppSession energy = new AppSession(owner, lap, EnergyApp.ID);
					LaptopApps.find(EnergyApp.ID).orElseThrow().act(energy, "page:devices", Map.of());
					String list = text(LaptopApps.find(EnergyApp.ID).orElseThrow().view(energy));
					check(helper, list.contains("[charge only]"), "the Energy list shows it:\n" + list);
					AppSession dm = new AppSession(owner, lap, DeviceManagerApp.ID);
					LaptopApps.find(DeviceManagerApp.ID).orElseThrow().act(dm, "open:" + b.get().uuid(), Map.of());
					String page = text(LaptopApps.find(DeviceManagerApp.ID).orElseThrow().view(dm));
					check(helper, page.contains("Mode charge only") && page.contains("[Charge-]"), "the Device Manager shows it:\n" + page);
					helper.setBlock(gen, Blocks.AIR); // no supply: a charge-only battery feeds nothing
				})
				.thenWaitUntil(() -> check(helper, !lit(helper, lamp), "charge only: the lamp gets nothing"))
				.thenExecute(() -> mark.set(stored(helper, bat)))
				.thenIdle(10)
				.thenExecute(() -> check(helper, stored(helper, bat) == mark.get(), "and the reserve is kept"))
				// the same mode again: idempotent, and recorded as such
				.thenExecute(setBy(me, b, StorageMode.INPUT_ONLY, a))
				.thenWaitUntil(ran(helper, a, "battery already charge only"))
				// DISCHARGE ONLY: feeds consumers, takes no surplus
				.thenExecute(setBy(me, b, StorageMode.OUTPUT_ONLY, a))
				.thenWaitUntil(ran(helper, a, "battery set to discharge only"))
				.thenWaitUntil(() -> check(helper, lit(helper, lamp), "discharge only: the battery feeds the lamp"))
				.thenExecute(() -> {
					TestPower.generator(helper, gen);
					mark.set(stored(helper, bat));
				})
				.thenIdle(20)
				.thenExecute(() -> check(helper, stored(helper, bat) <= mark.get(), "discharge only: no charging from the surplus: "
						+ mark.get() + " -> " + stored(helper, bat)))
				// OFF: neither
				.thenExecute(setBy(me, b, StorageMode.DISABLED, a))
				.thenWaitUntil(ran(helper, a, "battery set to off"))
				.thenExecute(() -> mark.set(stored(helper, bat)))
				.thenIdle(20)
				.thenExecute(() -> {
					check(helper, stored(helper, bat) == mark.get(), "off: no charging with surplus present");
					helper.setBlock(gen, Blocks.AIR);
				})
				.thenWaitUntil(() -> check(helper, !lit(helper, lamp), "off: no discharging to the lamp"))
				.thenIdle(10)
				.thenExecute(() -> check(helper, stored(helper, bat) == mark.get(), "off: the charge stays"))
				// NORMAL: both again
				.thenExecute(setBy(me, b, StorageMode.BOTH, a))
				.thenWaitUntil(ran(helper, a, "battery set to normal"))
				.thenWaitUntil(() -> check(helper, lit(helper, lamp), "normal: it discharges to the lamp"))
				.thenExecute(() -> {
					check(helper, stored(helper, bat) < mark.get(), "normal: the charge falls feeding the lamp");
					TestPower.generator(helper, gen);
				})
				.thenIdle(10)
				.thenExecute(() -> mark.set(stored(helper, bat)))
				.thenIdle(10)
				.thenExecute(() -> {
					check(helper, stored(helper, bat) > mark.get(), "normal: it charges again");
					// a manual change (Device Manager) shows in the automation list after refresh
					LaptopBlockEntity lap = helper.getBlockEntity(laptop, LaptopBlockEntity.class);
					automations().put(new Automation(UUID.randomUUID(), me, "test", b.get(), 0, Automation.Mode.REPEAT, 1000, 10, true,
							Automation.State.SCHEDULED, automations().now() + 1000, 0, -1, "", Optional.empty(),
							Optional.of(Automation.Action.battery(StorageMode.OUTPUT_ONLY))));
					AppSession dm = new AppSession(owner, lap, DeviceManagerApp.ID);
					LaptopApps.find(DeviceManagerApp.ID).orElseThrow().act(dm, "open:" + b.get().uuid(), Map.of());
					LaptopApps.find(DeviceManagerApp.ID).orElseThrow().act(dm, "bat:DISABLED", Map.of());
					check(helper, dm.feedbackOk(), "the owner sets it off by hand");
					String list = text(LaptopApps.find(RedstoneAutomationApp.ID).orElseThrow().view(new AppSession(owner, lap, RedstoneAutomationApp.ID)));
					check(helper, list.contains(": set discharge only") && list.contains("(now off)"), "the automation list shows its mode and the battery's:\n" + list);
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ triggers

	@GameTest(maxTicks = 700, environment = "nextech-gametest:isolated_battery_actions")
	public void everyTriggerCanSetABatteryMode(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos repeat = new BlockPos(1, 1, 5); // set by a repeating schedule
		BlockPos watched = new BlockPos(3, 1, 5); // a threshold sets its own mode: a reserve when low
		BlockPos bySignal = new BlockPos(5, 1, 5);
		BlockPos input = new BlockPos(1, 1, 1);
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos source = new BlockPos(5, 1, 1);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1));
		AtomicReference<DeviceId> r = new AtomicReference<>();
		AtomicReference<DeviceId> w = new AtomicReference<>();
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<DeviceId> in = new AtomicReference<>();
		AtomicReference<DeviceId> src = new AtomicReference<>();
		AtomicReference<UUID> rep = new AtomicReference<>();
		AtomicReference<UUID> low = new AtomicReference<>();
		AtomicReference<UUID> high = new AtomicReference<>();
		AtomicReference<UUID> sig = new AtomicReference<>();
		owned(helper, repeat, EnergyContent.BATTERY, me);
		owned(helper, watched, EnergyContent.BATTERY, me);
		owned(helper, bySignal, EnergyContent.BATTERY, me);
		TestPower.generator(helper, input.below());
		owned(helper, input, NetworkContent.TERMINAL, me);
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.below());
		TestPower.generator(helper, source.below());
		owned(helper, source, NetworkContent.TERMINAL, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, repeat, r))
				.thenWaitUntil(bound(helper, watched, w))
				.thenWaitUntil(bound(helper, bySignal, s))
				.thenWaitUntil(bound(helper, input, in))
				.thenWaitUntil(bound(helper, source, src))
				.thenWaitUntil(() -> check(helper, battery(helper, watched).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).isPresent(), "storage"))
				.thenExecute(() -> {
					charge(helper, watched, 50_000);
					helper.getBlockEntity(input, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					helper.getBlockEntity(source, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					cells.forEach(c -> cell(helper, c));
					Automation x = new Automation(UUID.randomUUID(), me, "test", r.get(), 0, Automation.Mode.REPEAT, Automation.MIN_INTERVAL, 10, true,
							Automation.State.SCHEDULED, automations().now() + 2, 0, -1, "", Optional.empty(),
							Optional.of(Automation.Action.battery(StorageMode.OUTPUT_ONLY)));
					Automation l = event(me, Automation.Mode.ON_BATTERY, new Automation.Trigger(w.get(), 0, 25, Automation.Direction.FALLING), w.get(),
							StorageMode.INPUT_ONLY);
					Automation h = event(me, Automation.Mode.ON_BATTERY, new Automation.Trigger(w.get(), 0, 80, Automation.Direction.RISING), w.get(),
							StorageMode.BOTH);
					Automation g = event(me, Automation.Mode.ON_SIGNAL, new Automation.Trigger(src.get(), 3, 50, Automation.Direction.FALLING), s.get(),
							StorageMode.DISABLED);
					rep.set(x.id());
					low.set(l.id());
					high.set(h.id());
					sig.set(g.id());
					List.of(x, l, h, g).forEach(automations()::put);
				})
				// repeating: set once, then "already" on every later run
				.thenWaitUntil(() -> check(helper, get(rep.get()).runs() >= 2, "the repeat ran twice"))
				.thenExecute(() -> check(helper, mode(helper, repeat) == StorageMode.OUTPUT_ONLY && get(rep.get()).last().equals("battery already discharge only"),
						"repeating is idempotent: " + get(rep.get()).last()))
				// battery threshold: below 25% keeps a reserve
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, get(low.get()).runs() == 0 && get(high.get()).runs() == 0, "no crossing yet");
					charge(helper, watched, 20_000);
				})
				.thenWaitUntil(() -> check(helper, mode(helper, watched) == StorageMode.INPUT_ONLY, "battery low: set to charge only"))
				.thenIdle(40)
				.thenExecute(() -> {
					check(helper, get(low.get()).runs() == 1 && get(low.get()).last().equals("battery set to charge only"), "once: " + get(low.get()));
					check(helper, get(high.get()).runs() == 0, "a mode change is not a threshold crossing");
					charge(helper, watched, 85_000);
				})
				.thenWaitUntil(() -> check(helper, mode(helper, watched) == StorageMode.BOTH, "charged again: back to normal"))
				.thenIdle(40)
				.thenExecute(() -> {
					check(helper, get(low.get()).runs() == 1 && get(high.get()).runs() == 1, "each once: no loop through the mode: "
							+ get(low.get()).runs() + "/" + get(high.get()).runs());
				})
				// a received signal
				.thenWaitUntil(() -> check(helper, engine().route(in.get(), src.get()).reachable(), "network"))
				.thenExecute(() -> helper.setBlock(new BlockPos(0, 1, 1), Blocks.REDSTONE_BLOCK))
				.thenWaitUntil(() -> check(helper, mode(helper, bySignal) == StorageMode.DISABLED, "a received signal sets the battery off"))
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, get(sig.get()).runs() == 1 && get(sig.get()).last().equals("battery set to off"), "once: " + get(sig.get()));
					helper.setBlock(new BlockPos(0, 1, 1), Blocks.AIR);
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

	// ------------------------------------------------------------------ the editor, permissions and identity

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_battery_actions")
	public void theEditorOffersOnlyBatteriesTheOwnerMayConfigure(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos bat = new BlockPos(2, 1, 2);
		BlockPos gen = new BlockPos(4, 1, 2);
		BlockPos foreign = new BlockPos(6, 1, 2);
		BlockPos laptop = new BlockPos(1, 1, 5);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> g = new AtomicReference<>();
		AtomicReference<DeviceId> f = new AtomicReference<>();
		AtomicReference<UUID> made = new AtomicReference<>();
		owned(helper, bat, EnergyContent.BATTERY, me);
		owned(helper, gen, EnergyContent.GENERATOR, me);
		owned(helper, foreign, EnergyContent.BATTERY, stranger.getUUID());
		owned(helper, laptop, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, bat, b))
				.thenWaitUntil(bound(helper, gen, g))
				.thenWaitUntil(bound(helper, foreign, f))
				.thenWaitUntil(bound(helper, laptop, new AtomicReference<>()))
				.thenIdle(3)
				.thenExecute(() -> {
					LaptopApp app = LaptopApps.find(RedstoneAutomationApp.ID).orElseThrow();
					LaptopBlockEntity lap = helper.getBlockEntity(laptop, LaptopBlockEntity.class);
					AppSession session = new AppSession(owner, lap, RedstoneAutomationApp.ID);
					app.act(session, "new", Map.of());
					app.act(session, "action:BATTERY", Map.of());
					String picker = text(app.view(session));
					check(helper, picker.contains("Pick the battery to set") && picker.contains("Battery") && picker.contains("(now normal)")
							&& !picker.contains("Generator"), "the picker lists the player's batteries with their mode, nothing else:\n" + picker);
					check(helper, picker.split("\\[Use]").length - 1 == 1, "only the player's own battery:\n" + picker);
					app.act(session, "target:" + g.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "a generator is not a battery");
					app.act(session, "target:" + UUID.randomUUID(), Map.of());
					check(helper, !session.feedbackOk(), "a forged id is refused");
					app.act(session, "target:" + f.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "another player's battery is refused");
					app.act(session, "target:" + b.get().uuid(), Map.of());
					app.act(session, "bmode:OVERCHARGE", Map.of());
					check(helper, !session.feedbackOk(), "an unknown mode is refused");
					app.act(session, "bmode:OUTPUT_ONLY", Map.of());
					String edit = text(app.view(session));
					check(helper, edit.contains("Set to") && edit.contains("[Discharge-]") && edit.contains(": set discharge only"), "the four modes:\n" + edit);
					app.act(session, "save", Map.of("time", "100"));
					check(helper, session.feedbackOk(), "saved: " + session.feedback());
					Automation a = automations().of(me).getFirst();
					made.set(a.id());
					check(helper, a.target().equals(b.get()) && a.act().equals(Automation.Action.battery(StorageMode.OUTPUT_ONLY)), "stored as chosen: " + a);
					// edit it: the battery action and mode come back, a new mode is saved
					app.act(session, "edit:" + a.id(), Map.of());
					check(helper, text(app.view(session)).contains("[Discharge-]"), "editing shows the saved mode");
					app.act(session, "bmode:DISABLED", Map.of());
					app.act(session, "save", Map.of("time", "100"));
					check(helper, get(a.id()).act().battery() == StorageMode.DISABLED && automations().of(me).size() == 1, "edited in place: " + get(a.id()));
					// another player can neither change nor delete it, nor use the owner's battery
					AppSession theirs = new AppSession(stranger, lap, RedstoneAutomationApp.ID);
					app.act(theirs, "edit:" + a.id(), Map.of());
					check(helper, !theirs.feedbackOk(), "a stranger cannot edit it");
					app.act(theirs, "delete:" + a.id(), Map.of());
					check(helper, !theirs.feedbackOk() && automations().find(a.id()).isPresent(), "a stranger cannot delete it");
					app.act(theirs, "new", Map.of());
					app.act(theirs, "action:BATTERY", Map.of());
					app.act(theirs, "target:" + b.get().uuid(), Map.of());
					check(helper, !theirs.feedbackOk(), "a stranger cannot target the owner's battery");
					// a stored automation whose owner may not configure the battery never touches it
					cleanup(me);
					automations().put(once(stranger.getUUID(), b.get(), StorageMode.DISABLED, automations().now() + 3));
				})
				.thenIdle(10)
				.thenExecute(() -> {
					Automation a = automations().of(stranger.getUUID()).getFirst();
					check(helper, a.state() == Automation.State.MISSED && a.last().equals("skipped: its owner may no longer configure the target")
							&& mode(helper, bat) == StorageMode.BOTH, "unauthorized: skipped: " + a);
					cleanup(stranger.getUUID());
					// a replaced battery (new id) never inherits the target
					automations().put(once(me, b.get(), StorageMode.DISABLED, automations().now() + 5));
					helper.setBlock(bat, Blocks.AIR);
					owned(helper, bat, EnergyContent.BATTERY, me);
				})
				.thenIdle(15)
				.thenExecute(() -> {
					Automation a = automations().of(me).getFirst();
					check(helper, a.state() == Automation.State.MISSED && a.last().equals("skipped: target missing") && mode(helper, bat) == StorageMode.BOTH,
							"the replacement keeps its own mode: " + a);
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ persistence

	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_battery_action_restart")
	public void aBatteryActionSurvivesASaveAndAServiceRestart(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos bat = new BlockPos(2, 1, 2);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<UUID> a = new AtomicReference<>();
		owned(helper, bat, EnergyContent.BATTERY, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, bat, b))
				.thenExecute(() -> {
					Automation x = once(me, b.get(), StorageMode.INPUT_ONLY, automations().now() + 40);
					a.set(x.id());
					automations().put(x);
					// the stored data, written and read as on disk, holds it unchanged
					AutomationSavedData data = helper.getLevel().getServer().overworld().getDataStorage().computeIfAbsent(AutomationSavedData.TYPE);
					check(helper, AutomationSavedData.parse(data.write()).find(x.id()).equals(x), "written and read back");
					// the service restarts from that data (as at server start): it is scheduled again
					Automations.stop();
					Automations.start(helper.getLevel().getServer());
					check(helper, automations().find(x.id()).map(Automation::act).equals(Optional.of(Automation.Action.battery(StorageMode.INPUT_ONLY))),
							"reloaded with its action");
				})
				.thenWaitUntil(() -> check(helper, mode(helper, bat) == StorageMode.INPUT_ONLY, "and runs after the restart"))
				.thenExecute(() -> {
					check(helper, get(a.get()).last().equals("battery set to charge only"), "recorded");
					cleanup(me);
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 300, environment = "nextech-gametest:chunk_isolated_battery_action")
	public void anUnloadedBatteryIsSkippedNotLoaded(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos bat = new BlockPos(2, 1, 2);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<UUID> a = new AtomicReference<>();
		owned(helper, bat, EnergyContent.BATTERY, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, bat, b))
				.thenWaitUntil(() -> check(helper, battery(helper, bat).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).isPresent(), "storage"))
				.thenExecute(() -> {
					charge(helper, bat, 30_000);
					check(helper, battery(helper, bat).setMode(StorageMode.OUTPUT_ONLY), "discharge only");
					devices().chunkUnloaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(bat)));
					Automation x = once(me, b.get(), StorageMode.DISABLED, automations().now() + 2);
					a.set(x.id());
					automations().put(x);
				})
				.thenIdle(8)
				.thenExecute(() -> {
					Automation x = get(a.get());
					check(helper, x.state() == Automation.State.MISSED && x.last().equals("skipped: target unloaded"), "skipped: " + x);
					check(helper, devices().find(b.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "not loaded for it");
					check(helper, devices().states().get(b.get(), BatteryBlockEntity.STATE).mode() == StorageMode.OUTPUT_ONLY, "its stored mode is unchanged");
					devices().chunkLoaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(bat)));
				})
				.thenWaitUntil(() -> check(helper, devices().find(b.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE)), "reloaded"))
				.thenIdle(2)
				.thenExecute(() -> {
					check(helper, mode(helper, bat) == StorageMode.OUTPUT_ONLY && stored(helper, bat) == 30_000, "mode and charge kept: "
							+ mode(helper, bat) + ", " + stored(helper, bat));
					cleanup(me);
				})
				.thenSucceed();
	}
}
