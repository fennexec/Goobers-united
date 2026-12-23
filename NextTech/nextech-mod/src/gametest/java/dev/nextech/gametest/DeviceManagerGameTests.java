package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.LaptopState;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.TerminalBlockEntity;
import dev.nextech.mod.content.network.TerminalState;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.DeviceManagerApp;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The Device Manager laptop app against a real world: its inventory and pages, terminal channel and
 * key, laptop hostname; every change checked on the server (scope, loaded, supported setting,
 * owner or operator), persisted in the device state store, and nothing said about unloaded devices
 * beyond "unloaded".
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class DeviceManagerGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static DeviceManager devices() {
		return NexTechRuntime.devices().orElseThrow();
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

	private static String text(AppView view) {
		StringBuilder out = new StringBuilder(view.title()).append('\n');
		for (AppView.Line line : view.lines()) {
			line.spans().forEach(s -> out.append(s.text()));
			line.buttons().forEach(b -> out.append(" [").append(b.label()).append(b.enabled() ? "" : " (off)").append(']'));
			out.append('\n');
		}
		return out.toString();
	}

	/** What the store would write to disk and read back. */
	private static DeviceStateSavedData reloaded() {
		return DeviceStateSavedData.parse(devices().states().write());
	}

	private static LaptopApp app() {
		return LaptopApps.find(DeviceManagerApp.ID).orElseThrow();
	}

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_apps")
	public void deviceManagerConfiguresTerminalsAndLaptopsForTheirOwnerOnly(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		ServerPlayer operator = helper.makeMockServerPlayerInLevel();
		BlockPos laptop = new BlockPos(1, 1, 1);
		BlockPos terminal = new BlockPos(3, 1, 1);
		BlockPos other = new BlockPos(5, 1, 1);
		BlockPos generator = new BlockPos(3, 1, 4);
		BlockPos cable = new BlockPos(4, 1, 4);
		BlockPos foreign = new BlockPos(6, 1, 6);
		AtomicReference<DeviceId> l = new AtomicReference<>();
		AtomicReference<DeviceId> t = new AtomicReference<>();
		AtomicReference<DeviceId> o = new AtomicReference<>();
		AtomicReference<DeviceId> g = new AtomicReference<>();
		AtomicReference<DeviceId> f = new AtomicReference<>();
		owned(helper, laptop, NetworkContent.LAPTOP, owner.getUUID());
		TestPower.generator(helper, terminal.below());
		owned(helper, terminal, NetworkContent.TERMINAL, owner.getUUID());
		owned(helper, other, NetworkContent.LAPTOP, owner.getUUID());
		owned(helper, generator, EnergyContent.GENERATOR, owner.getUUID());
		owned(helper, cable, EnergyContent.COPPER_CABLE, owner.getUUID());
		owned(helper, foreign, NetworkContent.TERMINAL, stranger.getUUID()); // not the laptop owner's
		// level 2, as a real server's default operator (the GameTest server's own default is 0)
		helper.getLevel().getServer().getPlayerList().op(new NameAndId(operator.getGameProfile()), Optional.of(2), Optional.empty());
		helper.startSequence()
				.thenWaitUntil(bound(helper, laptop, l))
				.thenWaitUntil(bound(helper, terminal, t))
				.thenWaitUntil(bound(helper, other, o))
				.thenWaitUntil(bound(helper, generator, g))
				.thenWaitUntil(bound(helper, foreign, f))
				.thenWaitUntil(() -> check(helper, devices().find(t.get()).flatMap(DeviceInfo::owner).equals(Optional.of(owner.getUUID())), "owned"))
				.thenExecute(() -> {
					LaptopBlockEntity lap = helper.getBlockEntity(laptop, LaptopBlockEntity.class);
					lap.setCharge(LaptopBlockEntity.CAPACITY);
					check(helper, lap.switchOn(), "the laptop starts");
					check(helper, LaptopApps.all().stream().anyMatch(a -> a.id().equals(DeviceManagerApp.ID) && a.title().equals("Devices")),
							"Device Manager is registered");
					AppSession mine = new AppSession(owner, lap, DeviceManagerApp.ID);
					AppSession theirs = new AppSession(stranger, lap, DeviceManagerApp.ID);
					AppSession ops = new AppSession(operator, lap, DeviceManagerApp.ID);
					LaptopApp app = app();
					TerminalBlockEntity term = helper.getBlockEntity(terminal, TerminalBlockEntity.class);
					LaptopBlockEntity second = helper.getBlockEntity(other, LaptopBlockEntity.class);

					// 1. inventory: the owner's devices, cables are no devices, the stranger's terminal absent
					String list = text(app.view(mine));
					check(helper, list.contains("Terminal") && list.contains("Laptop") && list.contains("Generator")
							&& !list.contains("cables") && !list.contains("Copper Cable"), "inventory:\n" + list);
					check(helper, list.split("Terminal", -1).length == 2, "only the owner's terminal is listed:\n" + list);

					// 2. a forged or foreign id cannot be opened
					app.act(mine, "open:" + UUID.randomUUID(), Map.of());
					check(helper, mine.selection() == null && !mine.feedbackOk(), "a forged id is refused");
					app.act(mine, "open:" + f.get().uuid(), Map.of());
					check(helper, mine.selection() == null && !mine.feedbackOk(), "another player's device is not in scope");

					// 3. terminal page and settings
					app.act(mine, "open:" + t.get().uuid(), Map.of());
					String page = text(app.view(mine));
					check(helper, page.contains("Redstone channel 0") && page.contains("Wireless key none"), page);
					app.act(mine, "term:channel", Map.of("channel", "7"));
					check(helper, term.settings().channel() == 7 && reloaded().get(t.get(), TerminalState.SPEC).channel() == 7,
							"channel 7 set and persisted: " + mine.feedback());
					app.act(mine, "term:channel:8", Map.of());
					check(helper, term.settings().channel() == 8, "the + button sets 8");
					for (String bad : new String[] {"16", "-1", "seven", ""}) {
						app.act(mine, "term:channel", Map.of("channel", bad));
						check(helper, !mine.feedbackOk() && term.settings().channel() == 8, "channel \"" + bad + "\" is refused and changes nothing");
					}
					app.act(mine, "term:key", Map.of("key", "copper"));
					check(helper, term.settings().wifiKey().equals(Optional.of("copper"))
							&& reloaded().get(t.get(), TerminalState.SPEC).wifiKey().equals(Optional.of("copper")), "key set and persisted");
					check(helper, !text(app.view(mine)).contains("copper") && text(app.view(mine)).contains("set (hidden)"), "the key is not shown");
					for (String bad : new String[] {"", "   ", "x".repeat(65)}) {
						app.act(mine, "term:key", Map.of("key", bad));
						check(helper, !mine.feedbackOk() && term.settings().wifiKey().equals(Optional.of("copper")), "a bad key is refused: " + bad.length());
					}

					// 4. permissions: the stranger may look but not change; an operator may change
					app.act(theirs, "open:" + t.get().uuid(), Map.of());
					check(helper, text(app.view(theirs)).contains("Read only"), "read only for the stranger");
					app.act(theirs, "term:channel", Map.of("channel", "3"));
					check(helper, !theirs.feedbackOk() && term.settings().channel() == 8, "the stranger is refused: " + theirs.feedback());
					app.act(theirs, "term:clearkey", Map.of());
					check(helper, term.settings().wifiKey().isPresent(), "the stranger cannot clear the key");
					app.act(ops, "open:" + t.get().uuid(), Map.of());
					app.act(ops, "term:channel", Map.of("channel", "3"));
					check(helper, ops.feedbackOk() && term.settings().channel() == 3, "an operator may: " + ops.feedback());
					app.act(mine, "term:clearkey", Map.of());
					check(helper, term.settings().wifiKey().isEmpty() && reloaded().get(t.get(), TerminalState.SPEC).wifiKey().isEmpty(), "key cleared");

					// 5. unsupported settings are refused, whatever the client sends
					app.act(mine, "lap:rename", Map.of("hostname", "nope"));
					check(helper, !mine.feedbackOk() && mine.feedback().contains("does not have that setting"), "no hostname on a terminal");
					app.act(mine, "open:" + g.get().uuid(), Map.of());
					check(helper, text(app.view(mine)).contains("Fuel"), "generator page");
					app.act(mine, "term:channel", Map.of("channel", "5"));
					check(helper, !mine.feedbackOk() && mine.feedback().contains("does not have that setting"), "no channel on a generator");
					app.act(mine, "anything", Map.of());
					check(helper, !mine.feedbackOk(), "an unknown action is refused");

					// 6. laptop hostname: the Status tab's rule
					app.act(mine, "open:" + o.get().uuid(), Map.of());
					check(helper, text(app.view(mine)).contains("Hostname"), "laptop page");
					app.act(mine, "lap:rename", Map.of("hostname", "lab-2"));
					check(helper, second.hostname().equals("lab-2") && reloaded().get(o.get(), LaptopState.SPEC).hostname().equals("lab-2"),
							"renamed and persisted: " + mine.feedback());
					app.act(mine, "lap:rename", Map.of("hostname", "   "));
					check(helper, !mine.feedbackOk() && second.hostname().equals("lab-2"), "an empty name is refused");
					app.act(mine, "lap:rename", Map.of("hostname", "x".repeat(40)));
					check(helper, second.hostname().equals("x".repeat(LaptopState.MAX_HOSTNAME)), "a long name is cut like on the Status tab");
					app.act(theirs, "back", Map.of());
					app.act(theirs, "open:" + o.get().uuid(), Map.of());
					app.act(theirs, "lap:rename", Map.of("hostname", "hijacked"));
					check(helper, !theirs.feedbackOk() && second.hostname().equals("x".repeat(LaptopState.MAX_HOSTNAME)), "the stranger cannot rename");
					check(helper, mine.selection().equals(o.get().uuid().toString()) && theirs.selection().equals(o.get().uuid().toString())
							&& ops.selection().equals(t.get().uuid().toString()), "each session keeps its own selection");

					// 7. the item path still works: a renamed Paper sets the same key
					String result = term.configure(owner, false, "paper-key");
					check(helper, result.contains("key set") && term.settings().wifiKey().equals(Optional.of("paper-key")), "Paper: " + result);

					// 8. a stale selection: the laptop it points at is gone
					helper.setBlock(other, Blocks.AIR);
				})
				.thenIdle(3)
				.thenExecute(() -> {
					LaptopBlockEntity lap = helper.getBlockEntity(laptop, LaptopBlockEntity.class);
					AppSession stale = new AppSession(owner, lap, DeviceManagerApp.ID);
					stale.select(o.get().uuid().toString());
					app().act(stale, "lap:rename", Map.of("hostname", "ghost"));
					check(helper, !stale.feedbackOk() && stale.selection() == null, "a stale selection is refused and dropped: " + stale.feedback());
					helper.getLevel().getServer().getPlayerList().deop(new NameAndId(operator.getGameProfile()));
				})
				.thenSucceed();
	}

	// Own batch: the chunk-unload hook acts on the whole chunk, which other tests of a batch may share.
	@GameTest(maxTicks = 300, environment = "nextech-gametest:chunk_isolated_devices")
	public void anUnloadedDeviceIsShownAsUnloadedAndCannotBeChanged(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		BlockPos laptop = new BlockPos(1, 1, 1);
		BlockPos terminal = new BlockPos(1, 1, 3);
		AtomicReference<DeviceId> t = new AtomicReference<>();
		AtomicReference<LaptopBlockEntity> lap = new AtomicReference<>();
		owned(helper, laptop, NetworkContent.LAPTOP, owner.getUUID());
		owned(helper, terminal, NetworkContent.TERMINAL, owner.getUUID());
		helper.startSequence()
				.thenWaitUntil(bound(helper, laptop, new AtomicReference<>()))
				.thenWaitUntil(bound(helper, terminal, t))
				.thenWaitUntil(() -> check(helper, devices().find(t.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE)), "active"))
				.thenExecute(() -> {
					lap.set(helper.getBlockEntity(laptop, LaptopBlockEntity.class));
					// The chunk-unload hook, as when the chunk unloads (the chunk itself stays; nothing is loaded by us)
					devices().chunkUnloaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(terminal)));
				})
				.thenExecuteAfter(1, () -> {
					check(helper, devices().find(t.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "dormant");
					AppSession session = new AppSession(owner, lap.get(), DeviceManagerApp.ID);
					String list = text(app().view(session));
					String row = list.lines().filter(x -> x.startsWith("Terminal")).findFirst().orElse("");
					check(helper, row.contains("unloaded") && !row.contains("NO POWER") && !row.contains("offline"),
							"shown as unloaded, not as unpowered or offline: " + row);
					app().act(session, "open:" + t.get().uuid(), Map.of());
					check(helper, text(app().view(session)).contains("Its chunk is not loaded"), "the page says so:\n" + text(app().view(session)));
					app().act(session, "term:channel", Map.of("channel", "9"));
					check(helper, !session.feedbackOk() && devices().states().get(t.get(), TerminalState.SPEC).channel() == 0,
							"nothing can be changed: " + session.feedback());
					check(helper, devices().find(t.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)),
							"looking at it did not reactivate (load) it");
					devices().chunkLoaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(terminal)));
				})
				.thenWaitUntil(() -> check(helper, devices().find(t.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE)), "back"))
				.thenSucceed();
	}
}
