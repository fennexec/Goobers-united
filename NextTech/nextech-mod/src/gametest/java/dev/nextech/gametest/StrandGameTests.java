package dev.nextech.gametest;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.BatteryClaim;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.EnergyDeviceTypes;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.state.BatteryClaims;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import dev.nextech.mod.energy.EnergyDescriber;
import dev.nextech.mod.energy.EnergyStorageState;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.energy.StrandedEnergy;
import dev.nextech.mod.energy.StrandedEnergy.StrandClass;
import dev.nextech.mod.platform.Ids;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Operator recovery of stranded battery energy (docs/BATTERY_BANKS.md §10, §12 G): classification, the
 * refusals, a reclaim in one step with its marker, and no chunk loads. Alone in its batch: chunk loads and
 * the listing are world-wide.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class StrandGameTests {
	private static final String ALONE = "nextech-gametest:isolated_strand";
	private static final AtomicLong LOADS = new AtomicLong();
	private static boolean counting;

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static DeviceManager devices() {
		return NexTechRuntime.devices().orElseThrow();
	}

	private static EnergyWorld energy() {
		return NexTechRuntime.energy().orElseThrow();
	}

	/** Runs a command; every one must load no chunk (a forced load would fire the event before the command returns). */
	private static String run(GameTestHelper helper, ServerPlayer as, String command) {
		if (!counting) {
			counting = true;
			ServerChunkEvents.CHUNK_LOAD.register((level, chunk) -> LOADS.incrementAndGet());
		}
		long loads = LOADS.get();
		List<String> out = new ArrayList<>();
		MinecraftServer server = helper.getLevel().getServer();
		CommandSource sink = new CommandSource() {
			@Override
			public void sendSystemMessage(Component c) {
				out.add(c.getString());
			}

			@Override
			public boolean acceptsSuccess() {
				return true;
			}

			@Override
			public boolean acceptsFailure() {
				return true;
			}

			@Override
			public boolean shouldInformAdmins() {
				return false;
			}
		};
		CommandSourceStack source = (as == null ? server.createCommandSourceStack() : as.createCommandSourceStack().withPermission(2)).withSource(sink);
		server.getCommands().performPrefixedCommand(source, "nextech energy " + command);
		check(helper, LOADS.get() == loads, "chunks were loaded by: " + command);
		return String.join("\n", out);
	}

	/** The listing's line about a device, from whichever page has it ("" if none). */
	private static String listed(GameTestHelper helper, String kind, DeviceId id) {
		for (int page = 1; ; page++) {
			String out = run(helper, null, "strand list " + kind + " " + page);
			String line = out.lines().filter(l -> l.startsWith(id.toString())).findFirst().orElse("");
			if (!line.isEmpty() || !out.contains("Page " + page + " of ") || out.contains("Page " + page + " of " + page + "\n")) {
				return line;
			}
		}
	}

	private static long stored(DeviceId id) {
		return devices().states().get(id, BatteryBlockEntity.STATE).stored();
	}

	/**
	 * A cell whose chunk goes away: LIVE is refused; in the tick it unloads too (the live charge is not written yet);
	 * then DORMANT needs --uncertain and --confirm. The claim holds the energy, the record none, a second reclaim is
	 * refused, and the cell that loads again is empty and says why. Charged again, it is an ordinary cell.
	 */
	@GameTest(maxTicks = 200, environment = ALONE)
	public void aDormantCellIsReclaimedOnlyWhenTheOperatorInsists(GameTestHelper helper) {
		BlockPos cell = new BlockPos(1, 1, 1);
		helper.setBlock(cell, EnergyContent.BATTERY);
		ServerPlayer operator = helper.makeMockServerPlayerInLevel();
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicReference<BatteryClaims.Claim> claim = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(() -> {
					DeviceId d = helper.getBlockEntity(cell, DeviceHostBlockEntity.class).deviceId().orElse(null);
					check(helper, d != null && energy().node(d).isPresent(), "not in the grid yet");
					id.set(d);
				})
				.thenExecute(() -> {
					helper.getBlockEntity(cell, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE)
							.map(dev.nextech.core.energy.SimpleEnergyStorage.class::cast).orElseThrow().restore(12_345, 0);
					helper.getBlockEntity(cell, BatteryBlockEntity.class).setMode(StorageMode.INPUT_ONLY);
					check(helper, run(helper, null, "strand reclaim " + id.get() + " --uncertain --confirm").contains("it is LIVE"), "LIVE was not refused");
					check(helper, listed(helper, "dormant", id.get()).isEmpty() && listed(helper, "orphaned", id.get()).isEmpty(), "a LIVE cell is listed");
					devices().hostUnloaded(helper.getLevel(), helper.getBlockEntity(cell, DeviceHostBlockEntity.class));
					String now = run(helper, null, "strand reclaim " + id.get() + " --uncertain --confirm");
					check(helper, now.contains("only now") && devices().states().claims().reclaimedInto(id.get()).isEmpty(), "in the tick it unloads: " + now);
				})
				.thenIdle(2)
				.thenExecute(() -> {
					String list = listed(helper, "dormant", id.get());
					check(helper, list.startsWith(id.get() + " DORMANT 12,345 FE charge only"), "list: " + list);
					check(helper, run(helper, null, "strand reclaim " + id.get() + " --confirm").contains("add --uncertain") && stored(id.get()) == 12_345, "DORMANT without --uncertain");
					String dry = run(helper, null, "strand reclaim " + id.get() + " --uncertain");
					check(helper, dry.contains("UNCERTAIN") && dry.contains("Dry run: would move 12,345 FE") && stored(id.get()) == 12_345, "dry run: " + dry);
					String done = run(helper, operator, "strand reclaim " + id.get() + " --uncertain --confirm");
					BatteryClaims claims = devices().states().claims();
					claim.set(claims.get(claims.reclaimedInto(id.get()).orElseThrow()).orElseThrow());
					check(helper, done.contains("Reclaimed 12,345 FE") && claim.get().stored() == 12_345 && claim.get().mode() == StorageMode.INPUT_ONLY
							&& claim.get().state() == BatteryClaims.State.ISSUED && claim.get().source().equals(id.get()), "reclaim: " + done + " " + claim.get());
					EnergyStorageState left = devices().states().get(id.get(), BatteryBlockEntity.STATE);
					check(helper, left.stored() == 0 && left.mode() == StorageMode.INPUT_ONLY, "the record keeps its mode and no energy: " + left);
					ItemStack item = operator.getInventory().getItem(operator.getInventory().findSlotMatchingItem(claimed(claim.get())));
					check(helper, item.get(EnergyContent.BATTERY_CLAIM).claim().equals(claim.get().id()), "the operator has the item");
					check(helper, run(helper, null, "strand reclaim " + id.get() + " --uncertain --confirm").contains("already reclaimed into claim " + claim.get().id()),
							"a second reclaim was not refused");
					BatteryClaims again = DeviceStateSavedData.parse(devices().states().write()).claims();
					check(helper, again.reclaimedInto(id.get()).equals(claims.reclaimedInto(id.get())), "the marker does not survive a save");
					NexTechRuntime.queueHost(helper.getBlockEntity(cell, DeviceHostBlockEntity.class));
				})
				.thenWaitUntil(() -> check(helper, energy().node(id.get()).isPresent(), "not loaded again yet"))
				.thenExecute(() -> {
					List<String> lines = EnergyDescriber.node(energy(), energy().node(id.get()).orElseThrow());
					check(helper, lines.contains("battery: 0 / 100000 FE") && lines.contains("charge reclaimed into claim " + claim.get().id() + " by an operator"),
							"inspection: " + lines);
					helper.getBlockEntity(cell, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE)
							.map(dev.nextech.core.energy.SimpleEnergyStorage.class::cast).orElseThrow().restore(10, 0);
					energy().flushAll();
					check(helper, devices().states().claims().reclaimedInto(id.get()).isEmpty(), "charged again, the marker stays");
					devices().states().claims().purge(claim.get().id());
				})
				.thenSucceed();
	}

	private static ItemStack claimed(BatteryClaims.Claim c) {
		ItemStack s = new ItemStack(EnergyContent.BATTERY);
		s.set(EnergyContent.BATTERY_CLAIM, new BatteryClaim(c.id(), c.stored(), c.mode()));
		return s;
	}

	/**
	 * ORPHANED by evidence (S2: the redemption was saved, the destination block was not): the known position is in a
	 * loaded chunk and no block there holds the id, so --confirm alone is enough. Without any known position, or with
	 * one in an unloaded chunk, the record is DORMANT and the listing names the chunk.
	 */
	@GameTest(maxTicks = 100, environment = ALONE)
	public void orphanedNeedsEvidenceFromALoadedChunk(GameTestHelper helper) {
		DeviceId orphan = new DeviceId(UUID.randomUUID());
		DeviceId far = new DeviceId(UUID.randomUUID());
		DeviceId nowhere = new DeviceId(UUID.randomUUID());
		DeviceManager m = devices();
		for (DeviceId d : List.of(orphan, far, nowhere)) {
			m.states().put(d, BatteryBlockEntity.STATE, new EnergyStorageState(700, 5, StorageMode.BOTH));
		}
		DeviceLocation here = Ids.location(helper.getLevel().dimension(), helper.absolutePos(new BlockPos(3, 3, 3)));
		DeviceLocation away = Ids.location(helper.getLevel().dimension(), new BlockPos(12_000_000, 10, 12_000_000));
		List<UUID> tombs = new ArrayList<>();
		for (DeviceId d : List.of(orphan, far)) {
			UUID c = UUID.randomUUID();
			tombs.add(c);
			DeviceLocation at = d.equals(orphan) ? here : away;
			m.states().claims().issue(new BatteryClaims.Claim(c, BatteryClaims.State.ISSUED, 700, 5, StorageMode.BOTH, EnergyDeviceTypes.BATTERY.id(),
					new DeviceId(UUID.randomUUID()), at, null, 0, null, null, null));
			m.states().claims().redeem(c, d, at, 0);
		}
		MinecraftServer server = helper.getLevel().getServer();
		check(helper, StrandedEnergy.classify(server, m, orphan).kind() == StrandClass.ORPHANED, "evidence from a loaded chunk");
		check(helper, StrandedEnergy.classify(server, m, nowhere).kind() == StrandClass.DORMANT, "a missing record alone is DORMANT");
		String list = listed(helper, "dormant", far);
		check(helper, list.contains("loading chunk 750000 750000"), "the deciding chunk is named: " + list);
		check(helper, !listed(helper, "orphaned", orphan).isEmpty() && listed(helper, "orphaned", far).isEmpty(), "the classes are listed apart");
		check(helper, run(helper, null, "strand reclaim " + orphan).contains("Dry run") && stored(orphan) == 700, "without --confirm");
		String done = run(helper, null, "strand reclaim " + orphan + " --confirm");
		UUID claim = m.states().claims().reclaimedInto(orphan).orElseThrow();
		check(helper, done.contains("claims give " + claim) && stored(orphan) == 0 && m.states().claims().get(claim).orElseThrow().remainder() == 5, "from the console: " + done);
		for (DeviceId d : List.of(orphan, far, nowhere)) {
			m.states().remove(d);
		}
		tombs.forEach(m.states().claims()::purge);
		m.states().claims().purge(claim);
		helper.succeed();
	}
}
