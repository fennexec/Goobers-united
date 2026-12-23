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
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.TerminalBlock;
import dev.nextech.mod.content.network.TerminalBlockEntity;
import dev.nextech.mod.content.network.TerminalState;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.energy.EnergyStorageState;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Event automations: a terminal receiving a signal on a channel, and a battery crossing a charge
 * threshold; edge-triggered, deduplicated, loop-free (automation signals start nothing), bounded.
 */
public final class EventAutomationGameTests {
	private static final UUID OWNER = new UUID(0x5eed, 0xa070);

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

	/** An owned, powered terminal on a channel (its generator below it). */
	private static void terminal(GameTestHelper helper, BlockPos pos) {
		TestPower.generator(helper, pos.below());
		owned(helper, pos, NetworkContent.TERMINAL);
	}

	private static void owned(GameTestHelper helper, BlockPos pos, Block block) {
		helper.setBlock(pos, block);
		helper.getBlockEntity(pos, DeviceHostBlockEntity.class).setPendingOwner(OWNER);
	}

	private static void channel(GameTestHelper helper, BlockPos pos, int channel) {
		helper.getBlockEntity(pos, TerminalBlockEntity.class).setSettings(new TerminalState(channel, Optional.empty()));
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

	private static Automation onSignal(DeviceId source, int in, DeviceId target, int out) {
		return new Automation(UUID.randomUUID(), OWNER, "test", target, out, Automation.Mode.ON_SIGNAL, 0, 10, true, Automation.State.SCHEDULED, -1,
				0, -1, "", Optional.of(new Automation.Trigger(source, in, 50, Automation.Direction.FALLING)), Optional.empty());
	}

	private static Automation onBattery(DeviceId battery, int percent, Automation.Direction direction, DeviceId target, int out) {
		return new Automation(UUID.randomUUID(), OWNER, "test", target, out, Automation.Mode.ON_BATTERY, 0, 10, true, Automation.State.SCHEDULED, -1,
				0, -1, "", Optional.of(new Automation.Trigger(battery, 0, percent, direction)), Optional.empty());
	}

	private static int runs(UUID id) {
		return automations().find(id).map(Automation::runs).orElse(-1);
	}

	private static boolean lit(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(TerminalBlock.LIT);
	}

	private static void edgeCounter(GameTestHelper helper, BlockPos pos, AtomicInteger edges) {
		boolean[] was = new boolean[1];
		helper.onEachTick(() -> {
			boolean now = lit(helper, pos);
			if (now && !was[0]) {
				edges.incrementAndGet();
			}
			was[0] = now;
		});
	}

	// ------------------------------------------------------------------ terminal signals

	@GameTest(maxTicks = 900, environment = "nextech-gametest:isolated_events")
	public void aReceivedSignalTriggersOnceAndAutomationSignalsTriggerNothing(GameTestHelper helper) {
		BlockPos input = new BlockPos(1, 1, 1); // a redstone pulse goes in here: it SENDS on channel 3
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos source = new BlockPos(5, 1, 1); // receives on channel 3
		BlockPos output = new BlockPos(3, 1, 3); // channel 5: the automation's output
		BlockPos redstone = new BlockPos(0, 1, 1);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1), new BlockPos(3, 1, 2));
		AtomicReference<DeviceId> in = new AtomicReference<>();
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<DeviceId> o = new AtomicReference<>();
		AtomicReference<UUID> main = new AtomicReference<>();
		AtomicReference<UUID> second = new AtomicReference<>();
		AtomicReference<UUID> otherChannel = new AtomicReference<>();
		AtomicReference<UUID> onSender = new AtomicReference<>();
		AtomicReference<UUID> onOutput = new AtomicReference<>();
		AtomicReference<UUID> echo = new AtomicReference<>();
		AtomicInteger outputEdges = new AtomicInteger();
		terminal(helper, input);
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.below());
		terminal(helper, source);
		terminal(helper, output);
		edgeCounter(helper, output, outputEdges);
		helper.startSequence()
				.thenWaitUntil(bound(helper, input, in))
				.thenWaitUntil(bound(helper, source, s))
				.thenWaitUntil(bound(helper, output, o))
				.thenExecute(() -> {
					channel(helper, input, 3);
					channel(helper, source, 3);
					channel(helper, output, 5);
					cells.forEach(c -> cell(helper, c));
				})
				.thenWaitUntil(() -> check(helper, engine().route(in.get(), s.get()).reachable() && engine().route(s.get(), o.get()).reachable(), "network"))
				.thenExecute(() -> {
					Automation a = onSignal(s.get(), 3, s.get(), 5); // source and target the same terminal
					main.set(a.id());
					automations().put(a);
					Automation b = onSignal(s.get(), 3, s.get(), 5); // a second automation on the same event
					second.set(b.id());
					automations().put(b);
					Automation c = onSignal(s.get(), 7, s.get(), 5); // another channel
					otherChannel.set(c.id());
					automations().put(c);
					Automation d = onSignal(in.get(), 3, s.get(), 5); // the SENDER as source: sending is not receiving
					onSender.set(d.id());
					automations().put(d);
					Automation e = onSignal(o.get(), 5, o.get(), 5); // the output terminal: automation signals start nothing
					onOutput.set(e.id());
					automations().put(e);
					Automation f = onSignal(s.get(), 3, s.get(), 3); // echoes on its own channel: would loop without the marker
					echo.set(f.id());
					automations().put(f);
					outputEdges.set(0);
					helper.setBlock(redstone, Blocks.REDSTONE_BLOCK);
				})
				.thenWaitUntil(() -> check(helper, runs(main.get()) == 1 && runs(second.get()) == 1, "one received signal runs both automations"))
				.thenWaitUntil(() -> check(helper, outputEdges.get() == 1, "the output terminal on channel 5 pulses"))
				.thenIdle(40)
				.thenExecute(() -> {
					check(helper, automations().find(main.get()).orElseThrow().last().equals("sent to 1 terminal"), "sent to the output");
					check(helper, runs(main.get()) == 1 && runs(second.get()) == 1, "once each, not again");
					check(helper, runs(otherChannel.get()) == 0, "a signal on another channel does not trigger");
					check(helper, runs(onSender.get()) == 0, "sending a signal is not receiving one");
					check(helper, runs(onOutput.get()) == 0, "a signal from an automation triggers no automation");
					check(helper, runs(echo.get()) == 1, "an automation echoing on its own channel ran once, no loop: " + runs(echo.get()));
					// duplicate reports of one message are one event
					int before = automations().queuedEvents();
					automations().signalReceived(s.get(), 3, 987_654_321L);
					automations().signalReceived(s.get(), 3, 987_654_321L);
					check(helper, automations().queuedEvents() - before == 3, "one message, one event per automation (3 listen on channel 3): "
							+ (automations().queuedEvents() - before));
					helper.setBlock(redstone, Blocks.AIR);
				})
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, runs(main.get()) == 2, "the deduplicated event ran it once more: " + runs(main.get()));
					// bounded: 300 distinct events at once, at most 256 kept; at most one run per 20 ticks
					long dropped = automations().droppedEvents();
					for (int i = 0; i < 300; i++) {
						automations().signalReceived(s.get(), 3, 1_000_000L + i);
					}
					check(helper, automations().queuedEvents() <= Automations.MAX_EVENTS && automations().droppedEvents() > dropped,
							"the queue is capped: " + automations().queuedEvents() + " queued, " + (automations().droppedEvents() - dropped) + " dropped");
				})
				.thenIdle(10)
				.thenExecute(() -> {
					check(helper, automations().queuedEvents() == 0, "drained within a few ticks (64 events a tick): " + automations().queuedEvents()
							+ " left, cooling " + automations().coolingEvents() + ", dropped " + automations().droppedEvents());
					check(helper, runs(main.get()) <= 3, "one run per 20 ticks at most, however many events: " + runs(main.get()));
					// disabled: nothing
					automations().setEnabled(main.get(), false);
					automations().setEnabled(second.get(), false);
					automations().setEnabled(echo.get(), false);
				})
				.thenIdle(25)
				.thenExecute(() -> {
					outputEdges.set(0);
					helper.setBlock(redstone, Blocks.REDSTONE_BLOCK);
				})
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, outputEdges.get() == 0, "disabled automations do not run");
					helper.setBlock(redstone, Blocks.AIR);
					automations().setEnabled(main.get(), true);
					// a replacement terminal (new id) does not inherit the automation
					helper.setBlock(source, Blocks.AIR);
					owned(helper, source, NetworkContent.TERMINAL);
				})
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(source, DeviceHostBlockEntity.class).deviceId()
						.filter(id -> !id.equals(s.get())).isPresent(), "the replacement has a new id"))
				.thenExecute(() -> {
					channel(helper, source, 3);
					outputEdges.set(0);
				})
				.thenIdle(30)
				.thenExecute(() -> helper.setBlock(redstone, Blocks.REDSTONE_BLOCK))
				.thenIdle(40)
				.thenExecute(() -> {
					int r = runs(main.get());
					check(helper, r <= 3 && outputEdges.get() == 0, "the replacement's receptions do not run it: " + r + ", " + outputEdges.get());
					automations().all().stream().filter(a -> a.owner().equals(OWNER)).forEach(a -> automations().delete(a.id()));
					cells.forEach(c -> uncell(helper, c));
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ battery thresholds

	// Own batch: its crossings are queued in the SYNC phase, after the tick's automation step, so they would be
	// in the shared queue when the signal test checks that its flood of events has drained.
	@GameTest(maxTicks = 700, environment = "nextech-gametest:isolated_battery_events")
	public void batteryThresholdsFireOnCrossingsOnly(GameTestHelper helper) {
		BlockPos battery = new BlockPos(1, 1, 4);
		BlockPos sender = new BlockPos(1, 1, 1);
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos receiver = new BlockPos(5, 1, 1);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1));
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> t = new AtomicReference<>();
		AtomicReference<DeviceId> r = new AtomicReference<>();
		AtomicReference<UUID> falling = new AtomicReference<>();
		AtomicReference<UUID> rising = new AtomicReference<>();
		AtomicInteger edges = new AtomicInteger();
		owned(helper, battery, EnergyContent.BATTERY); // alone: nothing charges or drains it but the test
		terminal(helper, sender);
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.below());
		terminal(helper, receiver);
		edgeCounter(helper, receiver, edges);
		Runnable[] set = new Runnable[1];
		helper.startSequence()
				.thenWaitUntil(bound(helper, battery, b))
				.thenWaitUntil(bound(helper, sender, t))
				.thenWaitUntil(bound(helper, receiver, r))
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(battery, BatteryBlockEntity.class).capabilities()
						.get(NexTechCapabilities.ENERGY_STORAGE).isPresent(), "battery storage"))
				.thenExecute(() -> {
					channel(helper, receiver, 4);
					cells.forEach(c -> cell(helper, c));
					charge(helper, battery, 50_000);
				})
				.thenWaitUntil(() -> check(helper, engine().route(t.get(), r.get()).reachable(), "network"))
				.thenExecute(() -> {
					Automation a = onBattery(b.get(), 25, Automation.Direction.FALLING, t.get(), 4);
					falling.set(a.id());
					automations().put(a);
					Automation c = onBattery(b.get(), 75, Automation.Direction.RISING, t.get(), 4);
					rising.set(c.id());
					automations().put(c);
				})
				.thenIdle(3)
				.thenExecute(() -> {
					check(helper, automations().armed(falling.get()).equals(Optional.of(true)), "at 50%, falling-25 is armed");
					check(helper, automations().armed(rising.get()).equals(Optional.of(true)), "at 50%, rising-75 is armed");
					charge(helper, battery, 25_001); // 25.001%: not yet at 25%
				})
				.thenIdle(3)
				.thenExecute(() -> {
					check(helper, runs(falling.get()) == 0, "above 25% does not fire (exact: 25,001 of 100,000)");
					edges.set(0);
					charge(helper, battery, 25_000); // exactly 25%: the crossing
				})
				.thenWaitUntil(() -> check(helper, runs(falling.get()) == 1, "falling to 25% fires"))
				.thenWaitUntil(() -> check(helper, edges.get() == 1, "and pulses the receiver on channel 4"))
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, runs(falling.get()) == 1 && automations().armed(falling.get()).equals(Optional.of(false)),
							"staying below does not fire again");
					charge(helper, battery, 26_000); // within the 2-point hysteresis: not re-armed
				})
				.thenIdle(3)
				.thenExecute(() -> {
					check(helper, automations().armed(falling.get()).equals(Optional.of(false)), "26% does not re-arm (hysteresis to 27%)");
					charge(helper, battery, 20_000);
				})
				.thenIdle(3)
				.thenExecute(() -> {
					check(helper, runs(falling.get()) == 1, "noise around the threshold does not fire");
					check(helper, runs(rising.get()) == 0, "falling does not fire a rising trigger");
					charge(helper, battery, 40_000);
				})
				.thenIdle(3)
				.thenExecute(() -> {
					check(helper, automations().armed(falling.get()).equals(Optional.of(true)), "40% re-arms");
					charge(helper, battery, 10_000);
				})
				.thenWaitUntil(() -> check(helper, runs(falling.get()) == 2, "the next downward crossing fires again"))
				.thenExecute(() -> charge(helper, battery, 80_000)) // up past 75%
				.thenWaitUntil(() -> check(helper, runs(rising.get()) == 1, "rising to 75% fires"))
				.thenExecute(() -> {
					// switched on while already beyond its threshold: no surprise
					automations().setEnabled(rising.get(), false);
					automations().setEnabled(rising.get(), true);
				})
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, runs(rising.get()) == 1 && automations().armed(rising.get()).equals(Optional.of(false)),
							"switched on at 80%, a rising-75 trigger waits to re-arm");
					charge(helper, battery, 70_000);
				})
				.thenIdle(3)
				.thenExecute(() -> charge(helper, battery, 76_000))
				.thenWaitUntil(() -> check(helper, runs(rising.get()) == 2, "after dropping below 73% and rising again, it fires"))
				.thenExecute(() -> {
					automations().all().stream().filter(a -> a.owner().equals(OWNER)).forEach(a -> automations().delete(a.id()));
					cells.forEach(c -> uncell(helper, c));
				})
				.thenSucceed();
	}

	private static void charge(GameTestHelper helper, BlockPos battery, long fe) {
		SimpleEnergyStorage storage = (SimpleEnergyStorage) helper.getBlockEntity(battery, BatteryBlockEntity.class).capabilities()
				.get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow();
		storage.restore(fe, 0);
	}

	@GameTest(maxTicks = 300, environment = "nextech-gametest:chunk_isolated_battery_trigger")
	public void aBatteryReloadedPastItsThresholdIsNotACrossing(GameTestHelper helper) {
		BlockPos battery = new BlockPos(2, 1, 2);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<UUID> id = new AtomicReference<>();
		owned(helper, battery, EnergyContent.BATTERY);
		helper.startSequence()
				.thenWaitUntil(bound(helper, battery, b))
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(battery, BatteryBlockEntity.class).capabilities()
						.get(NexTechCapabilities.ENERGY_STORAGE).isPresent(), "storage"))
				.thenExecute(() -> {
					charge(helper, battery, 50_000);
					Automation a = onBattery(b.get(), 25, Automation.Direction.FALLING, b.get(), 0); // target irrelevant: it must not run
					id.set(a.id());
					automations().put(a);
				})
				.thenIdle(3)
				.thenExecute(() -> {
					check(helper, automations().armed(id.get()).equals(Optional.of(true)), "armed at 50%");
					devices().chunkUnloaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(battery)));
				})
				.thenExecuteAfter(2, () -> {
					check(helper, devices().find(b.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "unloaded");
					// what it reloads with: 10% (as if it had changed while away): a naive comparison would call this a crossing
					devices().states().put(b.get(), BatteryBlockEntity.STATE, new EnergyStorageState(10_000, 0));
					devices().chunkLoaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(battery)));
				})
				.thenWaitUntil(() -> check(helper, devices().find(b.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE)), "reloaded"))
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, helper.getBlockEntity(battery, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE)
							.orElseThrow().stored() == 10_000, "reloaded at 10%");
					check(helper, runs(id.get()) == 0 && automations().armed(id.get()).equals(Optional.of(false)),
							"no false crossing: a fresh baseline after the gap");
					automations().delete(id.get());
				})
				.thenSucceed();
	}
}
