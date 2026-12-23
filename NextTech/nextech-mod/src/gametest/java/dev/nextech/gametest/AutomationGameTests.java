package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.automation.Automation;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.TerminalBlock;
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
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Redstone automations: managed through the laptop app (validated, owner or operator only), and run
 * by the server on game time, sending through the terminal's own signal path.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class AutomationGameTests {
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
			line.buttons().forEach(b -> out.append(" [").append(b.label()).append(b.enabled() ? "" : " (off)").append(']'));
			out.append('\n');
		}
		return out.toString();
	}

	private static LaptopApp app() {
		return LaptopApps.find(RedstoneAutomationApp.ID).orElseThrow();
	}

	private static List<Automation> of(ServerPlayer p) {
		return automations().of(p.getUUID());
	}

	private static Automation automation(UUID owner, DeviceId target, int channel, Automation.Mode mode, long interval, int pulse, long next) {
		return new Automation(UUID.randomUUID(), owner, "test", target, channel, mode, interval, pulse, true, Automation.State.SCHEDULED, next, 0, -1, "", Optional.empty(), Optional.empty());
	}

	// ------------------------------------------------------------------ the app

	@GameTest(maxTicks = 200, environment = "nextech-gametest:isolated_automation")
	public void theAppManagesAutomationsForTheirOwnerOnly(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		ServerPlayer operator = helper.makeMockServerPlayerInLevel();
		BlockPos laptop = new BlockPos(1, 1, 1);
		BlockPos terminal = new BlockPos(3, 1, 1);
		BlockPos foreign = new BlockPos(5, 1, 1);
		AtomicReference<DeviceId> t = new AtomicReference<>();
		AtomicReference<DeviceId> f = new AtomicReference<>();
		owned(helper, laptop, NetworkContent.LAPTOP, owner.getUUID());
		owned(helper, terminal, NetworkContent.TERMINAL, owner.getUUID());
		owned(helper, foreign, NetworkContent.TERMINAL, stranger.getUUID());
		helper.getLevel().getServer().getPlayerList().op(new NameAndId(operator.getGameProfile()), Optional.of(2), Optional.empty());
		helper.startSequence()
				.thenWaitUntil(bound(helper, laptop, new AtomicReference<>()))
				.thenWaitUntil(bound(helper, terminal, t))
				.thenWaitUntil(bound(helper, foreign, f))
				.thenWaitUntil(() -> check(helper, devices().find(t.get()).flatMap(DeviceInfo::owner).isPresent(), "owned"))
				.thenExecute(() -> {
					LaptopBlockEntity lap = helper.getBlockEntity(laptop, LaptopBlockEntity.class);
					check(helper, LaptopApps.all().stream().anyMatch(a -> a.id().equals(RedstoneAutomationApp.ID) && a.title().equals("Automate")), "registered");
					LaptopApp app = app();
					AppSession mine = new AppSession(owner, lap, RedstoneAutomationApp.ID);
					AppSession theirs = new AppSession(stranger, lap, RedstoneAutomationApp.ID);
					AppSession ops = new AppSession(operator, lap, RedstoneAutomationApp.ID);
					check(helper, text(app.view(mine)).startsWith("Redstone Automation") && text(app.view(mine)).contains("No automations yet"),
							"renders:\n" + text(app.view(mine)));

					// create: the target must be one of the laptop's terminals the player may configure
					app.act(mine, "new", Map.of());
					check(helper, text(app.view(mine)).contains("New automation"), "the edit page");
					app.act(mine, "target:" + f.get().uuid(), Map.of());
					check(helper, !mine.feedbackOk(), "another player's terminal cannot be chosen");
					app.act(mine, "target:" + UUID.randomUUID(), Map.of());
					check(helper, !mine.feedbackOk(), "a forged terminal id is refused");
					app.act(mine, "save", Map.of("channel", "3", "time", "40", "pulse", "20"));
					check(helper, !mine.feedbackOk() && of(owner).isEmpty(), "no target, no automation");
					app.act(mine, "target:" + t.get().uuid(), Map.of());
					for (Map<String, String> bad : List.of(Map.of("channel", "16", "time", "40", "pulse", "20"), Map.of("channel", "x", "time", "40", "pulse", "20"),
							Map.of("channel", "3", "time", "19", "pulse", "20"), Map.of("channel", "3", "time", "240001", "pulse", "20"),
							Map.of("channel", "3", "time", "40", "pulse", "0"), Map.of("channel", "3", "time", "40", "pulse", "201"))) {
						app.act(mine, "save", bad);
						check(helper, !mine.feedbackOk() && of(owner).isEmpty(), "refused without change: " + bad + " -> " + mine.feedback());
					}
					long now = automations().now();
					app.act(mine, "save", Map.of("channel", "3", "time", "40", "pulse", "20"));
					check(helper, mine.feedbackOk() && of(owner).size() == 1, "created: " + mine.feedback());
					Automation a = of(owner).getFirst();
					check(helper, a.target().equals(t.get()) && a.channel() == 3 && a.mode() == Automation.Mode.REPEAT && a.interval() == 40
							&& a.pulse() == 20 && a.enabled() && a.next() >= now + 40 && a.next() <= now + 41, "stored as set: " + a);
					check(helper, text(app.view(mine)).contains("ch 3") && text(app.view(mine)).contains("every 40 t"), "listed:\n" + text(app.view(mine)));

					// edit
					app.act(mine, "edit:" + a.id(), Map.of());
					app.act(mine, "save", Map.of("channel", "4", "time", "60", "pulse", "10"));
					check(helper, automations().find(a.id()).map(x -> x.channel() == 4 && x.interval() == 60 && x.pulse() == 10).orElse(false), "edited");

					// once: a later tick, or +ticks
					app.act(mine, "edit:" + a.id(), Map.of());
					app.act(mine, "mode:ONCE", Map.of());
					for (String bad : new String[] {"+0", "-5", "0", "+2400001", "soon"}) {
						app.act(mine, "save", Map.of("channel", "4", "time", bad, "pulse", "10"));
						check(helper, !mine.feedbackOk() && automations().find(a.id()).orElseThrow().mode() == Automation.Mode.REPEAT, "once \"" + bad + "\" refused");
					}
					app.act(mine, "save", Map.of("channel", "4", "time", "+100", "pulse", "10"));
					check(helper, automations().find(a.id()).map(x -> x.mode() == Automation.Mode.ONCE).orElse(false), "now a one-shot");

					// strangers: nothing; forged ids: nothing
					check(helper, !text(app.view(theirs)).contains("ch 4"), "a stranger does not see it");
					for (String action : new String[] {"edit:", "off:", "delete:"}) {
						app.act(theirs, action + a.id(), Map.of());
						check(helper, !theirs.feedbackOk() && automations().find(a.id()).map(Automation::enabled).orElse(false),
								"the stranger may not " + action + " " + theirs.feedback());
					}
					app.act(mine, "off:" + UUID.randomUUID(), Map.of());
					check(helper, !mine.feedbackOk(), "a forged automation id is refused");
					app.act(mine, "delete:not-a-uuid", Map.of());
					check(helper, !mine.feedbackOk(), "garbage is refused");
					app.act(mine, "frobnicate", Map.of());
					check(helper, !mine.feedbackOk(), "an unknown action is refused");

					// off and on; an operator manages it too
					app.act(mine, "off:" + a.id(), Map.of());
					check(helper, !automations().find(a.id()).orElseThrow().enabled(), "off");
					check(helper, text(app.view(ops)).contains("Other players'"), "an operator sees others' automations");
					app.act(ops, "on:" + a.id(), Map.of());
					check(helper, automations().find(a.id()).orElseThrow().enabled(), "an operator turned it on: " + ops.feedback());

					// sessions are separate
					app.act(theirs, "new", Map.of());
					check(helper, mine.selection() == null && theirs.selection() != null, "one player's page does not move another's");

					app.act(mine, "delete:" + a.id(), Map.of());
					check(helper, automations().find(a.id()).isEmpty(), "deleted");
					helper.getLevel().getServer().getPlayerList().deop(new NameAndId(operator.getGameProfile()));
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ running

	@GameTest(maxTicks = 700, environment = "nextech-gametest:isolated_automation")
	public void automationsPulseTerminalsOnGameTime(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		BlockPos sender = new BlockPos(1, 1, 1);
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos receiver = new BlockPos(5, 1, 1);
		BlockPos laptop = new BlockPos(1, 1, 4);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1));
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<DeviceId> r = new AtomicReference<>();
		AtomicLong start = new AtomicLong();
		AtomicLong litAt = new AtomicLong(-1);
		AtomicInteger edges = new AtomicInteger();
		AtomicReference<UUID> once = new AtomicReference<>();
		AtomicReference<UUID> repeat = new AtomicReference<>();
		TestPower.generator(helper, sender.below());
		owned(helper, sender, NetworkContent.TERMINAL, owner.getUUID());
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.below());
		TestPower.powered(helper, receiver, NetworkContent.TERMINAL, receiver.below());
		owned(helper, laptop, NetworkContent.LAPTOP, owner.getUUID());
		// count the receiver's rising edges, every tick
		boolean[] was = new boolean[1];
		helper.onEachTick(() -> {
			boolean lit = helper.getBlockState(receiver).getValue(TerminalBlock.LIT);
			if (lit && !was[0]) {
				edges.incrementAndGet();
				litAt.set(automations().now());
			}
			was[0] = lit;
		});
		helper.startSequence()
				.thenWaitUntil(bound(helper, sender, s))
				.thenWaitUntil(bound(helper, receiver, r))
				.thenExecute(() -> cells.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, engine().route(s.get(), r.get()).reachable(), "sender reaches receiver"))
				.thenExecute(() -> {
					helper.getBlockEntity(receiver, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					// a one-shot created from the laptop app, then the laptop goes: the automation stays
					LaptopBlockEntity lap = helper.getBlockEntity(laptop, LaptopBlockEntity.class);
					AppSession session = new AppSession(owner, lap, RedstoneAutomationApp.ID);
					app().act(session, "new", Map.of());
					app().act(session, "target:" + s.get().uuid(), Map.of());
					app().act(session, "mode:ONCE", Map.of());
					app().act(session, "save", Map.of("channel", "3", "time", "+20", "pulse", "30"));
					check(helper, session.feedbackOk(), "created: " + session.feedback());
					once.set(automations().of(owner.getUUID()).getFirst().id());
					helper.setBlock(laptop, Blocks.AIR);
					start.set(automations().now());
					edges.set(0);
				})
				.thenWaitUntil(() -> check(helper, edges.get() == 1, "the one-shot pulses the receiver on channel 3"))
				.thenExecute(() -> {
					long at = litAt.get() - start.get();
					check(helper, at >= 20 && at <= 24, "at its time (+20 ticks, delivery the next tick): " + at);
				})
				.thenIdle(25)
				.thenExecute(() -> check(helper, helper.getBlockState(receiver).getValue(TerminalBlock.LIT), "still on during its 30 ticks"))
				.thenIdle(10)
				.thenExecute(() -> {
					check(helper, !helper.getBlockState(receiver).getValue(TerminalBlock.LIT), "off after its 30 ticks");
					Automation a = automations().find(once.get()).orElseThrow();
					check(helper, a.state() == Automation.State.DONE && a.runs() == 1 && a.next() == -1 && a.last().equals("sent to 1 terminal"),
							"done once: " + a);
				})
				.thenIdle(40)
				.thenExecute(() -> {
					check(helper, edges.get() == 1, "a one-shot runs once: " + edges.get());
					// repeating: every 40 ticks
					Automation a = automation(owner.getUUID(), s.get(), 3, Automation.Mode.REPEAT, 40, 10, automations().now() + 40);
					repeat.set(a.id());
					automations().put(a);
					start.set(automations().now());
					edges.set(0);
				})
				.thenIdle(130)
				.thenExecute(() -> {
					Automation a = automations().find(repeat.get()).orElseThrow();
					check(helper, a.runs() == 3 && a.next() == start.get() + 160, "every 40 ticks: 3 runs by +130, next at +160: " + a + " start " + start.get());
					check(helper, edges.get() == 3, "three pulses: " + edges.get());
					automations().delete(repeat.get());
					// two automations, same channel, same tick: one pulse (merged), ends with the first
					long due = automations().now() + 10;
					automations().put(automation(owner.getUUID(), s.get(), 3, Automation.Mode.ONCE, 0, 10, due));
					automations().put(automation(owner.getUUID(), s.get(), 3, Automation.Mode.ONCE, 0, 60, due));
					edges.set(0);
				})
				.thenWaitUntil(() -> check(helper, edges.get() == 1, "pulsed"))
				.thenIdle(75)
				.thenExecute(() -> {
					check(helper, edges.get() == 1 && !helper.getBlockState(receiver).getValue(TerminalBlock.LIT),
							"one pulse, off again (not stuck): " + edges.get());
					check(helper, automations().of(owner.getUUID()).stream().filter(a -> a.state() == Automation.State.DONE).count() == 3,
							"both ran (and the first one-shot)");
					// a target that never existed, and a replaced terminal: skipped, never another device
					automations().put(automation(owner.getUUID(), new DeviceId(UUID.randomUUID()), 3, Automation.Mode.ONCE, 0, 10, automations().now() + 5));
					automations().put(automation(owner.getUUID(), s.get(), 3, Automation.Mode.ONCE, 0, 10, automations().now() + 5));
					helper.setBlock(sender, Blocks.AIR);
					owned(helper, sender, NetworkContent.TERMINAL, owner.getUUID()); // a new terminal, a new device id
					edges.set(0);
				})
				.thenIdle(20)
				.thenExecute(() -> {
					List<Automation> missed = automations().of(owner.getUUID()).stream().filter(a -> a.state() == Automation.State.MISSED).toList();
					check(helper, missed.size() == 2 && missed.stream().allMatch(a -> a.last().equals("skipped: target missing")),
							"missing and replaced targets are skipped: " + missed);
					check(helper, edges.get() == 0, "nothing pulsed");
					automations().of(owner.getUUID()).forEach(a -> automations().delete(a.id()));
					cells.forEach(c -> uncell(helper, c));
				})
				.thenSucceed();
	}

	// Own batch: the chunk-unload hook acts on the whole chunk, which other tests of a batch may share.
	@GameTest(maxTicks = 200, environment = "nextech-gametest:chunk_isolated_automation")
	public void anUnloadedTargetIsSkippedAndNotLoaded(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		BlockPos terminal = new BlockPos(2, 1, 2);
		AtomicReference<DeviceId> t = new AtomicReference<>();
		AtomicReference<UUID> id = new AtomicReference<>();
		owned(helper, terminal, NetworkContent.TERMINAL, owner.getUUID());
		helper.startSequence()
				.thenWaitUntil(bound(helper, terminal, t))
				.thenWaitUntil(() -> check(helper, devices().find(t.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE)), "active"))
				.thenExecute(() -> {
					Automation a = automation(owner.getUUID(), t.get(), 0, Automation.Mode.ONCE, 0, 10, automations().now() + 10);
					id.set(a.id());
					automations().put(a);
					devices().chunkUnloaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(terminal)));
				})
				.thenIdle(20)
				.thenExecute(() -> {
					Automation a = automations().find(id.get()).orElseThrow();
					check(helper, a.state() == Automation.State.MISSED && a.last().equals("skipped: target unloaded"), "skipped, not deferred: " + a);
					check(helper, devices().find(t.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "and not loaded for it");
					automations().delete(id.get());
					devices().chunkLoaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(terminal)));
				})
				.thenWaitUntil(() -> check(helper, devices().find(t.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE)), "back"))
				.thenSucceed();
	}

	@GameTest(maxTicks = 100, environment = "nextech-gametest:isolated_automation")
	public void aTerminalFoundLitGoesOff(GameTestHelper helper) {
		BlockPos terminal = new BlockPos(2, 1, 2);
		// as after a restart from data with the output on and no end scheduled
		helper.setBlock(terminal, NetworkContent.TERMINAL.defaultBlockState().setValue(TerminalBlock.LIT, true));
		helper.startSequence()
				.thenWaitUntil(bound(helper, terminal, new AtomicReference<>()))
				.thenWaitUntil(() -> check(helper, !helper.getBlockState(terminal).getValue(TerminalBlock.LIT), "the output goes off by itself"))
				.thenSucceed();
	}
}
