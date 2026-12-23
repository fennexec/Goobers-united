package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.core.energy.NodeStatus;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.energy.EnergyWorld.GroupStatus;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Battery banks, phase 4 acceptance (docs/BATTERY_BANKS.md §12 D3a, D5, E4).
 * <ul>
 *   <li>D3a: connectors on 1, 3 and 12 faces never multiply a bank's allowance (the bank takes
 *       min(offer through the connectors, its limit)); exactly one storage call per tick; netted
 *       same-tick pass-through; an empty bank passes nothing out, a full one takes nothing in.</li>
 *   <li>D5: a 1,000-cell {@code /fill} group is walked over several ticks within the visit budget and
 *       ends with every cell single (OVERSIZED); carved into 27 pieces it ends as exactly those banks.</li>
 *   <li>E4: the same cells placed by different {@code /fill} orders, and reloaded in different
 *       orders, end with identical groups.</li>
 * </ul>
 * Every test runs in its own batch (isolated environments): they measure flows and walk work.
 */
public final class BatteryBankAcceptanceGameTests {
	private static final String ISOLATED_CONNECTORS = "nextech-gametest:isolated_bank_connectors";
	private static final String ISOLATED_FILL = "nextech-gametest:isolated_bank_fill";
	private static final String ISOLATED_ORDER = "nextech-gametest:isolated_bank_order";

	private static EnergyWorld energy() {
		return NexTechRuntime.energy().orElseThrow();
	}

	private static DeviceManager devices() {
		return NexTechRuntime.devices().orElseThrow();
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static BlockPos p(int x, int y, int z) {
		return new BlockPos(x, y, z);
	}

	private static Optional<EnergyWorld.Node> maybe(GameTestHelper helper, BlockPos rel) {
		return energy().nodeAt(helper.getLevel(), helper.absolutePos(rel));
	}

	private static EnergyWorld.Node node(GameTestHelper helper, BlockPos rel) {
		Optional<EnergyWorld.Node> n = maybe(helper, rel);
		check(helper, n.isPresent(), "no energy node at " + rel + " yet");
		return n.get();
	}

	private static DeviceId id(GameTestHelper helper, BlockPos rel) {
		return node(helper, rel).id();
	}

	private static SimpleEnergyStorage cell(GameTestHelper helper, BlockPos rel) {
		return (SimpleEnergyStorage) node(helper, rel).endpoints().orElseThrow().storage();
	}

	private static void noProblems(GameTestHelper helper) {
		List<String> problems = energy().verify();
		check(helper, problems.isEmpty(), "energy invariants violated: " + problems);
	}

	private static void command(GameTestHelper helper, String command) {
		ServerLevel level = helper.getLevel();
		level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withSuppressedOutput(), command);
	}

	private static String abs(GameTestHelper helper, BlockPos rel) {
		BlockPos a = helper.absolutePos(rel);
		return a.getX() + " " + a.getY() + " " + a.getZ();
	}

	// ------------------------------------------------------------------ D3a: connectors and pass-through

	/** A four-cell bank on x 1..4, y 3, z 3: two full cells and two empty ones, so the charge limit is 2 × 512 = 1,024 FE/t. */
	private static final List<BlockPos> BANK = List.of(p(1, 3, 3), p(2, 3, 3), p(3, 3, 3), p(4, 3, 3));

	/**
	 * Connector layouts. Each entry is a cable on a face of the bank and the generators feeding only it
	 * (no generator touches the bank). 1 cable with 4 generators: 512 offered, the cable carries 256.
	 * 3 cables (4 + 3 + 3 generators): 3 × 256 = 768 reach the bank. 12 cables, one generator each:
	 * 1,536 offered, the bank takes its limit, 1,024.
	 */
	private static Map<BlockPos, List<BlockPos>> connectors(int count) {
		Map<BlockPos, List<BlockPos>> m = new HashMap<>();
		switch (count) {
			case 1 -> m.put(p(1, 4, 3), List.of(p(1, 5, 3), p(0, 4, 3), p(1, 4, 2), p(1, 4, 4)));
			case 3 -> {
				m.put(p(1, 4, 3), List.of(p(1, 5, 3), p(0, 4, 3), p(1, 4, 2), p(1, 4, 4)));
				m.put(p(3, 4, 3), List.of(p(3, 5, 3), p(3, 4, 2), p(3, 4, 4)));
				m.put(p(2, 2, 3), List.of(p(2, 1, 3), p(2, 2, 2), p(2, 2, 4)));
			}
			case 12 -> {
				for (int x = 1; x <= 4; x++) {
					m.put(p(x, 4, 3), List.of(p(x, 5, 3))); // above
					m.put(p(x, 2, 3), List.of(p(x, 1, 3))); // below
					m.put(p(x, 3, 2), List.of(p(x, 3, 1))); // north
				}
			}
			default -> throw new IllegalArgumentException();
		}
		return m;
	}

	private static void connectorTest(GameTestHelper helper, int count, long expected) {
		Map<BlockPos, List<BlockPos>> layout = connectors(count);
		BANK.forEach(r -> helper.setBlock(r, EnergyContent.BATTERY));
		List<BlockPos> gens = new ArrayList<>();
		layout.forEach((cable, g) -> {
			helper.setBlock(cable, EnergyContent.COPPER_CABLE);
			g.forEach(pos -> TestPower.generator(helper, pos));
			gens.addAll(g);
		});
		AtomicLong s0 = new AtomicLong();
		AtomicLong ops0 = new AtomicLong();
		AtomicLong t0 = new AtomicLong();
		helper.startSequence()
				.thenWaitUntil(() -> {
					for (BlockPos r : BANK) {
						check(helper, energy().bank(id(helper, r)).map(v -> v.members().size()).orElse(0) == 4, "bank of 4 not formed");
					}
					layout.keySet().forEach(c -> node(helper, c));
					gens.forEach(g -> node(helper, g));
				})
				.thenExecute(() -> {
					cell(helper, BANK.get(0)).restore(100_000, 0);
					cell(helper, BANK.get(1)).restore(100_000, 0);
				})
				.thenWaitUntil(() -> check(helper, energy().status(node(helper, BANK.get(0))).storageNet() == expected,
						count + " connectors: bank net " + energy().status(node(helper, BANK.get(0))).storageNet() + ", expected " + expected))
				.thenExecute(() -> {
					EnergyWorld.BankView v = energy().bank(id(helper, BANK.get(0))).orElseThrow();
					int contacts = 0;
					Set<Long> neighbours = new HashSet<>();
					for (BlockPos r : BANK) {
						for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
							Optional<EnergyWorld.Node> l = node(helper, r).link(d);
							if (l.isPresent()) {
								contacts++;
								neighbours.add(l.get().gridId());
							}
						}
					}
					check(helper, contacts == count && neighbours.size() == count, count + " connectors: " + contacts + " contacts, "
							+ neighbours.size() + " neighbour nodes");
					s0.set(v.stored());
					ops0.set(v.storageOperations());
					t0.set(energy().lastReport().tick());
				})
				.thenIdle(20)
				.thenExecute(() -> {
					EnergyWorld.BankView v = energy().bank(id(helper, BANK.get(0))).orElseThrow();
					long ticks = energy().lastReport().tick() - t0.get();
					check(helper, v.stored() - s0.get() == expected * ticks, count + " connectors: +" + (v.stored() - s0.get()) + " FE in "
							+ ticks + " ticks, expected " + expected + " per tick");
					check(helper, v.storageOperations() - ops0.get() == ticks, count + " connectors: " + (v.storageOperations() - ops0.get())
							+ " storage calls in " + ticks + " ticks (one per tick expected)");
					for (BlockPos c : layout.keySet()) {
						long load = energy().status(node(helper, c)).load();
						check(helper, load <= 256, "cable at " + c + " carried " + load + " FE/t (> 256)");
					}
					long limit = 0;
					for (BlockPos r : BANK) {
						limit += cell(helper, r).chargeLimit();
					}
					check(helper, expected <= Math.min(limit, 32_768), "the bank took more than its own limit");
					noProblems(helper);
				})
				.thenSucceed();
	}

	/** D3a: one connector carries its own limit (256), whatever the producers offer. */
	@GameTest(maxTicks = 200, environment = ISOLATED_CONNECTORS)
	public void oneConnector(GameTestHelper helper) {
		connectorTest(helper, 1, 256);
	}

	/** D3a: three connectors carry 3 × 256; the bank's limit (1,024) is not reached. */
	@GameTest(maxTicks = 200, environment = ISOLATED_CONNECTORS)
	public void threeConnectors(GameTestHelper helper) {
		connectorTest(helper, 3, 768);
	}

	/** D3a: twelve connectors offer 1,536; the bank takes exactly its limit, 1,024: contacts never multiply it. */
	@GameTest(maxTicks = 200, environment = ISOLATED_CONNECTORS)
	public void twelveConnectors(GameTestHelper helper) {
		connectorTest(helper, 12, 1_024);
	}

	/**
	 * D3a: netted same-tick pass-through. Generators reach a two-cell bank through one cable, three lamps
	 * through another; there is no other path. Empty, the bank passes nothing out (lamps get 0) while it
	 * charges; with energy it serves the lamps and applies only the net (256 in − 96 out = +160 per tick,
	 * one storage call); full, it takes nothing in and only discharges (−96).
	 */
	@GameTest(maxTicks = 300, environment = ISOLATED_CONNECTORS)
	public void nettedPassThrough(GameTestHelper helper) {
		List<BlockPos> bank = List.of(p(2, 2, 3), p(3, 2, 3));
		BlockPos in = p(1, 2, 3);
		BlockPos out = p(4, 2, 3);
		List<BlockPos> gens = List.of(p(0, 2, 3), p(1, 2, 2), p(1, 2, 4), p(1, 3, 3));
		List<BlockPos> lamps = List.of(p(5, 2, 3), p(4, 2, 2), p(4, 2, 4));
		bank.forEach(r -> helper.setBlock(r, EnergyContent.BATTERY));
		helper.setBlock(in, EnergyContent.COPPER_CABLE);
		helper.setBlock(out, EnergyContent.COPPER_CABLE);
		gens.forEach(g -> TestPower.generator(helper, g));
		lamps.forEach(l -> helper.setBlock(l, EnergyContent.ELECTRIC_LAMP));
		AtomicLong s0 = new AtomicLong();
		AtomicLong ops0 = new AtomicLong();
		AtomicLong t0 = new AtomicLong();
		helper.startSequence()
				.thenWaitUntil(() -> {
					check(helper, energy().bank(id(helper, bank.get(0))).map(v -> v.members().size()).orElse(0) == 2, "bank of 2 not formed");
					gens.forEach(g -> node(helper, g));
					lamps.forEach(l -> node(helper, l));
					node(helper, in);
					node(helper, out);
				})
				.thenWaitUntil(() -> check(helper, energy().status(node(helper, gens.get(0))).produced() > 0, "generators not running yet"))
				.thenExecute(() -> bank.forEach(r -> cell(helper, r).restore(0, 0)))
				.thenExecuteAfter(1, () -> {
					// the one POWER phase with an empty bank: discharge limit 0, nothing passes out, all of it charges
					NodeStatus s = energy().status(node(helper, bank.get(0)));
					long lampsGot = 0;
					for (BlockPos l : lamps) {
						lampsGot += energy().status(node(helper, l)).received();
					}
					check(helper, s.storageNet() == 256 && lampsGot == 0, "empty bank: net " + s.storageNet() + ", lamps " + lampsGot);
				})
				.thenWaitUntil(() -> {
					NodeStatus s = energy().status(node(helper, bank.get(0)));
					long lampsGot = 0;
					for (BlockPos l : lamps) {
						lampsGot += energy().status(node(helper, l)).received();
					}
					check(helper, lampsGot == 96 && s.storageNet() == 160, "pass-through: lamps " + lampsGot + ", net " + s.storageNet());
				})
				.thenExecute(() -> {
					EnergyWorld.BankView v = energy().bank(id(helper, bank.get(0))).orElseThrow();
					s0.set(v.stored());
					ops0.set(v.storageOperations());
					t0.set(energy().lastReport().tick());
				})
				.thenIdle(20)
				.thenExecute(() -> {
					EnergyWorld.BankView v = energy().bank(id(helper, bank.get(0))).orElseThrow();
					long ticks = energy().lastReport().tick() - t0.get();
					check(helper, v.stored() - s0.get() == 160 * ticks, "pass-through net +" + (v.stored() - s0.get()) + " in " + ticks + " ticks");
					check(helper, v.storageOperations() - ops0.get() == ticks, (v.storageOperations() - ops0.get()) + " storage calls in "
							+ ticks + " ticks");
					bank.forEach(r -> cell(helper, r).restore(100_000, 0));
				})
				.thenExecuteAfter(1, () -> {
					// the one POWER phase with a full bank: charge limit 0, the generators send nothing
					NodeStatus s = energy().status(node(helper, bank.get(0)));
					long produced = 0;
					for (BlockPos g : gens) {
						produced += energy().status(node(helper, g)).produced();
					}
					check(helper, s.storageNet() == -96 && produced == 0, "full bank: net " + s.storageNet() + ", generators produced " + produced);
				})
				.thenExecute(() -> noProblems(helper))
				.thenSucceed();
	}

	// ------------------------------------------------------------------ D5 / E4: /fill groups

	/** The 10 × 10 × 10 region (relative x 0..9, y 1..10, z 0..9): 1,000 cells, larger than the test area on purpose. */
	private static final int SIZE = 10;

	private static String region(GameTestHelper helper, int x0, int y0, int z0, int x1, int y1, int z1) {
		return abs(helper, p(x0, y0, z0)) + " " + abs(helper, p(x1, y1, z1));
	}

	private static void clear(GameTestHelper helper) {
		command(helper, "fill " + region(helper, 0, 1, 0, SIZE - 1, SIZE, SIZE - 1) + " air");
	}

	/** Air planes at x, y−1 and z = 3 and 7 cut the cube into 27 pieces of at most 3 × 3 × 3 cells. */
	private static boolean cut(int v) {
		return v == 3 || v == 7;
	}

	private static void carve(GameTestHelper helper) {
		for (int c : new int[] {3, 7}) {
			command(helper, "fill " + region(helper, c, 1, 0, c, SIZE, SIZE - 1) + " air");
			command(helper, "fill " + region(helper, 0, 1, c, SIZE - 1, SIZE, c) + " air");
			command(helper, "fill " + region(helper, 0, c + 1, 0, SIZE - 1, c + 1, SIZE - 1) + " air");
		}
	}

	/** The 27 pieces as /fill boxes {x0, y0, z0, x1, y1, z1}. */
	private static List<int[]> pieces() {
		int[][] spans = {{0, 2}, {4, 6}, {8, 9}};
		List<int[]> out = new ArrayList<>();
		for (int[] x : spans) {
			for (int[] y : spans) {
				for (int[] z : spans) {
					out.add(new int[] {x[0], y[0] + 1, z[0], x[1], y[1] + 1, z[1]});
				}
			}
		}
		return out;
	}

	private static List<BlockPos> carvedCells() {
		List<BlockPos> out = new ArrayList<>();
		for (int x = 0; x < SIZE; x++) {
			for (int y = 0; y < SIZE; y++) {
				for (int z = 0; z < SIZE; z++) {
					if (!cut(x) && !cut(y) && !cut(z)) {
						out.add(p(x, y + 1, z));
					}
				}
			}
		}
		return out;
	}

	/** The groups as sets of relative positions: bank members for banked cells, {self} for single cells. */
	private static Set<Set<BlockPos>> grouping(GameTestHelper helper, List<BlockPos> cells) {
		Map<DeviceId, BlockPos> rel = new HashMap<>();
		for (BlockPos c : cells) {
			rel.put(id(helper, c), c);
		}
		Set<Set<BlockPos>> out = new HashSet<>();
		for (BlockPos c : cells) {
			Optional<EnergyWorld.BankView> b = energy().bank(id(helper, c));
			Set<BlockPos> g = new HashSet<>();
			if (b.isPresent()) {
				b.get().members().forEach(m -> g.add(rel.get(m)));
			} else {
				g.add(c);
			}
			out.add(g);
		}
		return out;
	}

	/** The expected grouping of the carved cube: each 3 × 3 × 3 (or smaller) piece is one bank. */
	private static Set<Set<BlockPos>> expectedPieces() {
		Set<Set<BlockPos>> out = new HashSet<>();
		for (int[] b : pieces()) {
			Set<BlockPos> g = new HashSet<>();
			for (int x = b[0]; x <= b[3]; x++) {
				for (int y = b[1]; y <= b[4]; y++) {
					for (int z = b[2]; z <= b[5]; z++) {
						g.add(p(x, y, z));
					}
				}
			}
			out.add(g);
		}
		return out;
	}

	private static Runnable allSettled(GameTestHelper helper, List<BlockPos> cells) {
		return () -> {
			for (BlockPos c : cells) {
				check(helper, maybe(helper, c).isPresent(), "cell " + c + " not in the grid yet");
			}
			check(helper, energy().pendingCount() == 0, energy().pendingCount() + " devices wait for the TOPOLOGY phase");
			check(helper, energy().pendingBankWalks() == 0, energy().pendingBankWalks() + " cells still wait for a walk");
		};
	}

	/**
	 * D5: {@code /fill} of 1,000 cells with a budget of 200 visits per tick: the walks take several
	 * ticks, no tick spends more than the budget plus one walk (65), the invariants hold every tick,
	 * and every cell ends single (OVERSIZED). Carved into 27 pieces, the cells end as exactly those
	 * 27 banks.
	 */
	@GameTest(maxTicks = 600, environment = ISOLATED_FILL)
	public void thousandCellFillIsWalkedOverSeveralTicksWithinTheBudget(GameTestHelper helper) {
		List<BlockPos> all = new ArrayList<>();
		for (int x = 0; x < SIZE; x++) {
			for (int y = 1; y <= SIZE; y++) {
				for (int z = 0; z < SIZE; z++) {
					all.add(p(x, y, z));
				}
			}
		}
		AtomicInteger maxPerTick = new AtomicInteger();
		AtomicLong walkingTicks = new AtomicLong();
		AtomicReference<List<String>> problems = new AtomicReference<>(new ArrayList<>());
		clear(helper);
		helper.startSequence()
				.thenIdle(2)
				.thenExecute(() -> {
					energy().setBankWorkBudget(200);
					command(helper, "fill " + region(helper, 0, 1, 0, SIZE - 1, SIZE, SIZE - 1) + " nextech:battery");
				})
				.thenWaitUntil(() -> {
					EnergyWorld.BankWork w = energy().bankWork();
					maxPerTick.set(Math.max(maxPerTick.get(), w.maxVisits()));
					List<String> now = energy().verify();
					if (!now.isEmpty()) {
						problems.get().addAll(now);
					}
					allSettled(helper, all).run();
				})
				.thenExecute(() -> {
					EnergyWorld.BankWork w = energy().bankWork();
					walkingTicks.set(w.walkingTicks());
					check(helper, problems.get().isEmpty(), "invariants violated during the walks: " + problems.get().subList(0, Math.min(5,
							problems.get().size())));
					check(helper, w.walkingTicks() >= 3, "the walks took " + w.walkingTicks() + " tick(s); a budget of 200 should need several");
					check(helper, w.maxVisits() <= 200 + 65, "a tick spent " + w.maxVisits() + " visits (budget 200 + one walk)");
					int oversized = 0;
					for (BlockPos c : all) {
						oversized += energy().groupStatus(id(helper, c)) == GroupStatus.OVERSIZED ? 1 : 0;
					}
					check(helper, oversized == 1_000, oversized + " of 1,000 cells OVERSIZED");
					energy().setBankWorkBudget(200);
					carve(helper);
				})
				.thenIdle(1) // the removals reach the TOPOLOGY phase at the end of this tick
				.thenWaitUntil(allSettled(helper, carvedCells()))
				.thenExecute(() -> {
					check(helper, grouping(helper, carvedCells()).equals(expectedPieces()), "carved cube: groups differ from the 27 pieces");
					check(helper, energy().bankWork().maxVisits() <= 200 + 65, "a tick spent " + energy().bankWork().maxVisits() + " visits");
					noProblems(helper);
					helper.getLevel().getServer().sendSystemMessage(Component.literal("D5: " + walkingTicks.get() + " walking ticks, max "
							+ maxPerTick.get() + " visits per tick, 1,000 cells OVERSIZED; carved: 27 banks"));
					energy().setBankWorkBudget(4_096);
					clear(helper);
				})
				.thenIdle(2)
				.thenSucceed();
	}

	/**
	 * E4: the carved cube built three ways ends with identical groups: (a) one {@code /fill} then the
	 * cuts; (b) each of the 27 pieces filled separately, in reverse order; (c) the same cells taken out
	 * of the world (hosts unloaded) and loaded back in a shuffled order. The default budget.
	 */
	@GameTest(maxTicks = 800, environment = ISOLATED_ORDER)
	public void fillAndLoadOrderDoNotChangeTheGroups(GameTestHelper helper) {
		List<BlockPos> cells = carvedCells();
		Map<String, Set<Set<BlockPos>>> results = new HashMap<>();
		clear(helper);
		helper.startSequence()
				.thenIdle(2)
				.thenExecute(() -> {
					command(helper, "fill " + region(helper, 0, 1, 0, SIZE - 1, SIZE, SIZE - 1) + " nextech:battery");
					carve(helper);
				})
				.thenWaitUntil(allSettled(helper, cells))
				.thenExecute(() -> {
					results.put("fill then cut", grouping(helper, cells));
					noProblems(helper);
					clear(helper);
				})
				.thenIdle(3)
				.thenExecute(() -> {
					List<int[]> order = new ArrayList<>(pieces());
					Collections.reverse(order);
					for (int[] b : order) {
						command(helper, "fill " + region(helper, b[0], b[1], b[2], b[3], b[4], b[5]) + " nextech:battery");
					}
				})
				.thenWaitUntil(allSettled(helper, cells))
				.thenExecute(() -> {
					results.put("pieces reversed", grouping(helper, cells));
					noProblems(helper);
					List<DeviceHostBlockEntity> hosts = new ArrayList<>();
					for (BlockPos c : cells) {
						DeviceHostBlockEntity h = helper.getBlockEntity(c, DeviceHostBlockEntity.class);
						hosts.add(h);
						devices().hostUnloaded(helper.getLevel(), h);
					}
					Collections.shuffle(hosts, new Random(4));
					// back in a shuffled order, a third of them per tick
					int third = hosts.size() / 3;
					helper.runAfterDelay(1, () -> hosts.subList(0, third).forEach(NexTechRuntime::queueHost));
					helper.runAfterDelay(2, () -> hosts.subList(third, 2 * third).forEach(NexTechRuntime::queueHost));
					helper.runAfterDelay(3, () -> hosts.subList(2 * third, hosts.size()).forEach(NexTechRuntime::queueHost));
				})
				.thenIdle(4)
				.thenWaitUntil(allSettled(helper, cells))
				.thenExecute(() -> {
					results.put("reloaded shuffled", grouping(helper, cells));
					Set<Set<BlockPos>> expected = expectedPieces();
					for (Map.Entry<String, Set<Set<BlockPos>>> e : results.entrySet()) {
						check(helper, e.getValue().equals(expected), e.getKey() + ": " + e.getValue().size() + " groups, not the 27 pieces");
					}
					noProblems(helper);
					clear(helper);
				})
				.thenIdle(2)
				.thenSucceed();
	}
}
