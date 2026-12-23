package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.laptop.notify.Notification;
import dev.nextech.mod.network.NetworkWorld;
import dev.nextech.mod.sync.LaptopActionPayload;
import dev.nextech.mod.sync.LaptopActionPayload.Action;
import dev.nextech.mod.sync.LaptopActions;
import dev.nextech.mod.sync.LaptopScreenPayload;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Laptop notifications against real message delivery: a message that arrives makes one
 * notification on the receiving laptop (none on the sender), the inbox, the receipt and the
 * inbox capacity are unchanged, each player has their own read and dismissed state, refreshes never
 * duplicate a notification, automation alerts are important, and switching the laptop off empties
 * the notifications but keeps the inbox.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class LaptopNotificationGameTests {
	private static final BlockPos SENDER = new BlockPos(1, 1, 1);
	private static final BlockPos ROUTER = new BlockPos(3, 1, 1);
	private static final BlockPos RECEIVER = new BlockPos(5, 1, 1);

	private static NetworkEngine engine() {
		return NexTechRuntime.network().orElseThrow().engine();
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static LaptopBlockEntity laptop(GameTestHelper helper, BlockPos relative) {
		return helper.getBlockEntity(relative, LaptopBlockEntity.class);
	}

	private static Runnable bound(GameTestHelper helper, BlockPos relative, AtomicReference<DeviceId> out) {
		return () -> {
			Optional<DeviceId> id = helper.getBlockEntity(relative, DeviceHostBlockEntity.class).deviceId();
			check(helper, id.isPresent(), "host at " + relative + " not bound yet");
			out.set(id.get());
		};
	}

	private static boolean addressed(DeviceId id) {
		return engine().info(id).map(NetworkDeviceInfo::online).orElse(false) && engine().info(id).flatMap(NetworkDeviceInfo::address).isPresent();
	}

	private static void cell(GameTestHelper helper, BlockPos relative, boolean place) {
		BlockPos p = helper.absolutePos(relative);
		CableService service = NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(helper.getLevel());
		if (place) {
			check(helper, service.place(new CablePos(p.getX(), p.getY(), p.getZ()), null).done(), "cable at " + relative);
		} else {
			service.remove(new CablePos(p.getX(), p.getY(), p.getZ()));
		}
	}

	private static ServerPlayer playerAt(GameTestHelper helper) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		BlockPos p = helper.absolutePos(RECEIVER.south(2));
		player.setPos(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
		return player;
	}

	private static List<LaptopScreenPayload.Note> notes(GameTestHelper helper, ServerPlayer player) {
		return laptop(helper, RECEIVER).snapshot(player, false).notes();
	}

	private static void act(GameTestHelper helper, ServerPlayer player, Action action, int number, String text) {
		LaptopActions.handle(player, new LaptopActionPayload(helper.absolutePos(RECEIVER), action, Optional.empty(), number, text));
	}

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_notifications")
	public void messagesNotifyEachPlayerSeparately(GameTestHelper helper) {
		AtomicReference<DeviceId> a = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> r = new AtomicReference<>();
		AtomicReference<ServerPlayer> alice = new AtomicReference<>();
		AtomicReference<ServerPlayer> bob = new AtomicReference<>();
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1));
		helper.setBlock(SENDER, NetworkContent.LAPTOP);
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		helper.setBlock(RECEIVER, NetworkContent.LAPTOP);
		helper.startSequence()
				.thenWaitUntil(bound(helper, SENDER, a))
				.thenWaitUntil(bound(helper, RECEIVER, b))
				.thenWaitUntil(bound(helper, ROUTER, r))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(a.get()) && engine().isRegistered(b.get()) && engine().isRegistered(r.get()),
						"admitted"))
				.thenExecute(() -> cells.forEach(c -> cell(helper, c, true)))
				.thenWaitUntil(() -> check(helper, addressed(a.get()) && addressed(b.get()), "both addressed"))
				.thenExecute(() -> {
					for (BlockPos p : List.of(SENDER, RECEIVER)) {
						laptop(helper, p).setCharge(LaptopBlockEntity.CAPACITY);
						check(helper, laptop(helper, p).switchOn(), "starts on battery");
					}
					laptop(helper, SENDER).setState(laptop(helper, SENDER).state().withHostname("desk"));
					laptop(helper, RECEIVER).setState(laptop(helper, RECEIVER).state().withHostname("lab"));
					alice.set(playerAt(helper));
					bob.set(playerAt(helper));
					check(helper, notes(helper, alice.get()).isEmpty(), "no notification before a message");
					laptop(helper, SENDER).message(b.get().uuid(), "hello");
				})
				.thenWaitUntil(() -> check(helper, laptop(helper, RECEIVER).state().inbox().stream().anyMatch(m -> m.text().equals("hello")),
						"the message arrives in the inbox"))
				.thenWaitUntil(() -> check(helper, laptop(helper, SENDER).log().stream().anyMatch(s -> s.contains("Delivered to lab")),
						"the sender still gets its receipt"))
				.thenExecute(() -> {
					List<LaptopScreenPayload.Note> seen = notes(helper, alice.get());
					check(helper, seen.size() == 1, "one notification for one message: " + seen);
					LaptopScreenPayload.Note n = seen.getFirst();
					check(helper, n.app().equals(Notification.MESSAGES) && n.title().equals("Message from desk") && n.body().equals("hello")
							&& !n.important() && !n.read(), "a Messages notification, unread: " + n);
					check(helper, laptop(helper, SENDER).notifications().size() == 0, "the sender gets none");
					// Refreshing (snapshots, refresh requests) never makes another one.
					for (int i = 0; i < 3; i++) {
						notes(helper, bob.get());
						act(helper, alice.get(), Action.REFRESH, 0, "");
					}
					check(helper, laptop(helper, RECEIVER).notifications().size() == 1, "refreshes add nothing");
					// Read, dismiss and clear are each player's own; two requests in one tick both apply.
					act(helper, alice.get(), Action.NOTE_READ, n.id(), "");
					check(helper, notes(helper, alice.get()).getFirst().read(), "Alice read it");
					check(helper, !notes(helper, bob.get()).getFirst().read(), "Bob has not");
					act(helper, bob.get(), Action.NOTE_DISMISS, n.id(), "");
					act(helper, bob.get(), Action.NOTE_READ, 12345, "");
					check(helper, notes(helper, bob.get()).isEmpty(), "Bob dismissed it from his view");
					check(helper, notes(helper, alice.get()).size() == 1, "Alice still has it");
					act(helper, alice.get(), Action.NOTE_CLEAR, 0, "");
					check(helper, notes(helper, alice.get()).isEmpty(), "Alice cleared hers");
					check(helper, laptop(helper, RECEIVER).state().inbox().size() == 1, "the inbox is untouched by notifications");
					laptop(helper, SENDER).message(b.get().uuid(), "second");
				})
				.thenWaitUntil(() -> check(helper, notes(helper, alice.get()).size() == 1, "a later message shows after clearing"))
				.thenExecute(() -> {
					LaptopScreenPayload.Note second = notes(helper, alice.get()).getFirst();
					check(helper, second.body().equals("second") && !second.read(), "the new one, unread: " + second);
					check(helper, notes(helper, bob.get()).size() == 1, "Bob sees only the new one too");
					laptop(helper, RECEIVER).alert(UUID.randomUUID(), "Furnace is done");
					LaptopScreenPayload.Note alert = notes(helper, alice.get()).getFirst();
					check(helper, alert.important() && alert.title().equals("Automation alert") && alert.body().equals("Furnace is done")
							&& alert.app().equals(Notification.AUTOMATE), "an automation alert is important and from Automate: " + alert);
					check(helper, alert.id() > second.id(), "newest first, ids increase");
					act(helper, alice.get(), Action.NOTE_READ, -1, Notification.MESSAGES);
					check(helper, notes(helper, alice.get()).stream().allMatch(n -> n.read() == n.app().equals(Notification.MESSAGES)),
							"read all for Messages only: " + notes(helper, alice.get()));
					check(helper, notes(helper, alice.get()).stream().allMatch(LaptopScreenPayload.Note::toast), "default preferences: everything pops up");
					laptop(helper, RECEIVER).switchOff("test");
					check(helper, laptop(helper, RECEIVER).notifications().size() == 0, "switching off empties the notifications");
					check(helper, laptop(helper, RECEIVER).state().inbox().size() == 3, "and keeps the inbox: " + laptop(helper, RECEIVER).state().inbox());
					check(helper, laptop(helper, RECEIVER).snapshot(alice.get(), false).notes().isEmpty(), "an off laptop sends no notifications");
				})
				.thenExecute(() -> {
					cells.forEach(c -> cell(helper, c, false));
					away(alice.get(), bob.get());
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 200, environment = "nextech-gametest:isolated_notifications")
	public void notificationsAreBoundedAndOffLaptopsMakeNone(GameTestHelper helper) {
		AtomicReference<DeviceId> b = new AtomicReference<>();
		helper.setBlock(RECEIVER, NetworkContent.LAPTOP);
		helper.startSequence()
				.thenWaitUntil(bound(helper, RECEIVER, b))
				.thenExecute(() -> {
					LaptopBlockEntity l = laptop(helper, RECEIVER);
					l.setCharge(LaptopBlockEntity.CAPACITY);
					l.alert(UUID.randomUUID(), "while off");
					check(helper, l.notifications().size() == 0, "an alert to an off laptop makes no notification");
					check(helper, l.switchOn(), "starts");
					for (int i = 0; i < 40; i++) {
						l.alert(UUID.randomUUID(), "alert " + i);
					}
					ServerPlayer p = playerAt(helper);
					List<LaptopScreenPayload.Note> notes = notes(helper, p);
					check(helper, notes.size() == dev.nextech.mod.laptop.notify.NotificationLog.CAPACITY, "bounded: " + notes.size());
					check(helper, notes.getFirst().body().equals("alert 39"), "the newest kept: " + notes.getFirst());
					check(helper, notes.size() <= LaptopScreenPayload.MAX_NOTES, "fits the payload");
					away(p);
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
