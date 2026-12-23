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
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * M9.3 offline delivery over real routed messages: a message to an unavailable contact is queued
 * and delivered automatically, exactly once and under its original number, when the contact is
 * reachable again (after switching off, after unloading, after the sender's restart, after a lost
 * receipt); receipts from the wrong laptop or in a malformed form change nothing; a removed laptop
 * fails its queued messages, a replacement gets none of them; a deadline expires a message; a full
 * queue refuses.
 */
public final class LaptopOfflineGameTests {
	private static final BlockPos DESK = new BlockPos(1, 1, 1);
	private static final BlockPos ROUTER = new BlockPos(3, 1, 1);
	private static final BlockPos LAB = new BlockPos(5, 1, 1);
	private static final BlockPos SPARE = new BlockPos(3, 1, 3);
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

	private static Optional<ChatMessage> sent(GameTestHelper helper, DeviceId to, String text) {
		return laptop(helper, DESK).state().store().get(ConversationId.device(to.uuid()))
				.flatMap(c -> c.messages().stream().filter(m -> m.outgoing() && m.text().equals(text)).findFirst());
	}

	private static long received(GameTestHelper helper, BlockPos at, DeviceId from, String text) {
		return laptop(helper, at).state().store().get(ConversationId.device(from.uuid()))
				.map(c -> c.messages().stream().filter(m -> !m.outgoing() && m.text().equals(text)).count()).orElse(0L);
	}

	private static Runnable status(GameTestHelper helper, AtomicReference<DeviceId> to, String text, MessageStatus status) {
		return () -> check(helper, sent(helper, to.get(), text).map(m -> m.status() == status).orElse(false),
				"\"" + text + "\" should be " + status + ": " + sent(helper, to.get(), text));
	}

	private static Runnable unreachable(GameTestHelper helper, DeviceId who) {
		return () -> check(helper, laptop(helper, DESK).peers().stream().noneMatch(p -> p.id().equals(who.uuid())), "not reachable yet");
	}

	private static Runnable reachable(GameTestHelper helper, AtomicReference<DeviceId> who) {
		return () -> check(helper, laptop(helper, DESK).peers().stream().anyMatch(p -> p.id().equals(who.get().uuid())), "not reachable yet");
	}

	/** Places desk, a router, lab and spare, cables them, starts them and saves lab and spare as desk's contacts. */
	private static net.minecraft.gametest.framework.GameTestSequence network(GameTestHelper helper, AtomicReference<DeviceId> desk,
			AtomicReference<DeviceId> lab, AtomicReference<DeviceId> spare) {
		AtomicReference<DeviceId> router = new AtomicReference<>();
		helper.setBlock(DESK, NetworkContent.LAPTOP);
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		helper.setBlock(LAB, NetworkContent.LAPTOP);
		helper.setBlock(SPARE, NetworkContent.LAPTOP);
		return helper.startSequence()
				.thenWaitUntil(bound(helper, DESK, desk))
				.thenWaitUntil(bound(helper, LAB, lab))
				.thenWaitUntil(bound(helper, SPARE, spare))
				.thenWaitUntil(bound(helper, ROUTER, router))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(desk.get()) && engine().isRegistered(lab.get())
						&& engine().isRegistered(spare.get()), "admitted"))
				.thenExecute(() -> CELLS.forEach(c -> cell(helper, c, true)))
				.thenWaitUntil(() -> check(helper, addressed(desk.get()) && addressed(lab.get()) && addressed(spare.get()), "all addressed"))
				.thenExecute(() -> {
					for (BlockPos p : List.of(DESK, LAB, SPARE)) {
						laptop(helper, p).setCharge(LaptopBlockEntity.CAPACITY);
						check(helper, laptop(helper, p).switchOn(), "starts on battery");
					}
				})
				.thenWaitUntil(reachable(helper, lab))
				.thenExecute(() -> {
					laptop(helper, DESK).addContact(lab.get().uuid());
					laptop(helper, DESK).addContact(spare.get().uuid());
					check(helper, laptop(helper, DESK).state().contacts().size() == 2, "both saved as contacts");
				});
	}

	@GameTest(maxTicks = 4000, environment = "nextech-gametest:isolated_offline")
	public void queuedMessagesReachTheirContactExactlyOnce(GameTestHelper helper) {
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> lab = new AtomicReference<>();
		AtomicReference<DeviceId> spare = new AtomicReference<>();
		AtomicLong firstId = new AtomicLong();
		network(helper, desk, lab, spare)
				.thenExecute(() -> {
					laptop(helper, DESK).message(lab.get().uuid(), "while reachable");
					check(helper, sent(helper, lab.get(), "while reachable").orElseThrow().status() == MessageStatus.SENDING, "reachable: sent at once");
				})
				.thenWaitUntil(status(helper, lab, "while reachable", MessageStatus.DELIVERED))
				.thenExecute(() -> laptop(helper, LAB).switchOff("test"))
				.thenWaitUntil(() -> unreachable(helper, lab.get()).run())
				.thenExecute(() -> {
					laptop(helper, DESK).message(lab.get().uuid(), "while off");
					ChatMessage q = sent(helper, lab.get(), "while off").orElseThrow();
					check(helper, q.status() == MessageStatus.QUEUED && q.expires() > 0, "a contact that is off: queued, with a deadline: " + q);
					firstId.set(q.id());
					check(helper, laptop(helper, DESK).log().getLast().contains("Queued for"), "the sender is told: " + laptop(helper, DESK).log().getLast());
					int before = laptop(helper, DESK).state().conversations().size();
					laptop(helper, DESK).message(UUID.randomUUID(), "to nobody");
					check(helper, laptop(helper, DESK).state().conversations().size() == before
							&& laptop(helper, DESK).log().getLast().contains("not reachable"), "an unknown device is refused, never queued");
				})
				.thenIdle(LaptopBlockEntity.DELIVERY_TICKS * 3)
				.thenExecute(() -> {
					check(helper, sent(helper, lab.get(), "while off").orElseThrow().status() == MessageStatus.QUEUED, "still waiting while lab is off");
					check(helper, received(helper, LAB, desk.get(), "while off") == 0, "nothing arrived");
					check(helper, laptop(helper, LAB).switchOn(), "lab comes back");
				})
				.thenWaitUntil(status(helper, lab, "while off", MessageStatus.DELIVERED))
				.thenExecute(() -> {
					check(helper, sent(helper, lab.get(), "while off").orElseThrow().id() == firstId.get(), "the original number");
					check(helper, received(helper, LAB, desk.get(), "while off") == 1, "received exactly once");
					check(helper, laptop(helper, DESK).state().store().get(ConversationId.device(lab.get().uuid())).orElseThrow().messages().stream()
							.filter(m -> m.text().equals("while off")).count() == 1, "one outgoing entry");
					// Unloaded, then back.
					NexTechRuntime.devices().orElseThrow().hostUnloaded(helper.getLevel(), laptop(helper, LAB));
				})
				.thenWaitUntil(() -> unreachable(helper, lab.get()).run())
				.thenExecute(() -> {
					laptop(helper, DESK).message(lab.get().uuid(), "while unloaded");
					check(helper, sent(helper, lab.get(), "while unloaded").orElseThrow().status() == MessageStatus.QUEUED, "an unloaded contact: queued");
					NexTechRuntime.devices().orElseThrow().queueHost(laptop(helper, LAB));
				})
				.thenWaitUntil(status(helper, lab, "while unloaded", MessageStatus.DELIVERED))
				.thenExecute(() -> {
					check(helper, received(helper, LAB, desk.get(), "while unloaded") == 1, "received once after the reload");
					// A forged receipt: from the wrong laptop, and malformed ones. Nothing changes.
					laptop(helper, LAB).switchOff("test");
				})
				.thenWaitUntil(() -> unreachable(helper, lab.get()).run())
				.thenExecute(() -> {
					laptop(helper, DESK).message(lab.get().uuid(), "receipt test");
					long id = sent(helper, lab.get(), "receipt test").orElseThrow().id();
					LaptopBlockEntity impostor = laptop(helper, SPARE);
					check(helper, impostor.sendRaw(desk.get().uuid(), LaptopBlockEntity.CHAT_ACK, "v2\n" + id + "\nlab"), "spare sends a receipt for lab's message");
					impostor.sendRaw(desk.get().uuid(), LaptopBlockEntity.CHAT_ACK, "v2\nnot-a-number\nlab");
					impostor.sendRaw(desk.get().uuid(), LaptopBlockEntity.CHAT_ACK, "v2\n" + id);
					impostor.sendRaw(desk.get().uuid(), LaptopBlockEntity.CHAT_ACK, "lab");
				})
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, sent(helper, lab.get(), "receipt test").orElseThrow().status() == MessageStatus.QUEUED,
							"forged and malformed receipts change nothing: " + sent(helper, lab.get(), "receipt test"));
					// The sender "restarts": its state as read back from the save, a message mid-attempt included.
					DeviceStateSavedData data = helper.getLevel().getServer().overworld().getDataStorage().computeIfAbsent(DeviceStateSavedData.TYPE);
					LaptopState saved = DeviceStateSavedData.parse(data.write()).get(desk.get(), LaptopState.SPEC);
					check(helper, saved.store().find(lab.get().uuid(), sent(helper, lab.get(), "receipt test").orElseThrow().id())
							.map(m -> m.status() == MessageStatus.QUEUED).orElse(false), "the queued message is in the save");
					laptop(helper, DESK).setState(saved);
					check(helper, laptop(helper, LAB).switchOn(), "lab back");
				})
				.thenWaitUntil(status(helper, lab, "receipt test", MessageStatus.DELIVERED))
				.thenExecute(() -> {
					check(helper, received(helper, LAB, desk.get(), "receipt test") == 1, "delivered once after the sender's restart");
					// The receiver stored a message but its receipt was lost: the sender still has it waiting (as after a crash
					// between the two saves). It is sent again under the same number, confirmed, and not stored twice.
					ConversationStore chats = laptop(helper, DESK).state().store();
					Conversation c = chats.get(ConversationId.device(lab.get().uuid())).orElseThrow();
					List<ChatMessage> forced = new ArrayList<>(c.messages());
					for (int i = 0; i < forced.size(); i++) {
						ChatMessage m = forced.get(i);
						if (m.text().equals("while off")) {
							forced.set(i, new ChatMessage(m.id(), true, m.text(), m.time(), MessageStatus.QUEUED, "receipt lost", "", "", m.expires()));
						}
					}
					List<Conversation> all = new ArrayList<>(chats.conversations());
					all.replaceAll(x -> x.id().equals(c.id()) ? new Conversation(c.id(), c.name(), c.address(), forced, c.seen()) : x);
					laptop(helper, DESK).setState(laptop(helper, DESK).state().withStore(ConversationStore.restore(all, chats.nextId())));
				})
				.thenWaitUntil(status(helper, lab, "while off", MessageStatus.DELIVERED))
				.thenExecute(() -> {
					check(helper, received(helper, LAB, desk.get(), "while off") == 1, "sent again, confirmed again, stored once");
					check(helper, laptop(helper, DESK).state().store().waiting().isEmpty(), "nothing left waiting");
					CELLS.forEach(c -> cell(helper, c, false));
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 3000, environment = "nextech-gametest:isolated_offline")
	public void removedExpiredAndFullQueues(GameTestHelper helper) {
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> lab = new AtomicReference<>();
		AtomicReference<DeviceId> spare = new AtomicReference<>();
		AtomicReference<DeviceId> replacement = new AtomicReference<>();
		network(helper, desk, lab, spare)
				.thenExecute(() -> {
					laptop(helper, SPARE).switchOff("test");
					laptop(helper, LAB).switchOff("test");
				})
				.thenWaitUntil(() -> {
					unreachable(helper, spare.get()).run();
					unreachable(helper, lab.get()).run();
				})
				.thenExecute(() -> {
					// A deadline that passes: the message expires and stays in the conversation.
					LaptopBlockEntity d = laptop(helper, DESK);
					long now = helper.getLevel().getGameTime();
					ConversationStore chats = d.state().store();
					chats.send(spare.get().uuid(), "spare", "", "about to expire", now, false);
					Conversation c = chats.get(ConversationId.device(spare.get().uuid())).orElseThrow();
					ChatMessage m = c.messages().getLast();
					List<Conversation> all = new ArrayList<>(chats.conversations());
					all.replaceAll(x -> x.id().equals(c.id()) ? new Conversation(c.id(), c.name(), c.address(), List.of(
							new ChatMessage(m.id(), true, m.text(), m.time(), MessageStatus.QUEUED, m.reason(), "", "", now + 60)), c.seen()) : x);
					d.setState(d.state().withStore(ConversationStore.restore(all, chats.nextId())));
					// The queue limit: 16 wait, the 17th is refused, nothing dropped.
					for (int i = 0; i < ConversationStore.MAX_PENDING - 1; i++) {
						d.message(lab.get().uuid(), "queued " + i);
					}
					check(helper, d.state().store().waiting().size() == ConversationStore.MAX_PENDING, "16 waiting");
					d.message(lab.get().uuid(), "one too many");
					check(helper, sent(helper, lab.get(), "one too many").isEmpty() && d.log().getLast().contains("queue is full"),
							"the 17th is refused: " + d.log().getLast());
				})
				.thenWaitUntil(status(helper, spare, "about to expire", MessageStatus.EXPIRED))
				.thenExecute(() -> {
					check(helper, sent(helper, spare.get(), "about to expire").orElseThrow().reason().equals(ConversationStore.NOT_IN_TIME), "why");
					check(helper, laptop(helper, SPARE).switchOn(), "spare back");
					// lab is removed: its queued messages fail; a replacement in its place gets none of them.
					helper.setBlock(LAB, Blocks.AIR);
				})
				.thenWaitUntil(status(helper, lab, "queued 0", MessageStatus.FAILED))
				.thenExecute(() -> {
					check(helper, sent(helper, lab.get(), "queued 0").orElseThrow().reason().equals(LaptopBlockEntity.GONE), "the laptop no longer exists");
					check(helper, laptop(helper, DESK).state().store().waiting().isEmpty(), "nothing waits for a removed laptop");
					helper.setBlock(LAB, NetworkContent.LAPTOP);
				})
				.thenWaitUntil(bound(helper, LAB, replacement))
				.thenExecute(() -> {
					check(helper, !replacement.get().equals(lab.get()), "a new device id");
					laptop(helper, LAB).setCharge(LaptopBlockEntity.CAPACITY);
					laptop(helper, LAB).switchOn();
				})
				.thenWaitUntil(reachable(helper, replacement))
				.thenIdle(LaptopBlockEntity.DELIVERY_TICKS * 3)
				.thenExecute(() -> {
					check(helper, laptop(helper, LAB).state().conversations().isEmpty(), "the replacement received nothing meant for lab");
					check(helper, received(helper, SPARE, desk.get(), "about to expire") == 0, "an expired message is never sent, even with spare back");
					check(helper, sent(helper, spare.get(), "about to expire").orElseThrow().status() == MessageStatus.EXPIRED, "and stays expired");
					CELLS.forEach(c -> cell(helper, c, false));
				})
				.thenSucceed();
	}
}
