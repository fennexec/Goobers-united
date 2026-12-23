package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.automation.Automation;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.content.energy.CircuitBreakerBlockEntity;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.energy.BreakerState;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.DeviceManagerApp;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.laptop.RedstoneAutomationApp;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Remote breaker control: the Devices app resets and trips a circuit breaker for its owner (the path
 * of a hand and of the command, so breaker triggers see it), and the automation action BREAKER does
 * the same, its own transitions starting no automation.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class BreakerControlGameTests {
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

	private static LaptopBlockEntity laptop(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockEntity(pos, LaptopBlockEntity.class);
	}

	private static Automation get(UUID id) {
		return automations().find(id).orElseThrow();
	}

	private static void cleanup(UUID owner) {
		automations().of(owner).forEach(a -> automations().delete(a.id()));
	}

	private static Automation once(UUID owner, DeviceId target, boolean reset, long at) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, Automation.Mode.ONCE, 0, 10, true, Automation.State.SCHEDULED, at, 0, -1, "",
				Optional.empty(), Optional.of(new Automation.Action(Automation.ActionKind.BREAKER, reset)));
	}

	private static Automation watcher(UUID owner, DeviceId breaker, Automation.Change change, DeviceId target, Automation.Action act) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, Automation.Mode.ON_BREAKER, 0, 10, true, Automation.State.SCHEDULED, -1, 0,
				-1, "", Optional.of(Automation.Trigger.transition(breaker, change)), Optional.of(act));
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

	/** Four generators (512 FE/t) into the breaker and a battery that takes it all: it trips after 20 ticks. */
	private static List<BlockPos> overload(GameTestHelper helper, BlockPos breaker, UUID owner) {
		List<BlockPos> extra = List.of(breaker.offset(-1, 1, 0), breaker.offset(-1, -1, 0), breaker.offset(-1, 0, -1));
		helper.setBlock(breaker.west(), EnergyContent.REINFORCED_CABLE);
		TestPower.generator(helper, breaker.west(2));
		extra.forEach(p -> TestPower.generator(helper, p));
		owned(helper, breaker, EnergyContent.CIRCUIT_BREAKER, owner);
		helper.setBlock(breaker.east(), EnergyContent.REINFORCED_CABLE);
		helper.setBlock(breaker.east(2), EnergyContent.BATTERY);
		return extra;
	}

	// ------------------------------------------------------------------ the Devices app

	@GameTest(maxTicks = 500, environment = "nextech-gametest:isolated_breaker_control")
	public void theDevicesAppResetsAndTripsABreakerForItsOwner(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos breaker = new BlockPos(2, 1, 1);
		BlockPos lap = new BlockPos(2, 1, 5);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> l = new AtomicReference<>();
		AtomicReference<UUID> onReset = new AtomicReference<>();
		List<BlockPos> extra = overload(helper, breaker, me);
		owned(helper, lap, NetworkContent.LAPTOP, me);
		LaptopApp dm = LaptopApps.find(DeviceManagerApp.ID).orElseThrow();
		AtomicReference<AppSession> session = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, breaker, b))
				.thenWaitUntil(bound(helper, lap, l))
				.thenWaitUntil(() -> {
					laptop(helper, lap).setCharge(LaptopBlockEntity.CAPACITY);
					check(helper, laptop(helper, lap).switchOn(), "laptop on");
				})
				.thenExecute(() -> {
					// the trigger sees a reset from the app as a real (manual) operation
					Automation w = watcher(me, b.get(), Automation.Change.CLOSE, l.get(), Automation.Action.message("Breaker back on"));
					onReset.set(w.id());
					automations().put(w);
				})
				.thenWaitUntil(() -> check(helper, state(b).tripped(), "tripped by the overload"))
				.thenExecute(() -> {
					extra.forEach(p -> helper.setBlock(p, Blocks.AIR)); // a lower load: it can stay on after the reset
					session.set(new AppSession(owner, laptop(helper, lap), DeviceManagerApp.ID));
					dm.act(session.get(), "open:" + b.get().uuid(), Map.of());
					String page = text(dm.view(session.get()));
					check(helper, page.contains("Breaker TRIPPED by an overload of 512 FE/t") && page.contains("[Reset]")
							&& page.contains("Trips at 512 FE/t for 20 ticks (server default)") && page.contains("Load none (open)") && !page.contains("-1 FE/t"), "the breaker page:\n" + page);
					// a stranger reads it, but cannot reset it
					AppSession theirs = new AppSession(stranger, laptop(helper, lap), DeviceManagerApp.ID);
					dm.act(theirs, "open:" + b.get().uuid(), Map.of());
					dm.act(theirs, "brk:reset", Map.of());
					check(helper, !theirs.feedbackOk() && state(b).tripped(), "a stranger's reset is refused: " + theirs.feedback());
					dm.act(session.get(), "brk:explode", Map.of());
					check(helper, !session.get().feedbackOk(), "an unknown setting is refused");
				})
				.thenIdle(5)
				.thenExecute(() -> {
					dm.act(session.get(), "brk:reset", Map.of());
					check(helper, session.get().feedbackOk() && session.get().feedback().equals("Breaker reset") && !state(b).tripped(),
							"the owner resets it: " + session.get().feedback());
				})
				.thenWaitUntil(() -> check(helper, get(onReset.get()).runs() == 1 && laptop(helper, lap).state().inbox().stream()
						.anyMatch(m -> m.text().equals("Breaker back on")), "the reset trigger fired"))
				.thenWaitUntil(() -> check(helper, energy().node(b.get()).map(n -> energy().status(n).active()).orElse(false), "it conducts again"))
				.thenExecute(() -> {
					String closed = text(dm.view(session.get()));
					check(helper, closed.contains("Breaker closed") && closed.contains("[Trip]") && (closed.matches("(?s).*Load \\d+ FE/t.*") || closed.contains("Load not measured"))
							&& !closed.contains("-1 FE/t"), "the closed page:\n" + closed);
					dm.act(session.get(), "brk:reset", Map.of());
					check(helper, session.get().feedback().equals("It was not tripped"), "reset again: " + session.get().feedback());
					dm.act(session.get(), "brk:trip", Map.of());
					check(helper, state(b).tripped() && state(b).reason() == BreakerState.Reason.MANUAL, "tripped from the app: " + state(b));
					String page = text(dm.view(session.get()));
					check(helper, page.contains("TRIPPED by hand") && page.contains("[Reset]"), "the page shows it:\n" + page);
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ the automation action

	@GameTest(maxTicks = 500, environment = "nextech-gametest:isolated_breaker_control")
	public void theBreakerActionResetsAndTripsAndItsOwnChangesStartNothing(GameTestHelper helper) {
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = UUID.randomUUID();
		BlockPos breaker = new BlockPos(1, 1, 1);
		BlockPos sw = new BlockPos(3, 1, 1);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<UUID> watch = new AtomicReference<>();
		AtomicReference<UUID> a = new AtomicReference<>();
		AtomicLong own = new AtomicLong();
		owned(helper, breaker, EnergyContent.CIRCUIT_BREAKER, me);
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, breaker, b))
				.thenWaitUntil(bound(helper, sw, s))
				.thenWaitUntil(inGrid(helper, b))
				.thenExecute(() -> {
					// watches the breaker; its action is harmless (sets the switch's redstone mode to what it is)
					Automation w = watcher(me, b.get(), Automation.Change.ANY, s.get(),
							Automation.Action.redstone(dev.nextech.mod.content.energy.RedstoneControl.IGNORE));
					watch.set(w.id());
					automations().put(w);
					own.set(automations().ownTransitions());
					Automation x = once(me, b.get(), false, automations().now() + 3);
					a.set(x.id());
					automations().put(x);
				})
				.thenWaitUntil(() -> check(helper, get(a.get()).state() == Automation.State.DONE, "ran"))
				.thenExecute(() -> {
					check(helper, get(a.get()).last().equals("breaker tripped") && state(b).tripped() && state(b).reason() == BreakerState.Reason.MANUAL,
							"tripped: " + get(a.get()).last());
					Automation x = once(me, b.get(), false, automations().now() + 3);
					a.set(x.id());
					automations().put(x);
				})
				.thenWaitUntil(() -> check(helper, get(a.get()).state() == Automation.State.DONE, "ran"))
				.thenExecute(() -> {
					check(helper, get(a.get()).last().equals("breaker already tripped"), "idempotent: " + get(a.get()).last());
					Automation x = once(me, b.get(), true, automations().now() + 3);
					a.set(x.id());
					automations().put(x);
				})
				.thenWaitUntil(() -> check(helper, get(a.get()).state() == Automation.State.DONE, "ran"))
				.thenIdle(25)
				.thenExecute(() -> {
					check(helper, get(a.get()).last().equals("breaker reset") && !state(b).tripped(), "reset: " + get(a.get()).last());
					check(helper, get(watch.get()).runs() == 0 && automations().ownTransitions() == own.get() + 2,
							"its own trip and reset started nothing (" + (automations().ownTransitions() - own.get()) + " own)");
					Player p = helper.makeMockPlayer(GameType.SURVIVAL);
					p.setShiftKeyDown(true);
					helper.useBlock(breaker, p); // a hand trips it: a real event
				})
				.thenWaitUntil(() -> check(helper, get(watch.get()).runs() == 1, "a hand's trip fires"))
				.thenExecute(() -> {
					cleanup(me);
					// checked at every run: wrong type, another player's automation, a replaced breaker
					automations().put(once(me, s.get(), true, automations().now() + 3));
					automations().put(once(stranger.getUUID(), b.get(), true, automations().now() + 3));
				})
				.thenIdle(8)
				.thenExecute(() -> {
					check(helper, automations().of(me).getFirst().last().equals("skipped: target missing"), "a switch is no breaker");
					check(helper, automations().of(stranger.getUUID()).getFirst().last().equals("skipped: its owner may no longer configure the target")
							&& state(b).tripped(), "unauthorized: skipped");
					cleanup(me);
					cleanup(stranger.getUUID());
					automations().put(once(me, b.get(), true, automations().now() + 5));
					helper.setBlock(breaker, Blocks.AIR);
					owned(helper, breaker, EnergyContent.CIRCUIT_BREAKER, me);
				})
				.thenIdle(15)
				.thenExecute(() -> {
					check(helper, automations().of(me).getFirst().last().equals("skipped: target missing"), "a replaced breaker is not touched");
					cleanup(me);
				})
				.thenSucceed();
	}

	/**
	 * An auto-recloser built from the two: a trip (a real overload) starts an automation that resets the
	 * breaker. While the overload lasts it trips again after 20 ticks; the resets are the action's own
	 * changes, so they start nothing, and the event gap holds it to one run a second.
	 */
	@GameTest(maxTicks = 500, environment = "nextech-gametest:isolated_breaker_recloser")
	public void anAutoRecloserResetsAfterEachOverloadWithinTheLimits(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos breaker = new BlockPos(2, 1, 2);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<UUID> recloser = new AtomicReference<>();
		AtomicLong start = new AtomicLong();
		List<BlockPos> extra = overload(helper, breaker, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, breaker, b))
				.thenExecute(() -> {
					Automation r = watcher(me, b.get(), Automation.Change.OPEN, b.get(), new Automation.Action(Automation.ActionKind.BREAKER, true));
					recloser.set(r.id());
					automations().put(r);
					start.set(automations().now());
				})
				.thenWaitUntil(() -> check(helper, get(recloser.get()).runs() >= 3, "it resets after each trip: " + get(recloser.get()).runs()))
				.thenExecute(() -> {
					Automation r = get(recloser.get());
					long ticks = automations().now() - start.get();
					check(helper, r.runs() <= ticks / Automation.EVENT_GAP + 1, r.runs() + " runs in " + ticks + " ticks");
					check(helper, r.last().equals("breaker reset"), "recorded: " + r.last());
					extra.forEach(p -> helper.setBlock(p, Blocks.AIR)); // the overload ends
				})
				.thenIdle(60)
				.thenExecute(() -> {
					int runs = get(recloser.get()).runs();
					check(helper, !state(b).tripped(), "back on for good");
					helper.runAfterDelay(40, () -> check(helper, get(recloser.get()).runs() == runs, "no more trips, no more resets"));
				})
				.thenIdle(45)
				.thenExecute(() -> cleanup(me))
				.thenSucceed();
	}

	@GameTest(maxTicks = 300, environment = "nextech-gametest:chunk_isolated_breaker_control")
	public void anUnloadedBreakerIsSkippedNotLoaded(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos breaker = new BlockPos(2, 1, 2);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<UUID> a = new AtomicReference<>();
		owned(helper, breaker, EnergyContent.CIRCUIT_BREAKER, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, breaker, b))
				.thenWaitUntil(inGrid(helper, b))
				.thenExecute(() -> {
					devices().chunkUnloaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(breaker)));
					Automation x = once(me, b.get(), false, automations().now() + 2);
					a.set(x.id());
					automations().put(x);
				})
				.thenIdle(8)
				.thenExecute(() -> {
					Automation x = get(a.get());
					check(helper, x.state() == Automation.State.MISSED && x.last().equals("skipped: target unloaded"), "skipped: " + x);
					check(helper, devices().find(b.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "not loaded for it");
					check(helper, !state(b).tripped(), "not tripped");
					devices().chunkLoaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(breaker)));
					cleanup(me);
				})
				.thenSucceed();
	}

	/** The Automate app offers the Breaker action with Reset/Trip and the breaker's state. */
	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_breaker_control")
	public void theEditorOffersBreakersWithResetAndTrip(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos breaker = new BlockPos(1, 1, 1);
		BlockPos sw = new BlockPos(3, 1, 1);
		BlockPos lap = new BlockPos(1, 1, 4);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> s = new AtomicReference<>();
		owned(helper, breaker, EnergyContent.CIRCUIT_BREAKER, me);
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		owned(helper, lap, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, breaker, b))
				.thenWaitUntil(bound(helper, sw, s))
				.thenWaitUntil(bound(helper, lap, new AtomicReference<>()))
				.thenWaitUntil(inGrid(helper, b))
				.thenExecute(() -> {
					LaptopApp app = LaptopApps.find(RedstoneAutomationApp.ID).orElseThrow();
					AppSession session = new AppSession(owner, laptop(helper, lap), RedstoneAutomationApp.ID);
					app.act(session, "new", Map.of());
					app.act(session, "action:BREAKER", Map.of());
					String picker = text(app.view(session));
					check(helper, picker.contains("Pick the circuit breaker") && picker.contains("(now closed)") && picker.split("\\[Use]").length - 1 == 1,
							"only the breaker:\n" + picker);
					app.act(session, "target:" + s.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "a switch is no breaker");
					app.act(session, "target:" + b.get().uuid(), Map.of());
					String edit = text(app.view(session));
					check(helper, edit.contains("[Breaker ▸]") && edit.contains("[Reset]") && edit.contains(": reset"), "reset:\n" + edit);
					app.act(session, "state:off", Map.of());
					edit = text(app.view(session));
					check(helper, edit.contains("[Trip]") && edit.contains(": trip"), "trip:\n" + edit);
					app.act(session, "save", Map.of("time", "100"));
					check(helper, session.feedbackOk(), "saved: " + session.feedback());
					Automation a = automations().of(me).getFirst();
					check(helper, a.act().equals(new Automation.Action(Automation.ActionKind.BREAKER, false)) && a.target().equals(b.get()), "stored: " + a);
					String list = text(app.view(new AppSession(owner, laptop(helper, lap), RedstoneAutomationApp.ID)));
					check(helper, list.contains(": trip (now closed)"), "listed:\n" + list);
					cleanup(me);
				})
				.thenSucceed();
	}
}
