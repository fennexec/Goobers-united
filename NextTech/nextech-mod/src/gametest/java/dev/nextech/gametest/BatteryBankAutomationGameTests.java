package dev.nextech.gametest;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.core.device.OwnershipState;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.automation.Automation;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.automation.Condition;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.energy.EnergyWorld.GroupStatus;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Battery banks, phase 5 (docs/BATTERY_BANKS.md §9, §5.2, §12 F): {@code BATTERY} stays one cell,
 * {@code BATTERY_BANK} sets every cell of the target's bank, resolved when it runs, and only for a COMPLETE
 * bank whose every member its owner may configure; skipped for PARTIAL, OVERSIZED and unknown ownership;
 * known-unowned banks are operators' only. Conditions read the bank's totals; triggers observe them once per
 * tick and take a fresh baseline when the group changes. Actions change modes only: no energy moves, and the
 * grid applies the bank's limits.
 */
public final class BatteryBankAutomationGameTests {
	private static final String ISOLATED_OBSERVATION = "nextech-gametest:isolated_bank_automation";
	private static final String ISOLATED_OVERSIZED = "nextech-gametest:isolated_bank_oversized";
	/** Alone: the evaluation counter is server-wide. */
	private static final String ISOLATED_EVALUATIONS = "nextech-gametest:isolated_bank_evaluations";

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

	private static BlockPos p(int x, int y, int z) {
		return new BlockPos(x, y, z);
	}

	private static DeviceId id(GameTestHelper helper, BlockPos rel) {
		Optional<DeviceId> id = helper.getBlockEntity(rel, DeviceHostBlockEntity.class).deviceId();
		check(helper, id.isPresent(), "host at " + rel + " not bound yet");
		return id.get();
	}

	private static BatteryBlockEntity cell(GameTestHelper helper, BlockPos rel) {
		return helper.getBlockEntity(rel, BatteryBlockEntity.class);
	}

	private static SimpleEnergyStorage storage(GameTestHelper helper, BlockPos rel) {
		return (SimpleEnergyStorage) cell(helper, rel).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow();
	}

	private static StorageMode mode(GameTestHelper helper, BlockPos rel) {
		return cell(helper, rel).mode();
	}

	private static List<BlockPos> line(int x0, int z, int n) {
		List<BlockPos> out = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			out.add(p(x0 + i, 1, z));
		}
		return out;
	}

	private static void place(GameTestHelper helper, List<BlockPos> cells) {
		cells.forEach(c -> helper.setBlock(c, EnergyContent.BATTERY));
	}

	private static void own(GameTestHelper helper, List<BlockPos> cells, OwnershipState state, UUID owner) {
		cells.forEach(c -> devices().registry().setOwnership(id(helper, c), state, owner));
	}

	private static Runnable bankOf(GameTestHelper helper, BlockPos rel, int n) {
		return () -> check(helper, energy().bank(id(helper, rel)).map(v -> v.members().size()).orElse(1) == n,
				"bank at " + rel + " is not " + n + " cells yet (" + energy().groupStatus(id(helper, rel)) + ")");
	}

	private static Runnable bound(GameTestHelper helper, List<BlockPos> cells) {
		return () -> cells.forEach(c -> check(helper, energy().node(id(helper, c)).isPresent(), c + " not in the grid yet"));
	}

	private static Automation once(UUID owner, String name, DeviceId target, Automation.Action action, Optional<Condition> condition) {
		return new Automation(UUID.randomUUID(), owner, name, target, 0, Automation.Mode.ONCE, 0, 10, true, Automation.State.SCHEDULED,
				automations().now() + 2, 0, -1, "", Optional.empty(), Optional.of(action), 0, condition, Optional.empty());
	}

	/** Puts a one-shot automation that runs in 2 ticks; the reference gets its id. */
	private static Runnable run(UUID owner, String name, Automation.Action action, java.util.function.Supplier<DeviceId> target,
			Optional<Condition> condition, AtomicReference<UUID> out) {
		return run(owner, name, action, target, () -> condition, out);
	}

	/** As {@link #run}, with the condition made when the step runs (its source id is known only then). */
	private static Runnable run(UUID owner, String name, Automation.Action action, java.util.function.Supplier<DeviceId> target,
			java.util.function.Supplier<Optional<Condition>> condition, AtomicReference<UUID> out) {
		return () -> {
			Automation a = once(owner, name, target.get(), action, condition.get());
			out.set(a.id());
			automations().put(a);
		};
	}

	private static Runnable ran(GameTestHelper helper, AtomicReference<UUID> id) {
		return () -> check(helper, automations().find(id.get()).map(Automation::runs).orElse(0) >= 1, "the automation has not run yet");
	}

	private static String last(AtomicReference<UUID> id) {
		return automations().find(id.get()).map(Automation::last).orElse("?");
	}

	private static void cleanup(UUID owner) {
		automations().of(owner).forEach(a -> automations().delete(a.id()));
	}

	private static long total(GameTestHelper helper, List<BlockPos> cells) {
		long s = 0;
		for (BlockPos c : cells) {
			s += storage(helper, c).stored();
		}
		return s;
	}

	// ------------------------------------------------------------------ BATTERY versus BATTERY_BANK

	/**
	 * BATTERY changes the one target cell of a bank; BATTERY_BANK changes every member, resolved at run time;
	 * run again it reports "already"; no energy moves.
	 */
	@GameTest(maxTicks = 120)
	public void batteryChangesOneCellAndBankChangesEveryMember(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		List<BlockPos> row = line(1, 1, 4);
		place(helper, row);
		AtomicReference<UUID> a1 = new AtomicReference<>();
		AtomicReference<UUID> a2 = new AtomicReference<>();
		AtomicReference<UUID> a3 = new AtomicReference<>();
		AtomicLong sum = new AtomicLong();
		helper.startSequence()
				.thenWaitUntil(bound(helper, row))
				.thenExecute(() -> {
					own(helper, row, OwnershipState.KNOWN_OWNER, me);
					for (int i = 0; i < 4; i++) {
						storage(helper, row.get(i)).restore(10_000L * (i + 1), 0);
					}
					sum.set(total(helper, row));
				})
				.thenIdle(2)
				.thenWaitUntil(bankOf(helper, row.get(0), 4))
				.thenExecute(run(me, "me", Automation.Action.battery(StorageMode.DISABLED), () -> id(helper, row.get(0)), Optional.empty(), a1))
				.thenWaitUntil(ran(helper, a1))
				.thenExecute(() -> {
					check(helper, last(a1).equals("battery set to off"), "BATTERY: " + last(a1));
					check(helper, mode(helper, row.get(0)) == StorageMode.DISABLED, "the target cell");
					for (int i = 1; i < 4; i++) {
						check(helper, mode(helper, row.get(i)) == StorageMode.BOTH, "BATTERY changed cell " + i + " of the bank");
					}
				})
				.thenExecute(run(me, "me", Automation.Action.bank(StorageMode.INPUT_ONLY), () -> id(helper, row.get(2)), Optional.empty(), a2))
				.thenWaitUntil(ran(helper, a2))
				.thenExecute(() -> {
					check(helper, last(a2).equals("bank of 4 cells set to charge only"), "BATTERY_BANK: " + last(a2));
					row.forEach(c -> check(helper, mode(helper, c) == StorageMode.INPUT_ONLY, c + " not set by the bank action"));
					check(helper, total(helper, row) == sum.get(), "a mode change moved energy");
				})
				.thenExecute(run(me, "me", Automation.Action.bank(StorageMode.INPUT_ONLY), () -> id(helper, row.get(3)), Optional.empty(), a3))
				.thenWaitUntil(ran(helper, a3))
				.thenExecute(() -> {
					check(helper, last(a3).equals("bank already charge only"), "repeat: " + last(a3));
					check(helper, automations().find(a2.get()).orElseThrow().runs() == 1, "the bank action ran more than once");
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ statuses

	/** PARTIAL: the bank action is skipped, the per-cell action still applies, a battery condition is unavailable. */
	@GameTest(maxTicks = 160)
	public void partialBanksSkipTheBankActionAndConditions(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		List<BlockPos> row = line(1, 1, 4);
		place(helper, row);
		AtomicReference<UUID> bank = new AtomicReference<>();
		AtomicReference<UUID> cellAction = new AtomicReference<>();
		AtomicReference<UUID> cond = new AtomicReference<>();
		AtomicReference<List<DeviceHostBlockEntity>> gone = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, row))
				.thenExecute(() -> own(helper, row, OwnershipState.KNOWN_OWNER, me))
				.thenIdle(2)
				.thenWaitUntil(bankOf(helper, row.get(0), 4))
				.thenExecute(() -> {
					List<DeviceHostBlockEntity> hosts = List.of(helper.getBlockEntity(row.get(2), DeviceHostBlockEntity.class),
							helper.getBlockEntity(row.get(3), DeviceHostBlockEntity.class));
					gone.set(hosts);
					hosts.forEach(h -> devices().hostUnloaded(helper.getLevel(), h));
				})
				.thenWaitUntil(() -> check(helper, energy().groupStatus(id(helper, row.get(0))) == GroupStatus.PARTIAL, "not PARTIAL yet"))
				.thenExecute(run(me, "me", Automation.Action.bank(StorageMode.DISABLED), () -> id(helper, row.get(0)), Optional.empty(), bank))
				.thenWaitUntil(ran(helper, bank))
				.thenExecute(() -> {
					check(helper, last(bank).equals("skipped: bank partly unloaded"), "PARTIAL bank action: " + last(bank));
					check(helper, mode(helper, row.get(0)) == StorageMode.BOTH && mode(helper, row.get(1)) == StorageMode.BOTH, "a skipped action changed modes");
				})
				.thenExecute(run(me, "me", Automation.Action.battery(StorageMode.OUTPUT_ONLY), () -> id(helper, row.get(1)), Optional.empty(), cellAction))
				.thenWaitUntil(ran(helper, cellAction))
				.thenExecute(() -> check(helper, last(cellAction).equals("battery set to discharge only")
						&& mode(helper, row.get(1)) == StorageMode.OUTPUT_ONLY, "the per-cell action applies in a PARTIAL bank: " + last(cellAction)))
				.thenExecute(run(me, "me", Automation.Action.battery(StorageMode.DISABLED), () -> id(helper, row.get(0)),
						() -> Optional.of(new Condition(Condition.Kind.BATTERY_AT_LEAST, id(helper, row.get(0)), 1)), cond))
				.thenWaitUntil(ran(helper, cond))
				.thenExecute(() -> {
					check(helper, last(cond).equals("skipped: condition unavailable (bank partly unloaded)"), "PARTIAL condition: " + last(cond));
					gone.get().forEach(NexTechRuntime::queueHost);
				})
				.thenWaitUntil(bankOf(helper, row.get(0), 4))
				.thenExecute(() -> cleanup(me))
				.thenSucceed();
	}

	/**
	 * OVERSIZED (65 cells of one owner): the bank action is skipped; the per-cell action applies; a condition
	 * reads the cell's own charge.
	 */
	@GameTest(maxTicks = 160, environment = ISOLATED_OVERSIZED)
	public void oversizedGroupsSkipTheBankActionAndWorkPerCell(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		List<BlockPos> cells = new ArrayList<>();
		for (int x = 1; x <= 4; x++) {
			for (int y = 1; y <= 4; y++) {
				for (int z = 1; z <= 4; z++) {
					cells.add(p(x, y, z));
				}
			}
		}
		cells.add(p(5, 1, 1));
		place(helper, cells);
		AtomicReference<UUID> bank = new AtomicReference<>();
		AtomicReference<UUID> cellAction = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, cells))
				.thenExecute(() -> {
					own(helper, cells, OwnershipState.KNOWN_OWNER, me);
					storage(helper, cells.get(0)).restore(80_000, 0); // this cell 80 %, the group as a whole about 1 %
				})
				.thenIdle(2)
				.thenWaitUntil(() -> check(helper, energy().groupStatus(id(helper, cells.get(0))) == GroupStatus.OVERSIZED, "not OVERSIZED yet"))
				.thenExecute(run(me, "me", Automation.Action.bank(StorageMode.DISABLED), () -> id(helper, cells.get(0)), Optional.empty(), bank))
				.thenWaitUntil(ran(helper, bank))
				.thenExecute(() -> check(helper, last(bank).equals("skipped: battery group too large"), "OVERSIZED bank action: " + last(bank)))
				.thenExecute(run(me, "me", Automation.Action.battery(StorageMode.DISABLED), () -> id(helper, cells.get(0)),
						() -> Optional.of(new Condition(Condition.Kind.BATTERY_AT_LEAST, id(helper, cells.get(0)), 50)), cellAction))
				.thenWaitUntil(ran(helper, cellAction))
				.thenExecute(() -> {
					check(helper, last(cellAction).equals("battery set to off"), "per cell, condition on the cell's 80 %: " + last(cellAction));
					check(helper, mode(helper, cells.get(1)) == StorageMode.BOTH, "the per-cell action changed another cell");
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ ownership and permissions

	/**
	 * Unknown ownership never groups and the bank action is skipped for it, even for an operator; a
	 * known-unowned bank is an operator's only; another player's bank is refused; the operator's action changes
	 * every member.
	 */
	@GameTest(maxTicks = 200)
	public void bankActionsFollowOwnershipProvenance(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		UUID other = UUID.randomUUID();
		UUID op = UUID.randomUUID();
		String opName = "bank-op-" + op.toString().substring(0, 6);
		List<BlockPos> unknown = line(1, 1, 2);
		List<BlockPos> unowned = line(1, 3, 2);
		List<BlockPos> others = line(1, 5, 2);
		List<BlockPos> all = new ArrayList<>(unknown);
		all.addAll(unowned);
		all.addAll(others);
		place(helper, all);
		AtomicReference<UUID> r1 = new AtomicReference<>();
		AtomicReference<UUID> r2 = new AtomicReference<>();
		AtomicReference<UUID> r3 = new AtomicReference<>();
		AtomicReference<UUID> r4 = new AtomicReference<>();
		AtomicReference<UUID> r5 = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, all))
				.thenExecute(() -> {
					own(helper, unknown, OwnershipState.OWNERSHIP_UNKNOWN, null);
					own(helper, others, OwnershipState.KNOWN_OWNER, other);
					helper.getLevel().getServer().getPlayerList().op(new NameAndId(op, opName), Optional.of(2), Optional.of(false));
				})
				.thenIdle(2)
				.thenWaitUntil(bankOf(helper, unowned.get(0), 2))
				.thenWaitUntil(bankOf(helper, others.get(0), 2))
				.thenExecute(() -> {
					check(helper, energy().groupStatus(id(helper, unknown.get(0))) == GroupStatus.OWNERSHIP_UNKNOWN
							&& energy().bank(id(helper, unknown.get(0))).isEmpty(), "unknown cells grouped");
				})
				.thenExecute(run(op, opName, Automation.Action.bank(StorageMode.DISABLED), () -> id(helper, unknown.get(0)), Optional.empty(), r1))
				.thenExecute(run(me, "me", Automation.Action.bank(StorageMode.DISABLED), () -> id(helper, unowned.get(0)), Optional.empty(), r2))
				.thenExecute(run(me, "me", Automation.Action.bank(StorageMode.DISABLED), () -> id(helper, others.get(0)), Optional.empty(), r3))
				.thenWaitUntil(ran(helper, r1))
				.thenWaitUntil(ran(helper, r2))
				.thenWaitUntil(ran(helper, r3))
				.thenExecute(() -> {
					check(helper, last(r1).equals("skipped: battery ownership unknown"), "unknown, operator: " + last(r1));
					check(helper, last(r2).equals("skipped: its owner may no longer configure the target"), "unowned, player: " + last(r2));
					check(helper, last(r3).equals("skipped: its owner may no longer configure the target"), "another player's bank: " + last(r3));
					all.forEach(c -> check(helper, mode(helper, c) == StorageMode.BOTH, "a refused action changed " + c));
				})
				.thenExecute(run(op, opName, Automation.Action.bank(StorageMode.OUTPUT_ONLY), () -> id(helper, unowned.get(1)), Optional.empty(), r4))
				.thenExecute(run(other, "other", Automation.Action.bank(StorageMode.INPUT_ONLY), () -> id(helper, others.get(1)), Optional.empty(), r5))
				.thenWaitUntil(ran(helper, r4))
				.thenWaitUntil(ran(helper, r5))
				.thenExecute(() -> {
					check(helper, last(r4).equals("bank of 2 cells set to discharge only"), "unowned, operator: " + last(r4));
					unowned.forEach(c -> check(helper, mode(helper, c) == StorageMode.OUTPUT_ONLY, "operator's bank action on " + c));
					check(helper, last(r5).equals("bank of 2 cells set to charge only"), "owner: " + last(r5));
					others.forEach(c -> check(helper, mode(helper, c) == StorageMode.INPUT_ONLY, "owner's bank action on " + c));
					unknown.forEach(c -> check(helper, mode(helper, c) == StorageMode.BOTH, "unknown cell changed"));
					helper.getLevel().getServer().getPlayerList().deop(new NameAndId(op, opName));
					cleanup(me);
					cleanup(op);
					cleanup(other);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ dynamic membership

	/** The bank is resolved when the action runs: after a split it changes only the target's piece; after a merge all five. */
	@GameTest(maxTicks = 200)
	public void bankActionsFollowSplitsAndMerges(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		List<BlockPos> row = line(1, 1, 5);
		place(helper, row);
		AtomicReference<UUID> r1 = new AtomicReference<>();
		AtomicReference<UUID> r2 = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, row))
				.thenExecute(() -> own(helper, row, OwnershipState.KNOWN_OWNER, me))
				.thenIdle(2)
				.thenWaitUntil(bankOf(helper, row.get(0), 5))
				.thenExecute(() -> helper.setBlock(row.get(2), Blocks.AIR))
				.thenWaitUntil(bankOf(helper, row.get(0), 2))
				.thenWaitUntil(bankOf(helper, row.get(4), 2))
				.thenExecute(run(me, "me", Automation.Action.bank(StorageMode.DISABLED), () -> id(helper, row.get(0)), Optional.empty(), r1))
				.thenWaitUntil(ran(helper, r1))
				.thenExecute(() -> {
					check(helper, last(r1).equals("bank of 2 cells set to off"), "after the split: " + last(r1));
					check(helper, mode(helper, row.get(0)) == StorageMode.DISABLED && mode(helper, row.get(1)) == StorageMode.DISABLED, "the target's piece");
					check(helper, mode(helper, row.get(3)) == StorageMode.BOTH && mode(helper, row.get(4)) == StorageMode.BOTH, "the other piece changed");
					helper.setBlock(row.get(2), EnergyContent.BATTERY);
				})
				.thenWaitUntil(bound(helper, List.of(row.get(2))))
				.thenExecute(() -> own(helper, List.of(row.get(2)), OwnershipState.KNOWN_OWNER, me))
				.thenIdle(2)
				.thenWaitUntil(bankOf(helper, row.get(0), 5))
				.thenExecute(run(me, "me", Automation.Action.bank(StorageMode.OUTPUT_ONLY), () -> id(helper, row.get(4)), Optional.empty(), r2))
				.thenWaitUntil(ran(helper, r2))
				.thenExecute(() -> {
					check(helper, last(r2).equals("bank of 5 cells set to discharge only"), "after the merge: " + last(r2));
					row.forEach(c -> check(helper, mode(helper, c) == StorageMode.OUTPUT_ONLY, c + " after the merge"));
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ conditions

	/** A battery condition on a member of a COMPLETE bank reads the bank's totals, not the cell's. */
	@GameTest(maxTicks = 120)
	public void conditionsReadBankTotals(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		List<BlockPos> row = line(1, 1, 2);
		place(helper, row);
		AtomicReference<UUID> met = new AtomicReference<>();
		AtomicReference<UUID> unmet = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, row))
				.thenExecute(() -> {
					own(helper, row, OwnershipState.KNOWN_OWNER, me);
					storage(helper, row.get(0)).restore(0, 0);
					storage(helper, row.get(1)).restore(100_000, 0); // the bank: 50 %; cell 0 alone: 0 %
					storage(helper, row.get(0)).setMode(StorageMode.DISABLED); // nothing moves while the conditions are read
					storage(helper, row.get(1)).setMode(StorageMode.DISABLED);
				})
				.thenIdle(2)
				.thenWaitUntil(bankOf(helper, row.get(0), 2))
				.thenExecute(run(me, "me", Automation.Action.battery(StorageMode.INPUT_ONLY), () -> id(helper, row.get(0)),
						() -> Optional.of(new Condition(Condition.Kind.BATTERY_AT_LEAST, id(helper, row.get(0)), 40)), met))
				.thenExecute(run(me, "me", Automation.Action.battery(StorageMode.OUTPUT_ONLY), () -> id(helper, row.get(1)),
						() -> Optional.of(new Condition(Condition.Kind.BATTERY_AT_LEAST, id(helper, row.get(0)), 60)), unmet))
				.thenWaitUntil(ran(helper, met))
				.thenWaitUntil(ran(helper, unmet))
				.thenExecute(() -> {
					check(helper, last(met).equals("battery set to charge only"), "bank at 50 % >= 40 %: " + last(met));
					check(helper, last(unmet).equals("skipped: condition not met (bank of 2 cells 50%)"), "bank at 50 % < 60 %: " + last(unmet));
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ triggers (isolated: evaluation counts)

	private static Automation watch(UUID owner, DeviceId source, int threshold, DeviceId target) {
		return new Automation(UUID.randomUUID(), owner, "me", target, 0, Automation.Mode.ON_BATTERY, 0, 10, true, Automation.State.SCHEDULED, -1, 0, -1,
				"", Optional.of(new Automation.Trigger(source, 0, threshold, Automation.Direction.FALLING)),
				Optional.of(Automation.Action.battery(StorageMode.BOTH)), 0, Optional.empty(), Optional.empty());
	}

	/**
	 * §12 F1: a rule on a member of a 64-cell bank is evaluated once per tick; two rules on two members, once
	 * each. Bank totals are computed once per bank, whatever the number of watched members.
	 */
	@GameTest(maxTicks = 160, environment = ISOLATED_EVALUATIONS)
	public void rulesOnBankMembersAreEvaluatedOncePerTick(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		List<BlockPos> cube = new ArrayList<>();
		for (int x = 1; x <= 4; x++) {
			for (int y = 1; y <= 4; y++) {
				for (int z = 1; z <= 4; z++) {
					cube.add(p(x, y, z));
				}
			}
		}
		place(helper, cube);
		AtomicLong e0 = new AtomicLong();
		AtomicLong t0 = new AtomicLong();
		helper.startSequence()
				.thenWaitUntil(bound(helper, cube))
				.thenExecute(() -> own(helper, cube, OwnershipState.KNOWN_OWNER, me))
				.thenIdle(2)
				.thenWaitUntil(bankOf(helper, cube.get(0), 64))
				.thenExecute(() -> {
					automations().put(watch(me, id(helper, cube.get(0)), 10, id(helper, cube.get(0))));
					e0.set(automations().batteryEvaluations());
					t0.set(helper.getLevel().getGameTime());
				})
				.thenIdle(20)
				.thenExecute(() -> {
					long ticks = helper.getLevel().getGameTime() - t0.get();
					long evals = automations().batteryEvaluations() - e0.get();
					check(helper, Math.abs(evals - ticks) <= 1, "one rule on a 64-cell bank: " + evals + " evaluations in " + ticks + " ticks");
					automations().put(watch(me, id(helper, cube.get(63)), 10, id(helper, cube.get(63))));
					e0.set(automations().batteryEvaluations());
					t0.set(helper.getLevel().getGameTime());
				})
				.thenIdle(20)
				.thenExecute(() -> {
					long ticks = helper.getLevel().getGameTime() - t0.get();
					long evals = automations().batteryEvaluations() - e0.get();
					check(helper, Math.abs(evals - 2 * ticks) <= 2, "two rules on two members: " + evals + " evaluations in " + ticks + " ticks");
					cleanup(me);
				})
				.thenSucceed();
	}

	/**
	 * §12 F2: a falling trigger on a bank member fires once per real crossing of the bank's totals, and not
	 * when the group changes: merging with an empty bank drops the totals below the threshold without firing;
	 * splitting again neither; then a real fall fires exactly once.
	 */
	@GameTest(maxTicks = 240, environment = ISOLATED_OBSERVATION)
	public void triggersFireOncePerCrossingNotOnMergeOrSplit(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		List<BlockPos> a = line(1, 6, 2);
		List<BlockPos> b = line(4, 6, 2);
		BlockPos bridge = p(3, 1, 6);
		List<BlockPos> all = new ArrayList<>(a);
		all.addAll(b);
		place(helper, all);
		AtomicReference<UUID> rule = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bound(helper, all))
				.thenExecute(() -> {
					own(helper, all, OwnershipState.KNOWN_OWNER, me);
					for (BlockPos c : all) {
						storage(helper, c).setMode(StorageMode.DISABLED); // nothing moves except by the test
					}
					storage(helper, a.get(0)).restore(80_000, 0);
					storage(helper, a.get(1)).restore(80_000, 0); // A: 80 %
				})
				.thenIdle(2)
				.thenWaitUntil(bankOf(helper, a.get(0), 2))
				.thenWaitUntil(bankOf(helper, b.get(0), 2))
				.thenExecute(() -> {
					Automation r = watch(me, id(helper, a.get(0)), 50, id(helper, b.get(1)));
					rule.set(r.id());
					automations().put(r);
				})
				.thenIdle(5) // baseline: 80 %, armed
				.thenExecute(() -> helper.setBlock(bridge, EnergyContent.BATTERY))
				.thenWaitUntil(bound(helper, List.of(bridge)))
				.thenExecute(() -> {
					own(helper, List.of(bridge), OwnershipState.KNOWN_OWNER, me);
					storage(helper, bridge).setMode(StorageMode.DISABLED);
				})
				.thenIdle(2)
				.thenWaitUntil(bankOf(helper, a.get(0), 5)) // 160,000 / 500,000 = 32 %: below the threshold by a merge
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, automations().find(rule.get()).orElseThrow().runs() == 0, "fired on a merge");
					helper.setBlock(bridge, Blocks.AIR);
				})
				.thenWaitUntil(bankOf(helper, a.get(0), 2)) // 80 % again by a split
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, automations().find(rule.get()).orElseThrow().runs() == 0, "fired on a split");
					storage(helper, a.get(0)).restore(20_000, 0);
					storage(helper, a.get(1)).restore(20_000, 0); // a real fall to 20 %
				})
				.thenWaitUntil(() -> check(helper, automations().find(rule.get()).orElseThrow().runs() == 1, "the real crossing did not fire"))
				.thenIdle(10)
				.thenExecute(() -> {
					check(helper, automations().find(rule.get()).orElseThrow().runs() == 1, "fired more than once for one crossing");
					cleanup(me);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ energy: modes only, limits kept

	/**
	 * A bank action changes modes only: the grid then applies the bank's limits. Off: a generator delivers
	 * nothing to it; charge only: it takes the generator's 128 FE/t, never more, in one storage call per tick.
	 */
	@GameTest(maxTicks = 200)
	public void bankActionsChangeModesNotTransfers(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos gen = p(1, 1, 0);
		TestPower.generator(helper, gen);
		List<BlockPos> row = List.of(p(1, 1, 1), p(1, 1, 2), p(1, 1, 3));
		place(helper, row);
		AtomicReference<UUID> off = new AtomicReference<>();
		AtomicReference<UUID> in = new AtomicReference<>();
		AtomicLong s0 = new AtomicLong();
		AtomicLong ops0 = new AtomicLong();
		AtomicLong t0 = new AtomicLong();
		helper.startSequence()
				.thenWaitUntil(bound(helper, row))
				.thenExecute(() -> own(helper, row, OwnershipState.KNOWN_OWNER, me))
				.thenIdle(2)
				.thenWaitUntil(bankOf(helper, row.get(0), 3))
				.thenExecute(run(me, "me", Automation.Action.bank(StorageMode.DISABLED), () -> id(helper, row.get(2)), Optional.empty(), off))
				.thenWaitUntil(ran(helper, off))
				.thenIdle(2)
				.thenExecute(() -> {
					EnergyWorld.Node n = energy().node(id(helper, row.get(0))).orElseThrow();
					check(helper, energy().status(n).storageNet() == 0, "an 'off' bank took " + energy().status(n).storageNet());
					check(helper, energy().status(energy().node(id(helper, gen)).orElseThrow()).produced() == 0, "the generator delivered to an 'off' bank");
				})
				.thenExecute(run(me, "me", Automation.Action.bank(StorageMode.INPUT_ONLY), () -> id(helper, row.get(1)), Optional.empty(), in))
				.thenWaitUntil(ran(helper, in))
				.thenWaitUntil(() -> check(helper, energy().status(energy().node(id(helper, row.get(0))).orElseThrow()).storageNet() == 128,
						"charge only: not taking the generator's 128 FE/t"))
				.thenExecute(() -> {
					EnergyWorld.BankView v = energy().bank(id(helper, row.get(0))).orElseThrow();
					s0.set(v.stored());
					ops0.set(v.storageOperations());
					t0.set(energy().lastReport().tick());
				})
				.thenIdle(20)
				.thenExecute(() -> {
					EnergyWorld.BankView v = energy().bank(id(helper, row.get(0))).orElseThrow();
					long ticks = energy().lastReport().tick() - t0.get();
					check(helper, v.stored() - s0.get() == 128 * ticks, "+" + (v.stored() - s0.get()) + " in " + ticks + " ticks (128 per tick)");
					check(helper, v.storageOperations() - ops0.get() == ticks, "storage calls " + (v.storageOperations() - ops0.get()) + " in " + ticks);
					cleanup(me);
				})
				.thenSucceed();
	}
}
