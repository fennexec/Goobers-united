package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppSessions;
import dev.nextech.mod.laptop.DeviceManagerApp;
import dev.nextech.mod.laptop.PowerMonitorApp;
import dev.nextech.mod.sync.LaptopActions;
import dev.nextech.mod.sync.LaptopAppActionPayload;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The laptop desktop's server side: one app session per running window, the focused one's view
 * streamed, sessions ended by their window closing, by the screen closing, and by the sweep when
 * the laptop switches off, is removed or the player walks away. Requests only ever touch the
 * sender's own sessions.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class LaptopDesktopGameTests {
	private static final BlockPos LAPTOP = new BlockPos(1, 1, 1);
	private static final String POWER = PowerMonitorApp.ID;
	private static final String DEVICES = DeviceManagerApp.ID;

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static LaptopBlockEntity laptop(GameTestHelper helper) {
		return helper.getBlockEntity(LAPTOP, LaptopBlockEntity.class);
	}

	private static void send(GameTestHelper helper, ServerPlayer player, String app, String action) {
		LaptopActions.handleApp(player, new LaptopAppActionPayload(helper.absolutePos(LAPTOP), app, action, Map.of()));
	}

	private static ServerPlayer playerAt(GameTestHelper helper) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		BlockPos p = helper.absolutePos(LAPTOP.south(2));
		player.setPos(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
		return player;
	}

	private static Optional<AppSessions> sessions(ServerPlayer player) {
		return LaptopActions.sessions(player);
	}

	private static List<String> running(ServerPlayer player) {
		return sessions(player).map(s -> s.all().stream().map(AppSession::app).toList()).orElse(List.of());
	}

	private static Optional<String> active(ServerPlayer player) {
		return LaptopActions.session(player).map(AppSession::app);
	}

	/** Places the laptop, waits for its device id, charges it and starts it. */
	private static net.minecraft.gametest.framework.GameTestSequence started(GameTestHelper helper) {
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.setBlock(LAPTOP, NetworkContent.LAPTOP);
		return helper.startSequence()
				.thenWaitUntil(() -> {
					Optional<DeviceId> bound = helper.getBlockEntity(LAPTOP, DeviceHostBlockEntity.class).deviceId();
					check(helper, bound.isPresent(), "laptop not bound yet");
					id.set(bound.get());
				})
				.thenExecute(() -> {
					laptop(helper).setCharge(LaptopBlockEntity.CAPACITY);
					check(helper, laptop(helper).switchOn(), "the laptop starts");
				});
	}

	@GameTest(maxTicks = 200, environment = "nextech-gametest:isolated_desktop")
	public void theOpenWindowsAreKeptWhileItIsOn(GameTestHelper helper) {
		started(helper).thenExecute(() -> {
			ServerPlayer near = playerAt(helper);
			java.util.function.BiConsumer<ServerPlayer, String> desk = (p, text) -> LaptopActions.handle(p, new dev.nextech.mod.sync.LaptopActionPayload(
					helper.absolutePos(LAPTOP), dev.nextech.mod.sync.LaptopActionPayload.Action.DESK, Optional.empty(), 0, text));
			String layout = "local:messages|0|N|0;" + POWER + "|1|N|1";
			desk.accept(near, layout + ";no-such-app|2|N|2;rubbish");
			check(helper, laptop(helper).desk().equals(layout), "known windows are kept, the rest dropped: " + laptop(helper).desk());
			var registries = helper.getLevel().registryAccess();
			check(helper, laptop(helper).getUpdateTag(registries).getStringOr(LaptopBlockEntity.KEY_DESK, "").equals(layout), "clients get the layout");
			check(helper, laptop(helper).saveWithoutMetadata(registries).getStringOr(LaptopBlockEntity.KEY_DESK, "").equals(layout), "it is saved");
			near.setPos(near.getX() + 50, near.getY(), near.getZ());
			desk.accept(near, "");
			check(helper, laptop(helper).desk().equals(layout), "a player out of reach changes nothing");
			laptop(helper).switchOff("test");
			check(helper, laptop(helper).desk().isEmpty(), "shutting down clears the desktop");
			laptop(helper).setDesk(layout);
			check(helper, laptop(helper).desk().isEmpty(), "a laptop that is off keeps no windows");
			away(near);
		}).thenSucceed();
	}

	@GameTest(maxTicks = 200, environment = "nextech-gametest:isolated_desktop")
	public void eachWindowKeepsItsOwnSessionUntilItCloses(GameTestHelper helper) {
		AtomicReference<ServerPlayer> a = new AtomicReference<>();
		AtomicReference<ServerPlayer> b = new AtomicReference<>();
		AtomicReference<AppSession> powerSession = new AtomicReference<>();
		started(helper).thenExecute(() -> {
			a.set(playerAt(helper));
			b.set(playerAt(helper));
			ServerPlayer p = a.get();
			send(helper, p, POWER, LaptopAppActionPayload.OPEN);
			check(helper, running(p).equals(List.of(POWER)) && active(p).equals(Optional.of(POWER)), "opening a window starts its session: " + running(p));
			powerSession.set(LaptopActions.session(p).orElseThrow());
			powerSession.get().select("kept");
			send(helper, p, DEVICES, LaptopAppActionPayload.OPEN);
			check(helper, running(p).equals(List.of(POWER, DEVICES)), "a second window runs beside the first: " + running(p));
			check(helper, active(p).equals(Optional.of(DEVICES)), "the new window is the focused one");
			// Switching focus keeps each window's own state.
			send(helper, p, POWER, LaptopAppActionPayload.FOCUS);
			check(helper, active(p).equals(Optional.of(POWER)), "focus moves to the Power window");
			check(helper, LaptopActions.session(p).orElseThrow() == powerSession.get() && "kept".equals(powerSession.get().selection()),
					"refocusing a window keeps its session and selection");
			// A built-in window or the desktop takes the focus: no app view is streamed, nothing ends.
			send(helper, p, "", LaptopAppActionPayload.BLUR);
			check(helper, active(p).isEmpty() && running(p).size() == 2, "blur keeps both sessions: " + running(p));
			// A button press for a window brings its session to the front (the client only sends it from the focused one).
			send(helper, p, DEVICES, "not-an-action");
			check(helper, active(p).equals(Optional.of(DEVICES)), "an action goes to its own window's session");
			// Closing one window ends only its session.
			send(helper, p, DEVICES, LaptopAppActionPayload.CLOSE);
			check(helper, running(p).equals(List.of(POWER)) && active(p).isEmpty(), "closing a window ends its session: " + running(p));
			// Another player at the same laptop has sessions of their own.
			send(helper, b.get(), DEVICES, LaptopAppActionPayload.OPEN);
			check(helper, running(b.get()).equals(List.of(DEVICES)), "player B's window: " + running(b.get()));
			send(helper, b.get(), "", LaptopAppActionPayload.CLOSE_ALL);
			check(helper, running(b.get()).isEmpty(), "B closed their screen");
			check(helper, running(p).equals(List.of(POWER)), "B's requests never touch A's sessions: " + running(p));
			// Opening a window again starts afresh.
			send(helper, p, POWER, LaptopAppActionPayload.OPEN);
			check(helper, LaptopActions.session(p).orElseThrow() != powerSession.get(), "a new window gets a fresh session");
			send(helper, p, "", LaptopAppActionPayload.CLOSE_ALL);
			check(helper, sessions(p).isEmpty(), "closing the screen ends every session");
			// Unknown apps and a switched-off laptop start nothing.
			send(helper, p, "no-such-app", LaptopAppActionPayload.OPEN);
			check(helper, sessions(p).isEmpty(), "an unknown app opens no session");
			laptop(helper).switchOff("test");
			send(helper, p, POWER, LaptopAppActionPayload.OPEN);
			check(helper, sessions(p).isEmpty(), "a switched-off laptop opens no session");
			away(a.get(), b.get());
		}).thenSucceed();
	}

	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_desktop")
	public void sessionsEndWhenTheLaptopOrPlayerGoes(GameTestHelper helper) {
		AtomicReference<ServerPlayer> a = new AtomicReference<>();
		started(helper).thenExecute(() -> {
			a.set(playerAt(helper));
			send(helper, a.get(), POWER, LaptopAppActionPayload.OPEN);
			send(helper, a.get(), DEVICES, LaptopAppActionPayload.OPEN);
			check(helper, running(a.get()).size() == 2, "two windows run");
			LaptopActions.sweep(helper.getLevel().getServer());
			check(helper, running(a.get()).size() == 2, "the sweep keeps valid sessions");
			laptop(helper).switchOff("test");
		})
				// the periodic sweep (every second) drops them, no request needed
				.thenWaitUntil(() -> check(helper, sessions(a.get()).isEmpty(), "switching the laptop off ends the sessions"))
				.thenExecute(() -> {
					check(helper, laptop(helper).switchOn(), "starts again");
					send(helper, a.get(), POWER, LaptopAppActionPayload.OPEN);
					check(helper, running(a.get()).size() == 1, "a window after the restart");
					BlockPos p = helper.absolutePos(LAPTOP);
					a.get().setPos(p.getX() + 40, p.getY(), p.getZ());
					LaptopActions.sweep(helper.getLevel().getServer());
					check(helper, sessions(a.get()).isEmpty(), "walking away ends the sessions");
					a.get().setPos(p.getX() + 0.5, p.getY(), p.getZ() + 2.5);
					send(helper, a.get(), POWER, LaptopAppActionPayload.OPEN);
					check(helper, running(a.get()).size() == 1, "back at the laptop");
					helper.setBlock(LAPTOP, Blocks.AIR);
					LaptopActions.sweep(helper.getLevel().getServer());
					check(helper, sessions(a.get()).isEmpty(), "removing the laptop ends the sessions");
					away(a.get());
				})
				.thenSucceed();
	}

	/** Mock players outlive their test: send them far away, so no other test's presence sensor sees them. */
	private static void away(ServerPlayer... players) {
		for (ServerPlayer p : players) {
			if (p != null) {
				p.setPos(p.getX() + 5000, p.getY(), p.getZ());
			}
		}
	}

}
