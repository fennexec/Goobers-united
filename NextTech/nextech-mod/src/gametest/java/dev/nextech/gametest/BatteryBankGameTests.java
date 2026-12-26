package dev.nextech.gametest;

import com.mojang.authlib.GameProfile;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.core.device.OwnershipState;
import dev.nextech.core.energy.NetworkReport;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.energy.EnergyStorageState;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.energy.EnergyWorld.GroupStatus;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Battery banks, phase 4 (docs/BATTERY_BANKS.md §2, §5, §7, §12 D/E): adjacent cells of one ownership
 * key form one bank that the grid sees as one DEVICE storage node; ownership decides who groups;
 * merges, splits and removals rebuild groups; more than 64 loaded cells work singly; partly loaded
 * groups work over their loaded cells and never load a chunk; energy is conserved through banks;
 * a removed member's storage stops at once; the 65th known cell of a player's bank is refused.
 * Assertions use the test's own positions only (other tests run concurrently), except in the
 * isolated batches.
 */
public final class BatteryBankGameTests {
	private static final String ISOLATED_PARTIAL = "nextech-gametest:chunk_isolated_bank_partial";
	private static final String ISOLATED_OVERSIZED = "nextech-gametest:isolated_bank_oversized";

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

	private static DeviceId id(GameTestHelper helper, BlockPos rel) {
		Optional<DeviceId> id = helper.getBlockEntity(rel, DeviceHostBlockEntity.class).deviceId();
		check(helper, id.isPresent(), "host at " + rel + " not bound yet");
		return id.get();
	}

	private static EnergyWorld.Node node(GameTestHelper helper, BlockPos rel) {
		Optional<EnergyWorld.Node> n = energy().nodeAt(helper.getLevel(), helper.absolutePos(rel));
		check(helper, n.isPresent(), "no energy node at " + rel + " yet");
		return n.get();
	}

	private static SimpleEnergyStorage cell(GameTestHelper helper, BlockPos rel) {
		return (SimpleEnergyStorage) node(helper, rel).endpoints().orElseThrow().storage();
	}

	private static GroupStatus status(GameTestHelper helper, BlockPos rel) {
		return energy().groupStatus(id(helper, rel));
	}

	private static Runnable settled(GameTestHelper helper, List<BlockPos> rels) {
		return () -> {
			for (BlockPos rel : rels) {
				node(helper, rel);
				GroupStatus s = status(helper, rel);
				check(helper, s != GroupStatus.PENDING, rel + " still waiting for its group walk");
			}
		};
	}

	private static void noProblems(GameTestHelper helper) {
		List<String> problems = energy().verify();
		check(helper, problems.isEmpty(), "energy invariants violated: " + problems);
	}

	private static List<BlockPos> place(GameTestHelper helper, BlockPos... rels) {
		for (BlockPos r : rels) {
			helper.setBlock(r, EnergyContent.BATTERY);
		}
		return List.of(rels);
	}

	private static List<BlockPos> line(int x0, int y, int z, int n) {
		List<BlockPos> out = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			out.add(p(x0 + i, y, z));
		}
		return out;
	}

	/** Every cell in the same bank, of exactly these cells, sharing one grid node; Σ stored = bank stored. */
	private static void oneBank(GameTestHelper helper, List<BlockPos> rels, GroupStatus expected) {
		DeviceId first = id(helper, rels.get(0));
		Optional<EnergyWorld.BankView> bank = energy().bank(first);
		check(helper, bank.isPresent(), "no bank at " + rels.get(0) + " (" + status(helper, rels.get(0)) + "; " + around(helper, rels) + ")");
		Set<DeviceId> ids = new HashSet<>();
		long sum = 0;
		for (BlockPos r : rels) {
			ids.add(id(helper, r));
			check(helper, node(helper, r).gridId() == bank.get().gridId(), r + " is not on the bank's grid node");
			sum += cell(helper, r).stored();
		}
		check(helper, new HashSet<>(bank.get().members()).equals(ids), "bank members " + bank.get().members().size() + " != " + ids.size());
		check(helper, bank.get().status() == expected, "bank status " + bank.get().status() + ", expected " + expected);
		check(helper, bank.get().stored() == sum, "bank stored " + bank.get().stored() + " != Σ cells " + sum);
		energy().reading(() -> { // the memory a laptop's view uses says the same
			for (BlockPos r : rels) {
				check(helper, energy().bank(id(helper, r)).equals(bank) && status(helper, r) == expected, "read in one go, " + r + " differs");
			}
			return null;
		});
	}

	/** Diagnostics: battery nodes within one block of the given cells that are not among them. */
	private static String around(GameTestHelper helper, List<BlockPos> rels) {
		Set<BlockPos> mine = new HashSet<>();
		for (BlockPos r : rels) {
			mine.add(helper.absolutePos(r));
		}
		int inside = 0;
		List<String> outside = new ArrayList<>();
		for (EnergyWorld.Node n : energy().nodes()) {
			if (n.level() != helper.getLevel() || !(n.host() instanceof BatteryBlockEntity)) {
				continue;
			}
			boolean near = false;
			for (BlockPos m : mine) {
				near |= m.distManhattan(n.pos()) <= 1;
			}
			if (mine.contains(n.pos())) {
				inside++;
			} else if (near) {
				outside.add(helper.relativePos(n.pos()).toShortString() + " " + devices().registry().get(n.id()).map(r -> r.ownership().name()).orElse("?"));
			}
		}
		return inside + " of " + rels.size() + " cells have nodes; adjacent others " + outside;
	}

	/** Waits until a cell is in a bank of exactly n cells. */
	private static Runnable bankOf(GameTestHelper helper, BlockPos rel, int n) {
		return () -> check(helper, energy().bank(id(helper, rel)).map(v -> v.members().size()).orElse(1) == n,
				"bank at " + rel + " is not " + n + " cells yet (" + status(helper, rel) + ")");
	}

	private static void owner(GameTestHelper helper, BlockPos rel, OwnershipState state, UUID owner) {
		devices().registry().setOwnership(id(helper, rel), state, owner);
	}

	private static void charge(GameTestHelper helper, BlockPos rel, long fe) {
		cell(helper, rel).restore(fe, 0);
	}

	// ------------------------------------------------------------------ D1: shapes

	/** A line, an L, a vertical stack and a 2×2×2 cube: one bank each, apart from each other. */
	@GameTest(maxTicks = 60)
	public void shapesFormOneBankEach(GameTestHelper helper) {
		List<BlockPos> line = place(helper, line(0, 1, 0, 4).toArray(BlockPos[]::new));
		List<BlockPos> l = place(helper, p(0, 1, 2), p(1, 1, 2), p(2, 1, 2), p(2, 1, 3), p(2, 1, 4));
		List<BlockPos> stack = place(helper, p(6, 1, 0), p(6, 2, 0), p(6, 3, 0));
		List<BlockPos> cube = new ArrayList<>();
		for (int x = 4; x <= 5; x++) {
			for (int y = 1; y <= 2; y++) {
				for (int z = 4; z <= 5; z++) {
					cube.add(p(x, y, z));
				}
			}
		}
		place(helper, cube.toArray(BlockPos[]::new));
		List<BlockPos> all = new ArrayList<>(line);
		all.addAll(l);
		all.addAll(stack);
		all.addAll(cube);
		helper.startSequence()
				.thenWaitUntil(settled(helper, all))
				.thenExecute(() -> {
					charge(helper, line.get(1), 7_000);
					charge(helper, cube.get(3), 123);
				})
				.thenIdle(1)
				.thenExecute(() -> {
					oneBank(helper, line, GroupStatus.COMPLETE);
					oneBank(helper, l, GroupStatus.COMPLETE);
					oneBank(helper, stack, GroupStatus.COMPLETE);
					oneBank(helper, cube, GroupStatus.COMPLETE);
					Set<Long> grids = new HashSet<>();
					for (List<BlockPos> g : List.of(line, l, stack, cube)) {
						grids.add(node(helper, g.get(0)).gridId());
					}
					check(helper, grids.size() == 4, "four shapes, four banks: " + grids);
					noProblems(helper);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ ownership

	/**
	 * Same known owner groups; another owner, known-unowned and unknown cells do not group with it;
	 * unknown cells never group, not even with each other; a changed owner regroups.
	 */
	@GameTest(maxTicks = 80)
	public void ownershipDecidesWhoGroups(GameTestHelper helper) {
		UUID a = UUID.randomUUID();
		UUID b = UUID.randomUUID();
		List<BlockPos> row = place(helper, line(0, 1, 1, 7).toArray(BlockPos[]::new)); // A A B B ? ? U
		helper.startSequence()
				.thenWaitUntil(settled(helper, row))
				.thenExecute(() -> {
					owner(helper, row.get(0), OwnershipState.KNOWN_OWNER, a);
					owner(helper, row.get(1), OwnershipState.KNOWN_OWNER, a);
					owner(helper, row.get(2), OwnershipState.KNOWN_OWNER, b);
					owner(helper, row.get(3), OwnershipState.KNOWN_OWNER, b);
					owner(helper, row.get(4), OwnershipState.OWNERSHIP_UNKNOWN, null);
					owner(helper, row.get(5), OwnershipState.OWNERSHIP_UNKNOWN, null);
					// row.get(6) stays KNOWN_UNOWNED (placed by /setblock)
				})
				.thenIdle(2) // ownership changes are picked up in the next TOPOLOGY phase
				.thenWaitUntil(settled(helper, row))
				.thenExecute(() -> {
					oneBank(helper, row.subList(0, 2), GroupStatus.COMPLETE);
					oneBank(helper, row.subList(2, 4), GroupStatus.COMPLETE);
					check(helper, node(helper, row.get(0)).gridId() != node(helper, row.get(2)).gridId(), "owners A and B share a bank");
					check(helper, status(helper, row.get(4)) == GroupStatus.OWNERSHIP_UNKNOWN, "unknown cell " + status(helper, row.get(4)));
					check(helper, status(helper, row.get(5)) == GroupStatus.OWNERSHIP_UNKNOWN, "unknown cell " + status(helper, row.get(5)));
					check(helper, energy().bank(id(helper, row.get(4))).isEmpty() && energy().bank(id(helper, row.get(5))).isEmpty(),
							"two adjacent unknown cells grouped");
					check(helper, node(helper, row.get(4)).gridId() != node(helper, row.get(5)).gridId(), "unknown cells share a node");
					check(helper, status(helper, row.get(6)) == GroupStatus.SINGLE, "unowned cell next to unknown " + status(helper, row.get(6)));
					// a known-unowned cell joins only known-unowned cells: make the unknown neighbour unowned
					owner(helper, row.get(5), OwnershipState.KNOWN_UNOWNED, null);
				})
				.thenWaitUntil(() -> check(helper, energy().bank(id(helper, row.get(6))).isPresent(), "unowned pair not grouped yet"))
				.thenExecute(() -> {
					oneBank(helper, row.subList(5, 7), GroupStatus.COMPLETE);
					// owner B's second cell changes to owner A: A's bank grows to three, B's first cell is alone
					owner(helper, row.get(2), OwnershipState.KNOWN_OWNER, a);
				})
				.thenWaitUntil(() -> check(helper, energy().bank(id(helper, row.get(0))).map(v -> v.members().size()).orElse(0) == 3,
						"A's bank did not take the re-owned cell"))
				.thenExecute(() -> {
					oneBank(helper, row.subList(0, 3), GroupStatus.COMPLETE);
					check(helper, status(helper, row.get(3)) == GroupStatus.SINGLE, "B's remaining cell " + status(helper, row.get(3)));
					noProblems(helper);
				})
				.thenSucceed();
	}

	/** Banks of different owners touch: one grid edge, no transfer between them (storage never charges storage). */
	@GameTest(maxTicks = 160)
	public void adjacentBanksOfDifferentOwnersExchangeNothing(GameTestHelper helper) {
		UUID a = UUID.randomUUID();
		UUID b = UUID.randomUUID();
		List<BlockPos> row = place(helper, line(1, 1, 1, 4).toArray(BlockPos[]::new));
		AtomicLong before = new AtomicLong();
		helper.startSequence()
				.thenWaitUntil(settled(helper, row))
				.thenExecute(() -> {
					owner(helper, row.get(0), OwnershipState.KNOWN_OWNER, a);
					owner(helper, row.get(1), OwnershipState.KNOWN_OWNER, a);
					owner(helper, row.get(2), OwnershipState.KNOWN_OWNER, b);
					owner(helper, row.get(3), OwnershipState.KNOWN_OWNER, b);
				})
				.thenWaitUntil(() -> check(helper, energy().bank(id(helper, row.get(0))).map(v -> v.members().size()).orElse(0) == 2
						&& energy().bank(id(helper, row.get(3))).map(v -> v.members().size()).orElse(0) == 2, "two banks"))
				.thenExecute(() -> {
					charge(helper, row.get(0), 60_000);
					charge(helper, row.get(1), 60_000);
					check(helper, node(helper, row.get(1)).link(Direction.EAST).map(n -> n.gridId() == node(helper, row.get(2)).gridId()).orElse(false),
							"the banks are not linked");
					before.set(energy().bank(id(helper, row.get(0))).orElseThrow().stored());
				})
				.thenIdle(100)
				.thenExecute(() -> {
					check(helper, energy().bank(id(helper, row.get(0))).orElseThrow().stored() == before.get(), "A's bank changed");
					check(helper, energy().bank(id(helper, row.get(3))).orElseThrow().stored() == 0, "B's bank received energy");
					noProblems(helper);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ D2: merge, split, removal

	/** A bridging cell merges two banks; removing it splits them again; the remaining cells keep their energy. */
	@GameTest(maxTicks = 80)
	public void bridgeMergesAndItsRemovalSplits(GameTestHelper helper) {
		List<BlockPos> left = place(helper, p(0, 1, 1), p(1, 1, 1));
		List<BlockPos> right = place(helper, p(3, 1, 1), p(4, 1, 1));
		BlockPos bridge = p(2, 1, 1);
		List<BlockPos> all = List.of(left.get(0), left.get(1), bridge, right.get(0), right.get(1));
		AtomicLong sum = new AtomicLong();
		helper.startSequence()
				.thenWaitUntil(settled(helper, List.of(left.get(0), left.get(1), right.get(0), right.get(1))))
				.thenExecute(() -> {
					oneBank(helper, left, GroupStatus.COMPLETE);
					oneBank(helper, right, GroupStatus.COMPLETE);
					charge(helper, left.get(0), 11_111);
					charge(helper, right.get(1), 22_222);
					helper.setBlock(bridge, EnergyContent.BATTERY);
				})
				.thenWaitUntil(bankOf(helper, left.get(0), 5))
				.thenExecute(() -> {
					oneBank(helper, all, GroupStatus.COMPLETE);
					charge(helper, bridge, 5_000);
					sum.set(cell(helper, left.get(0)).stored() + cell(helper, left.get(1)).stored() + cell(helper, right.get(0)).stored()
							+ cell(helper, right.get(1)).stored());
					noProblems(helper);
					helper.setBlock(bridge, Blocks.AIR);
				})
				.thenWaitUntil(bankOf(helper, left.get(0), 2))
				.thenWaitUntil(bankOf(helper, right.get(0), 2))
				.thenExecute(() -> {
					oneBank(helper, left, GroupStatus.COMPLETE);
					oneBank(helper, right, GroupStatus.COMPLETE);
					check(helper, node(helper, left.get(0)).gridId() != node(helper, right.get(0)).gridId(), "still one bank after the split");
					long after = cell(helper, left.get(0)).stored() + cell(helper, left.get(1)).stored() + cell(helper, right.get(0)).stored()
							+ cell(helper, right.get(1)).stored();
					check(helper, after == sum.get(), "remaining cells changed: " + sum.get() + " -> " + after);
					noProblems(helper);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ one node, energy through a bank

	/**
	 * Generator → cable touching three faces of a five-cell bank: the network holds three grid nodes
	 * (generator, cable, bank) with one edge between cable and bank; the bank's stored energy grows by
	 * exactly what the generator produced, split over the cells.
	 */
	@GameTest(maxTicks = 200)
	public void bankIsOneStorageNodeAndConservesEnergy(GameTestHelper helper) {
		BlockPos gen = p(1, 1, 0);
		BlockPos cable = p(1, 1, 1);
		TestPower.generator(helper, gen);
		helper.setBlock(cable, EnergyContent.COPPER_CABLE);
		// the cable at (1,1,1) touches (0,1,1), (2,1,1) and (1,1,2): three faces of one bank
		List<BlockPos> bank = place(helper, p(0, 1, 1), p(0, 1, 2), p(1, 1, 2), p(2, 1, 2), p(2, 1, 1));
		AtomicLong s0 = new AtomicLong();
		AtomicLong t0 = new AtomicLong();
		helper.startSequence()
				.thenWaitUntil(settled(helper, bank))
				.thenWaitUntil(() -> check(helper, energy().status(node(helper, gen)).produced() == 128, "generator not at 128 FE/t yet"))
				.thenExecute(() -> {
					oneBank(helper, bank, GroupStatus.COMPLETE);
					int network = energy().networkOf(node(helper, gen));
					NetworkReport report = energy().networkReport(network).orElseThrow();
					check(helper, report.nodes() == 3, "network nodes " + report.nodes() + " (generator, cable, one bank)");
					Set<BlockPos> bankAbs = new HashSet<>();
					bank.forEach(r -> bankAbs.add(helper.absolutePos(r)));
					int linksToBank = 0;
					for (Direction d : Direction.values()) {
						linksToBank += node(helper, cable).link(d).filter(n -> bankAbs.contains(n.pos())).isPresent() ? 1 : 0;
					}
					StringBuilder links = new StringBuilder();
					for (Direction d : Direction.values()) {
						links.append(d.getSerializedName()).append('=').append(node(helper, cable).link(d)
								.map(n -> helper.relativePos(n.pos()).toShortString() + "/" + n.gridId()).orElse("-")).append(' ');
					}
					check(helper, linksToBank == 3, "the cable touches the bank on " + linksToBank + " faces: " + links + "bank grid "
							+ node(helper, bank.get(0)).gridId());
					s0.set(energy().bank(id(helper, bank.get(0))).orElseThrow().stored());
					t0.set(energy().lastReport().tick());
				})
				.thenIdle(40)
				.thenExecute(() -> {
					long ticks = energy().lastReport().tick() - t0.get();
					long s1 = energy().bank(id(helper, bank.get(0))).orElseThrow().stored();
					check(helper, s1 - s0.get() == 128 * ticks, "bank gained " + (s1 - s0.get()) + " FE in " + ticks + " ticks of 128 FE");
					long cells = 0;
					int charged = 0;
					for (BlockPos r : bank) {
						cells += cell(helper, r).stored();
						charged += cell(helper, r).stored() > 0 ? 1 : 0;
					}
					check(helper, cells == s1, "Σ cells " + cells + " != bank " + s1);
					check(helper, charged == bank.size(), "the charge was not spread over the cells: " + charged);
					noProblems(helper);
				})
				.thenSucceed();
	}

	/** A member removed from a charging bank stops at once; the rest keeps charging as a smaller bank. */
	@GameTest(maxTicks = 200)
	public void removedMemberStopsTransferringAtOnce(GameTestHelper helper) {
		BlockPos gen = p(1, 1, 0);
		TestPower.generator(helper, gen);
		List<BlockPos> bank = place(helper, p(1, 1, 1), p(1, 1, 2), p(1, 1, 3));
		AtomicReference<SimpleEnergyStorage> removed = new AtomicReference<>();
		AtomicLong frozen = new AtomicLong();
		helper.startSequence()
				.thenWaitUntil(settled(helper, bank))
				.thenWaitUntil(() -> check(helper, cell(helper, bank.get(2)).stored() > 1_000, "not charging yet"))
				.thenExecute(() -> {
					removed.set(cell(helper, bank.get(2)));
					helper.setBlock(bank.get(2), Blocks.AIR);
					frozen.set(removed.get().stored());
				})
				.thenWaitUntil(bankOf(helper, bank.get(0), 2))
				.thenIdle(20)
				.thenExecute(() -> {
					check(helper, removed.get().stored() == frozen.get(), "a removed cell's storage changed: " + frozen.get() + " -> "
							+ removed.get().stored());
					oneBank(helper, bank.subList(0, 2), GroupStatus.COMPLETE);
					noProblems(helper);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ 64-cell limit (isolated: 65 cells)

	/**
	 * 64 cells form a bank (charge limit exactly 32,768 FE/t); a 65th makes every cell work singly
	 * (OVERSIZED, no bank, one grid node each); removing it makes the bank again.
	 */
	@GameTest(maxTicks = 120, environment = ISOLATED_OVERSIZED)
	public void sixtyFourCellsBankAndSixtyFiveWorkSingly(GameTestHelper helper) {
		List<BlockPos> cube = new ArrayList<>();
		for (int x = 1; x <= 4; x++) {
			for (int y = 1; y <= 4; y++) {
				for (int z = 1; z <= 4; z++) {
					cube.add(p(x, y, z));
				}
			}
		}
		place(helper, cube.toArray(BlockPos[]::new));
		BlockPos extra = p(5, 1, 1);
		List<BlockPos> all = new ArrayList<>(cube);
		all.add(extra);
		helper.startSequence()
				.thenWaitUntil(settled(helper, cube))
				.thenExecute(() -> {
					oneBank(helper, cube, GroupStatus.COMPLETE);
					long limit = 0;
					for (EnergyWorld.Node n : energy().nodes()) {
						if (n.gridId() == node(helper, cube.get(0)).gridId()) {
							limit++;
						}
					}
					check(helper, limit == 64, "64 members on the bank node: " + limit);
					helper.setBlock(extra, EnergyContent.BATTERY);
				})
				.thenWaitUntil(() -> check(helper, status(helper, extra) == GroupStatus.OVERSIZED, "the 65th cell is " + status(helper, extra)))
				.thenExecute(() -> {
					Set<Long> grids = new HashSet<>();
					for (BlockPos r : all) {
						check(helper, status(helper, r) == GroupStatus.OVERSIZED, r + " is " + status(helper, r));
						check(helper, energy().bank(id(helper, r)).isEmpty(), r + " is in a bank");
						grids.add(node(helper, r).gridId());
					}
					check(helper, grids.size() == 65, "65 cells, " + grids.size() + " grid nodes");
					noProblems(helper);
					helper.setBlock(extra, Blocks.AIR);
				})
				.thenWaitUntil(bankOf(helper, cube.get(0), 64))
				.thenExecute(() -> {
					oneBank(helper, cube, GroupStatus.COMPLETE);
					noProblems(helper);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ partial groups (isolated: chunk events)

	private static final AtomicLong CHUNK_LOADS = new AtomicLong();
	private static final AtomicReference<Boolean> COUNTING = new AtomicReference<>(false);

	/**
	 * Two of four cells go dormant (their hosts leave the world as at a chunk unload): the two loaded
	 * cells work as a PARTIAL bank over themselves; the dormant cells keep their records and energy.
	 * Back loaded: one COMPLETE bank of four with the same total. No chunk is loaded by any of it.
	 */
	@GameTest(maxTicks = 120, environment = ISOLATED_PARTIAL)
	public void partlyLoadedBankWorksOverItsLoadedCellsWithoutLoadingChunks(GameTestHelper helper) {
		if (!COUNTING.getAndSet(true)) {
			// only loads NexTech itself causes: a forced load completes inside the call that asked for it, while the
			// game finishes chunks of other test areas at any time, now and then during this test
			ServerChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
				if (StackWalker.getInstance().walk(frames -> frames.anyMatch(f -> f.getClassName().startsWith("dev.nextech.mod.")))) {
					CHUNK_LOADS.incrementAndGet();
				}
			});
		}
		List<BlockPos> row = place(helper, line(1, 1, 1, 4).toArray(BlockPos[]::new));
		AtomicLong total = new AtomicLong();
		AtomicLong loads = new AtomicLong();
		AtomicReference<List<DeviceHostBlockEntity>> gone = new AtomicReference<>();
		AtomicReference<List<DeviceId>> goneIds = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(settled(helper, row))
				.thenExecute(() -> {
					for (int i = 0; i < row.size(); i++) {
						charge(helper, row.get(i), 1_000L * (i + 1));
					}
					oneBank(helper, row, GroupStatus.COMPLETE);
					total.set(energy().bank(id(helper, row.get(0))).orElseThrow().stored());
					loads.set(CHUNK_LOADS.get());
					List<DeviceHostBlockEntity> hosts = List.of(helper.getBlockEntity(row.get(2), DeviceHostBlockEntity.class),
							helper.getBlockEntity(row.get(3), DeviceHostBlockEntity.class));
					gone.set(hosts);
					goneIds.set(List.of(id(helper, row.get(2)), id(helper, row.get(3))));
					hosts.forEach(h -> devices().hostUnloaded(helper.getLevel(), h));
				})
				.thenWaitUntil(bankOf(helper, row.get(0), 2))
				.thenExecute(() -> {
					oneBank(helper, row.subList(0, 2), GroupStatus.PARTIAL);
					for (DeviceId d : goneIds.get()) {
						check(helper, devices().find(d).map(i -> i.status() == DeviceStatus.DORMANT).orElse(false), d + " is not dormant");
						check(helper, energy().groupStatus(d) == GroupStatus.NOT_A_BATTERY, d + " still in the grid");
					}
					EnergyStorageState saved = devices().states().get(goneIds.get().get(1), BatteryBlockEntity.STATE);
					check(helper, saved.stored() == 4_000, "dormant cell's stored state " + saved.stored());
					noProblems(helper);
					gone.get().forEach(NexTechRuntime::queueHost);
				})
				.thenWaitUntil(bankOf(helper, row.get(0), 4))
				.thenExecute(() -> {
					oneBank(helper, row, GroupStatus.COMPLETE);
					check(helper, energy().bank(id(helper, row.get(0))).orElseThrow().stored() == total.get(), "total changed");
					check(helper, CHUNK_LOADS.get() == loads.get(), "chunks were loaded: " + (CHUNK_LOADS.get() - loads.get()));
					noProblems(helper);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ placement limit (§5.3)

	private static ServerPlayer player(GameTestHelper helper, String name, GameType mode) {
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false);
		ServerPlayer player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), cookie.gameProfile(), cookie.clientInformation());
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
		player.setGameMode(mode);
		player.getInventory().clearContent();
		BlockPos at = helper.absolutePos(p(0, 2, 0));
		player.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, Direction.EAST.toYRot(), 0);
		return player;
	}

	/**
	 * A player's 64-cell bank: the 65th cell of the same player is refused (survival and creative, a
	 * claim-bearing item too) with the stack untouched; another player may place there (a different
	 * key, so not counted).
	 */
	@GameTest(maxTicks = 120, environment = ISOLATED_OVERSIZED)
	public void sixtyFifthKnownCellOfAPlayersBankIsRefused(GameTestHelper helper) {
		List<BlockPos> cube = new ArrayList<>();
		for (int x = 1; x <= 4; x++) {
			for (int y = 1; y <= 4; y++) {
				for (int z = 1; z <= 4; z++) {
					cube.add(p(x, y, z));
				}
			}
		}
		place(helper, cube.toArray(BlockPos[]::new));
		helper.setBlock(p(5, 0, 1), Blocks.STONE);
		helper.setBlock(p(5, 0, 2), Blocks.STONE);
		AtomicReference<ServerPlayer> alice = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(settled(helper, cube))
				.thenExecute(() -> {
					alice.set(player(helper, "bank-alice", GameType.SURVIVAL));
					for (BlockPos r : cube) {
						owner(helper, r, OwnershipState.KNOWN_OWNER, alice.get().getUUID());
					}
				})
				.thenIdle(2) // the unowned cube is a bank of 64 too: let the ownership change regroup it first
				.thenWaitUntil(() -> check(helper, energy().bank(id(helper, cube.get(0))).map(v -> v.members().size()).orElse(0) == 64,
						"alice's bank of 64 not formed"))
				.thenExecute(() -> {
					ItemStack claimed = new ItemStack(EnergyContent.BATTERY, 2);
					claimed.set(EnergyContent.BATTERY_CLAIM, new dev.nextech.mod.content.energy.BatteryClaim(UUID.randomUUID(), 50_000,
							dev.nextech.core.energy.StorageMode.BOTH));
					check(helper, energy().bankLimitReached(helper.getLevel(), helper.absolutePos(p(5, 1, 1)), alice.get().getUUID()),
							"the limit check itself says the 65th cell is allowed");
					for (GameType mode : new GameType[] {GameType.SURVIVAL, GameType.CREATIVE}) {
						alice.get().setGameMode(mode);
						for (ItemStack stack : new ItemStack[] {new ItemStack(EnergyContent.BATTERY, 3), claimed}) {
							alice.get().setItemInHand(InteractionHand.MAIN_HAND, stack.copy());
							BlockPos abs = helper.absolutePos(p(5, 0, 1));
							boolean placed = alice.get().gameMode.useItemOn(alice.get(), helper.getLevel(), alice.get().getMainHandItem(),
									InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(abs).add(0, 0.5, 0), Direction.UP, abs, false))
									.consumesAction();
							check(helper, !placed && helper.getBlockState(p(5, 1, 1)).isAir(), mode.getName() + ": the 65th cell was placed");
							check(helper, ItemStack.matches(stack, alice.get().getMainHandItem()), mode.getName() + ": the stack changed");
						}
					}
					helper.getLevel().getServer().getPlayerList().remove(alice.get());
					// another player: a different key, allowed
					ServerPlayer bob = player(helper, "bank-bob", GameType.SURVIVAL);
					bob.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(EnergyContent.BATTERY));
					BlockPos abs = helper.absolutePos(p(5, 0, 2));
					boolean placed = bob.gameMode.useItemOn(bob, helper.getLevel(), bob.getMainHandItem(), InteractionHand.MAIN_HAND,
							new BlockHitResult(Vec3.atCenterOf(abs).add(0, 0.5, 0), Direction.UP, abs, false)).consumesAction();
					check(helper, placed, "another player's cell next to alice's bank was refused");
					helper.getLevel().getServer().getPlayerList().remove(bob);
				})
				.thenSucceed();
	}
}
