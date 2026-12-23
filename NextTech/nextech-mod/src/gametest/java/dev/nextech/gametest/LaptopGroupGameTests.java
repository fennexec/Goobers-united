package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.core.messaging.ChatMessage;
import dev.nextech.core.messaging.Conversation;
import dev.nextech.core.messaging.ConversationId;
import dev.nextech.core.messaging.ConversationStore;
import dev.nextech.core.messaging.Delivery;
import dev.nextech.core.messaging.Group;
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
 * M9.4 group conversations over real routed messages between four laptops on one router: one
 * logical message, one delivery per recipient with its own state; a recipient that is off waits in
 * the M9.3 queue without holding up the others; receipts change only their own recipient's state;
 * a lost receipt is repaired without a second copy; non-members and forged owners are refused; the
 * owner removes and adds members, a member leaves; a removed laptop gets nothing new; a removed
 * device's deliveries fail and its replacement inherits nothing; everything is in the save.
 */
public final class LaptopGroupGameTests {
	private static final BlockPos DESK = new BlockPos(1, 1, 1);
	private static final BlockPos ROUTER = new BlockPos(3, 1, 1);
	private static final BlockPos LAB = new BlockPos(5, 1, 1);
	private static final BlockPos SPARE = new BlockPos(3, 1, 3);
	private static final BlockPos FOURTH = new BlockPos(3, 3, 1);
	private static final List<BlockPos> CELLS = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1), new BlockPos(3, 1, 2), new BlockPos(3, 2, 1));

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

	private static Optional<Conversation> group(GameTestHelper helper, BlockPos at, ConversationId chat) {
		return laptop(helper, at).state().store().get(chat);
	}

	private static long count(GameTestHelper helper, BlockPos at, ConversationId chat, String text) {
		return group(helper, at, chat).map(c -> c.messages().stream().filter(m -> !m.outgoing() && m.text().equals(text)).count()).orElse(0L);
	}

	private static Optional<ChatMessage> sent(GameTestHelper helper, BlockPos at, ConversationId chat, String text) {
		return group(helper, at, chat).flatMap(c -> c.messages().stream().filter(m -> m.outgoing() && m.text().equals(text)).findFirst());
	}

	private static Optional<MessageStatus> delivery(GameTestHelper helper, ConversationId chat, String text, DeviceId to) {
		return sent(helper, DESK, chat, text).flatMap(m -> m.delivery(to.uuid())).map(Delivery::status);
	}

	private static Runnable reachable(GameTestHelper helper, BlockPos from, AtomicReference<DeviceId> who, boolean yes) {
		return () -> check(helper, laptop(helper, from).peers().stream().anyMatch(p -> p.id().equals(who.get().uuid())) == yes,
				who.get() + (yes ? " not reachable yet" : " still reachable"));
	}

	@GameTest(maxTicks = 4000, environment = "nextech-gametest:isolated_groups")
	public void groupMessagesAreDeliveredPerRecipient(GameTestHelper helper) {
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> lab = new AtomicReference<>();
		AtomicReference<DeviceId> spare = new AtomicReference<>();
		AtomicReference<DeviceId> fourth = new AtomicReference<>();
		AtomicReference<DeviceId> router = new AtomicReference<>();
		AtomicReference<ConversationId> chat = new AtomicReference<>();
		AtomicLong hello = new AtomicLong();
		helper.setBlock(DESK, NetworkContent.LAPTOP);
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		helper.setBlock(LAB, NetworkContent.LAPTOP);
		helper.setBlock(SPARE, NetworkContent.LAPTOP);
		helper.setBlock(FOURTH, NetworkContent.LAPTOP);
		helper.startSequence()
				.thenWaitUntil(bound(helper, DESK, desk))
				.thenWaitUntil(bound(helper, LAB, lab))
				.thenWaitUntil(bound(helper, SPARE, spare))
				.thenWaitUntil(bound(helper, FOURTH, fourth))
				.thenWaitUntil(bound(helper, ROUTER, router))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(desk.get()) && engine().isRegistered(lab.get()) && engine().isRegistered(spare.get())
						&& engine().isRegistered(fourth.get()), "admitted"))
				.thenExecute(() -> CELLS.forEach(c -> cell(helper, c, true)))
				.thenWaitUntil(() -> check(helper, addressed(desk.get()) && addressed(lab.get()) && addressed(spare.get()) && addressed(fourth.get()),
						"all addressed"))
				.thenExecute(() -> {
					for (BlockPos p : List.of(DESK, LAB, SPARE, FOURTH)) {
						laptop(helper, p).setCharge(LaptopBlockEntity.CAPACITY);
						check(helper, laptop(helper, p).switchOn(), "starts on battery");
					}
				})
				.thenWaitUntil(() -> {
					reachable(helper, DESK, lab, true).run();
					reachable(helper, DESK, spare, true).run();
				})
				.thenExecute(() -> {
					check(helper, laptop(helper, DESK).createGroup("Crew", List.of(UUID.randomUUID())).isEmpty(), "a made-up member is refused");
					check(helper, laptop(helper, DESK).createGroup("Crew", List.of(router.get().uuid())).isEmpty(), "a router is not a laptop");
					check(helper, laptop(helper, DESK).createGroup("Crew", List.of()).isEmpty(), "a group needs another laptop");
					chat.set(laptop(helper, DESK).createGroup("Crew", List.of(lab.get().uuid(), spare.get().uuid(), lab.get().uuid())).orElseThrow());
					Group g = group(helper, DESK, chat.get()).orElseThrow().group();
					check(helper, g.members().equals(List.of(desk.get().uuid(), lab.get().uuid(), spare.get().uuid())), "members, no repeat: " + g.members());
					check(helper, g.id().equals(Group.idFor(desk.get().uuid(), g.nonce())), "the id is the owner's");
				})
				.thenWaitUntil(() -> check(helper, group(helper, LAB, chat.get()).isPresent() && group(helper, SPARE, chat.get()).isPresent(),
						"the members learn of the group"))
				.thenExecute(() -> {
					check(helper, group(helper, LAB, chat.get()).orElseThrow().group().owner().equals(desk.get().uuid()), "owned by desk on lab too");
					check(helper, group(helper, FOURTH, chat.get()).isEmpty(), "a non-member learns nothing");
					laptop(helper, SPARE).switchOff("test");
				})
				.thenWaitUntil(reachable(helper, DESK, spare, false))
				.thenExecute(() -> {
					laptop(helper, DESK).groupMessage(chat.get(), "hello crew");
					ChatMessage m = sent(helper, DESK, chat.get(), "hello crew").orElseThrow();
					hello.set(m.id());
					check(helper, m.deliveries().size() == 2, "one message, a delivery per recipient");
					check(helper, delivery(helper, chat.get(), "hello crew", spare.get()).orElseThrow() == MessageStatus.QUEUED, "spare is off: queued");
				})
				.thenWaitUntil(() -> check(helper, delivery(helper, chat.get(), "hello crew", lab.get()).orElseThrow() == MessageStatus.DELIVERED,
						"lab's copy delivered"))
				.thenExecute(() -> {
					check(helper, count(helper, LAB, chat.get(), "hello crew") == 1, "lab has it once");
					check(helper, delivery(helper, chat.get(), "hello crew", spare.get()).orElseThrow() == MessageStatus.QUEUED,
							"lab's receipt does not deliver spare's copy");
					check(helper, sent(helper, DESK, chat.get(), "hello crew").orElseThrow().status() != MessageStatus.DELIVERED,
							"the message is not delivered as a whole");
					// forged receipts: a non-member for spare's copy, lab for another group, malformed
					laptop(helper, FOURTH).sendRaw(desk.get().uuid(), LaptopBlockEntity.CHAT_ACK, "g1\n" + chat.get().group().orElseThrow() + "\n" + hello.get() + "\nx");
					laptop(helper, LAB).sendRaw(desk.get().uuid(), LaptopBlockEntity.CHAT_ACK, "g1\n" + UUID.randomUUID() + "\n" + hello.get() + "\nlab");
					laptop(helper, LAB).sendRaw(desk.get().uuid(), LaptopBlockEntity.CHAT_ACK, "g1\nnot-a-uuid\n" + hello.get() + "\nlab");
					// forged group messages: a non-member, and a non-member claiming to be the owner
					Group g = group(helper, DESK, chat.get()).orElseThrow().group();
					String header = "g1\n" + g.id() + "\n500\n500\n0\n" + (g.revision() + 5) + "\n" + g.owner() + "\n" + g.nonce() + "\n"
							+ fourth.get().uuid() + "," + lab.get().uuid() + "\nTaken\nfourth\n";
					laptop(helper, FOURTH).sendRaw(lab.get().uuid(), LaptopBlockEntity.CHAT, header + "intruder");
				})
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, delivery(helper, chat.get(), "hello crew", spare.get()).orElseThrow() == MessageStatus.QUEUED, "forged receipts change nothing");
					check(helper, count(helper, LAB, chat.get(), "intruder") == 0, "a non-member's message is refused");
					check(helper, group(helper, LAB, chat.get()).orElseThrow().group().name().equals("Crew"), "and changes nothing");
					check(helper, laptop(helper, SPARE).switchOn(), "spare back");
				})
				.thenWaitUntil(() -> check(helper, delivery(helper, chat.get(), "hello crew", spare.get()).orElseThrow() == MessageStatus.DELIVERED,
						"spare's copy delivered from the queue"))
				.thenExecute(() -> {
					check(helper, count(helper, SPARE, chat.get(), "hello crew") == 1, "spare has it once");
					check(helper, sent(helper, DESK, chat.get(), "hello crew").orElseThrow().status() == MessageStatus.DELIVERED, "now delivered to all");
					// a lost receipt: lab's copy back to waiting; sent again, confirmed, not stored twice
					ConversationStore chats = laptop(helper, DESK).state().store();
					Conversation c = chats.get(chat.get()).orElseThrow();
					List<ChatMessage> forced = new ArrayList<>(c.messages());
					for (int i = 0; i < forced.size(); i++) {
						ChatMessage m = forced.get(i);
						if (m.id() == hello.get()) {
							List<Delivery> ds = m.deliveries().stream().map(d -> d.recipient().equals(lab.get().uuid())
									? new Delivery(d.recipient(), MessageStatus.QUEUED, "receipt lost") : d).toList();
							forced.set(i, new ChatMessage(m.id(), true, m.text(), m.time(), m.status(), "", "", "", m.expires(), ds, m.event()));
						}
					}
					List<Conversation> all = new ArrayList<>(chats.conversations());
					all.replaceAll(x -> x.id().equals(c.id()) ? c.withMessages(forced) : x);
					laptop(helper, DESK).setState(laptop(helper, DESK).state().withStore(ConversationStore.restore(all, chats.nextId())));
				})
				.thenWaitUntil(() -> check(helper, delivery(helper, chat.get(), "hello crew", lab.get()).orElseThrow() == MessageStatus.DELIVERED,
						"confirmed again"))
				.thenExecute(() -> {
					check(helper, count(helper, LAB, chat.get(), "hello crew") == 1, "lab still has it once");
					check(helper, delivery(helper, chat.get(), "hello crew", spare.get()).orElseThrow() == MessageStatus.DELIVERED, "spare not sent again");
					// a member writes to the group
					laptop(helper, LAB).groupMessage(chat.get(), "from lab");
				})
				.thenWaitUntil(() -> check(helper, count(helper, DESK, chat.get(), "from lab") == 1 && count(helper, SPARE, chat.get(), "from lab") == 1,
						"a member's message reaches the owner and the others"))
				.thenExecute(() -> {
					check(helper, group(helper, DESK, chat.get()).orElseThrow().messages().stream().filter(m -> m.text().equals("from lab"))
							.allMatch(m -> m.author().equals(lab.get().uuid().toString())), "authored by lab's device");
					check(helper, !laptop(helper, LAB).changeGroup(chat.get(), null, spare.get().uuid(), null), "a member cannot remove anyone");
					check(helper, group(helper, LAB, chat.get()).orElseThrow().group().has(spare.get().uuid()), "nothing changed");
					// the owner removes spare
					check(helper, laptop(helper, DESK).changeGroup(chat.get(), null, spare.get().uuid(), null), "the owner removes spare");
				})
				.thenWaitUntil(() -> check(helper, group(helper, SPARE, chat.get()).orElseThrow().group().left()
						&& !group(helper, LAB, chat.get()).orElseThrow().group().has(spare.get().uuid()), "spare learns it was removed, lab too"))
				.thenExecute(() -> {
					laptop(helper, DESK).groupMessage(chat.get(), "after removal");
					check(helper, sent(helper, DESK, chat.get(), "after removal").orElseThrow().delivery(spare.get().uuid()).isEmpty(),
							"no delivery to a removed member");
					laptop(helper, SPARE).groupMessage(chat.get(), "still here?");
					check(helper, sent(helper, SPARE, chat.get(), "still here?").isEmpty(), "a removed laptop cannot write");
					check(helper, count(helper, SPARE, chat.get(), "hello crew") == 1, "but keeps its history");
					check(helper, laptop(helper, DESK).changeGroup(chat.get(), null, null, "Crew 2"), "the owner renames the group");
					check(helper, group(helper, DESK, chat.get()).orElseThrow().group().id().equals(chat.get().group().orElseThrow()),
							"renaming keeps the identity");
				})
				.thenWaitUntil(() -> check(helper, count(helper, LAB, chat.get(), "after removal") == 1, "lab gets the later message"))
				.thenIdle(20)
				.thenExecute(() -> check(helper, count(helper, SPARE, chat.get(), "after removal") == 0, "spare does not"))
				.thenExecute(() -> check(helper, laptop(helper, DESK).changeGroup(chat.get(), fourth.get().uuid(), null, null), "the owner adds fourth"))
				.thenWaitUntil(() -> check(helper, group(helper, FOURTH, chat.get()).map(c -> c.group().has(fourth.get().uuid())).orElse(false),
						"fourth learns of the group"))
				.thenWaitUntil(() -> check(helper, group(helper, LAB, chat.get()).orElseThrow().group().name().equals("Crew 2"), "lab sees the new name"))
				.thenExecute(() -> check(helper, laptop(helper, LAB).leaveGroup(chat.get()), "lab leaves"))
				.thenWaitUntil(() -> check(helper, !group(helper, DESK, chat.get()).orElseThrow().group().has(lab.get().uuid()), "the owner sees lab gone"))
				.thenExecute(() -> {
					check(helper, !laptop(helper, DESK).leaveGroup(chat.get()), "the owner cannot leave");
					check(helper, group(helper, LAB, chat.get()).orElseThrow().group().left(), "lab has left, history kept: "
							+ group(helper, LAB, chat.get()).orElseThrow().messages().size());
					DeviceStateSavedData data = helper.getLevel().getServer().overworld().getDataStorage().computeIfAbsent(DeviceStateSavedData.TYPE);
					LaptopState saved = DeviceStateSavedData.parse(data.write()).get(desk.get(), LaptopState.SPEC);
					Group g = saved.store().get(chat.get()).orElseThrow().group();
					check(helper, g.members().equals(List.of(desk.get().uuid(), fourth.get().uuid())), "the saved group: " + g.members());
					check(helper, saved.store().find(chat.get(), hello.get()).orElseThrow().deliveries().stream()
							.allMatch(d -> d.status() == MessageStatus.DELIVERED), "and its deliveries");
					CELLS.forEach(c -> cell(helper, c, false));
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 2000, environment = "nextech-gametest:isolated_groups")
	public void aRemovedDevicesDeliveriesFailAndItsReplacementGetsNothing(GameTestHelper helper) {
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> lab = new AtomicReference<>();
		AtomicReference<DeviceId> replacement = new AtomicReference<>();
		AtomicReference<ConversationId> chat = new AtomicReference<>();
		helper.setBlock(DESK, NetworkContent.LAPTOP);
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		helper.setBlock(LAB, NetworkContent.LAPTOP);
		helper.startSequence()
				.thenWaitUntil(bound(helper, DESK, desk))
				.thenWaitUntil(bound(helper, LAB, lab))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(desk.get()) && engine().isRegistered(lab.get()), "admitted"))
				.thenExecute(() -> {
					cell(helper, CELLS.get(0), true);
					cell(helper, CELLS.get(1), true);
				})
				.thenWaitUntil(() -> check(helper, addressed(desk.get()) && addressed(lab.get()), "addressed"))
				.thenExecute(() -> {
					for (BlockPos p : List.of(DESK, LAB)) {
						laptop(helper, p).setCharge(LaptopBlockEntity.CAPACITY);
						laptop(helper, p).switchOn();
					}
				})
				.thenWaitUntil(reachable(helper, DESK, lab, true))
				.thenExecute(() -> chat.set(laptop(helper, DESK).createGroup("Pair", List.of(lab.get().uuid())).orElseThrow()))
				.thenWaitUntil(() -> check(helper, group(helper, LAB, chat.get()).isPresent(), "lab in the group"))
				.thenExecute(() -> laptop(helper, LAB).switchOff("test"))
				.thenWaitUntil(reachable(helper, DESK, lab, false))
				.thenExecute(() -> {
					laptop(helper, DESK).groupMessage(chat.get(), "for the old lab");
					check(helper, delivery(helper, chat.get(), "for the old lab", lab.get()).orElseThrow() == MessageStatus.QUEUED, "queued");
					helper.setBlock(LAB, Blocks.AIR);
				})
				.thenWaitUntil(() -> check(helper, delivery(helper, chat.get(), "for the old lab", lab.get()).orElseThrow() == MessageStatus.FAILED,
						"the removed laptop's delivery fails"))
				.thenExecute(() -> {
					check(helper, sent(helper, DESK, chat.get(), "for the old lab").orElseThrow().delivery(lab.get().uuid()).orElseThrow().reason()
							.equals(LaptopBlockEntity.GONE), "the laptop no longer exists");
					helper.setBlock(LAB, NetworkContent.LAPTOP);
				})
				.thenWaitUntil(bound(helper, LAB, replacement))
				.thenExecute(() -> {
					check(helper, !replacement.get().equals(lab.get()), "a new device id");
					laptop(helper, LAB).setCharge(LaptopBlockEntity.CAPACITY);
					laptop(helper, LAB).switchOn();
				})
				.thenWaitUntil(reachable(helper, DESK, replacement, true))
				.thenIdle(LaptopBlockEntity.DELIVERY_TICKS * 3)
				.thenExecute(() -> {
					check(helper, laptop(helper, LAB).state().conversations().isEmpty(), "the replacement inherits nothing");
					check(helper, !group(helper, DESK, chat.get()).orElseThrow().group().has(replacement.get().uuid()), "and is not a member");
					cell(helper, CELLS.get(0), false);
					cell(helper, CELLS.get(1), false);
				})
				.thenSucceed();
	}
}
