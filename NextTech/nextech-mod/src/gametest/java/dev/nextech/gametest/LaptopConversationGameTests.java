package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.core.messaging.ChatMessage;
import dev.nextech.core.messaging.Conversation;
import dev.nextech.core.messaging.ConversationId;
import dev.nextech.core.messaging.ConversationStore;
import dev.nextech.core.messaging.MessageStatus;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.LaptopState;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.state.DeviceStateSavedData;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * M9.1 conversations over real routed messages: the receiver files a message under the sender's
 * device as the network engine names it (a laptop renamed to the same hostname is a different
 * conversation), sent messages go sending → delivered, a message the receiver did not store fails
 * with "no receipt" and its retry is the same message, a repeat is stored once, reading is local
 * (the sender never sees "read"), requests only touch the laptop's own conversations, an unloaded
 * laptop is unreachable, and everything is in the saved device state.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class LaptopConversationGameTests {
	private static final BlockPos DESK = new BlockPos(1, 1, 1);
	private static final BlockPos ROUTER = new BlockPos(3, 1, 1);
	private static final BlockPos LAB = new BlockPos(5, 1, 1);
	private static final BlockPos IMPOSTOR = new BlockPos(3, 1, 3);
	private static final List<BlockPos> CELLS = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1), new BlockPos(3, 1, 2));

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

	private static Optional<Conversation> chat(GameTestHelper helper, BlockPos at, DeviceId with) {
		return laptop(helper, at).state().store().get(ConversationId.device(with.uuid()));
	}

	private static List<ChatMessage> messages(GameTestHelper helper, BlockPos at, DeviceId with) {
		return chat(helper, at, with).map(Conversation::messages).orElse(List.of());
	}

	private static Optional<ChatMessage> last(GameTestHelper helper, BlockPos at, DeviceId with) {
		List<ChatMessage> m = messages(helper, at, with);
		return m.isEmpty() ? Optional.empty() : Optional.of(m.getLast());
	}

	private static ServerPlayer playerAt(GameTestHelper helper, BlockPos near) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		BlockPos p = helper.absolutePos(near.south(2));
		player.setPos(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
		return player;
	}

	private static void act(GameTestHelper helper, ServerPlayer player, BlockPos laptop, Action action, int number, String text) {
		LaptopActions.handle(player, new LaptopActionPayload(helper.absolutePos(laptop), action, Optional.empty(), number, text));
	}

	@GameTest(maxTicks = 1200, environment = "nextech-gametest:isolated_conversations")
	public void conversationsFollowTheNetworkIdentity(GameTestHelper helper) {
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> lab = new AtomicReference<>();
		AtomicReference<DeviceId> impostor = new AtomicReference<>();
		AtomicReference<DeviceId> router = new AtomicReference<>();
		AtomicReference<ServerPlayer> player = new AtomicReference<>();
		AtomicReference<Long> failedId = new AtomicReference<>();
		helper.setBlock(DESK, NetworkContent.LAPTOP);
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		helper.setBlock(LAB, NetworkContent.LAPTOP);
		helper.setBlock(IMPOSTOR, NetworkContent.LAPTOP);
		helper.startSequence()
				.thenWaitUntil(bound(helper, DESK, desk))
				.thenWaitUntil(bound(helper, LAB, lab))
				.thenWaitUntil(bound(helper, IMPOSTOR, impostor))
				.thenWaitUntil(bound(helper, ROUTER, router))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(desk.get()) && engine().isRegistered(lab.get())
						&& engine().isRegistered(impostor.get()) && engine().isRegistered(router.get()), "admitted"))
				.thenExecute(() -> CELLS.forEach(c -> cell(helper, c, true)))
				.thenWaitUntil(() -> check(helper, addressed(desk.get()) && addressed(lab.get()) && addressed(impostor.get()), "all addressed"))
				.thenExecute(() -> {
					for (BlockPos p : List.of(DESK, LAB, IMPOSTOR)) {
						laptop(helper, p).setCharge(LaptopBlockEntity.CAPACITY);
						check(helper, laptop(helper, p).switchOn(), "starts on battery");
					}
					laptop(helper, DESK).setState(laptop(helper, DESK).state().withHostname("desk"));
					laptop(helper, IMPOSTOR).setState(laptop(helper, IMPOSTOR).state().withHostname("desk")); // the same name
					laptop(helper, LAB).setState(laptop(helper, LAB).state().withHostname("lab"));
					player.set(playerAt(helper, LAB));
					laptop(helper, DESK).message(lab.get().uuid(), "hello");
					ChatMessage sending = last(helper, DESK, lab.get()).orElseThrow();
					check(helper, sending.outgoing() && sending.status() == MessageStatus.SENDING && sending.text().equals("hello"),
							"stored as sending at once: " + sending);
				})
				.thenWaitUntil(() -> check(helper, last(helper, DESK, lab.get()).map(m -> m.status() == MessageStatus.DELIVERED).orElse(false),
						"delivered once the receipt is back: " + last(helper, DESK, lab.get())))
				.thenExecute(() -> {
					Conversation fromDesk = chat(helper, LAB, desk.get()).orElseThrow();
					check(helper, fromDesk.name().equals("desk") && fromDesk.messages().size() == 1
							&& fromDesk.messages().getFirst().status() == MessageStatus.UNREAD, "filed under the sender's device, unread");
					check(helper, laptop(helper, LAB).notifications().view(player.get().getUUID()).getFirst().notification().target()
							.equals(ConversationId.device(desk.get().uuid()).encode()), "its notification opens that conversation");
					check(helper, laptop(helper, LAB).log().stream().noneMatch(l -> l.contains("not reachable")), "no error");
					// The impostor uses the same hostname: a different device, a different conversation.
					laptop(helper, IMPOSTOR).message(lab.get().uuid(), "I am desk, honestly");
				})
				.thenWaitUntil(() -> check(helper, chat(helper, LAB, impostor.get()).isPresent(), "the impostor's message arrives"))
				.thenExecute(() -> {
					check(helper, messages(helper, LAB, desk.get()).size() == 1, "nothing was added to desk's conversation");
					check(helper, laptop(helper, LAB).state().conversations().stream().filter(c -> c.name().equals("desk")).count() == 2,
							"two conversations named desk, told apart by device");
					// Reading is local: the sender's message stays "delivered", never "read".
					act(helper, player.get(), LAB, Action.OPEN_CHAT, 0, ConversationId.device(desk.get().uuid()).encode());
					check(helper, chat(helper, LAB, desk.get()).orElseThrow().unread() == 0, "opening the conversation reads it");
					check(helper, chat(helper, LAB, impostor.get()).orElseThrow().unread() == 1, "only that one");
					check(helper, last(helper, DESK, lab.get()).orElseThrow().status() == MessageStatus.DELIVERED, "the sender sees delivered, not read");
					// Requests only reach this laptop's own conversations.
					LaptopState before = laptop(helper, LAB).state();
					act(helper, player.get(), LAB, Action.OPEN_CHAT, 0, ConversationId.device(UUID.randomUUID()).encode());
					act(helper, player.get(), LAB, Action.OPEN_CHAT, 0, "dev:not-a-uuid");
					check(helper, laptop(helper, LAB).state().equals(before), "unknown or malformed conversations change nothing");
					LaptopScreenPayload view = laptop(helper, LAB).snapshot(player.get(), false, LaptopActions.chat(player.get()));
					check(helper, view.openChat().isEmpty() && view.lines().isEmpty(), "and show nothing: " + view.openChat());
					// A reply goes to the device, not the name.
					laptop(helper, LAB).message(desk.get().uuid(), "hi desk");
				})
				.thenWaitUntil(() -> check(helper, messages(helper, DESK, lab.get()).size() == 2, "the reply arrives in desk's conversation with lab"))
				.thenExecute(() -> {
					check(helper, messages(helper, IMPOSTOR, lab.get()).stream().noneMatch(m -> m.text().equals("hi desk")), "not at the impostor");
					// A message the receiver does not store (it switched off) gets no receipt: it waits (M9.3), with the reason.
					laptop(helper, DESK).message(lab.get().uuid(), "are you there?");
					laptop(helper, LAB).switchOff("test");
					failedId.set(last(helper, DESK, lab.get()).orElseThrow().id());
				})
				.thenWaitUntil(() -> check(helper, last(helper, DESK, lab.get()).map(m -> m.status() == MessageStatus.QUEUED).orElse(false),
						"queued again: " + last(helper, DESK, lab.get())))
				.thenExecute(() -> {
					ChatMessage waiting = last(helper, DESK, lab.get()).orElseThrow();
					check(helper, waiting.reason().equals("waiting: " + LaptopBlockEntity.NO_RECEIPT), "with its reason: " + waiting.reason());
					check(helper, !laptop(helper, DESK).retry(ConversationId.device(lab.get().uuid()), waiting.id()), "nothing to retry by hand: it waits");
					check(helper, laptop(helper, LAB).switchOn(), "lab starts again");
				})
				.thenWaitUntil(() -> check(helper, last(helper, DESK, lab.get()).map(m -> m.status() == MessageStatus.DELIVERED).orElse(false),
						"delivered automatically once lab is back"))
				.thenExecute(() -> {
					List<ChatMessage> sent = messages(helper, DESK, lab.get()).stream().filter(m -> m.text().equals("are you there?")).toList();
					check(helper, sent.size() == 1 && sent.getFirst().id() == failedId.get(), "one message, same number: " + sent);
					check(helper, messages(helper, LAB, desk.get()).stream().filter(m -> m.text().equals("are you there?")).count() == 1, "received once");
					// A repeat of a message the receiver already has (its receipt was lost): stored once, confirmed again.
					ConversationStore chats = laptop(helper, DESK).state().store();
					Conversation c = chats.get(ConversationId.device(lab.get().uuid())).orElseThrow();
					List<ChatMessage> forced = new ArrayList<>(c.messages());
					ChatMessage hello = forced.getFirst();
					forced.set(0, new ChatMessage(hello.id(), true, hello.text(), hello.time(), MessageStatus.FAILED, "receipt lost", "", ""));
					List<Conversation> all = new ArrayList<>(chats.conversations());
					all.replaceAll(x -> x.id().equals(c.id()) ? new Conversation(c.id(), c.name(), c.address(), forced, c.seen()) : x);
					laptop(helper, DESK).setState(laptop(helper, DESK).state().withStore(ConversationStore.restore(all, chats.nextId())));
					check(helper, laptop(helper, DESK).retry(ConversationId.device(lab.get().uuid()), hello.id()), "the old message sent again");
				})
				.thenWaitUntil(() -> check(helper, messages(helper, DESK, lab.get()).getFirst().status() == MessageStatus.DELIVERED, "confirmed again"))
				.thenExecute(() -> {
					check(helper, messages(helper, LAB, desk.get()).stream().filter(m -> m.text().equals("hello")).count() == 1, "but stored only once");
					// Saved with the device state (what a restart reads).
					DeviceStateSavedData data = helper.getLevel().getServer().overworld().getDataStorage().computeIfAbsent(DeviceStateSavedData.TYPE);
					LaptopState saved = DeviceStateSavedData.parse(data.write()).get(lab.get(), LaptopState.SPEC);
					check(helper, saved.store().get(ConversationId.device(desk.get().uuid())).map(x -> x.messages().size()).orElse(0) == 3
							&& saved.store().get(ConversationId.device(impostor.get().uuid())).isPresent(), "the conversations are saved");
					// An unloaded laptop is unreachable: no message is accepted for it.
					NexTechRuntime.devices().orElseThrow().hostUnloaded(helper.getLevel(), laptop(helper, LAB));
				})
				.thenWaitUntil(() -> check(helper, laptop(helper, DESK).peers().stream().noneMatch(p -> p.id().equals(lab.get().uuid())),
						"lab is gone from desk's reachable laptops"))
				.thenExecute(() -> {
					int before = messages(helper, DESK, lab.get()).size();
					laptop(helper, DESK).message(lab.get().uuid(), "nobody home");
					check(helper, messages(helper, DESK, lab.get()).size() == before, "a send to an unloaded laptop is refused, nothing stored");
					check(helper, laptop(helper, DESK).log().getLast().contains("not reachable"), "and the sender is told: " + laptop(helper, DESK).log());
					ServerPlayer viewer = playerAt(helper, DESK);
					LaptopScreenPayload view = laptop(helper, DESK).snapshot(viewer, false, Optional.empty());
					viewer.setPos(viewer.getX() + 5000, viewer.getY(), viewer.getZ());
					check(helper, view.chats().stream().filter(x -> x.key().equals(ConversationId.device(lab.get().uuid()).encode()))
							.noneMatch(LaptopScreenPayload.Chat::reachable), "its conversation shows it unreachable");
					NexTechRuntime.devices().orElseThrow().queueHost(laptop(helper, LAB));
					CELLS.forEach(c -> cell(helper, c, false));
					player.get().setPos(player.get().getX() + 5000, player.get().getY(), player.get().getZ());
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 200, environment = "nextech-gametest:isolated_conversations")
	public void automationAlertsHaveTheirOwnConversation(GameTestHelper helper) {
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.setBlock(LAB, NetworkContent.LAPTOP);
		helper.startSequence()
				.thenWaitUntil(bound(helper, LAB, id))
				.thenExecute(() -> {
					LaptopBlockEntity l = laptop(helper, LAB);
					l.setCharge(LaptopBlockEntity.CAPACITY);
					check(helper, l.switchOn(), "starts");
					UUID automation = UUID.randomUUID();
					check(helper, !l.alert(automation, "Furnace is done"), "first copy");
					check(helper, l.alert(automation, "Furnace is done"), "a repeat replaces it");
					check(helper, !l.alert(UUID.randomUUID(), "Furnace is done"), "another automation's alert is its own");
					Conversation auto = l.state().store().get(ConversationId.AUTOMATION).orElseThrow();
					check(helper, auto.messages().size() == 2 && auto.messages().stream().allMatch(m -> m.status() == MessageStatus.UNREAD),
							"two alerts in the Automation conversation: " + auto.messages());
					check(helper, l.state().conversations().size() == 1, "nothing else");
					check(helper, l.notifications().view(UUID.randomUUID()).getFirst().notification().app().equals(Notification.AUTOMATE),
							"alerts still notify from Automate");
					check(helper, l.state().inbox().stream().allMatch(m -> m.from().equals(LaptopBlockEntity.ALERT_FROM)), "listed as from the automation");
				})
				.thenSucceed();
	}
}
