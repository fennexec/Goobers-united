package dev.nextech.gametest;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.device.OrphanReason;
import dev.nextech.api.energy.EnergyStorage;
import dev.nextech.core.energy.NetworkReport;
import dev.nextech.core.energy.NodeKind;
import dev.nextech.core.energy.NodeStatus;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlock;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.CircuitBreakerBlock;
import dev.nextech.mod.content.energy.CircuitBreakerBlockEntity;
import dev.nextech.mod.content.energy.ElectricLampBlock;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.PowerSwitchBlock;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.energy.BreakerState;
import dev.nextech.mod.energy.EnergyStorageState;
import dev.nextech.mod.energy.EnergyWorld;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * In-world tests of the M3 energy integration on a real (headless) dedicated server. They use
 * NexTech's real blocks, the real device manager and the real tick pipeline; nothing is mocked.
 *
 * <p>Content values used below: generator 128 FE/t, lamp 32 FE/t, battery 100 000 FE at 512 FE/t,
 * copper cable 256 FE/t, reinforced cable 4096 FE/t, breaker limit 1024 FE/t and trip at
 * &gt;= 512 FE/t for 20 ticks (config defaults).
 *
 * <p>Tests that fire NexTech's chunk unload handler, or remove a host silently, run in their own
 * environments, so each one is a batch of its own and never makes devices of other tests dormant (or
 * leaves a stale node visible to their global invariant checks) mid-measurement. Other tests
 * run concurrently, so assertions use only the test's own positions, never server-wide counts.
 */
public final class EnergyGameTests {
	/** Each chunk test gets its own environment, hence its own batch: they run alone, one after another. */
	private static final String ISOLATED_BATTERY = "nextech-gametest:chunk_isolated_battery";
	private static final String ISOLATED_TOPOLOGY = "nextech-gametest:chunk_isolated_topology";
	private static final String ISOLATED_LEVEL_TYPE = "nextech-gametest:chunk_isolated_level_type";
	/**
	 * The silent cable removal leaves, until the next energy tick, a node whose host is gone; the global
	 * {@code energy().verify()} of concurrently running tests would see it. So that test runs alone too.
	 */
	private static final String ISOLATED_SILENT_CABLE = "nextech-gametest:isolated_silent_cable";

	// ------------------------------------------------------------------ helpers

	private static EnergyWorld energy() {
		return NexTechRuntime.energy().orElseThrow(() -> new IllegalStateException("energy world not running"));
	}

	private static DeviceManager devices() {
		return NexTechRuntime.devices().orElseThrow(() -> new IllegalStateException("device manager not running"));
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static Optional<EnergyWorld.Node> maybeNode(GameTestHelper helper, BlockPos rel) {
		return energy().nodeAt(helper.getLevel(), helper.absolutePos(rel));
	}

	private static EnergyWorld.Node node(GameTestHelper helper, BlockPos rel) {
		Optional<EnergyWorld.Node> node = maybeNode(helper, rel);
		check(helper, node.isPresent(), "no energy node at " + rel + " yet");
		return node.get();
	}

	private static NodeStatus status(GameTestHelper helper, BlockPos rel) {
		return energy().status(node(helper, rel));
	}

	private static int network(GameTestHelper helper, BlockPos rel) {
		return energy().networkOf(node(helper, rel));
	}

	private static EnergyStorage storage(GameTestHelper helper, BlockPos rel) {
		return node(helper, rel).endpoints().orElseThrow().storage();
	}

	private static Runnable allActive(GameTestHelper helper, BlockPos... rels) {
		return () -> {
			for (BlockPos rel : rels) {
				node(helper, rel);
			}
		};
	}

	private static BreakerState breaker(GameTestHelper helper, BlockPos rel) {
		return energy().breakerState(node(helper, rel));
	}

	private static DeviceId idAt(GameTestHelper helper, BlockPos rel) {
		Optional<DeviceId> id = helper.getBlockEntity(rel, DeviceHostBlockEntity.class).deviceId();
		check(helper, id.isPresent(), "host at " + rel + " not bound yet");
		return id.get();
	}

	private static void noProblems(GameTestHelper helper) {
		List<String> problems = energy().verify();
		check(helper, problems.isEmpty(), "energy invariants violated: " + problems);
	}

	private static int command(GameTestHelper helper, String command) {
		ServerLevel level = helper.getLevel();
		CommandSourceStack source = level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput();
		try {
			return level.getServer().getCommands().getDispatcher().execute(command, source);
		} catch (CommandSyntaxException e) {
			throw new IllegalStateException("command failed: " + command + ": " + e.getMessage(), e);
		}
	}

	private static String coords(GameTestHelper helper, BlockPos rel) {
		BlockPos p = helper.absolutePos(rel);
		return p.getX() + " " + p.getY() + " " + p.getZ();
	}

	private static BlockPos p(int x, int y, int z) {
		return new BlockPos(x, y, z);
	}

	/** Number of grid nodes located at the given positions (the grid indexes at most one per block). */
	private static int localNodes(GameTestHelper helper, BlockPos... rels) {
		int count = 0;
		for (EnergyWorld.Node n : energy().nodes()) {
			for (BlockPos rel : rels) {
				if (n.level() == helper.getLevel() && n.pos().equals(helper.absolutePos(rel))) {
					count++;
				}
			}
		}
		return count;
	}

	/** Every chunk that contains one of the given positions (a test area can cross a chunk border). */
	private static List<LevelChunk> chunks(GameTestHelper helper, BlockPos... rels) {
		Set<ChunkPos> seen = new LinkedHashSet<>();
		List<LevelChunk> result = new ArrayList<>();
		for (BlockPos rel : rels) {
			BlockPos abs = helper.absolutePos(rel);
			if (seen.add(new ChunkPos(abs))) {
				result.add(helper.getLevel().getChunkAt(abs));
			}
		}
		return result;
	}

	// ------------------------------------------------------------------ delivery

	@GameTest(maxTicks = 100)
	public void generatorPowersLampThroughCables(GameTestHelper helper) {
		BlockPos gen = p(1, 1, 1);
		BlockPos lamp = p(4, 1, 1);
		TestPower.generator(helper, gen);
		helper.setBlock(p(2, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(p(3, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.startSequence()
				.thenWaitUntil(allActive(helper, gen, p(2, 1, 1), p(3, 1, 1), lamp))
				.thenWaitUntil(() -> {
					check(helper, status(helper, lamp).received() == 32 && status(helper, lamp).requested() == 32,
							"lamp got " + status(helper, lamp).received() + "/" + status(helper, lamp).requested());
					check(helper, status(helper, gen).produced() == 32, "generator produced " + status(helper, gen).produced());
					check(helper, helper.getBlockState(lamp).getValue(ElectricLampBlock.LIT), "lamp block state not lit");
				})
				.thenExecute(() -> {
					check(helper, network(helper, gen) == network(helper, lamp) && network(helper, gen) > 0, "generator and lamp in different networks");
					NetworkReport report = energy().networkReport(network(helper, lamp)).orElseThrow();
					check(helper, report.produced() == 32 && report.consumed() == 32 && report.balanced() && report.nodes() == 4, "report " + report);
					noProblems(helper);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ battery

	@GameTest(maxTicks = 200)
	public void batteryChargesFromSurplusAndDischargesWithoutGenerator(GameTestHelper helper) {
		BlockPos gen = p(1, 1, 1);
		BlockPos lamp = p(4, 1, 1);
		BlockPos battery = p(2, 1, 2);
		TestPower.generator(helper, gen);
		helper.setBlock(p(2, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(p(3, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.setBlock(battery, EnergyContent.BATTERY);
		AtomicLong before = new AtomicLong();
		helper.startSequence()
				.thenWaitUntil(allActive(helper, gen, lamp, battery))
				.thenWaitUntil(() -> check(helper, status(helper, battery).storageNet() == 96, "battery not charging at 96 FE/t: "
						+ status(helper, battery).storageNet()))
				.thenExecute(() -> before.set(storage(helper, battery).stored()))
				.thenExecuteAfter(10, () -> {
					long gained = storage(helper, battery).stored() - before.get();
					check(helper, gained == 960, "10 ticks of 96 FE/t surplus must store exactly 960 FE, stored " + gained);
					check(helper, status(helper, lamp).received() == 32, "lamp must be served first");
					helper.setBlock(gen, Blocks.AIR);
				})
				.thenWaitUntil(() -> {
					check(helper, status(helper, battery).storageNet() == -32, "battery not discharging 32 FE/t: " + status(helper, battery).storageNet());
					check(helper, status(helper, lamp).received() == 32, "lamp not fed by the battery");
				})
				.thenExecute(() -> before.set(storage(helper, battery).stored()))
				.thenExecuteAfter(10, () -> {
					long lost = before.get() - storage(helper, battery).stored();
					check(helper, lost == 320, "10 ticks of 32 FE/t must take exactly 320 FE, took " + lost);
					noProblems(helper);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ cable tiers

	@GameTest(maxTicks = 200)
	public void cableCapacityLimitsTransferAndTiersDiffer(GameTestHelper helper) {
		BlockPos battery = p(4, 1, 1);
		BlockPos[] run = {p(1, 1, 1), p(2, 1, 1), p(3, 1, 1)};
		// Three generators (384 FE/t) on the first cable; the battery could take 512 FE/t.
		TestPower.generator(helper, p(0, 1, 1));
		TestPower.generator(helper, p(1, 2, 1));
		TestPower.generator(helper, p(1, 1, 0));
		for (BlockPos c : run) {
			helper.setBlock(c, EnergyContent.COPPER_CABLE);
		}
		helper.setBlock(battery, EnergyContent.BATTERY);
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, maybeNode(helper, battery).isPresent()
						&& status(helper, battery).storageNet() == 256, "copper run must carry exactly 256 FE/t"))
				// Mixed run: the weakest cable still limits it.
				.thenExecute(() -> {
					helper.setBlock(run[0], EnergyContent.REINFORCED_CABLE);
					helper.setBlock(run[1], EnergyContent.REINFORCED_CABLE);
				})
				.thenIdle(5)
				.thenWaitUntil(() -> {
					node(helper, run[0]);
					node(helper, run[1]);
					check(helper, status(helper, battery).storageNet() == 256, "mixed run must still carry 256 FE/t, got "
							+ status(helper, battery).storageNet());
				})
				.thenExecute(() -> helper.setBlock(run[2], EnergyContent.REINFORCED_CABLE))
				.thenWaitUntil(() -> check(helper, maybeNode(helper, run[2]).isPresent()
						&& status(helper, battery).storageNet() == 384, "reinforced run must carry all 384 FE/t"))
				.thenExecute(() -> {
					check(helper, node(helper, run[2]).connector().orElseThrow().transferCapacity() == 4096, "reinforced capacity");
					noProblems(helper);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ breaking and reconnecting

	@GameTest(maxTicks = 200)
	public void brokenCableSplitsNetworkAndReplacementReconnects(GameTestHelper helper) {
		BlockPos gen = p(1, 1, 1);
		BlockPos middle = p(3, 1, 1);
		BlockPos lamp = p(5, 1, 1);
		TestPower.generator(helper, gen);
		for (int x = 2; x <= 4; x++) {
			helper.setBlock(p(x, 1, 1), EnergyContent.COPPER_CABLE);
		}
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, maybeNode(helper, lamp).isPresent() && status(helper, lamp).received() == 32, "not delivered"))
				.thenExecute(() -> HiddenCables.cut(helper, middle))
				.thenWaitUntil(() -> {
					check(helper, maybeNode(helper, middle).isEmpty(), "broken cable still has a node");
					check(helper, network(helper, gen) != network(helper, lamp), "network did not split");
					check(helper, status(helper, lamp).received() == 0, "energy crossed a missing cable");
					check(helper, !helper.getBlockState(lamp).getValue(ElectricLampBlock.LIT), "lamp still lit");
				})
				.thenExecute(() -> helper.setBlock(middle, EnergyContent.COPPER_CABLE))
				.thenWaitUntil(() -> {
					check(helper, maybeNode(helper, middle).isPresent(), "replacement not active");
					check(helper, network(helper, gen) == network(helper, lamp), "networks did not merge again");
					check(helper, status(helper, lamp).received() == 32, "not delivered after reconnection");
				})
				.thenExecute(() -> noProblems(helper))
				.thenSucceed();
	}

	@GameTest(maxTicks = 100, environment = ISOLATED_SILENT_CABLE)
	public void silentlyRemovedConductorIsDroppedFromTheGridAtOnce(GameTestHelper helper) {
		BlockPos middle = p(3, 1, 1);
		BlockPos lamp = p(5, 1, 1);
		TestPower.generator(helper, p(1, 1, 1));
		for (int x = 2; x <= 4; x++) {
			helper.setBlock(p(x, 1, 1), EnergyContent.COPPER_CABLE);
		}
		helper.setBlock(middle, EnergyContent.POWER_SWITCH.defaultBlockState().setValue(PowerSwitchBlock.CLOSED, true));
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, maybeNode(helper, lamp).isPresent() && status(helper, lamp).received() == 32, "not delivered"))
				// Flag 256 skips the removal callback: the registry still says ACTIVE until the liveness sweep.
				.thenExecute(() -> {
					id.set(idAt(helper, middle));
					helper.getLevel().setBlock(helper.absolutePos(middle), Blocks.AIR.defaultBlockState(),
							Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS);
				})
				.thenExecuteAfter(1, () -> {
					check(helper, maybeNode(helper, middle).isEmpty(), "stale switch still in the grid");
					check(helper, status(helper, lamp).received() == 0, "energy crossed a removed switch");
					noProblems(helper);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ switch

	@GameTest(maxTicks = 200)
	public void switchDisconnectsAndReconnects(GameTestHelper helper) {
		BlockPos gen = p(1, 1, 1);
		BlockPos sw = p(3, 1, 1);
		BlockPos lamp = p(5, 1, 1);
		TestPower.generator(helper, gen);
		helper.setBlock(p(2, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(sw, EnergyContent.POWER_SWITCH); // placed open
		helper.setBlock(p(4, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.startSequence()
				.thenWaitUntil(allActive(helper, gen, sw, lamp))
				.thenIdle(2)
				.thenExecute(() -> {
					check(helper, node(helper, sw).kind() == NodeKind.SWITCH, "kind " + node(helper, sw).kind());
					check(helper, !status(helper, sw).active() && network(helper, sw) == -1, "open switch must not conduct");
					check(helper, network(helper, gen) != network(helper, lamp), "open switch must separate the networks");
					check(helper, status(helper, lamp).received() == 0, "energy crossed an open switch");
					helper.useBlock(sw); // player path
				})
				.thenWaitUntil(() -> {
					check(helper, helper.getBlockState(sw).getValue(PowerSwitchBlock.CLOSED), "use did not close the switch");
					check(helper, network(helper, gen) == network(helper, lamp), "closed switch must join the networks");
					check(helper, status(helper, lamp).received() == 32, "not delivered through the closed switch");
				})
				.thenExecute(() -> command(helper, "nextech energy switch " + coords(helper, sw) + " open"))
				.thenWaitUntil(() -> {
					check(helper, network(helper, gen) != network(helper, lamp), "command did not open the switch");
					check(helper, status(helper, lamp).received() == 0, "energy crossed the reopened switch");
				})
				// Any block-state change is honoured, even one that skips the switch's own code.
				.thenExecute(() -> helper.setBlock(sw, helper.getBlockState(sw).setValue(PowerSwitchBlock.CLOSED, true)))
				.thenWaitUntil(() -> check(helper, status(helper, lamp).received() == 32, "external block-state change not applied"))
				.thenExecute(() -> noProblems(helper))
				.thenSucceed();
	}

	// ------------------------------------------------------------------ breaker

	private static void breakerCircuit(GameTestHelper helper) {
		// Four generators (512 FE/t) around one reinforced cable, then breaker, cable, battery (takes 512 FE/t).
		helper.setBlock(p(1, 1, 1), EnergyContent.REINFORCED_CABLE);
		TestPower.generator(helper, p(0, 1, 1));
		TestPower.generator(helper, p(1, 2, 1));
		TestPower.generator(helper, p(1, 0, 1));
		TestPower.generator(helper, p(1, 1, 0));
		helper.setBlock(p(2, 1, 1), EnergyContent.CIRCUIT_BREAKER);
		helper.setBlock(p(3, 1, 1), EnergyContent.REINFORCED_CABLE);
		helper.setBlock(p(4, 1, 1), EnergyContent.BATTERY);
	}

	@GameTest(maxTicks = 300)
	public void breakerTripsAfterSustainedOverloadAndResetsManually(GameTestHelper helper) {
		BlockPos breaker = p(2, 1, 1);
		BlockPos battery = p(4, 1, 1);
		breakerCircuit(helper);
		AtomicLong lastTick = new AtomicLong(-1);
		AtomicInteger loadedTicks = new AtomicInteger();
		helper.startSequence()
				.thenWaitUntil(allActive(helper, breaker, battery))
				// Count every engine tick in which the breaker carried >= 512 FE/t until it trips.
				.thenWaitUntil(() -> {
					long tick = energy().lastReport().tick();
					if (tick != lastTick.get()) {
						lastTick.set(tick);
						if (status(helper, battery).storageNet() == 512) {
							check(helper, status(helper, breaker).load() == 512, "breaker load " + status(helper, breaker).load());
							loadedTicks.incrementAndGet();
						}
					}
					check(helper, breaker(helper, breaker).tripped(), "breaker has not tripped yet");
				})
				.thenExecute(() -> {
					check(helper, loadedTicks.get() == 20, "breaker must trip after exactly 20 overloaded ticks, tripped after " + loadedTicks.get());
					BreakerState state = breaker(helper, breaker);
					check(helper, state.reason() == BreakerState.Reason.OVERLOAD && state.load() == 512, "state " + state);
				})
				.thenWaitUntil(() -> {
					check(helper, !status(helper, breaker).active(), "tripped breaker still conducting");
					check(helper, status(helper, battery).storageNet() == 0, "energy crossed a tripped breaker");
					check(helper, helper.getBlockState(breaker).getValue(CircuitBreakerBlock.TRIPPED), "block state does not show the trip");
				})
				.thenIdle(30) // stays open: no automatic reset by default
				.thenExecute(() -> {
					check(helper, breaker(helper, breaker).tripped() && status(helper, battery).storageNet() == 0, "breaker closed by itself");
					helper.useBlock(breaker); // player path: use resets a tripped breaker
				})
				.thenWaitUntil(() -> {
					check(helper, !breaker(helper, breaker).tripped(), "use did not reset the breaker");
					check(helper, status(helper, battery).storageNet() == 512, "energy not flowing after reset");
					check(helper, !helper.getBlockState(breaker).getValue(CircuitBreakerBlock.TRIPPED), "block state still tripped");
				})
				.thenExecute(() -> noProblems(helper))
				.thenSucceed();
	}

	@GameTest(maxTicks = 200)
	public void breakerManualTripPersistsAndBlocksEnergy(GameTestHelper helper) {
		BlockPos breaker = p(2, 1, 1);
		BlockPos battery = p(4, 1, 1);
		breakerCircuit(helper);
		helper.setBlock(p(1, 0, 1), Blocks.AIR); // 384 FE/t: below the trip threshold
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, maybeNode(helper, battery).isPresent() && status(helper, battery).storageNet() == 384, "not charging"))
				.thenIdle(25)
				.thenExecute(() -> {
					check(helper, !breaker(helper, breaker).tripped(), "breaker tripped below its threshold");
					Player player = helper.makeMockPlayer(GameType.SURVIVAL);
					player.setShiftKeyDown(true);
					helper.useBlock(breaker, player); // sneak-use trips by hand
				})
				.thenExecute(() -> {
					BreakerState state = breaker(helper, breaker);
					check(helper, state.tripped() && state.reason() == BreakerState.Reason.MANUAL, "state " + state);
					// Persisted in the device state store under the breaker's own UUID.
					BreakerState stored = devices().states().get(idAt(helper, breaker), CircuitBreakerBlockEntity.STATE);
					check(helper, stored.equals(state), "store holds " + stored);
				})
				.thenWaitUntil(() -> check(helper, status(helper, battery).storageNet() == 0, "energy crossed a manually tripped breaker"))
				.thenExecute(() -> check(helper, command(helper, "nextech energy breaker " + coords(helper, breaker) + " reset") == 1, "reset command"))
				.thenWaitUntil(() -> check(helper, status(helper, battery).storageNet() == 384 && !breaker(helper, breaker).tripped(), "not reset"))
				.thenExecute(() -> noProblems(helper))
				.thenSucceed();
	}

	// ------------------------------------------------------------------ chunk lifecycle (isolated batch)

	@GameTest(maxTicks = 200, environment = ISOLATED_BATTERY)
	public void batteryChargeSurvivesChunkUnloadAndReload(GameTestHelper helper) {
		BlockPos battery = p(2, 1, 2);
		helper.setBlock(battery, EnergyContent.BATTERY);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicReference<EnergyStorage> before = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(allActive(helper, battery))
				.thenExecute(() -> {
					id.set(idAt(helper, battery));
					EnergyStorage s = storage(helper, battery);
					((SimpleEnergyStorage) s).restore(54_321, 250_000);
					before.set(s);
					chunks(helper, battery).forEach(c -> devices().chunkUnloaded(helper.getLevel(), c));
				})
				.thenExecuteAfter(1, () -> {
					check(helper, maybeNode(helper, battery).isEmpty(), "dormant battery still in the grid");
					check(helper, devices().find(id.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "not dormant");
					EnergyStorageState saved = devices().states().get(id.get(), BatteryBlockEntity.STATE);
					check(helper, saved.equals(new EnergyStorageState(54_321, 250_000)), "store holds " + saved);
					noProblems(helper);
					chunks(helper, battery).forEach(c -> devices().chunkLoaded(helper.getLevel(), c));
				})
				.thenWaitUntil(allActive(helper, battery))
				.thenExecute(() -> {
					EnergyStorage after = storage(helper, battery);
					check(helper, after != before.get(), "storage object was not rebuilt from the store");
					check(helper, after.stored() == 54_321 && ((SimpleEnergyStorage) after).chargeRemainder() == 250_000,
							"charge after reload " + after.stored());
					check(helper, idAt(helper, battery).equals(id.get()), "identity changed");
					noProblems(helper);
				})
				.thenSucceed();
	}

	/** Fires Fabric's real CHUNK_LEVEL_TYPE_CHANGE event one step at a time, as ChunkHolder does. */
	private static void fireLevelTypeChange(GameTestHelper helper, List<LevelChunk> chunks, FullChunkStatus... steps) {
		for (LevelChunk c : chunks) {
			for (int i = 0; i + 1 < steps.length; i++) {
				ServerChunkEvents.CHUNK_LEVEL_TYPE_CHANGE.invoker().onChunkLevelTypeChange(helper.getLevel(), c, steps[i], steps[i + 1]);
			}
		}
	}

	/**
	 * Regression test for the dedicated-server finding of 2026-12-09: a chunk that drops below FULL
	 * but stays in memory (ticket level 34..44) and later becomes FULL again gets neither
	 * CHUNK_UNLOAD nor CHUNK_LOAD from Fabric, only CHUNK_LEVEL_TYPE_CHANGE, and the same block
	 * entities come back. The battery must go dormant, leave the grid and come back ACTIVE with
	 * the same identity and charge, without CHUNK_LOAD, without any duplicate node.
	 */
	@GameTest(maxTicks = 200, environment = ISOLATED_LEVEL_TYPE)
	public void chunkLeavingAndReenteringFullStatusWithoutUnloadReactivatesDevices(GameTestHelper helper) {
		BlockPos battery = p(2, 1, 2);
		BlockPos cable = p(3, 1, 2);
		helper.setBlock(battery, EnergyContent.BATTERY);
		helper.setBlock(cable, EnergyContent.COPPER_CABLE);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicReference<DeviceHostBlockEntity> host = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(allActive(helper, battery, cable))
				.thenExecute(() -> {
					id.set(idAt(helper, battery));
					host.set(helper.getBlockEntity(battery, DeviceHostBlockEntity.class));
					((SimpleEnergyStorage) storage(helper, battery)).restore(12_345, 125_000);
					fireLevelTypeChange(helper, chunks(helper, battery, cable), FullChunkStatus.ENTITY_TICKING,
							FullChunkStatus.BLOCK_TICKING, FullChunkStatus.FULL, FullChunkStatus.INACCESSIBLE);
				})
				.thenExecuteAfter(1, () -> {
					check(helper, devices().find(id.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)),
							"INACCESSIBLE chunk did not make the battery dormant");
					check(helper, maybeNode(helper, battery).isEmpty(), "node left in the grid");
					// the hidden cable stays: this chunk is really still there (HiddenEnergyCableGameTests unloads one)
					EnergyStorageState saved = devices().states().get(id.get(), BatteryBlockEntity.STATE);
					check(helper, saved.equals(new EnergyStorageState(12_345, 125_000)), "store holds " + saved);
				})
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, devices().find(id.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)),
							"battery reactivated without the chunk becoming FULL");
					// Only the level-type promotion: no CHUNK_LOAD, the very same block entities.
					fireLevelTypeChange(helper, chunks(helper, battery, cable), FullChunkStatus.INACCESSIBLE,
							FullChunkStatus.FULL, FullChunkStatus.BLOCK_TICKING, FullChunkStatus.ENTITY_TICKING);
				})
				.thenWaitUntil(allActive(helper, battery, cable))
				.thenIdle(1)
				.thenExecute(() -> {
					check(helper, helper.getBlockEntity(battery, DeviceHostBlockEntity.class) == host.get(), "test expects the same block entity");
					check(helper, idAt(helper, battery).equals(id.get()), "identity changed");
					EnergyStorage after = storage(helper, battery);
					check(helper, after.stored() == 12_345 && ((SimpleEnergyStorage) after).chargeRemainder() == 125_000,
							"charge after reactivation " + after.stored());
					check(helper, localNodes(helper, battery, cable) == 2, "expected one node per block, got " + localNodes(helper, battery, cable));
					check(helper, network(helper, battery) == network(helper, cable), "battery-cable connection not rebuilt");
					noProblems(helper);
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 300, environment = ISOLATED_TOPOLOGY)
	public void reloadedChunksRebuildTheSameTopologyWithoutDuplicates(GameTestHelper helper) {
		BlockPos gen = p(1, 1, 1);
		BlockPos sw = p(3, 1, 1);
		BlockPos lamp = p(5, 1, 1);
		BlockPos battery = p(2, 1, 2);
		BlockPos breaker = p(4, 1, 2);
		BlockPos[] all = {gen, p(2, 1, 1), sw, p(4, 1, 1), lamp, battery, breaker};
		TestPower.generator(helper, gen);
		helper.setBlock(p(2, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(sw, EnergyContent.POWER_SWITCH.defaultBlockState().setValue(PowerSwitchBlock.CLOSED, true));
		helper.setBlock(p(4, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.setBlock(battery, EnergyContent.BATTERY);
		helper.setBlock(breaker, EnergyContent.CIRCUIT_BREAKER);
		AtomicLong storedBefore = new AtomicLong();
		helper.startSequence()
				.thenWaitUntil(allActive(helper, all))
				.thenWaitUntil(() -> check(helper, status(helper, lamp).received() == 32, "not delivered"))
				.thenExecute(() -> {
					check(helper, energy().tripBreaker(node(helper, breaker).id()) == EnergyWorld.ActionResult.DONE, "trip");
					helper.setBlock(gen, Blocks.AIR); // battery now feeds the lamp
				})
				.thenWaitUntil(() -> check(helper, status(helper, battery).storageNet() <= 0 && !status(helper, breaker).active(), "settling"))
				.thenExecute(() -> {
					helper.setBlock(sw, helper.getBlockState(sw).setValue(PowerSwitchBlock.CLOSED, false)); // freeze the battery
					((SimpleEnergyStorage) storage(helper, battery)).restore(7_777, 0);
				})
				.thenIdle(2)
				.thenExecute(() -> {
					storedBefore.set(storage(helper, battery).stored());
					chunks(helper, all).forEach(c -> devices().chunkUnloaded(helper.getLevel(), c));
				})
				.thenExecuteAfter(1, () -> {
					for (BlockPos pos : new BlockPos[] {gen, sw, lamp, battery, breaker}) {
						check(helper, maybeNode(helper, pos).isEmpty(), "node left behind at " + pos);
					}
					noProblems(helper);
					chunks(helper, all).forEach(c -> devices().chunkLoaded(helper.getLevel(), c));
				})
				.thenWaitUntil(allActive(helper, p(2, 1, 1), sw, p(4, 1, 1), lamp, battery, breaker))
				.thenIdle(1)
				.thenExecute(() -> {
					check(helper, localNodes(helper, all) == all.length - 1, "expected one node per remaining block, got " + localNodes(helper, all));
					check(helper, storage(helper, battery).stored() == storedBefore.get(), "battery charge changed across reload: "
							+ storedBefore.get() + " -> " + storage(helper, battery).stored());
					check(helper, !status(helper, sw).active(), "switch state lost");
					BreakerState b = breaker(helper, breaker);
					check(helper, b.tripped() && b.reason() == BreakerState.Reason.MANUAL, "breaker state lost: " + b);
					check(helper, network(helper, p(4, 1, 1)) == network(helper, lamp), "lamp-side connection not rebuilt");
					check(helper, network(helper, battery) == network(helper, p(2, 1, 1)), "battery-side connection not rebuilt");
					noProblems(helper);
					helper.setBlock(sw, helper.getBlockState(sw).setValue(PowerSwitchBlock.CLOSED, true));
				})
				.thenWaitUntil(() -> check(helper, status(helper, lamp).received() == 32 && status(helper, battery).storageNet() == -32,
						"battery does not feed the lamp after reload"))
				.thenSucceed();
	}

	// ------------------------------------------------------------------ duplicates

	@GameTest(maxTicks = 200)
	public void rebindingAndCloningNeverDuplicateNodesOrEnergy(GameTestHelper helper) {
		BlockPos battery = p(1, 1, 1);
		BlockPos copy = p(4, 1, 4);
		helper.setBlock(battery, EnergyContent.BATTERY);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicReference<EnergyStorage> storage = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(allActive(helper, battery))
				.thenExecute(() -> {
					id.set(idAt(helper, battery));
					storage.set(storage(helper, battery));
					((SimpleEnergyStorage) storage.get()).restore(40_000, 0);
					// Block-entity NBT carries the identity only, never the charge.
					CompoundTag nbt = helper.getBlockEntity(battery, BatteryBlockEntity.class).saveWithoutMetadata(helper.getLevel().registryAccess());
					Set<String> keys = new java.util.HashSet<>(nbt.keySet());
					// vanilla always writes a (here empty) data-components compound
					check(helper, !keys.remove("components") || nbt.getCompoundOrEmpty("components").isEmpty(), "unexpected components " + nbt);
					check(helper, keys.equals(Set.of(DeviceHostBlockEntity.KEY_DEVICE_ID, DeviceHostBlockEntity.KEY_HOST_VERSION)),
							"unexpected block-entity data " + nbt.keySet());
					// Force a rebind of the same host (repair path): fresh capabilities, same device.
					devices().registry().markOrphaned(id.get(), OrphanReason.HOST_MISSING);
					NexTechRuntime.queueHost(helper.getBlockEntity(battery, DeviceHostBlockEntity.class));
				})
				.thenWaitUntil(() -> check(helper, devices().find(id.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE))
						&& maybeNode(helper, battery).isPresent(), "not active again"))
				.thenExecute(() -> {
					check(helper, storage(helper, battery) == storage.get(), "rebinding created a second storage");
					check(helper, storage(helper, battery).stored() == 40_000, "rebinding changed the charge");
					check(helper, energy().node(id.get()).map(n -> n.pos().equals(helper.absolutePos(battery))).orElse(false), "node index wrong after rebind");
					command(helper, "clone " + coords(helper, battery) + " " + coords(helper, battery) + " " + coords(helper, copy));
				})
				.thenWaitUntil(() -> {
					node(helper, copy);
					check(helper, !idAt(helper, copy).equals(id.get()), "copy kept the original id");
				})
				.thenExecute(() -> {
					check(helper, storage(helper, copy).stored() == 0, "copy duplicated stored energy: " + storage(helper, copy).stored());
					check(helper, storage(helper, battery).stored() == 40_000, "original lost energy");
					check(helper, localNodes(helper, battery, copy) == 2, "expected exactly one node per battery");
					check(helper, energy().node(idAt(helper, copy)).map(n -> n.pos().equals(helper.absolutePos(copy))).orElse(false), "copy node index");
					check(helper, energy().node(id.get()).map(n -> n.pos().equals(helper.absolutePos(battery))).orElse(false), "original node index");
					noProblems(helper);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ independence

	@GameTest(maxTicks = 200)
	public void separateGridsStayIndependent(GameTestHelper helper) {
		BlockPos genA = p(1, 1, 1);
		BlockPos lampA = p(3, 1, 1);
		BlockPos genB = p(1, 1, 5);
		BlockPos hubB = p(2, 1, 5);
		BlockPos[] lampsB = {p(3, 1, 5), p(2, 2, 5), p(2, 0, 5), p(2, 1, 4), p(2, 1, 6)};
		TestPower.generator(helper, genA);
		helper.setBlock(p(2, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(lampA, EnergyContent.ELECTRIC_LAMP);
		TestPower.generator(helper, genB);
		helper.setBlock(hubB, EnergyContent.COPPER_CABLE);
		for (BlockPos l : lampsB) {
			helper.setBlock(l, EnergyContent.ELECTRIC_LAMP); // 5 x 32 = 160 FE/t > 128 FE/t
		}
		helper.startSequence()
				.thenWaitUntil(() -> {
					allActive(helper, lampsB).run();
					check(helper, status(helper, lampA).received() == 32, "grid A not delivering");
					check(helper, energy().networkReport(network(helper, hubB)).map(NetworkReport::consumed).orElse(0L) == 128, "grid B not saturated");
				})
				.thenExecute(() -> {
					check(helper, network(helper, lampA) != network(helper, hubB), "grids merged");
					NetworkReport b = energy().networkReport(network(helper, hubB)).orElseThrow();
					check(helper, b.requested() == 160 && b.unmet() == 32, "grid B report " + b);
					long total = 0;
					for (BlockPos l : lampsB) {
						long got = status(helper, l).received();
						check(helper, got == 25 || got == 26, "proportional share expected, got " + got);
						total += got;
					}
					check(helper, total == 128, "grid B delivered " + total);
					check(helper, energy().networkReport(network(helper, lampA)).orElseThrow().produced() == 32, "grid A affected by grid B");
					helper.setBlock(genB, Blocks.AIR);
				})
				.thenWaitUntil(() -> check(helper, status(helper, lampsB[0]).received() == 0, "grid B still powered"))
				.thenExecute(() -> {
					check(helper, status(helper, lampA).received() == 32, "grid A affected by removing grid B's generator");
					noProblems(helper);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ client-visible state

	@GameTest(maxTicks = 200)
	public void clientVisibleStateFollowsTheServerAndCannotDriveIt(GameTestHelper helper) {
		BlockPos gen = p(1, 1, 1);
		BlockPos battery = p(2, 1, 2);
		BlockPos lamp = p(3, 1, 1);
		BlockPos breaker = p(5, 1, 5);
		TestPower.generator(helper, gen);
		helper.setBlock(p(2, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.setBlock(battery, EnergyContent.BATTERY);
		helper.setBlock(breaker, EnergyContent.CIRCUIT_BREAKER);
		helper.startSequence()
				.thenWaitUntil(() -> {
					allActive(helper, gen, battery, lamp, breaker).run();
					check(helper, helper.getBlockState(lamp).getValue(ElectricLampBlock.LIT), "lamp mirror");
					check(helper, helper.getBlockState(battery).getValue(BatteryBlock.CHARGE) == 2, "battery mirror (charging, partial)");
				})
				.thenExecute(() -> {
					// What clients receive with the block entity: identity and status only.
					CompoundTag update = helper.getBlockEntity(battery, BatteryBlockEntity.class).getUpdateTag(helper.getLevel().registryAccess());
					check(helper, update.keySet().equals(Set.of(DeviceHostBlockEntity.KEY_DEVICE_ID, DeviceHostBlockEntity.KEY_CLIENT_STATUS)),
							"update tag " + update.keySet());
					// A forged display state never becomes simulation state; the server restores the mirror.
					helper.setBlock(breaker, helper.getBlockState(breaker).setValue(CircuitBreakerBlock.TRIPPED, true));
					helper.setBlock(battery, helper.getBlockState(battery).setValue(BatteryBlock.CHARGE, 4));
				})
				.thenExecuteAfter(2, () -> {
					check(helper, !breaker(helper, breaker).tripped() && status(helper, breaker).active(), "block-state edit tripped the breaker");
					check(helper, !helper.getBlockState(breaker).getValue(CircuitBreakerBlock.TRIPPED), "breaker mirror not restored");
					check(helper, helper.getBlockState(battery).getValue(BatteryBlock.CHARGE) == 2, "battery mirror not restored");
					check(helper, storage(helper, battery).stored() < 100_000, "forged charge level changed the charge");
					energy().tripBreaker(node(helper, breaker).id());
				})
				.thenWaitUntil(() -> check(helper, helper.getBlockState(breaker).getValue(CircuitBreakerBlock.TRIPPED), "trip not mirrored"))
				.thenSucceed();
	}

	// ------------------------------------------------------------------ commands

	@GameTest(maxTicks = 100)
	public void inspectionCommandsAreReadOnly(GameTestHelper helper) {
		BlockPos gen = p(1, 1, 1);
		BlockPos battery = p(2, 1, 1);
		TestPower.generator(helper, gen);
		helper.setBlock(battery, EnergyContent.BATTERY);
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, maybeNode(helper, battery).isPresent() && status(helper, battery).storageNet() == 128, "not charging"))
				.thenExecute(() -> {
					long changes = energy().topologyChanges();
					long stored = storage(helper, battery).stored();
					long tick = energy().lastReport().tick();
					check(helper, command(helper, "nextech energy node " + coords(helper, battery)) == 1, "node command");
					check(helper, command(helper, "nextech energy network " + coords(helper, gen)) > 0, "network command");
					check(helper, command(helper, "nextech energy stats") > 0, "stats command");
					command(helper, "nextech energy networks");
					command(helper, "nextech energy verify");
					// Topology and energy only change in the TOPOLOGY / POWER phases, never inside this step.
					check(helper, energy().topologyChanges() == changes && storage(helper, battery).stored() == stored
							&& energy().lastReport().tick() == tick, "an inspection command changed state");
				})
				.thenSucceed();
	}
}
