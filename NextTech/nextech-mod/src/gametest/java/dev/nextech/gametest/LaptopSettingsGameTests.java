package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.LaptopPrefsSavedData;
import dev.nextech.mod.laptop.SettingsApp;
import dev.nextech.mod.laptop.notify.LaptopPrefs;
import dev.nextech.mod.laptop.notify.Notification;
import dev.nextech.mod.sync.LaptopActions;
import dev.nextech.mod.sync.LaptopAppActionPayload;
import dev.nextech.mod.sync.LaptopScreenPayload;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The Settings application against a real laptop: preferences are each player's, change only
 * through the app's checked actions, decide only which notifications pop up (never what is kept or
 * read), survive the laptop switching off, and a bad request changes nothing.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class LaptopSettingsGameTests {
	private static final BlockPos LAPTOP = new BlockPos(1, 1, 1);

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static LaptopBlockEntity laptop(GameTestHelper helper) {
		return helper.getBlockEntity(LAPTOP, LaptopBlockEntity.class);
	}

	private static ServerPlayer playerAt(GameTestHelper helper) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		BlockPos p = helper.absolutePos(LAPTOP.south(2));
		player.setPos(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
		return player;
	}

	private static void settings(GameTestHelper helper, ServerPlayer player, String action) {
		LaptopActions.handleApp(player, new LaptopAppActionPayload(helper.absolutePos(LAPTOP), SettingsApp.ID, action, Map.of()));
	}

	private static LaptopPrefs prefs(GameTestHelper helper, ServerPlayer player) {
		return LaptopPrefsSavedData.get(helper.getLevel().getServer()).prefs(player.getUUID());
	}

	private static Optional<LaptopScreenPayload.Note> note(GameTestHelper helper, ServerPlayer player, String app) {
		return laptop(helper).snapshot(player, false).notes().stream().filter(n -> n.app().equals(app)).findFirst();
	}

	private static String text(AppView view) {
		StringBuilder out = new StringBuilder();
		for (AppView.Line line : view.lines()) {
			line.spans().forEach(s -> out.append(s.text()));
			out.append('\n');
		}
		return out.toString();
	}

	@GameTest(maxTicks = 200, environment = "nextech-gametest:isolated_settings")
	public void preferencesArePerPlayerAndOnlyDecidePopUps(GameTestHelper helper) {
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicReference<ServerPlayer> aliceRef = new AtomicReference<>();
		AtomicReference<ServerPlayer> bobRef = new AtomicReference<>();
		helper.setBlock(LAPTOP, NetworkContent.LAPTOP);
		helper.startSequence()
				.thenWaitUntil(() -> {
					Optional<DeviceId> bound = helper.getBlockEntity(LAPTOP, DeviceHostBlockEntity.class).deviceId();
					check(helper, bound.isPresent(), "laptop not bound yet");
					id.set(bound.get());
				})
				.thenExecute(() -> {
					LaptopBlockEntity l = laptop(helper);
					l.setCharge(LaptopBlockEntity.CAPACITY);
					check(helper, l.switchOn(), "the laptop starts");
					aliceRef.set(playerAt(helper));
					bobRef.set(playerAt(helper));
					ServerPlayer alice = aliceRef.get();
					ServerPlayer bob = bobRef.get();
					check(helper, prefs(helper, alice).isDefault() && prefs(helper, bob).isDefault(), "new players have the defaults");
					l.notifications().add(Notification.MESSAGES, "Message from desk", "hi", Notification.Severity.NORMAL, 0);
					l.alert(UUID.randomUUID(), "Furnace is done");
					check(helper, note(helper, alice, Notification.MESSAGES).orElseThrow().toast()
							&& note(helper, alice, Notification.AUTOMATE).orElseThrow().toast(), "defaults: both pop up");

					// Alice: Do not disturb; important ones pass by default.
					settings(helper, alice, LaptopAppActionPayload.OPEN);
				})
				.thenIdle(6) // one app action per player every 5 ticks
				.thenExecute(() -> {
					ServerPlayer alice = aliceRef.get();
					ServerPlayer bob = bobRef.get();
					LaptopBlockEntity l = laptop(helper);
					// The screen marks alerts for the app in front read by itself; a click in the same moment still counts.
					LaptopActions.handle(alice, new dev.nextech.mod.sync.LaptopActionPayload(helper.absolutePos(LAPTOP),
							dev.nextech.mod.sync.LaptopActionPayload.Action.NOTE_READ, Optional.empty(), -1, SettingsApp.ID));
					settings(helper, alice, "set:dnd:on");
					check(helper, prefs(helper, alice).dnd(), "Alice's Do not disturb is on");
					check(helper, !note(helper, alice, Notification.MESSAGES).orElseThrow().toast(), "DND holds back her message pop-up");
					check(helper, note(helper, alice, Notification.AUTOMATE).orElseThrow().toast(), "the important alert passes");
					check(helper, note(helper, bob, Notification.MESSAGES).orElseThrow().toast(), "Bob is not affected");
					check(helper, prefs(helper, bob).isDefault(), "Bob's preferences unchanged");
				})
				.thenIdle(6) // one app action per player every 5 ticks
				.thenExecute(() -> {
					ServerPlayer alice = aliceRef.get();
					ServerPlayer bob = bobRef.get();
					LaptopBlockEntity l = laptop(helper);
					settings(helper, alice, "set:dndimportant:off");
					check(helper, !note(helper, alice, Notification.AUTOMATE).orElseThrow().toast(), "the exception off: nothing pops up");
					// Quiet is not lost: still listed, still unread.
					List<LaptopScreenPayload.Note> hers = laptop(helper).snapshot(alice, false).notes();
					check(helper, hers.size() == 2 && hers.stream().noneMatch(LaptopScreenPayload.Note::read), "both still listed, unread: " + hers);

					// Bob mutes Automate: important alerts from it stay quiet for him even without DND.
					settings(helper, bob, LaptopAppActionPayload.OPEN);
				})
				.thenIdle(6) // one app action per player every 5 ticks
				.thenExecute(() -> {
					ServerPlayer alice = aliceRef.get();
					ServerPlayer bob = bobRef.get();
					LaptopBlockEntity l = laptop(helper);
					settings(helper, bob, "app:" + Notification.AUTOMATE + ":off");
					check(helper, !note(helper, bob, Notification.AUTOMATE).orElseThrow().toast(), "muted Automate is quiet for Bob");
					check(helper, note(helper, bob, Notification.MESSAGES).orElseThrow().toast(), "Messages still pops up for him");
					check(helper, !prefs(helper, alice).muted().contains(Notification.AUTOMATE), "Alice did not mute it");

				})
				.thenIdle(6) // one app action per player every 5 ticks
				.thenExecute(() -> {
					ServerPlayer bob = bobRef.get();
					// Bad requests change nothing.
					LaptopPrefs before = prefs(helper, bob);
					settings(helper, bob, "app:nosuchapp:off");
					settings(helper, bob, "set:dnd:maybe");
					settings(helper, bob, "set:volume:on");
					settings(helper, bob, "nonsense");
					check(helper, prefs(helper, bob).equals(before), "unknown keys, values and apps change nothing: " + prefs(helper, bob));
					check(helper, LaptopActions.session(bob).map(s -> !s.feedbackOk()).orElse(false), "and say so");

					// The pages.
				})
				.thenIdle(6) // one app action per player every 5 ticks
				.thenExecute(() -> {
					ServerPlayer alice = aliceRef.get();
					ServerPlayer bob = bobRef.get();
					LaptopBlockEntity l = laptop(helper);
					settings(helper, bob, "page:general");
					AppView general = SettingsApp.class.cast(dev.nextech.mod.laptop.LaptopApps.find(SettingsApp.ID).orElseThrow())
							.view(LaptopActions.session(bob).orElseThrow());
					check(helper, text(general).contains(laptop(helper).hostname()) && text(general).contains(id.get().uuid().toString())
							&& text(general).contains("Battery"), "General shows name, device id and battery:\n" + text(general));
				})
				.thenIdle(6) // one app action per player every 5 ticks
				.thenExecute(() -> {
					ServerPlayer alice = aliceRef.get();
					ServerPlayer bob = bobRef.get();
					LaptopBlockEntity l = laptop(helper);
					settings(helper, bob, "page:system");
					String system = text(dev.nextech.mod.laptop.LaptopApps.find(SettingsApp.ID).orElseThrow().view(LaptopActions.session(bob).orElseThrow()));
					check(helper, system.contains("NexTech OS") && system.contains("Settings") && system.contains("2 of 16 kept"),
							"System lists the version, apps and notifications:\n" + system);

					// Preferences belong to the player, not to the laptop's power state.
					l.switchOff("test");
					check(helper, prefs(helper, alice).dnd() && !prefs(helper, bob).allows(Notification.AUTOMATE), "kept across the laptop switching off");
					check(helper, l.switchOn(), "starts again");
					l.alert(UUID.randomUUID(), "again");
					check(helper, !note(helper, alice, Notification.AUTOMATE).orElseThrow().toast(), "and still applied after the restart");
					// Clean up: back to the defaults removes the entries (the GameTest world persists).
					settings(helper, alice, "set:dnd:off");
				})
				.thenIdle(6) // one app action per player every 5 ticks
				.thenExecute(() -> {
					ServerPlayer alice = aliceRef.get();
					ServerPlayer bob = bobRef.get();
					LaptopBlockEntity l = laptop(helper);
					settings(helper, alice, "set:dndimportant:on");
				})
				.thenIdle(6) // one app action per player every 5 ticks
				.thenExecute(() -> {
					ServerPlayer alice = aliceRef.get();
					ServerPlayer bob = bobRef.get();
					LaptopBlockEntity l = laptop(helper);
					settings(helper, bob, "app:" + Notification.AUTOMATE + ":on");
					check(helper, prefs(helper, alice).isDefault() && prefs(helper, bob).isDefault(), "both back to the defaults");
					away(alice, bob);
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
