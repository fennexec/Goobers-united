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
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.LaptopState;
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

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Laptop alerts: an automation's MESSAGE action puts a short text in one of its owner's laptops'
 * inbox (one copy per automation and text, so repeats never push other messages out); from every
 * trigger; the laptop checked by id, type, load, permission and being on at every run; stored in the
 * automation data (schema 6).
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class MessageActionGameTests {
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

	private static LaptopBlockEntity laptop(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockEntity(pos, LaptopBlockEntity.class);
	}

	/** Charges a laptop's battery and switches it on (waits until it is bound). */
	private static Runnable on(GameTestHelper helper, BlockPos pos) {
		return () -> {
			laptop(helper, pos).setCharge(LaptopBlockEntity.CAPACITY);
			check(helper, laptop(helper, pos).switchOn(), "laptop at " + pos + " starts");
		};
	}

	private static List<LaptopState.Mail> inbox(GameTestHelper helper, BlockPos pos) {
		return laptop(helper, pos).state().inbox();
	}

	private static long alerts(GameTestHelper helper, BlockPos pos, String text) {
		return inbox(helper, pos).stream().filter(m -> m.from().equals(LaptopBlockEntity.ALERT_FROM) && m.text().equals(text)).count();
	}

	private static Automation once(UUID owner, DeviceId target, String text, long at) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, Automation.Mode.ONCE, 0, 10, true, Automation.State.SCHEDULED, at, 0, -1, "",
				Optional.empty(), Optional.of(Automation.Action.message(text)));
	}

	private static Automation event(UUID owner, Automation.Mode mode, Automation.Trigger trigger, DeviceId target, String text) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, mode, 0, 10, true, Automation.State.SCHEDULED, -1, 0, -1, "",
				Optional.of(trigger), Optional.of(Automation.Action.message(text)));
	}

	private static Automation get(UUID id) {
		return automations().find(id).orElseThrow();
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

	// ------------------------------------------------------------------ a door alarm: a received signal

	@GameTest(maxTicks = 600, environment = "nextech-gametest:isolated_message_actions")
	public void aSignalAlertReachesTheLaptopAndRepeatsReplaceTheirCopy(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos input = new BlockPos(1, 1, 1); // the door: its signal goes over the network
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos source = new BlockPos(5, 1, 1); // receives it: the trigger
		BlockPos lap = new BlockPos(3, 1, 5);
		BlockPos plate = new BlockPos(0, 1, 1);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1));
		AtomicReference<DeviceId> in = new AtomicReference<>();
		AtomicReference<DeviceId> src = new AtomicReference<>();
		AtomicReference<DeviceId> l = new AtomicReference<>();
		AtomicReference<UUID> alarm = new AtomicReference<>();
		AtomicLong first = new AtomicLong();
		TestPower.generator(helper, input.below());
		owned(helper, input, NetworkContent.TERMINAL, me);
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.below());
		TestPower.generator(helper, source.below());
		owned(helper, source, NetworkContent.TERMINAL, me);
		owned(helper, lap, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, input, in))
				.thenWaitUntil(bound(helper, source, src))
				.thenWaitUntil(bound(helper, lap, l))
				.thenWaitUntil(on(helper, lap))
				.thenExecute(() -> {
					helper.getBlockEntity(input, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					helper.getBlockEntity(source, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					cells.forEach(c -> cell(helper, c));
					// a message from a person is already there: alerts never push it out
					LaptopBlockEntity laptop = laptop(helper, lap);
					dev.nextech.core.messaging.ConversationStore chats = laptop.state().store();
					chats.receive(java.util.UUID.randomUUID(), "friend", "10.0.0.2", 1, "hello", 1);
					laptop.setState(laptop.state().withStore(chats));
					Automation a = event(me, Automation.Mode.ON_SIGNAL, new Automation.Trigger(src.get(), 3, 50, Automation.Direction.FALLING), l.get(),
							"Someone is at the door");
					alarm.set(a.id());
					automations().put(a);
				})
				.thenWaitUntil(() -> check(helper, engine().route(in.get(), src.get()).reachable(), "network"))
				.thenIdle(5)
				.thenExecute(() -> check(helper, get(alarm.get()).runs() == 0 && alerts(helper, lap, "Someone is at the door") == 0, "nothing yet"))
				.thenExecute(() -> helper.setBlock(plate, Blocks.REDSTONE_BLOCK))
				.thenWaitUntil(() -> check(helper, alerts(helper, lap, "Someone is at the door") == 1, "the alert is in the inbox"))
				.thenExecute(() -> {
					Automation a = get(alarm.get());
					check(helper, a.runs() == 1 && a.last().equals("message delivered"), "recorded: " + a.last());
					LaptopState.Mail mail = inbox(helper, lap).getLast();
					check(helper, mail.from().equals("automation") && mail.address().startsWith("auto:"), "from the automation: " + mail);
					first.set(mail.time());
					check(helper, laptop(helper, lap).log().stream().anyMatch(x -> x.contains("Alert: Someone is at the door")), "in the laptop's log");
					helper.setBlock(plate, Blocks.AIR);
				})
				.thenIdle(30) // past the one-run-per-second gap
				.thenExecute(() -> helper.setBlock(plate, Blocks.REDSTONE_BLOCK))
				.thenWaitUntil(() -> check(helper, get(alarm.get()).runs() == 2, "the second signal alerts again"))
				.thenExecute(() -> {
					Automation a = get(alarm.get());
					check(helper, a.last().equals("message delivered (replaced its earlier copy)"), "recorded: " + a.last());
					check(helper, alerts(helper, lap, "Someone is at the door") == 1 && inbox(helper, lap).getLast().time() > first.get(),
							"one copy, the newest time");
					check(helper, inbox(helper, lap).size() == 2 && inbox(helper, lap).getFirst().text().equals("hello"), "the friend's message is kept: "
							+ inbox(helper, lap));
					helper.setBlock(plate, Blocks.AIR);
					cleanup(me);
					cells.forEach(c -> uncell(helper, c));
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ schedules and a battery threshold

	@GameTest(maxTicks = 500, environment = "nextech-gametest:isolated_message_actions")
	public void schedulesAndABatteryThresholdAlert(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos lap = new BlockPos(1, 1, 1);
		BlockPos bat = new BlockPos(4, 1, 4);
		AtomicReference<DeviceId> l = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<UUID> one = new AtomicReference<>();
		AtomicReference<UUID> rep = new AtomicReference<>();
		AtomicReference<UUID> low = new AtomicReference<>();
		owned(helper, lap, NetworkContent.LAPTOP, me);
		owned(helper, bat, EnergyContent.BATTERY, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, lap, l))
				.thenWaitUntil(bound(helper, bat, b))
				.thenWaitUntil(on(helper, lap))
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(bat, BatteryBlockEntity.class).capabilities()
						.get(NexTechCapabilities.ENERGY_STORAGE).isPresent(), "storage"))
				.thenExecute(() -> {
					charge(helper, bat, 50_000);
					Automation o = once(me, l.get(), "Bake bread", automations().now() + 3);
					Automation r = new Automation(UUID.randomUUID(), me, "test", l.get(), 0, Automation.Mode.REPEAT, Automation.MIN_INTERVAL, 10, true,
							Automation.State.SCHEDULED, automations().now() + 2, 0, -1, "", Optional.empty(), Optional.of(Automation.Action.message("Tick")));
					Automation w = event(me, Automation.Mode.ON_BATTERY, new Automation.Trigger(b.get(), 0, 25, Automation.Direction.FALLING), l.get(),
							"Battery low");
					one.set(o.id());
					rep.set(r.id());
					low.set(w.id());
					List.of(o, r, w).forEach(automations()::put);
				})
				.thenWaitUntil(() -> check(helper, get(one.get()).state() == Automation.State.DONE && alerts(helper, lap, "Bake bread") == 1,
						"the one-shot alert arrived: " + get(one.get())))
				.thenWaitUntil(() -> check(helper, get(rep.get()).runs() >= 3, "the repeat ran three times"))
				.thenExecute(() -> {
					check(helper, alerts(helper, lap, "Tick") == 1 && get(rep.get()).last().equals("message delivered (replaced its earlier copy)"),
							"a repeating alert keeps one copy: " + inbox(helper, lap));
					automations().delete(rep.get());
					check(helper, get(low.get()).runs() == 0, "no crossing yet");
					charge(helper, bat, 20_000);
				})
				.thenWaitUntil(() -> check(helper, alerts(helper, lap, "Battery low") == 1, "battery low: alerted"))
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, get(low.get()).runs() == 1, "once per crossing: " + get(low.get()).runs());
					check(helper, inbox(helper, lap).size() == 3, "three alerts in all: " + inbox(helper, lap));
					cleanup(me);
				})
				.thenSucceed();
	}

	private static void charge(GameTestHelper helper, BlockPos pos, long fe) {
		((SimpleEnergyStorage) helper.getBlockEntity(pos, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow())
				.restore(fe, 0);
	}

	// ------------------------------------------------------------------ the editor, permissions and identity

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_message_actions")
	public void theEditorOffersOnlyTheOwnersLaptopsAndChecksTheText(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos lap = new BlockPos(1, 1, 1);
		BlockPos other = new BlockPos(3, 1, 1); // a second laptop of the owner's, switched off
		BlockPos foreign = new BlockPos(5, 1, 1);
		BlockPos term = new BlockPos(1, 1, 4);
		AtomicReference<DeviceId> l = new AtomicReference<>();
		AtomicReference<DeviceId> o = new AtomicReference<>();
		AtomicReference<DeviceId> f = new AtomicReference<>();
		AtomicReference<DeviceId> t = new AtomicReference<>();
		owned(helper, lap, NetworkContent.LAPTOP, me);
		owned(helper, other, NetworkContent.LAPTOP, me);
		owned(helper, foreign, NetworkContent.LAPTOP, stranger.getUUID());
		TestPower.generator(helper, term.below());
		owned(helper, term, NetworkContent.TERMINAL, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, lap, l))
				.thenWaitUntil(bound(helper, other, o))
				.thenWaitUntil(bound(helper, foreign, f))
				.thenWaitUntil(bound(helper, term, t))
				.thenWaitUntil(on(helper, lap))
				.thenExecute(() -> {
					LaptopApp app = LaptopApps.find(RedstoneAutomationApp.ID).orElseThrow();
					AppSession session = new AppSession(owner, laptop(helper, lap), RedstoneAutomationApp.ID);
					app.act(session, "new", Map.of());
					app.act(session, "action:MESSAGE", Map.of());
					String picker = text(app.view(session));
					check(helper, picker.contains("Pick the laptop to alert") && picker.contains("(now on)") && picker.contains("(now off)")
							&& !picker.contains("Terminal "), "the picker lists the owner's laptops, on and off:\n" + picker);
					check(helper, picker.split("\\[Use]").length - 1 == 2, "only the owner's two laptops:\n" + picker);
					app.act(session, "target:" + t.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "a terminal is the wrong type");
					app.act(session, "target:" + UUID.randomUUID(), Map.of());
					check(helper, !session.feedbackOk(), "a forged id is refused");
					app.act(session, "target:" + f.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "another player's laptop is refused");
					app.act(session, "target:" + l.get().uuid(), Map.of());
					String edit = text(app.view(session));
					check(helper, edit.contains("field text=") && edit.contains("inbox"), "a text field:\n" + edit);
					for (String bad : new String[] {"", "   ", "x".repeat(Automation.MAX_MESSAGE + 1), "§cred", "a\nb"}) {
						app.act(session, "save", Map.of("time", "100", "text", bad));
						check(helper, !session.feedbackOk() && automations().of(me).isEmpty(), "refused text \"" + bad + "\": " + session.feedback());
					}
					app.act(session, "save", Map.of("time", "100", "text", "  Furnace done  "));
					check(helper, session.feedbackOk(), "saved: " + session.feedback());
					Automation a = automations().of(me).getFirst();
					check(helper, a.target().equals(l.get()) && a.act().equals(Automation.Action.message("Furnace done")), "stored, trimmed: " + a);
					String list = text(app.view(new AppSession(owner, laptop(helper, lap), RedstoneAutomationApp.ID)));
					check(helper, list.contains("message \"Furnace done\" (now on)"), "listed with its text:\n" + list);
					// edit: the text comes back in its field
					app.act(session, "edit:" + a.id(), Map.of());
					check(helper, text(app.view(session)).contains("field text=Furnace done"), "editing shows the text");
					app.act(session, "back", Map.of());
					// a stranger cannot target it
					AppSession theirs = new AppSession(stranger, laptop(helper, foreign), RedstoneAutomationApp.ID);
					app.act(theirs, "new", Map.of());
					app.act(theirs, "action:MESSAGE", Map.of());
					app.act(theirs, "target:" + l.get().uuid(), Map.of());
					check(helper, !theirs.feedbackOk(), "a stranger cannot target the owner's laptop");
					cleanup(me);
					// at run time: a laptop that is off, a wrong type, another player's automation
					automations().put(once(me, o.get(), "Nobody hears this", automations().now() + 3));
					automations().put(once(me, t.get(), "Wrong type", automations().now() + 3));
					automations().put(once(stranger.getUUID(), l.get(), "Not yours", automations().now() + 3));
				})
				.thenIdle(10)
				.thenExecute(() -> {
					List<Automation> mine = automations().of(me);
					check(helper, mine.stream().anyMatch(x -> x.state() == Automation.State.MISSED && x.last().equals("skipped: the laptop is off")),
							"a laptop that is off: skipped, missed: " + mine);
					check(helper, mine.stream().anyMatch(x -> x.state() == Automation.State.MISSED && x.last().equals("skipped: target missing")),
							"a terminal is no laptop: " + mine);
					Automation x = automations().of(stranger.getUUID()).getFirst();
					check(helper, x.state() == Automation.State.MISSED && x.last().equals("skipped: its owner may no longer configure the target"),
							"unauthorized: " + x);
					check(helper, inbox(helper, lap).isEmpty() && inbox(helper, other).isEmpty(), "nothing delivered");
					cleanup(me);
					cleanup(stranger.getUUID());
					// a replaced laptop (new id) never gets the old one's alerts
					automations().put(once(me, l.get(), "Old laptop", automations().now() + 5));
					helper.setBlock(lap, Blocks.AIR);
					owned(helper, lap, NetworkContent.LAPTOP, me);
				})
				.thenIdle(15)
				.thenExecute(() -> {
					Automation x = automations().of(me).getFirst();
					check(helper, x.state() == Automation.State.MISSED && x.last().equals("skipped: target missing") && inbox(helper, lap).isEmpty(),
							"the replacement gets nothing: " + x);
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ persistence and unloaded laptops

	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_message_action_restart")
	public void anAlertSurvivesASaveAndAServiceRestart(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos lap = new BlockPos(2, 1, 2);
		AtomicReference<DeviceId> l = new AtomicReference<>();
		AtomicReference<UUID> a = new AtomicReference<>();
		owned(helper, lap, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, lap, l))
				.thenWaitUntil(on(helper, lap))
				.thenExecute(() -> {
					Automation x = once(me, l.get(), "After the restart", automations().now() + 40);
					a.set(x.id());
					automations().put(x);
					AutomationSavedData data = helper.getLevel().getServer().overworld().getDataStorage().computeIfAbsent(AutomationSavedData.TYPE);
					check(helper, AutomationSavedData.parse(data.write()).find(x.id()).equals(x), "written and read back");
					Automations.stop();
					Automations.start(helper.getLevel().getServer());
					check(helper, automations().find(x.id()).map(Automation::act).equals(Optional.of(Automation.Action.message("After the restart"))),
							"reloaded with its text");
				})
				.thenWaitUntil(() -> check(helper, alerts(helper, lap, "After the restart") == 1, "and it runs after the restart"))
				.thenExecute(() -> {
					check(helper, get(a.get()).last().equals("message delivered"), "recorded");
					cleanup(me);
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 300, environment = "nextech-gametest:chunk_isolated_message_action")
	public void anUnloadedLaptopIsSkippedNotLoaded(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos lap = new BlockPos(2, 1, 2);
		AtomicReference<DeviceId> l = new AtomicReference<>();
		AtomicReference<UUID> a = new AtomicReference<>();
		owned(helper, lap, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, lap, l))
				.thenWaitUntil(on(helper, lap))
				.thenExecute(() -> {
					devices().chunkUnloaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(lap)));
					Automation x = once(me, l.get(), "Unloaded", automations().now() + 2);
					a.set(x.id());
					automations().put(x);
				})
				.thenIdle(8)
				.thenExecute(() -> {
					Automation x = get(a.get());
					check(helper, x.state() == Automation.State.MISSED && x.last().equals("skipped: target unloaded"), "skipped: " + x);
					check(helper, devices().find(l.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "not loaded for it");
					check(helper, devices().states().get(l.get(), LaptopState.SPEC).inbox().isEmpty(), "its stored inbox is unchanged");
					devices().chunkLoaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(lap)));
				})
				.thenWaitUntil(() -> check(helper, devices().find(l.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE)), "reloaded"))
				.thenIdle(2)
				.thenExecute(() -> {
					check(helper, inbox(helper, lap).isEmpty() && get(a.get()).runs() == 1, "a missed one-shot does not run later");
					cleanup(me);
				})
				.thenSucceed();
	}
}
