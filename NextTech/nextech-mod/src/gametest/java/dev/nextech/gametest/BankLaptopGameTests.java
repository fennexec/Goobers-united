package dev.nextech.gametest;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.core.device.OwnershipState;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.automation.Automation;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.energy.BankModes;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.energy.EnergyWorld.GroupStatus;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.DeviceManagerApp;
import dev.nextech.mod.laptop.EnergyApp;
import dev.nextech.mod.laptop.EnergySurvey;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.laptop.PowerMonitorApp;
import dev.nextech.mod.laptop.RedstoneAutomationApp;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Battery banks on the laptop (docs/BATTERY_BANKS.md §9, phase 6): making and editing a {@code BATTERY_BANK}
 * rule, the Device Manager's whole-bank control, and what the Energy, Devices and Power apps say about a bank.
 * Everything goes through the apps' own server side, where the client's actions arrive.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class BankLaptopGameTests {
	private static final BlockPos LAPTOP = new BlockPos(0, 1, 6);

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static EnergyWorld energy() {
		return NexTechRuntime.energy().orElseThrow();
	}

	private static DeviceId id(GameTestHelper helper, BlockPos rel) {
		Optional<DeviceId> id = helper.getBlockEntity(rel, DeviceHostBlockEntity.class).deviceId();
		check(helper, id.isPresent(), "host at " + rel + " not bound yet");
		return id.get();
	}

	private static StorageMode mode(GameTestHelper helper, BlockPos rel) {
		return helper.getBlockEntity(rel, BatteryBlockEntity.class).mode();
	}

	private static SimpleEnergyStorage storage(GameTestHelper helper, BlockPos rel) {
		return (SimpleEnergyStorage) helper.getBlockEntity(rel, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow();
	}

	private static void owned(GameTestHelper helper, UUID owner, List<BlockPos> cells) {
		for (BlockPos c : cells) {
			helper.setBlock(c, EnergyContent.BATTERY);
			helper.getBlockEntity(c, DeviceHostBlockEntity.class).setPendingOwner(owner);
		}
		helper.setBlock(LAPTOP, NetworkContent.LAPTOP);
		helper.getBlockEntity(LAPTOP, DeviceHostBlockEntity.class).setPendingOwner(owner);
	}

	private static List<BlockPos> line(int n) {
		List<BlockPos> out = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			out.add(new BlockPos(1 + i, 1, 2));
		}
		return out;
	}

	private static Runnable bankOf(GameTestHelper helper, BlockPos rel, int n, GroupStatus status) {
		return () -> {
			id(helper, LAPTOP);
			check(helper, energy().bank(id(helper, rel)).filter(b -> b.members().size() == n && b.status() == status).isPresent(), "no " + status + " bank of " + n);
		};
	}

	private static AppSession session(GameTestHelper helper, ServerPlayer player, String app) {
		return new AppSession(player, helper.getBlockEntity(LAPTOP, LaptopBlockEntity.class), app);
	}

	private static void act(AppSession s, String app, String action, Map<String, String> fields) {
		LaptopApps.find(app).orElseThrow().act(s, action, fields);
	}

	private static String view(AppSession s, String app) {
		AppView view = LaptopApps.find(app).orElseThrow().view(s);
		StringBuilder out = new StringBuilder(view.title()).append('\n');
		for (AppView.Line line : view.lines()) {
			line.spans().forEach(x -> out.append(x.text()));
			line.buttons().forEach(b -> out.append(" [").append(b.label()).append(b.enabled() ? "" : "-").append(']'));
			out.append('\n');
		}
		return out.toString();
	}

	private static long count(String text, String part) {
		return text.lines().filter(l -> l.contains(part)).count();
	}

	private static void cleanup(UUID owner) {
		Automations a = Automations.get().orElseThrow();
		a.of(owner).forEach(x -> a.delete(x.id()));
	}

	/** A bank rule is made, runs on every cell, is edited to another mode and to a per-cell action; a stranger can do none of it. */
	@GameTest(maxTicks = 200)
	public void bankRulesAreMadeAndEditedInTheAutomateApp(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		List<BlockPos> row = line(4);
		owned(helper, me, row);
		String app = RedstoneAutomationApp.ID;
		AtomicReference<AppSession> s = new AtomicReference<>();
		AtomicReference<UUID> rule = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bankOf(helper, row.get(0), 4, GroupStatus.COMPLETE))
				.thenExecute(() -> {
					s.set(session(helper, owner, app));
					act(s.get(), app, "new", Map.of());
					act(s.get(), app, "action:BATTERY_BANK", Map.of());
					String pick = view(s.get(), app);
					check(helper, pick.contains("Pick a cell of the battery bank") && count(pick, "(bank of 4, now normal)") == 1 && count(pick, "[Use]") == 1,
							"one row for the bank:\n" + pick);
					act(s.get(), app, "target:" + id(helper, row.get(2)).uuid(), Map.of());
					act(s.get(), app, "bmode:INPUT_ONLY", Map.of());
					String edit = view(s.get(), app);
					check(helper, edit.contains("(bank of 4, now normal)") && edit.contains("Set whole bank to") && edit.contains("[Bank ▸]") && edit.contains("[Charge-]"),
							"the edit page:\n" + edit);
					act(s.get(), app, "mode:ONCE", Map.of());
					act(s.get(), app, "save", Map.of("time", "+5"));
					check(helper, s.get().feedbackOk(), "save: " + s.get().feedback());
					Automation a = Automations.get().orElseThrow().of(me).getFirst();
					rule.set(a.id());
					check(helper, a.act().equals(Automation.Action.bank(StorageMode.INPUT_ONLY)) && a.target().equals(id(helper, row.get(2))), "stored: " + a);
					// a stranger: not the rule, not the bank
					AppSession theirs = session(helper, stranger, app);
					act(theirs, app, "edit:" + a.id(), Map.of());
					check(helper, !theirs.feedbackOk() && theirs.selection() == null, "a stranger edits the rule");
					act(theirs, app, "new", Map.of());
					act(theirs, app, "action:BATTERY_BANK", Map.of());
					act(theirs, app, "target:" + id(helper, row.get(0)).uuid(), Map.of());
					check(helper, !theirs.feedbackOk(), "a stranger targets the bank");
					act(theirs, app, "save", Map.of("time", "+5"));
					check(helper, !theirs.feedbackOk() && Automations.get().orElseThrow().of(stranger.getUUID()).isEmpty(), "a stranger saved a bank rule");
				})
				.thenWaitUntil(() -> check(helper, Automations.get().orElseThrow().find(rule.get()).orElseThrow().runs() == 1, "not run yet"))
				.thenExecute(() -> {
					row.forEach(c -> check(helper, mode(helper, c) == StorageMode.INPUT_ONLY, c + " was not set"));
					String list = view(s.get(), app);
					check(helper, list.contains("set whole bank charge only (bank of 4, now charge only)") && list.contains("last: bank of 4 cells set to charge only"),
							"the list:\n" + list);
					// edit: another mode, then another kind; the cell stays the target
					act(s.get(), app, "edit:" + rule.get(), Map.of());
					act(s.get(), app, "bmode:DISABLED", Map.of());
					act(s.get(), app, "save", Map.of("time", "+20000"));
					Automation a = Automations.get().orElseThrow().find(rule.get()).orElseThrow();
					check(helper, a.act().equals(Automation.Action.bank(StorageMode.DISABLED)), "edited: " + a.act());
					act(s.get(), app, "edit:" + rule.get(), Map.of());
					act(s.get(), app, "action:BATTERY", Map.of());
					String cell = view(s.get(), app);
					check(helper, cell.contains("Set this cell to"), "the per-cell action says so:\n" + cell);
					act(s.get(), app, "save", Map.of("time", "+20000"));
					a = Automations.get().orElseThrow().find(rule.get()).orElseThrow();
					check(helper, a.act().equals(Automation.Action.battery(StorageMode.DISABLED)) && a.target().equals(id(helper, row.get(2))), "to per cell: " + a);
					cleanup(me);
				})
				.thenSucceed();
	}

	/** "Set this cell" sets one cell, "Set whole bank" all; a changed or partly loaded bank, a stranger and a forged request set nothing. */
	@GameTest(maxTicks = 200)
	public void theDeviceManagerSetsACellOrTheWholeBank(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		List<BlockPos> row = line(4);
		owned(helper, owner.getUUID(), row);
		String app = DeviceManagerApp.ID;
		AtomicReference<AppSession> s = new AtomicReference<>();
		AtomicReference<String> shown = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(bankOf(helper, row.get(0), 4, GroupStatus.COMPLETE))
				.thenExecute(() -> {
					storage(helper, row.get(1)).restore(40_000, 0);
					s.set(session(helper, owner, app));
					check(helper, count(view(s.get(), app), "loaded, bank of 4") == 4, "the list tags the cells:\n" + view(s.get(), app));
					act(s.get(), app, "open:" + id(helper, row.get(0)).uuid(), Map.of());
					String page = view(s.get(), app);
					check(helper, page.contains("This cell: ") && page.contains("Bank (4 cells): ") && page.contains("(10%)") && page.contains("Set whole bank: normal")
							&& page.contains("Cells of this bank") && count(page, "[Open]") == 3, "the cell's page:\n" + page);
					act(s.get(), app, "bat:OUTPUT_ONLY", Map.of());
					check(helper, mode(helper, row.get(0)) == StorageMode.OUTPUT_ONLY && mode(helper, row.get(1)) == StorageMode.BOTH, "this cell only");
					check(helper, view(s.get(), app).contains("Set whole bank: mixed modes"), "mixed modes");
					String print = BankModes.fingerprint(energy().bank(id(helper, row.get(0))).orElseThrow().members());
					shown.set("bank:DISABLED:" + print);
					AppSession theirs = session(helper, stranger, app);
					act(theirs, app, "open:" + id(helper, row.get(0)).uuid(), Map.of());
					check(helper, !view(theirs, app).contains("Set whole bank"), "a stranger is offered the bank");
					act(theirs, app, shown.get(), Map.of());
					check(helper, !theirs.feedbackOk() && mode(helper, row.get(1)) == StorageMode.BOTH, "a stranger set the bank: " + theirs.feedback());
					act(s.get(), app, "bank:DISABLED", Map.of());
					check(helper, !s.get().feedbackOk() && mode(helper, row.get(1)) == StorageMode.BOTH, "a request that names no bank was run");
					act(s.get(), app, "bank:INPUT_ONLY:" + print, Map.of());
					check(helper, s.get().feedbackOk() && s.get().feedback().equals("Bank of 4 cells set to charge only"), "set: " + s.get().feedback());
					row.forEach(c -> check(helper, mode(helper, c) == StorageMode.INPUT_ONLY, c + " not set"));
					helper.setBlock(row.get(3), Blocks.AIR);
				})
				.thenWaitUntil(bankOf(helper, row.get(0), 3, GroupStatus.COMPLETE))
				.thenExecute(() -> {
					act(s.get(), app, shown.get(), Map.of()); // the page still showed four cells
					check(helper, !s.get().feedbackOk() && s.get().feedback().contains("now 3 cells"), "a changed bank: " + s.get().feedback());
					check(helper, mode(helper, row.get(0)) == StorageMode.INPUT_ONLY, "a changed bank was set");
					NexTechRuntime.devices().orElseThrow().hostUnloaded(helper.getLevel(), helper.getBlockEntity(row.get(2), DeviceHostBlockEntity.class));
				})
				.thenWaitUntil(bankOf(helper, row.get(0), 2, GroupStatus.PARTIAL))
				.thenExecute(() -> {
					String page = view(s.get(), app);
					check(helper, page.contains("Loaded cells (2; more may be unloaded): ") && page.contains("cannot be set now: bank partly unloaded")
							&& !page.contains("Set whole bank"), "partly loaded:\n" + page);
					act(s.get(), app, "bank:DISABLED:" + BankModes.fingerprint(energy().bank(id(helper, row.get(0))).orElseThrow().members()), Map.of());
					check(helper, !s.get().feedbackOk() && mode(helper, row.get(0)) == StorageMode.INPUT_ONLY, "a partly loaded bank was set");
					NexTechRuntime.queueHost(helper.getBlockEntity(row.get(2), DeviceHostBlockEntity.class));
				})
				.thenIdle(2)
				.thenSucceed();
	}

	/** The Energy and Power apps list a bank once and count its exchange once; a cell without a cable of its own is not "unconnected". */
	@GameTest(maxTicks = 200)
	public void theEnergyAppsShowABankAsOne(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		List<BlockPos> row = line(3);
		owned(helper, owner.getUUID(), row);
		BlockPos gen = new BlockPos(0, 1, 2); // touches only the first cell
		TestPower.generator(helper, gen);
		helper.startSequence()
				.thenWaitUntil(bankOf(helper, row.get(0), 3, GroupStatus.COMPLETE))
				.thenWaitUntil(() -> check(helper, energy().status(energy().node(id(helper, row.get(2))).orElseThrow()).storageNet() == 128, "not charging yet"))
				.thenExecute(() -> {
					EnergySurvey survey = EnergySurvey.of(helper.getBlockEntity(LAPTOP, LaptopBlockEntity.class));
					check(helper, survey.storageFlow() == 128, "a bank of 3 counted as " + survey.storageFlow() + " FE/t of charging");
					AppSession s = session(helper, owner, EnergyApp.ID);
					act(s, EnergyApp.ID, "page:devices", Map.of());
					String list = view(s, EnergyApp.ID);
					check(helper, count(list, "Battery bank ") == 1 && list.contains("3 cells, ") && list.contains("charging +128 FE/t") && count(list, "Battery ") == 1,
							"the list:\n" + list);
					act(s, EnergyApp.ID, "device:" + id(helper, row.get(2)).uuid() + "|devices", Map.of());
					String page = view(s, EnergyApp.ID);
					check(helper, page.contains("This cell ") && page.contains("Bank (3 cells): ") && page.contains("The bank is charging +128 FE/t")
							&& count(page, "[Open]") == 2, "the far cell's page:\n" + page);
					check(helper, !page.contains("nothing is connected") && !page.contains("Not connected"), "the far cell is called unconnected:\n" + page);
					String power = view(session(helper, owner, PowerMonitorApp.ID), PowerMonitorApp.ID);
					check(helper, count(power, "Battery bank") == 1 && power.contains("(3 cells)") && count(power, "charging +128") == 1, "Power Monitor:\n" + power);
				})
				.thenSucceed();
	}

	/** An oversized group: every cell listed by itself and tagged, the bank control absent, a bank rule saved with a warning. */
	@GameTest(maxTicks = 200, environment = "nextech-gametest:isolated_bank_oversized")
	public void oversizedGroupsAreShownAsSingleCells(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		List<BlockPos> cells = new ArrayList<>();
		for (int i = 0; i < 65; i++) {
			cells.add(new BlockPos(1 + i % 5, 1 + i / 25, 1 + i / 5 % 5));
		}
		owned(helper, owner.getUUID(), cells);
		helper.startSequence()
				.thenWaitUntil(() -> {
					id(helper, LAPTOP);
					cells.forEach(c -> check(helper, energy().groupStatus(id(helper, c)) == GroupStatus.OVERSIZED, "not OVERSIZED yet"));
				})
				.thenExecute(() -> {
					AppSession dm = session(helper, owner, DeviceManagerApp.ID);
					check(helper, count(view(dm, DeviceManagerApp.ID), "loaded, oversized group") == 65, "tags");
					act(dm, DeviceManagerApp.ID, "open:" + id(helper, cells.get(0)).uuid(), Map.of());
					String page = view(dm, DeviceManagerApp.ID);
					check(helper, page.contains("Oversized group: more than 64") && !page.contains("Set whole bank"), "the page:\n" + page);
					String app = RedstoneAutomationApp.ID;
					AppSession s = session(helper, owner, app);
					act(s, app, "new", Map.of());
					act(s, app, "action:BATTERY_BANK", Map.of());
					check(helper, view(s, app).contains("(battery group too large)"), "the pick list says why");
					act(s, app, "target:" + id(helper, cells.get(0)).uuid(), Map.of());
					act(s, app, "save", Map.of("time", "20000"));
					check(helper, s.feedbackOk() && s.feedback().contains("skipped while: battery group too large"), "save: " + s.feedback());
					cleanup(owner.getUUID());
				})
				.thenSucceed();
	}
}
