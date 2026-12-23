package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.core.messaging.Contact;
import dev.nextech.core.messaging.ConversationId;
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
import dev.nextech.mod.sync.LaptopActionPayload;
import dev.nextech.mod.sync.LaptopActionPayload.Action;
import dev.nextech.mod.sync.LaptopActions;
import dev.nextech.mod.sync.LaptopScreenPayload;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * M9.2 contacts against real laptops on a router: only a reachable laptop's real device can be
 * saved (forged, unreachable, non-laptop and out-of-reach requests refused), a contact's name is
 * this laptop's label (never the other laptop's hostname, never changed by it), removing a contact
 * keeps its conversation, a contact survives the other laptop switching off, unloading and being
 * removed (shown unavailable / gone), a replacement laptop with a new UUID is not the old contact,
 * and contacts are saved per laptop.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class LaptopContactGameTests {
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

	private static ServerPlayer playerAt(GameTestHelper helper, BlockPos near, List<ServerPlayer> made) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		BlockPos p = helper.absolutePos(near.south(2));
		player.setPos(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
		made.add(player);
		return player;
	}

	/** A request as the network receiver passes it (each call with a fresh player: the action rate limit is per player). */
	private static void request(GameTestHelper helper, List<ServerPlayer> made, Action action, UUID target, String text) {
		LaptopActions.handle(playerAt(helper, DESK, made), new LaptopActionPayload(helper.absolutePos(DESK), action, Optional.ofNullable(target), 0, text));
	}

	private static List<Contact> contacts(GameTestHelper helper) {
		return laptop(helper, DESK).state().contacts();
	}

	private static Optional<LaptopScreenPayload.Contact> shown(GameTestHelper helper, List<ServerPlayer> made, UUID device) {
		return laptop(helper, DESK).snapshot(playerAt(helper, DESK, made), false).contacts().stream()
				.filter(c -> c.key().equals(ConversationId.device(device).encode())).findFirst();
	}

	@GameTest(maxTicks = 1000, environment = "nextech-gametest:isolated_contacts")
	public void contactsAreDevicesNotNames(GameTestHelper helper) {
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> lab = new AtomicReference<>();
		AtomicReference<DeviceId> spare = new AtomicReference<>();
		AtomicReference<DeviceId> router = new AtomicReference<>();
		AtomicReference<DeviceId> replacement = new AtomicReference<>();
		List<ServerPlayer> made = new ArrayList<>();
		helper.setBlock(DESK, NetworkContent.LAPTOP);
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		helper.setBlock(LAB, NetworkContent.LAPTOP);
		helper.setBlock(SPARE, NetworkContent.LAPTOP);
		helper.startSequence()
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
					laptop(helper, LAB).setState(laptop(helper, LAB).state().withHostname("lab"));
				})
				.thenWaitUntil(() -> check(helper, laptop(helper, DESK).peers().stream().anyMatch(p -> p.id().equals(lab.get().uuid())), "lab reachable"))
				.thenExecute(() -> {
					// Saving: through the request path, a real reachable laptop only.
					request(helper, made, Action.ADD_CONTACT, lab.get().uuid(), "a name the client made up");
					check(helper, contacts(helper).equals(List.of(new Contact(lab.get().uuid(), "lab"))),
							"lab saved under its device, named by the server's hostname: " + contacts(helper));
					request(helper, made, Action.ADD_CONTACT, lab.get().uuid(), "");
					check(helper, contacts(helper).size() == 1, "saving again makes no duplicate");
					check(helper, laptop(helper, DESK).log().getLast().contains("already a contact"), "and says so");
					request(helper, made, Action.ADD_CONTACT, UUID.randomUUID(), "");
					check(helper, contacts(helper).size() == 1 && laptop(helper, DESK).log().getLast().contains("not reachable"),
							"a made-up device is refused: " + laptop(helper, DESK).log().getLast());
					request(helper, made, Action.ADD_CONTACT, router.get().uuid(), "");
					check(helper, contacts(helper).size() == 1, "a router is not a laptop: refused");
					request(helper, made, Action.ADD_CONTACT, null, "");
					check(helper, contacts(helper).size() == 1, "no target: nothing");
					ServerPlayer far = playerAt(helper, DESK, made);
					BlockPos d = helper.absolutePos(DESK);
					far.setPos(d.getX() + 40, d.getY(), d.getZ());
					LaptopActions.handle(far, new LaptopActionPayload(d, Action.REMOVE_CONTACT, Optional.of(lab.get().uuid()), 0, ""));
					check(helper, contacts(helper).size() == 1, "a player out of reach cannot change this laptop's contacts");
					// Renaming changes only this laptop's label.
					request(helper, made, Action.RENAME_CONTACT, lab.get().uuid(), "  Alice's   desk ");
					check(helper, contacts(helper).getFirst().name().equals("Alice's desk"), "renamed: " + contacts(helper));
					check(helper, laptop(helper, LAB).hostname().equals("lab"), "the laptop itself keeps its hostname");
					request(helper, made, Action.RENAME_CONTACT, lab.get().uuid(), "   ");
					check(helper, contacts(helper).getFirst().name().equals("Alice's desk"), "a blank name is refused");
					request(helper, made, Action.RENAME_CONTACT, spare.get().uuid(), "not saved");
					check(helper, contacts(helper).size() == 1 && laptop(helper, DESK).log().getLast().contains("no such contact"),
							"renaming a device that is not saved changes nothing");
					// The laptop renames itself: the contact keeps its label and identity.
					laptop(helper, LAB).setState(laptop(helper, LAB).state().withHostname("lab-renamed"));
					LaptopScreenPayload.Contact c = shown(helper, made, lab.get().uuid()).orElseThrow();
					check(helper, c.name().equals("Alice's desk") && c.hostname().equals("lab-renamed") && c.state() == LaptopScreenPayload.REACHABLE
							&& c.tag().equals(lab.get().uuid().toString().substring(0, 6)), "label kept, hostname shown beside it: " + c);
					// Starting a conversation through the contact; removing the contact keeps it.
					laptop(helper, DESK).message(lab.get().uuid(), "hello Alice");
				})
				.thenWaitUntil(() -> check(helper, shown(helper, made, lab.get().uuid()).map(LaptopScreenPayload.Contact::hasConversation).orElse(false),
						"the contact has a conversation"))
				.thenExecute(() -> {
					request(helper, made, Action.REMOVE_CONTACT, lab.get().uuid(), "");
					check(helper, contacts(helper).isEmpty(), "removed");
					check(helper, laptop(helper, DESK).state().store().get(ConversationId.device(lab.get().uuid())).isPresent(),
							"its conversation is kept");
					check(helper, laptop(helper, LAB).isOn() && laptop(helper, LAB).hostname().equals("lab-renamed"), "the other laptop untouched");
					request(helper, made, Action.REMOVE_CONTACT, lab.get().uuid(), "");
					check(helper, laptop(helper, DESK).log().getLast().contains("no such contact"), "removing again: no such contact");
					check(helper, laptop(helper, SPARE).state().contacts().isEmpty(), "another laptop's contacts are its own");
					laptop(helper, DESK).addContact(lab.get().uuid());
					laptop(helper, DESK).addContact(spare.get().uuid());
					check(helper, contacts(helper).size() == 2, "saved again, and spare too");
					// Unavailable: switched off, then unloaded. The contact stays.
					laptop(helper, LAB).switchOff("test");
				})
				.thenWaitUntil(() -> check(helper, shown(helper, made, lab.get().uuid()).map(c -> c.state() == LaptopScreenPayload.UNAVAILABLE)
						.orElse(false), "a switched-off contact is unavailable"))
				.thenExecute(() -> {
					check(helper, shown(helper, made, lab.get().uuid()).orElseThrow().hostname().isEmpty(), "its hostname is not shown while unreachable");
					check(helper, laptop(helper, LAB).switchOn(), "on again");
					NexTechRuntime.devices().orElseThrow().hostUnloaded(helper.getLevel(), laptop(helper, LAB));
				})
				.thenWaitUntil(() -> check(helper, shown(helper, made, lab.get().uuid()).map(c -> c.state() == LaptopScreenPayload.UNAVAILABLE)
						.orElse(false), "an unloaded contact is unavailable, still saved"))
				.thenExecute(() -> {
					check(helper, contacts(helper).size() == 2, "kept while unloaded");
					NexTechRuntime.devices().orElseThrow().queueHost(laptop(helper, LAB));
					// Removed: the block goes; the contact stays, shown as gone.
					helper.setBlock(LAB, Blocks.AIR);
				})
				.thenWaitUntil(() -> check(helper, shown(helper, made, lab.get().uuid()).map(c -> c.state() == LaptopScreenPayload.GONE).orElse(false),
						"a removed laptop's contact is gone, still listed: " + shown(helper, made, lab.get().uuid())))
				.thenExecute(() -> helper.setBlock(LAB, NetworkContent.LAPTOP)) // a replacement in the same place
				.thenWaitUntil(bound(helper, LAB, replacement))
				.thenExecute(() -> {
					check(helper, !replacement.get().equals(lab.get()), "the replacement has a new device id");
					laptop(helper, LAB).setCharge(LaptopBlockEntity.CAPACITY);
					laptop(helper, LAB).switchOn();
				})
				.thenWaitUntil(() -> check(helper, laptop(helper, DESK).peers().stream().anyMatch(p -> p.id().equals(replacement.get().uuid())),
						"the replacement is reachable"))
				.thenExecute(() -> {
					check(helper, shown(helper, made, lab.get().uuid()).map(c -> c.state() == LaptopScreenPayload.GONE).orElse(false),
							"the old contact stays gone");
					check(helper, shown(helper, made, replacement.get().uuid()).isEmpty(), "the replacement is not a contact (nothing inherited)");
					check(helper, contacts(helper).stream().noneMatch(c -> c.device().equals(replacement.get().uuid())), "nor in the saved book");
					// Saved with the laptop's device state.
					DeviceStateSavedData data = helper.getLevel().getServer().overworld().getDataStorage().computeIfAbsent(DeviceStateSavedData.TYPE);
					LaptopState saved = DeviceStateSavedData.parse(data.write()).get(desk.get(), LaptopState.SPEC);
					check(helper, saved.contacts().stream().map(Contact::device).toList().equals(List.of(lab.get().uuid(), spare.get().uuid())),
							"the contacts are saved: " + saved.contacts());
					CELLS.forEach(c -> cell(helper, c, false));
					made.forEach(p -> p.setPos(p.getX() + 5000, p.getY(), p.getZ()));
				})
				.thenSucceed();
	}
}
