package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.automation.Automation;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.automation.Condition;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.PowerSwitchBlock;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.laptop.RedstoneAutomationApp;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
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
 * A second ("and if") condition: an automation's action runs only if every configured condition is
 * available and holds; an unavailable one is never true and is reported before one that is not met;
 * read when the action is about to run (also when a delay ends); one condition reads exactly as before.
 * Sources are power switches and a breaker of this test's own; "unavailable" is another player's switch.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class AndConditionGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static Automations automations() {
		return Automations.get().orElseThrow();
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

	private static long pendingOf(UUID a) {
		return automations().pending().stream().filter(p -> p.automation().equals(a)).count();
	}

	/** A one-shot that closes {@code target} soon, with these conditions (null: none in that slot). */
	private static Automation once(UUID owner, DeviceId target, long delay, Condition first, Condition second) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, Automation.Mode.ONCE, 0, 10, true, Automation.State.SCHEDULED, now() + 2, 0, -1,
				"", Optional.empty(), Optional.of(new Automation.Action(Automation.ActionKind.SWITCH, true)), delay, Optional.ofNullable(first),
				Optional.ofNullable(second));
	}

	private static Runnable finished(GameTestHelper helper, AtomicReference<UUID> id) {
		return () -> check(helper, find(id.get()).map(a -> a.state() != Automation.State.SCHEDULED && !a.last().startsWith("action waits")).orElse(false),
				"finished: " + last(id));
	}

	private static boolean closed(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(PowerSwitchBlock.CLOSED);
	}

	private static void set(GameTestHelper helper, BlockPos pos, boolean value) {
		PowerSwitchBlock.setClosed(helper.getLevel(), helper.absolutePos(pos), value);
	}

	private static Condition closedIs(AtomicReference<DeviceId> sw) {
		return new Condition(Condition.Kind.SWITCH_CLOSED, sw.get(), 0);
	}

	private static void cleanup(UUID owner) {
		automations().of(owner).forEach(a -> automations().delete(a.id()));
	}

	/**
	 * One run: the output switch opened, a one-shot with these conditions, then its exact result; the
	 * output closed only if it ran, and a skipped one-shot is missed.
	 */
	private static GameTestSequence expect(GameTestHelper helper, GameTestSequence seq, UUID me, AtomicReference<DeviceId> target, BlockPos out,
			Supplier<Condition> first, Supplier<Condition> second, String expected, String what) {
		AtomicReference<UUID> a = new AtomicReference<>();
		return seq.thenExecute(() -> {
					set(helper, out, false);
					Automation x = once(me, target.get(), 0, first.get(), second.get());
					a.set(x.id());
					automations().put(x);
				})
				.thenWaitUntil(finished(helper, a))
				.thenExecute(() -> {
					Automation x = find(a.get()).orElseThrow();
					boolean ran = expected.equals("switch turned on");
					check(helper, x.last().equals(expected), what + ": expected \"" + expected + "\", got \"" + x.last() + "\"");
					check(helper, closed(helper, out) == ran, what + ": the action " + (ran ? "ran" : "did not run"));
					check(helper, x.state() == (ran ? Automation.State.DONE : Automation.State.MISSED), what + ": " + x.state());
				});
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

	// ------------------------------------------------------------------ AND

	@GameTest(maxTicks = 600, environment = "nextech-gametest:isolated_and_conditions")
	public void bothConditionsMustBeAvailableAndHold(GameTestHelper helper) {
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = UUID.randomUUID();
		BlockPos out = new BlockPos(1, 1, 1);
		BlockPos onPos = new BlockPos(3, 1, 1);
		BlockPos offPos = new BlockPos(5, 1, 1);
		BlockPos theirsPos = new BlockPos(1, 1, 4);
		BlockPos brkPos = new BlockPos(3, 1, 4);
		AtomicReference<DeviceId> o = new AtomicReference<>();
		AtomicReference<DeviceId> on = new AtomicReference<>();
		AtomicReference<DeviceId> off = new AtomicReference<>();
		AtomicReference<DeviceId> theirs = new AtomicReference<>();
		AtomicReference<DeviceId> brk = new AtomicReference<>();
		owned(helper, out, EnergyContent.POWER_SWITCH, me);
		owned(helper, onPos, EnergyContent.POWER_SWITCH, me);
		owned(helper, offPos, EnergyContent.POWER_SWITCH, me);
		owned(helper, theirsPos, EnergyContent.POWER_SWITCH, stranger.getUUID());
		owned(helper, brkPos, EnergyContent.CIRCUIT_BREAKER, me);
		Supplier<Condition> none = () -> null;
		Supplier<Condition> yes = () -> closedIs(on);
		Supplier<Condition> no = () -> closedIs(off);
		Supplier<Condition> unavailable = () -> closedIs(theirs); // another player's: closed, but not the owner's to read
		Supplier<Condition> breakerClosed = () -> new Condition(Condition.Kind.BREAKER_CLOSED, brk.get(), 0);
		Supplier<Condition> breakerTripped = () -> new Condition(Condition.Kind.BREAKER_TRIPPED, brk.get(), 0);
		GameTestSequence seq = helper.startSequence()
				.thenWaitUntil(bound(helper, out, o))
				.thenWaitUntil(bound(helper, onPos, on))
				.thenWaitUntil(bound(helper, offPos, off))
				.thenWaitUntil(bound(helper, theirsPos, theirs))
				.thenWaitUntil(bound(helper, brkPos, brk))
				.thenWaitUntil(() -> check(helper, energy().node(brk.get()).isPresent(), "breaker in the grid"))
				.thenExecute(() -> {
					set(helper, onPos, true);
					set(helper, offPos, false);
					set(helper, theirsPos, true);
				});
		// 1. none; 2. "if" only; 3. "and if" only: exactly the one-condition results
		seq = expect(helper, seq, me, o, out, none, none, "switch turned on", "no condition");
		seq = expect(helper, seq, me, o, out, yes, none, "switch turned on", "if only, true");
		seq = expect(helper, seq, me, o, out, no, none, "skipped: condition not met (switch open)", "if only, false");
		seq = expect(helper, seq, me, o, out, none, breakerClosed, "switch turned on", "and if only, true");
		seq = expect(helper, seq, me, o, out, none, breakerTripped, "skipped: condition not met (breaker closed)", "and if only, false");
		seq = expect(helper, seq, me, o, out, none, unavailable, "skipped: condition unavailable (source not its owner's)", "and if only, unavailable");
		// 4.–6. both: true only if both hold; the result names the slot that failed
		seq = expect(helper, seq, me, o, out, yes, breakerClosed, "switch turned on", "both true");
		seq = expect(helper, seq, me, o, out, yes, no, "skipped: condition not met (and if: switch open)", "first true, second false");
		seq = expect(helper, seq, me, o, out, no, yes, "skipped: condition not met (if: switch open)", "first false, second true");
		seq = expect(helper, seq, me, o, out, no, breakerTripped, "skipped: condition not met (if: switch open)", "both false: the first");
		// 7.–8. unavailable never counts as true, and is reported before a condition that is merely not met
		seq = expect(helper, seq, me, o, out, unavailable, yes, "skipped: condition unavailable (if: source not its owner's)", "first unavailable");
		seq = expect(helper, seq, me, o, out, yes, unavailable, "skipped: condition unavailable (and if: source not its owner's)", "second unavailable");
		seq = expect(helper, seq, me, o, out, no, unavailable, "skipped: condition unavailable (and if: source not its owner's)",
				"first false, second unavailable");
		seq.thenExecute(() -> {
					// read only: the sources are as they were
					check(helper, closed(helper, onPos) && !closed(helper, offPos) && closed(helper, theirsPos), "the sources unchanged");
					check(helper, !energy().breakerState(brk.get(), dev.nextech.mod.content.energy.CircuitBreakerBlockEntity.STATE).tripped(),
							"the breaker unchanged");
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ delays

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_and_conditions")
	public void delayedActionsReadBothConditionsWhenTheyRun(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos out1 = new BlockPos(1, 1, 1);
		BlockPos out2 = new BlockPos(3, 1, 1);
		BlockPos aPos = new BlockPos(5, 1, 1);
		BlockPos bPos = new BlockPos(1, 1, 4);
		BlockPos cPos = new BlockPos(3, 1, 4);
		BlockPos dPos = new BlockPos(5, 1, 4);
		AtomicReference<DeviceId> o1 = new AtomicReference<>();
		AtomicReference<DeviceId> o2 = new AtomicReference<>();
		AtomicReference<DeviceId> sa = new AtomicReference<>();
		AtomicReference<DeviceId> sb = new AtomicReference<>();
		AtomicReference<DeviceId> sc = new AtomicReference<>();
		AtomicReference<DeviceId> sd = new AtomicReference<>();
		AtomicReference<UUID> becomesTrue = new AtomicReference<>();
		AtomicReference<UUID> becomesFalse = new AtomicReference<>();
		for (BlockPos p : new BlockPos[] {out1, out2, aPos, bPos, cPos, dPos}) {
			owned(helper, p, EnergyContent.POWER_SWITCH, me);
		}
		helper.startSequence()
				.thenWaitUntil(bound(helper, out1, o1))
				.thenWaitUntil(bound(helper, out2, o2))
				.thenWaitUntil(bound(helper, aPos, sa))
				.thenWaitUntil(bound(helper, bPos, sb))
				.thenWaitUntil(bound(helper, cPos, sc))
				.thenWaitUntil(bound(helper, dPos, sd))
				.thenExecute(() -> {
					set(helper, out1, false);
					set(helper, out2, false);
					// x: both false when it fires, both true when its delay ends; y: both true when it fires, the second false at the end
					set(helper, aPos, false);
					set(helper, bPos, false);
					set(helper, cPos, true);
					set(helper, dPos, true);
					Automation x = once(me, o1.get(), 40, closedIs(sa), closedIs(sb));
					Automation y = once(me, o2.get(), 40, closedIs(sc), closedIs(sd));
					becomesTrue.set(x.id());
					becomesFalse.set(y.id());
					automations().put(x);
					automations().put(y);
				})
				.thenWaitUntil(() -> check(helper, find(becomesTrue.get()).map(Automation::runs).orElse(0) == 1
						&& find(becomesFalse.get()).map(Automation::runs).orElse(0) == 1, "fired"))
				.thenExecute(() -> {
					check(helper, last(becomesTrue).startsWith("action waits") && last(becomesFalse).startsWith("action waits"),
							"both wait, whatever their conditions are now: " + last(becomesTrue) + " / " + last(becomesFalse));
					set(helper, aPos, true);
					set(helper, bPos, true);
					set(helper, dPos, false);
				})
				.thenWaitUntil(finished(helper, becomesTrue))
				.thenWaitUntil(finished(helper, becomesFalse))
				.thenExecute(() -> {
					check(helper, last(becomesTrue).startsWith("switch turned on (delayed") && closed(helper, out1), "both true at the end: " + last(becomesTrue));
					check(helper, last(becomesFalse).startsWith("skipped: condition not met (and if: switch open) (delayed") && !closed(helper, out2)
							&& find(becomesFalse.get()).orElseThrow().state() == Automation.State.MISSED, "the second false at the end: " + last(becomesFalse));
					cleanup(me);
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_and_conditions")
	public void editingOrSwitchingOffStillCancelsWhatWaits(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos out1 = new BlockPos(1, 1, 1);
		BlockPos out2 = new BlockPos(3, 1, 1);
		BlockPos aPos = new BlockPos(5, 1, 1);
		BlockPos bPos = new BlockPos(1, 1, 4);
		AtomicReference<DeviceId> o1 = new AtomicReference<>();
		AtomicReference<DeviceId> o2 = new AtomicReference<>();
		AtomicReference<DeviceId> sa = new AtomicReference<>();
		AtomicReference<DeviceId> sb = new AtomicReference<>();
		AtomicReference<UUID> edited = new AtomicReference<>();
		AtomicReference<UUID> disabled = new AtomicReference<>();
		for (BlockPos p : new BlockPos[] {out1, out2, aPos, bPos}) {
			owned(helper, p, EnergyContent.POWER_SWITCH, me);
		}
		helper.startSequence()
				.thenWaitUntil(bound(helper, out1, o1))
				.thenWaitUntil(bound(helper, out2, o2))
				.thenWaitUntil(bound(helper, aPos, sa))
				.thenWaitUntil(bound(helper, bPos, sb))
				.thenExecute(() -> {
					set(helper, out1, false);
					set(helper, out2, false);
					set(helper, aPos, true);
					set(helper, bPos, true);
					// both conditions hold throughout: only the cancellation keeps the actions from running
					Automation e = once(me, o1.get(), 60, closedIs(sa), closedIs(sb));
					Automation d = once(me, o2.get(), 60, closedIs(sa), closedIs(sb));
					edited.set(e.id());
					disabled.set(d.id());
					automations().put(e);
					automations().put(d);
				})
				.thenWaitUntil(() -> check(helper, pendingOf(edited.get()) == 1 && pendingOf(disabled.get()) == 1, "both waiting"))
				.thenExecute(() -> {
					long cancelled = automations().cancelledPending();
					// edited: only its second condition removed; what waited belonged to the old settings
					Automation e = find(edited.get()).orElseThrow();
					automations().put(e.withAndCondition(Optional.empty()));
					automations().setEnabled(disabled.get(), false);
					check(helper, pendingOf(edited.get()) == 0 && pendingOf(disabled.get()) == 0, "edit and off remove what waited");
					check(helper, automations().cancelledPending() == cancelled + 2, "counted as cancelled");
					check(helper, find(edited.get()).orElseThrow().andCondition().isEmpty() && find(edited.get()).orElseThrow().condition().isPresent(),
							"the edit kept the first condition");
				})
				.thenIdle(80)
				.thenExecute(() -> {
					check(helper, !closed(helper, out1) && !closed(helper, out2), "the cancelled actions never ran");
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ the editor

	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_and_conditions")
	public void theEditorSetsBothSlotsAndChecksThemOnSave(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos out = new BlockPos(1, 1, 1);
		BlockPos swPos = new BlockPos(3, 1, 1);
		BlockPos theirsPos = new BlockPos(5, 1, 1);
		BlockPos brkPos = new BlockPos(1, 1, 4);
		BlockPos lap = new BlockPos(5, 1, 4);
		AtomicReference<DeviceId> o = new AtomicReference<>();
		AtomicReference<DeviceId> sw = new AtomicReference<>();
		AtomicReference<DeviceId> theirs = new AtomicReference<>();
		AtomicReference<DeviceId> brk = new AtomicReference<>();
		owned(helper, out, EnergyContent.POWER_SWITCH, me);
		owned(helper, swPos, EnergyContent.POWER_SWITCH, me);
		owned(helper, theirsPos, EnergyContent.CIRCUIT_BREAKER, stranger.getUUID());
		owned(helper, brkPos, EnergyContent.CIRCUIT_BREAKER, me);
		owned(helper, lap, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, out, o))
				.thenWaitUntil(bound(helper, swPos, sw))
				.thenWaitUntil(bound(helper, theirsPos, theirs))
				.thenWaitUntil(bound(helper, brkPos, brk))
				.thenWaitUntil(bound(helper, lap, new AtomicReference<>()))
				.thenExecute(() -> {
					LaptopApp app = LaptopApps.find(RedstoneAutomationApp.ID).orElseThrow();
					LaptopBlockEntity laptop = helper.getBlockEntity(lap, LaptopBlockEntity.class);
					AppSession session = new AppSession(owner, laptop, RedstoneAutomationApp.ID);
					app.act(session, "new", Map.of());
					app.act(session, "action:SWITCH", Map.of());
					app.act(session, "target:" + o.get().uuid(), Map.of());
					app.act(session, "cond:open", Map.of());
					String view = text(app.view(session));
					check(helper, view.contains("Editing If (both must hold) [If-] [And if] [Done]"), "two slots, \"If\" open:\n" + view);
					app.act(session, "ctype:SWITCH", Map.of());
					app.act(session, "csource:" + sw.get().uuid(), Map.of());
					app.act(session, "cstate:SWITCH_OPEN", Map.of());
					// the second slot: any type, its own device list (only the owner's), checked like the first
					app.act(session, "cslot:2", Map.of());
					app.act(session, "ctype:BREAKER", Map.of());
					String picker = text(app.view(session));
					check(helper, picker.contains("Pick the device to check") && picker.split("\\[Use]").length - 1 == 1, "only the owner's breaker:\n" + picker);
					app.act(session, "csource:" + theirs.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "another player's breaker is refused in the second slot");
					app.act(session, "csource:" + sw.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "a switch is no breaker");
					app.act(session, "csource:" + brk.get().uuid(), Map.of());
					app.act(session, "cstate:BREAKER_CLOSED", Map.of());
					String both = text(app.view(session));
					check(helper, both.contains("Editing And if (both must hold) [If] [And if-]") && both.contains("Device Circuit Breaker")
							&& both.contains("Must be closed"), "the second slot:\n" + both);
					// a time condition in the second slot takes no device
					app.act(session, "ctype:TIME", Map.of());
					app.act(session, "csource:" + brk.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "a device for a time condition is refused");
					app.act(session, "ctype:BREAKER", Map.of());
					app.act(session, "csource:" + brk.get().uuid(), Map.of());
					app.act(session, "cstate:BREAKER_CLOSED", Map.of());
					app.act(session, "cslot:1", Map.of());
					check(helper, text(app.view(session)).contains("Must be open"), "the first slot as it was");
					app.act(session, "cond:done", Map.of());
					String page = text(app.view(session));
					check(helper, page.contains("If Power Switch") && page.contains("and if Circuit Breaker"), "the edit page shows both:\n" + page);
					app.act(session, "save", Map.of("time", "100"));
					check(helper, session.feedbackOk(), "saved: " + session.feedback());
					Automation a = automations().of(me).getFirst();
					check(helper, a.condition().equals(Optional.of(new Condition(Condition.Kind.SWITCH_OPEN, sw.get(), 0)))
							&& a.andCondition().equals(Optional.of(new Condition(Condition.Kind.BREAKER_CLOSED, brk.get(), 0))), "stored: " + a.conditions());
					String list = text(app.view(new AppSession(owner, laptop, RedstoneAutomationApp.ID)));
					check(helper, list.contains("   if Power Switch") && list.contains("   and if Circuit Breaker"), "listed:\n" + list);
					// editing: both slots come back; the first cleared leaves the second alone
					app.act(session, "edit:" + a.id(), Map.of());
					app.act(session, "cond:open", Map.of());
					app.act(session, "ctype:NONE", Map.of());
					app.act(session, "cond:done", Map.of());
					app.act(session, "save", Map.of("time", "100"));
					Automation second = automations().find(a.id()).orElseThrow();
					check(helper, second.condition().isEmpty() && second.andCondition().equals(a.andCondition()), "the second only: " + second.conditions());
					String list2 = text(app.view(new AppSession(owner, laptop, RedstoneAutomationApp.ID)));
					check(helper, list2.contains("   if Circuit Breaker") && !list2.contains("and if"), "one condition listed as \"if\":\n" + list2);
					// checked again on save: a second-slot breaker replaced after it was picked is refused, nothing changes
					app.act(session, "edit:" + a.id(), Map.of());
					app.act(session, "cond:open", Map.of());
					app.act(session, "ctype:SWITCH", Map.of());
					app.act(session, "csource:" + sw.get().uuid(), Map.of());
					app.act(session, "cond:done", Map.of());
					helper.setBlock(brkPos, Blocks.AIR);
					app.act(session, "save", Map.of("time", "100"));
					check(helper, !session.feedbackOk() && session.feedback().contains("\"and if\" condition"), "refused on save: " + session.feedback());
					check(helper, automations().find(a.id()).orElseThrow().equals(second), "unchanged");
					// a stranger cannot use the owner's switch in either slot
					AppSession their = new AppSession(stranger, laptop, RedstoneAutomationApp.ID);
					app.act(their, "new", Map.of());
					app.act(their, "cond:open", Map.of());
					app.act(their, "cslot:2", Map.of());
					app.act(their, "ctype:SWITCH", Map.of());
					app.act(their, "csource:" + sw.get().uuid(), Map.of());
					check(helper, !their.feedbackOk(), "a stranger cannot read the owner's switch in the second slot");
					cleanup(me);
				})
				.thenSucceed();
	}
}
