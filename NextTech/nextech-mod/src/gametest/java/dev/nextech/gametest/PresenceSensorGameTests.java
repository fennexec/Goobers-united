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
import dev.nextech.mod.content.energy.PresenceSensorBlock;
import dev.nextech.mod.content.energy.PresenceSensorBlockEntity;
import dev.nextech.mod.content.energy.PresenceSensorState;
import dev.nextech.mod.content.energy.RedstoneControl;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.LaptopState;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.TerminalBlockEntity;
import dev.nextech.mod.content.network.TerminalState;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import dev.nextech.mod.energy.EnergyWorld;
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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The presence sensor: players within its radius (its own dimension, never mobs), a redstone output
 * written only on a change, power needed, baselines that never fire, and the Presence trigger with
 * every action.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class PresenceSensorGameTests {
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
			out.set(id.get());
		};
	}

	private static void owned(GameTestHelper helper, BlockPos pos, Block block, UUID owner) {
		helper.setBlock(pos, block);
		helper.getBlockEntity(pos, DeviceHostBlockEntity.class).setPendingOwner(owner);
	}

	private static PresenceSensorBlockEntity sensor(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockEntity(pos, PresenceSensorBlockEntity.class);
	}

	private static boolean present(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(PresenceSensorBlock.PRESENT);
	}

	private static boolean active(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(PresenceSensorBlock.ACTIVE);
	}

	private static void radius(AtomicReference<DeviceId> id, int r) {
		devices().states().put(id.get(), PresenceSensorState.SPEC, new PresenceSensorState(r));
	}

	/** Puts a player this far east of a block's centre (same height). */
	private static void place(GameTestHelper helper, ServerPlayer player, BlockPos relative, double east) {
		Vec3 c = Vec3.atCenterOf(helper.absolutePos(relative));
		player.setPos(c.x + east, c.y, c.z);
	}

	/** Moves a player far away (no sensor sees it). */
	private static void away(ServerPlayer player) {
		player.setPos(player.getX() + 500, player.getY(), player.getZ());
	}

	private static Automation watcher(UUID owner, DeviceId sensor, Automation.Change change, DeviceId target, Automation.Action act) {
		return new Automation(UUID.randomUUID(), owner, "test", target, 0, Automation.Mode.ON_PRESENCE, 0, 10, true, Automation.State.SCHEDULED, -1, 0,
				-1, "", Optional.of(Automation.Trigger.transition(sensor, change)), Optional.of(act));
	}

	private static int runs(AtomicReference<UUID> id) {
		return automations().find(id.get()).orElseThrow().runs();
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

	// ------------------------------------------------------------------ detection, output, events

	@GameTest(maxTicks = 700, environment = "nextech-gametest:isolated_presence_detection")
	public void playersInsideTheRadiusAreDetectedAndOnlyChangesActOnTheOutput(GameTestHelper helper) {
		ServerPlayer a = helper.makeMockServerPlayerInLevel();
		ServerPlayer b = helper.makeMockServerPlayerInLevel();
		UUID me = a.getUUID();
		BlockPos s = new BlockPos(2, 1, 2);
		BlockPos lamp = new BlockPos(3, 1, 2); // a vanilla redstone lamp shows the output
		BlockPos sw = new BlockPos(2, 1, 5);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicReference<DeviceId> swId = new AtomicReference<>();
		AtomicReference<UUID> any = new AtomicReference<>();
		AtomicReference<UUID> enter = new AtomicReference<>();
		AtomicReference<UUID> leave = new AtomicReference<>();
		AtomicInteger changes = new AtomicInteger();
		AtomicLong cooling = new AtomicLong();
		away(a);
		away(b);
		TestPower.generator(helper, s.north());
		owned(helper, s, EnergyContent.PRESENCE_SENSOR, me);
		helper.setBlock(lamp, Blocks.REDSTONE_LAMP);
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, s, id))
				.thenWaitUntil(bound(helper, sw, swId))
				.thenExecute(() -> radius(id, 3))
				.thenWaitUntil(() -> check(helper, active(helper, s) && !present(helper, s), "powered, watching, nobody there"))
				.thenExecute(() -> {
					Automation x = watcher(me, id.get(), Automation.Change.ANY, swId.get(), Automation.Action.redstone(RedstoneControl.IGNORE));
					Automation y = watcher(me, id.get(), Automation.Change.CLOSE, swId.get(), Automation.Action.redstone(RedstoneControl.IGNORE));
					Automation z = watcher(me, id.get(), Automation.Change.OPEN, swId.get(), Automation.Action.redstone(RedstoneControl.IGNORE));
					any.set(x.id());
					enter.set(y.id());
					leave.set(z.id());
					List.of(x, y, z).forEach(automations()::put);
					changes.set(sensor(helper, s).outputChanges());
					// mobs and other entities are never seen
					helper.spawnWithNoFreeWill(EntityType.ZOMBIE, s.east(0).above());
					helper.spawn(EntityType.ARMOR_STAND, s.south());
				})
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, !present(helper, s) && sensor(helper, s).count() == 0, "a zombie and an armor stand are not players");
					check(helper, sensor(helper, s).outputChanges() == changes.get(), "no output written while nothing changed");
					place(helper, a, s, 2.0); // inside
				})
				.thenWaitUntil(() -> check(helper, present(helper, s), "a player 2 blocks away is detected"))
				.thenExecute(() -> {
					check(helper, helper.getBlockState(lamp).getValue(BlockStateProperties.LIT), "the redstone lamp lights: output 15");
					check(helper, sensor(helper, s).outputChanges() == changes.get() + 1, "one output change");
				})
				.thenWaitUntil(() -> check(helper, runs(any) == 1 && runs(enter) == 1 && runs(leave) == 0, "enter fired: " + runs(any) + "/" + runs(enter)
						+ "/" + runs(leave)))
				.thenIdle(25)
				.thenExecute(() -> {
					// a second player: still present, no event; the count says 2 (no names)
					place(helper, b, s, -1.5);
				})
				.thenIdle(25)
				.thenExecute(() -> {
					check(helper, sensor(helper, s).count() == 2 && runs(any) == 1, "two players, no new event");
					check(helper, sensor(helper, s).outputChanges() == changes.get() + 1, "still one output change while it stayed present");
					away(a);
				})
				.thenIdle(25)
				.thenExecute(() -> {
					check(helper, present(helper, s) && sensor(helper, s).count() == 1 && runs(any) == 1, "one left, one stays: no event");
					away(b);
				})
				.thenWaitUntil(() -> check(helper, !present(helper, s), "everyone left"))
				.thenWaitUntil(() -> check(helper, runs(any) == 2 && runs(leave) == 1 && runs(enter) == 1, "leave fired"))
				.thenWaitUntil(() -> check(helper, !helper.getBlockState(lamp).getValue(BlockStateProperties.LIT), "the lamp goes off (its own delay)"))
				.thenExecute(() -> {
					check(helper, sensor(helper, s).outputChanges() == changes.get() + 2, "two output changes in all");
					// rate limit: in and out again at once (inside the one-run-per-second gap)
					cooling.set(automations().coolingEvents());
					place(helper, a, s, 1.0);
				})
				.thenWaitUntil(() -> check(helper, present(helper, s), "back"))
				.thenExecute(() -> away(a))
				.thenWaitUntil(() -> check(helper, !present(helper, s), "gone again"))
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, automations().coolingEvents() > cooling.get(), "events inside the gap are dropped and counted, not queued");
					check(helper, runs(any) <= 4, "never more than one run a second: " + runs(any));
					cleanup(me);
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 200, environment = "nextech-gametest:isolated_presence_detection")
	public void theRadiusIsASphereInItsOwnDimension(GameTestHelper helper) {
		ServerPlayer p = helper.makeMockServerPlayerInLevel();
		BlockPos s = new BlockPos(2, 1, 2);
		Vec3 centre = Vec3.atCenterOf(helper.absolutePos(s));
		ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
		helper.startSequence()
				.thenExecute(() -> {
					p.setPos(centre.x + 4.0, centre.y, centre.z);
					check(helper, PresenceSensorBlockEntity.count(helper.getLevel(), centre, 4) >= 1, "exactly on the boundary counts");
					p.setPos(centre.x + 4.01, centre.y, centre.z);
					int outside = PresenceSensorBlockEntity.count(helper.getLevel(), centre, 4);
					p.setPos(centre.x + 3.99, centre.y, centre.z);
					int inside = PresenceSensorBlockEntity.count(helper.getLevel(), centre, 4);
					check(helper, inside == outside + 1, "just outside is not counted, just inside is: " + outside + " / " + inside);
					p.setPos(centre.x + 3, centre.y + 3, centre.z); // 4.24 away: outside a sphere of 4, inside a cube of 4
					check(helper, PresenceSensorBlockEntity.count(helper.getLevel(), centre, 4) == outside, "a sphere, not a box");
					p.setPos(centre.x, centre.y, centre.z);
					check(helper, nether != null && PresenceSensorBlockEntity.count(nether, centre, 4) == 0
							|| nether == null, "the same spot in the Nether sees nobody: another dimension");
					// (spectators are skipped in count(); vanilla's mock player always reports "not a spectator", so not tested here)
					away(p);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ power, baselines

	@GameTest(maxTicks = 500, environment = "nextech-gametest:isolated_presence_power")
	public void powerAndPlacementSetBaselinesAndNeverInventEvents(GameTestHelper helper) {
		ServerPlayer p = helper.makeMockServerPlayerInLevel();
		UUID me = p.getUUID();
		BlockPos s = new BlockPos(2, 1, 2);
		BlockPos gen = s.north();
		BlockPos lamp = new BlockPos(3, 1, 2);
		BlockPos sw = new BlockPos(2, 1, 5);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicReference<DeviceId> swId = new AtomicReference<>();
		AtomicReference<UUID> any = new AtomicReference<>();
		place(helper, p, s, 1.5); // someone is already there when the sensor is placed
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		helper.setBlock(lamp, Blocks.REDSTONE_LAMP);
		helper.startSequence()
				.thenWaitUntil(bound(helper, sw, swId))
				.thenExecute(() -> owned(helper, s, EnergyContent.PRESENCE_SENSOR, me))
				.thenWaitUntil(bound(helper, s, id))
				.thenExecute(() -> {
					Automation x = watcher(me, id.get(), Automation.Change.ANY, swId.get(), Automation.Action.redstone(RedstoneControl.IGNORE));
					any.set(x.id());
					automations().put(x);
				})
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, !active(helper, s) && !present(helper, s) && !helper.getBlockState(lamp).getValue(BlockStateProperties.LIT),
							"no power: not detecting, no output: active " + active(helper, s) + ", present " + present(helper, s) + ", lamp "
									+ helper.getBlockState(lamp).getValue(BlockStateProperties.LIT) + ", powered " + sensor(helper, s).powered());
					check(helper, !sensor(helper, s).powered() && sensor(helper, s).count() == 0, "unpowered");
					TestPower.generator(helper, gen);
				})
				.thenWaitUntil(() -> check(helper, active(helper, s) && present(helper, s), "powered: the player already there is seen"))
				.thenIdle(25)
				.thenExecute(() -> {
					check(helper, runs(any) == 0, "placement and power: a baseline, no enter event");
					helper.setBlock(gen, Blocks.AIR); // power lost while the player stays
				})
				.thenWaitUntil(() -> check(helper, !active(helper, s) && !present(helper, s), "unpowered: the output is cleared"))
				.thenIdle(25)
				.thenExecute(() -> {
					check(helper, runs(any) == 0 && !helper.getBlockState(lamp).getValue(BlockStateProperties.LIT), "no leave event invented, the lamp off");
					TestPower.generator(helper, gen);
				})
				.thenWaitUntil(() -> check(helper, present(helper, s), "power back: present again"))
				.thenIdle(25)
				.thenExecute(() -> {
					check(helper, runs(any) == 0, "power back: a fresh baseline, no enter event");
					away(p);
				})
				.thenWaitUntil(() -> check(helper, runs(any) == 1, "a real departure fires"))
				.thenExecute(() -> cleanup(me))
				.thenSucceed();
	}

	// ------------------------------------------------------------------ every action from a presence trigger; no loop

	@GameTest(maxTicks = 800, environment = "nextech-gametest:isolated_presence_actions")
	public void everyActionRunsFromAPresenceTriggerAndNoneLoops(GameTestHelper helper) {
		ServerPlayer p = helper.makeMockServerPlayerInLevel();
		UUID me = p.getUUID();
		BlockPos sensorPos = new BlockPos(1, 1, 7);
		BlockPos feed = new BlockPos(1, 1, 8); // the switch that feeds the sensor
		BlockPos out = new BlockPos(5, 1, 3);
		BlockPos gen = new BlockPos(1, 1, 4);
		BlockPos bat = new BlockPos(3, 1, 4);
		BlockPos lap = new BlockPos(5, 1, 5);
		BlockPos brk = new BlockPos(3, 1, 7);
		BlockPos input = new BlockPos(1, 1, 1);
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos receiver = new BlockPos(5, 1, 1);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1));
		Map<String, AtomicReference<DeviceId>> id = new HashMap<>();
		for (String k : List.of("s", "feed", "out", "gen", "bat", "lap", "brk", "in", "rx")) {
			id.put(k, new AtomicReference<>());
		}
		List<UUID> all = new ArrayList<>();
		AtomicReference<UUID> leave = new AtomicReference<>();
		away(p);
		owned(helper, sensorPos, EnergyContent.PRESENCE_SENSOR, me);
		owned(helper, feed, EnergyContent.POWER_SWITCH, me);
		TestPower.generator(helper, feed.east());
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
				.thenWaitUntil(bound(helper, sensorPos, id.get("s")))
				.thenWaitUntil(bound(helper, feed, id.get("feed")))
				.thenWaitUntil(bound(helper, out, id.get("out")))
				.thenWaitUntil(bound(helper, gen, id.get("gen")))
				.thenWaitUntil(bound(helper, bat, id.get("bat")))
				.thenWaitUntil(bound(helper, lap, id.get("lap")))
				.thenWaitUntil(bound(helper, brk, id.get("brk")))
				.thenWaitUntil(bound(helper, input, id.get("in")))
				.thenWaitUntil(bound(helper, receiver, id.get("rx")))
				.thenExecute(() -> {
					PowerSwitchBlock.setClosed(helper.getLevel(), helper.absolutePos(feed), true);
					radius(id.get("s"), 2);
					helper.getBlockEntity(lap, LaptopBlockEntity.class).setCharge(LaptopBlockEntity.CAPACITY);
					helper.getBlockEntity(input, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					helper.getBlockEntity(receiver, TerminalBlockEntity.class).setSettings(new TerminalState(3, Optional.empty()));
					cells.forEach(c -> cell(helper, c));
				})
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(lap, LaptopBlockEntity.class).switchOn() && active(helper, sensorPos)
						&& helper.getBlockEntity(gen, GeneratorBlockEntity.class).ready()
						&& helper.getBlockEntity(bat, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).isPresent()
						&& energy().node(id.get("brk").get()).isPresent(), "ready"))
				.thenWaitUntil(() -> check(helper, engine().route(id.get("in").get(), id.get("rx").get()).reachable(), "network"))
				.thenExecute(() -> {
					DeviceId src = id.get("s").get();
					List<Automation> list = List.of(
							watcher(me, src, Automation.Change.CLOSE, id.get("in").get(), Automation.Action.PULSE),
							watcher(me, src, Automation.Change.CLOSE, id.get("out").get(), new Automation.Action(Automation.ActionKind.SWITCH, true)),
							watcher(me, src, Automation.Change.CLOSE, id.get("gen").get(), new Automation.Action(Automation.ActionKind.GENERATOR, false)),
							watcher(me, src, Automation.Change.CLOSE, id.get("bat").get(), Automation.Action.battery(StorageMode.INPUT_ONLY)),
							watcher(me, src, Automation.Change.CLOSE, id.get("gen").get(), Automation.Action.redstone(RedstoneControl.ON_WHEN_POWERED)),
							watcher(me, src, Automation.Change.CLOSE, id.get("lap").get(), Automation.Action.message("Someone is home")),
							watcher(me, src, Automation.Change.CLOSE, id.get("brk").get(), new Automation.Action(Automation.ActionKind.BREAKER, false)),
							// and one that cuts the sensor's own power: it must not make a "leave" event
							watcher(me, src, Automation.Change.CLOSE, id.get("feed").get(), new Automation.Action(Automation.ActionKind.SWITCH, false)));
					Automation l = watcher(me, src, Automation.Change.OPEN, id.get("lap").get(), Automation.Action.message("Everyone left"));
					leave.set(l.id());
					list.forEach(a -> all.add(a.id()));
					list.forEach(automations()::put);
					automations().put(l);
					place(helper, p, sensorPos, 1.0);
				})
				.thenWaitUntil(() -> check(helper, all.stream().allMatch(x -> automations().find(x).orElseThrow().runs() == 1), "every action ran"))
				.thenIdle(5)
				.thenExecute(() -> {
					for (UUID x : all) {
						Automation a = automations().find(x).orElseThrow();
						check(helper, !a.last().startsWith("skipped"), a.act().kind() + ": " + a.last());
					}
					long tick = automations().find(all.getFirst()).orElseThrow().lastRun();
					check(helper, all.stream().allMatch(x -> automations().find(x).orElseThrow().lastRun() == tick), "all in the same tick, id order");
					check(helper, helper.getBlockState(out).getValue(PowerSwitchBlock.CLOSED), "SWITCH");
					check(helper, !helper.getBlockEntity(gen, GeneratorBlockEntity.class).isEnabled()
							&& helper.getBlockState(gen).getValue(RedstoneControl.PROPERTY) == RedstoneControl.ON_WHEN_POWERED, "GENERATOR, REDSTONE");
					check(helper, helper.getBlockEntity(bat, BatteryBlockEntity.class).mode() == StorageMode.INPUT_ONLY, "BATTERY");
					check(helper, helper.getBlockEntity(lap, LaptopBlockEntity.class).state().inbox().stream().map(LaptopState.Mail::text)
							.anyMatch("Someone is home"::equals), "MESSAGE");
					check(helper, energy().breakerState(id.get("brk").get(), CircuitBreakerBlockEntity.STATE).tripped(), "BREAKER");
				})
				.thenWaitUntil(() -> check(helper, !active(helper, sensorPos) && !present(helper, sensorPos), "its feed opened: the sensor is off"))
				.thenIdle(40)
				.thenExecute(() -> {
					check(helper, runs(leave) == 0, "losing power is no departure: no event, no chain");
					check(helper, all.stream().allMatch(x -> automations().find(x).orElseThrow().runs() == 1), "nothing ran twice");
					cleanup(me);
					cells.forEach(c -> uncell(helper, c));
					away(p);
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

	// ------------------------------------------------------------------ unloaded, reload, restart, loaded chunks

	@GameTest(maxTicks = 500, environment = "nextech-gametest:chunk_isolated_presence")
	public void anUnloadedSensorDoesNothingAndReloadIsABaseline(GameTestHelper helper) {
		ServerPlayer p = helper.makeMockServerPlayerInLevel();
		UUID me = p.getUUID();
		BlockPos s = new BlockPos(3, 1, 3);
		BlockPos sw = new BlockPos(3, 1, 6);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicReference<DeviceId> swId = new AtomicReference<>();
		AtomicReference<UUID> any = new AtomicReference<>();
		List<net.minecraft.world.level.ChunkPos> unloaded = new ArrayList<>();
		// this test runs alone, and other tests leave their players standing: within 32 blocks they would count
		List.copyOf(helper.getLevel().players()).forEach(PresenceSensorGameTests::away);
		TestPower.generator(helper, s.north());
		owned(helper, s, EnergyContent.PRESENCE_SENSOR, me);
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, s, id))
				.thenWaitUntil(bound(helper, sw, swId))
				.thenExecute(() -> {
					radius(id, PresenceSensorState.MAX_RADIUS); // 32 blocks: more than its own chunk
					// the chunks within its radius that are not loaded now (the world's total count changes with other tests)
					BlockPos centre = helper.absolutePos(s);
					for (int dx = -PresenceSensorState.MAX_RADIUS; dx <= PresenceSensorState.MAX_RADIUS; dx += 16) {
						for (int dz = -PresenceSensorState.MAX_RADIUS; dz <= PresenceSensorState.MAX_RADIUS; dz += 16) {
							net.minecraft.world.level.ChunkPos cp = new net.minecraft.world.level.ChunkPos(centre.offset(dx, 0, dz));
							if (!helper.getLevel().getChunkSource().hasChunk(cp.x, cp.z) && !unloaded.contains(cp)) {
								unloaded.add(cp);
							}
						}
					}
					Automation x = watcher(me, id.get(), Automation.Change.ANY, swId.get(), Automation.Action.redstone(RedstoneControl.IGNORE));
					any.set(x.id());
					automations().put(x);
				})
				.thenWaitUntil(() -> check(helper, active(helper, s), "watching"))
				.thenIdle(40)
				.thenExecute(() -> {
					check(helper, unloaded.stream().noneMatch(cp -> helper.getLevel().getChunkSource().hasChunk(cp.x, cp.z)),
							"a 32-block radius loads none of the " + unloaded.size() + " unloaded chunks around it");
					check(helper, !present(helper, s), "nobody there yet, but players are at " + helper.getLevel().players().stream().map(o -> o.getScoreboardName() + " " + o.position()).toList()
							+ ", sensor " + helper.absolutePos(s));
					place(helper, p, s, 3.0);
				})
				.thenWaitUntil(() -> check(helper, present(helper, s) && runs(any) == 1, "enter: present " + present(helper, s) + ", runs " + runs(any) + ", player " + p.position()))
				.thenExecute(() -> {
					// the radius is stored with the device, nothing about players
					DeviceStateSavedData data = helper.getLevel().getServer().overworld().getDataStorage().computeIfAbsent(DeviceStateSavedData.TYPE);
					check(helper, DeviceStateSavedData.parse(data.write()).get(id.get(), PresenceSensorState.SPEC).radius() == PresenceSensorState.MAX_RADIUS,
							"the radius is saved");
					devices().chunkUnloaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(s)));
					energy().markDirty(id.get());
				})
				.thenWaitUntil(() -> check(helper, devices().find(id.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT))
						&& energy().node(id.get()).isEmpty(), "dormant"))
				.thenIdle(25)
				.thenExecute(() -> {
					check(helper, !present(helper, s) && !active(helper, s), "out of the grid: off, no output");
					away(p); // leaves while the sensor is unloaded
					// an event that reaches the automation while its source is dormant is skipped, never deferred
					automations().presenceChanged(id.get(), false);
				})
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, automations().find(any.get()).orElseThrow().last().equals("skipped: source unloaded"), "skipped while dormant");
					// a queued event is memory only: a restart drops it
					automations().presenceChanged(id.get(), true);
					Automations.stop();
					Automations.start(helper.getLevel().getServer());
				})
				.thenIdle(25)
				.thenExecute(() -> {
					check(helper, runs(any) == 2 && automations().queuedEvents() == 0, "not replayed after the restart: " + runs(any));
					devices().chunkLoaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(s)));
					energy().markDirty(id.get());
				})
				.thenWaitUntil(() -> check(helper, active(helper, s), "loaded and powered again"))
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, runs(any) == 2 && !present(helper, s), "reload: a baseline (nobody), no leave event");
					check(helper, sensor(helper, s).radius() == PresenceSensorState.MAX_RADIUS, "radius kept");
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ the apps, permission, validation

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_presence_apps")
	public void theAppsConfigureAndWatchSensorsForTheirOwnerOnly(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos s = new BlockPos(2, 1, 2);
		BlockPos foreign = new BlockPos(5, 1, 2);
		BlockPos gen = new BlockPos(2, 1, 5);
		BlockPos lap = new BlockPos(5, 1, 5);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicReference<DeviceId> f = new AtomicReference<>();
		AtomicReference<DeviceId> g = new AtomicReference<>();
		AtomicReference<DeviceId> l = new AtomicReference<>();
		AtomicReference<UUID> watch = new AtomicReference<>();
		away(owner);
		away(stranger);
		TestPower.generator(helper, s.north());
		owned(helper, s, EnergyContent.PRESENCE_SENSOR, me);
		owned(helper, foreign, EnergyContent.PRESENCE_SENSOR, stranger.getUUID());
		owned(helper, gen, EnergyContent.GENERATOR, me);
		owned(helper, lap, NetworkContent.LAPTOP, me);
		LaptopApp dm = LaptopApps.find(DeviceManagerApp.ID).orElseThrow();
		LaptopApp auto = LaptopApps.find(RedstoneAutomationApp.ID).orElseThrow();
		helper.startSequence()
				.thenWaitUntil(bound(helper, s, id))
				.thenWaitUntil(bound(helper, foreign, f))
				.thenWaitUntil(bound(helper, gen, g))
				.thenWaitUntil(bound(helper, lap, l))
				.thenWaitUntil(() -> check(helper, active(helper, s), "watching"))
				.thenExecute(() -> {
					helper.getBlockEntity(lap, LaptopBlockEntity.class).setCharge(LaptopBlockEntity.CAPACITY);
					helper.getBlockEntity(lap, LaptopBlockEntity.class).switchOn();
					LaptopBlockEntity laptop = helper.getBlockEntity(lap, LaptopBlockEntity.class);
					AppSession session = new AppSession(owner, laptop, DeviceManagerApp.ID);
					dm.act(session, "open:" + id.get().uuid(), Map.of());
					String page = text(dm.view(session));
					check(helper, page.contains("Power on, 2 FE/t") && page.contains("Presence nobody") && page.contains("Radius 8 blocks")
							&& page.contains("field radius=8"), "the sensor page:\n" + page);
					for (String bad : new String[] {"0", "33", "-1", "abc", "", "99999999999"}) {
						dm.act(session, "ps:radius", Map.of("radius", bad));
						check(helper, !session.feedbackOk() && sensor(helper, s).radius() == 8, "refused radius \"" + bad + "\": " + session.feedback());
					}
					dm.act(session, "ps:radius", Map.of());
					check(helper, !session.feedbackOk(), "a missing radius is refused");
					// a stranger reads it, cannot change it
					AppSession theirs = new AppSession(stranger, laptop, DeviceManagerApp.ID);
					dm.act(theirs, "open:" + id.get().uuid(), Map.of());
					check(helper, !text(dm.view(theirs)).contains("field radius"), "no form for a stranger");
					dm.act(theirs, "ps:radius", Map.of("radius", "4"));
					check(helper, !theirs.feedbackOk() && sensor(helper, s).radius() == 8, "a stranger's radius is refused");
					// forged id, the wrong device type
					AppSession forged = new AppSession(owner, laptop, DeviceManagerApp.ID);
					dm.act(forged, "open:" + UUID.randomUUID(), Map.of());
					dm.act(forged, "ps:radius", Map.of("radius", "4"));
					check(helper, !forged.feedbackOk(), "no sensor behind a forged id");
					dm.act(forged, "open:" + g.get().uuid(), Map.of());
					dm.act(forged, "ps:radius", Map.of("radius", "4"));
					check(helper, !forged.feedbackOk() && forged.feedback().contains("does not have that setting"), "a generator: " + forged.feedback());
					// the owner sets 5: stored, and a changed area is a baseline, never an event
					Automation w = watcher(me, id.get(), Automation.Change.ANY, l.get(), Automation.Action.message("Presence changed"));
					watch.set(w.id());
					automations().put(w);
					place(helper, owner, s, 6.0); // inside 8, outside 5
				})
				.thenWaitUntil(() -> check(helper, present(helper, s) && runs(watch) == 1, "6 blocks away, radius 8: enter"))
				.thenIdle(25)
				.thenExecute(() -> {
					AppSession session = new AppSession(owner, helper.getBlockEntity(lap, LaptopBlockEntity.class), DeviceManagerApp.ID);
					dm.act(session, "open:" + id.get().uuid(), Map.of());
					check(helper, text(dm.view(session)).contains("someone here (1 player)"), "the count, no name");
					dm.act(session, "ps:radius", Map.of("radius", "5"));
					check(helper, session.feedbackOk() && sensor(helper, s).radius() == 5, "saved: " + session.feedback());
				})
				.thenWaitUntil(() -> check(helper, !present(helper, s), "radius 5: the player is outside now"))
				.thenIdle(25)
				.thenExecute(() -> {
					check(helper, runs(watch) == 1, "a smaller area is a baseline, not a departure");
					// the Automate editor: Presence trigger, only the owner's sensors, the filter words
					AppSession session = new AppSession(owner, helper.getBlockEntity(lap, LaptopBlockEntity.class), RedstoneAutomationApp.ID);
					auto.act(session, "new", Map.of());
					auto.act(session, "action:MESSAGE", Map.of());
					auto.act(session, "target:" + l.get().uuid(), Map.of());
					auto.act(session, "mode:ON_PRESENCE", Map.of());
					String picker = text(auto.view(session));
					check(helper, picker.contains("Pick the presence sensor to watch") && picker.split("\\[Use]").length - 1 == 1, "only the owner's:\n" + picker);
					auto.act(session, "source:" + g.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "a generator is no sensor");
					auto.act(session, "source:" + f.get().uuid(), Map.of());
					check(helper, !session.feedbackOk(), "another player's sensor is refused");
					auto.act(session, "source:" + UUID.randomUUID(), Map.of());
					check(helper, !session.feedbackOk(), "a forged id is refused");
					auto.act(session, "source:" + id.get().uuid(), Map.of());
					auto.act(session, "change:FLICKER", Map.of());
					check(helper, !session.feedbackOk(), "an unknown filter is refused");
					auto.act(session, "change:CLOSE", Map.of());
					String edit = text(auto.view(session));
					check(helper, edit.contains("When: someone arrives") && edit.contains("[Enters-]") && edit.contains("[Leaves]") && edit.contains("[Presence-]"),
							"the filter:\n" + edit);
					auto.act(session, "save", Map.of("text", "Someone at the door"));
					check(helper, session.feedbackOk(), "saved: " + session.feedback());
					String list = text(auto.view(new AppSession(owner, helper.getBlockEntity(lap, LaptopBlockEntity.class), RedstoneAutomationApp.ID)));
					check(helper, list.contains("when Presence Sensor") && list.contains(": someone arrives"), "listed:\n" + list);
					AppSession their = new AppSession(stranger, helper.getBlockEntity(lap, LaptopBlockEntity.class), RedstoneAutomationApp.ID);
					auto.act(their, "new", Map.of());
					auto.act(their, "mode:ON_PRESENCE", Map.of());
					auto.act(their, "source:" + id.get().uuid(), Map.of());
					check(helper, !their.feedbackOk(), "a stranger cannot watch the owner's sensor");
					cleanup(me);
					away(owner);
				})
				.thenSucceed();
	}
}
