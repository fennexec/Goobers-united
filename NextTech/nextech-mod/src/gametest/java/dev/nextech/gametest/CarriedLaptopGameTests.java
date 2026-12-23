package dev.nextech.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.network.CarriedLaptop;
import dev.nextech.mod.content.network.HeldLaptops;
import dev.nextech.mod.content.network.LaptopBlock;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.LaptopState;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.persist.DeviceRecordNbt;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import dev.nextech.mod.laptop.Site;
import dev.nextech.mod.sync.LaptopActionPayload;
import dev.nextech.mod.sync.LaptopActionPayload.Action;
import dev.nextech.mod.sync.LaptopActions;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/** Carrying a laptop (L5, docs/COMPUTER_SYSTEM.md §2.13): real players break it, carry the item and place it. */
public final class CarriedLaptopGameTests {
	private static final BlockPos A = new BlockPos(2, 2, 2);
	private static final BlockPos B = new BlockPos(6, 2, 5);
	private static final BlockPos C = new BlockPos(4, 2, 6);
	private static final String DESK = "local:files";

	private static ServerPlayer player(GameTestHelper helper, GameType mode) {
		UUID id = UUID.randomUUID();
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(id, "carry" + id.toString().substring(0, 8)), false);
		ServerPlayer player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), cookie.gameProfile(), cookie.clientInformation());
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
		player.setGameMode(mode);
		player.getInventory().clearContent();
		Vec3 at = Vec3.atCenterOf(helper.absolutePos(new BlockPos(4, 4, 3)));
		player.snapTo(at.x, at.y, at.z, 0, 0);
		return player;
	}

	private static void leave(GameTestHelper helper, ServerPlayer... players) {
		for (ServerPlayer p : players) {
			helper.getLevel().getServer().getPlayerList().remove(p);
		}
	}

	private static void check(GameTestHelper helper, boolean ok, String what) {
		helper.assertTrue(ok, Component.literal(what));
	}

	private static DeviceManager devices() {
		return NexTechRuntime.devices().orElseThrow();
	}

	private static LaptopBlockEntity laptop(GameTestHelper helper, BlockPos at) {
		return helper.getBlockEntity(at, LaptopBlockEntity.class);
	}

	private static DeviceId id(GameTestHelper helper, BlockPos at) {
		check(helper, laptop(helper, at).deviceId().isPresent(), "bound at " + at);
		return laptop(helper, at).deviceId().get();
	}

	private static void floor(GameTestHelper helper) {
		for (BlockPos p : BlockPos.betweenClosed(new BlockPos(0, 1, 0), new BlockPos(7, 1, 7))) {
			helper.setBlock(p, Blocks.OBSIDIAN);
		}
	}

	/** Puts a laptop down from the player's hand, as a click on the floor under it does. */
	private static void place(GameTestHelper helper, ServerPlayer player, ItemStack stack, BlockPos at) {
		player.setItemInHand(InteractionHand.MAIN_HAND, stack);
		BlockPos below = helper.absolutePos(at.below());
		player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND,
				new BlockHitResult(Vec3.atCenterOf(below).add(0, 0.5, 0), Direction.UP, below, false));
		helper.assertBlockPresent(NetworkContent.LAPTOP, at);
	}

	private static List<ItemStack> drops(GameTestHelper helper, boolean take) {
		List<ItemEntity> found = helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(helper.absolutePos(new BlockPos(4, 3, 4))).inflate(5),
				e -> e.getItem().is(NetworkContent.LAPTOP.asItem()));
		List<ItemStack> out = found.stream().map(e -> e.getItem().copy()).toList();
		if (take) {
			found.forEach(ItemEntity::discard);
		}
		return out;
	}

	private static void breakBy(GameTestHelper helper, ServerPlayer player, BlockPos at) {
		check(helper, player.gameMode.destroyBlock(helper.absolutePos(at)), "broken");
	}

	private static ItemStack picked(GameTestHelper helper) {
		List<ItemStack> drops = drops(helper, true);
		check(helper, drops.size() == 1 && drops.getFirst().getCount() == 1, "one laptop dropped: " + drops);
		check(helper, drops.getFirst().has(NetworkContent.CARRIED_LAPTOP), "it is the laptop, not a blank one");
		return drops.getFirst();
	}

	private static int command(GameTestHelper helper, String text) {
		var server = helper.getLevel().getServer();
		try {
			return server.getCommands().getDispatcher().execute(text, server.createCommandSourceStack().withSuppressedOutput());
		} catch (CommandSyntaxException e) {
			throw new IllegalStateException(text, e);
		}
	}

	/** Files, name, charge, windows, id and owner go along; another player may place it, it stays the owner's; the item works once. */
	@GameTest(maxTicks = 300)
	public void aLaptopIsCarriedWithEverythingOnIt(GameTestHelper helper) {
		floor(helper);
		AtomicReference<ServerPlayer> owner = new AtomicReference<>(player(helper, GameType.SURVIVAL));
		AtomicReference<ServerPlayer> other = new AtomicReference<>(player(helper, GameType.SURVIVAL));
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicReference<ItemStack> item = new AtomicReference<>();
		place(helper, owner.get(), new ItemStack(NetworkContent.LAPTOP), A);
		helper.startSequence()
				.thenWaitUntil(() -> id.set(id(helper, A)))
				.thenExecute(() -> {
					LaptopBlockEntity l = laptop(helper, A);
					l.setCharge(LaptopBlockEntity.CAPACITY / 2);
					check(helper, l.switchOn() && l.rename("roadster").isPresent() && l.createFile("plans", "dig here").isPresent(), "used");
					l.setDesk(DESK + "|0|N|0");
					check(helper, l.desk().contains(DESK), "a window open: " + l.desk());
					breakBy(helper, owner.get(), A);
					check(helper, helper.getBlockState(A).isAir(), "gone from the world");
				})
				.thenIdle(3)
				.thenExecute(() -> {
					item.set(picked(helper));
					CarriedLaptop c = item.get().get(NetworkContent.CARRIED_LAPTOP);
					check(helper, c.name().equals("roadster") && c.percent() >= 49 && c.percent() <= 50, "the item says which: " + c);
					DeviceInfo info = devices().find(id.get()).orElseThrow();
					check(helper, info.status() == DeviceStatus.STOWED && devices().findAt(info.location()).isEmpty(), "stowed, nowhere: " + info.status());
					LaptopState s = devices().states().get(id.get(), LaptopState.SPEC);
					check(helper, !s.on() && s.files().size() == 1, "shut down, file kept");
					// the item survives saving
					RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, helper.getLevel().registryAccess());
					ItemStack again = ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, item.get()).getOrThrow()).getOrThrow();
					check(helper, c.equals(again.get(NetworkContent.CARRIED_LAPTOP)), "saved and loaded: " + again);
					var record = devices().registry().get(id.get()).orElseThrow();
					check(helper, DeviceRecordNbt.decode(DeviceRecordNbt.encode(record, null)).record().equals(record), "the record is saved with its ticket");
					place(helper, other.get(), item.get().copy(), B);
				})
				.thenWaitUntil(() -> check(helper, id(helper, B).equals(id.get()), "the same laptop"))
				.thenExecute(() -> {
					LaptopBlockEntity l = laptop(helper, B);
					check(helper, l.hostname().equals("roadster") && l.state().files().getFirst().name().equals("plans") && l.stored() >= LaptopBlockEntity.CAPACITY / 2 - 1_000,
							"name, file, charge: " + l.hostname() + " " + l.stored());
					check(helper, !l.isOn() && l.switchOn() && l.desk().contains(DESK), "its windows are still open: " + l.desk());
					check(helper, helper.getBlockState(B).getValue(LaptopBlock.ON), "the lid opens");
					DeviceInfo info = devices().find(id.get()).orElseThrow();
					check(helper, info.status() == DeviceStatus.ACTIVE && info.owner().equals(java.util.Optional.of(owner.get().getUUID())), "still the owner's: " + info.owner());
					check(helper, l.mayConfigure(owner.get()) && !l.mayConfigure(other.get()), "only the owner controls with it");
					place(helper, other.get(), item.get().copy(), C); // a duplicated item
				})
				.thenWaitUntil(() -> check(helper, !id(helper, C).equals(id.get()), "a copy is another laptop"))
				.thenExecute(() -> {
					check(helper, laptop(helper, C).state().files().isEmpty() && !laptop(helper, C).hostname().equals("roadster"), "and blank");
					check(helper, devices().find(id(helper, C)).flatMap(DeviceInfo::owner).equals(java.util.Optional.of(other.get().getUUID())), "the placer's own");
					breakBy(helper, owner.get(), B);
				})
				.thenIdle(3)
				.thenExecute(() -> {
					ItemStack second = picked(helper);
					check(helper, !second.get(NetworkContent.CARRIED_LAPTOP).ticket().equals(item.get().get(NetworkContent.CARRIED_LAPTOP).ticket()), "a new ticket each time");
					place(helper, owner.get(), item.get().copy(), A); // the first item again: void
				})
				.thenWaitUntil(() -> check(helper, !id(helper, A).equals(id.get()), "an old item is void"))
				.thenExecute(() -> {
					check(helper, command(helper, "nextech laptop delete " + id.get().uuid() + " --confirm") == 1, "cleaned up");
					check(helper, devices().find(id.get()).isEmpty() && !devices().states().has(id.get()), "deleted for good");
					leave(helper, owner.get(), other.get());
				})
				.thenSucceed();
	}

	/** Never used: a plain, stackable item. Removed without a drop: deleted. Creative and explosions: nothing on it is lost. */
	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_carried_laptop")
	public void whatDropsAndWhatDoesNot(GameTestHelper helper) {
		floor(helper);
		ServerPlayer survivor = player(helper, GameType.SURVIVAL);
		ServerPlayer creative = player(helper, GameType.CREATIVE);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		place(helper, survivor, new ItemStack(NetworkContent.LAPTOP), A);
		helper.startSequence()
				.thenWaitUntil(() -> id.set(id(helper, A)))
				.thenExecute(() -> breakBy(helper, survivor, A))
				.thenIdle(2)
				.thenExecute(() -> {
					List<ItemStack> drops = drops(helper, true);
					check(helper, drops.size() == 1 && ItemStack.isSameItemSameComponents(drops.getFirst(), new ItemStack(NetworkContent.LAPTOP)), "blank: " + drops);
					check(helper, devices().find(id.get()).isEmpty(), "and its record is gone");
					place(helper, survivor, new ItemStack(NetworkContent.LAPTOP), A);
				})
				.thenWaitUntil(() -> id.set(id(helper, A)))
				.thenExecute(() -> {
					laptop(helper, A).setCharge(5_000);
					helper.setBlock(A, Blocks.AIR);
				})
				.thenIdle(2)
				.thenExecute(() -> {
					check(helper, drops(helper, true).isEmpty() && devices().find(id.get()).isEmpty(), "removed without a drop: deleted");
					place(helper, creative, new ItemStack(NetworkContent.LAPTOP), A);
				})
				.thenWaitUntil(() -> id.set(id(helper, A)))
				.thenExecute(() -> {
					laptop(helper, A).setCharge(5_000);
					breakBy(helper, creative, A);
				})
				.thenIdle(2)
				.thenExecute(() -> place(helper, survivor, picked(helper), B))
				.thenWaitUntil(() -> check(helper, id(helper, B).equals(id.get()), "creative hands it over"))
				.thenExecute(() -> {
					BlockPos p = helper.absolutePos(B);
					helper.getLevel().explode(null, p.getX() + 1.5, p.getY() + 0.5, p.getZ() + 0.5, 3, Level.ExplosionInteraction.TNT);
					helper.assertBlockNotPresent(NetworkContent.LAPTOP, B);
				})
				.thenIdle(1)
				.thenExecute(() -> place(helper, survivor, picked(helper), C))
				.thenWaitUntil(() -> check(helper, id(helper, C).equals(id.get()) && laptop(helper, C).stored() == 5_000, "an explosion drops it whole"))
				.thenExecute(() -> {
					// broken in the tick it was placed, before it was bound: the item is as good as before
					breakBy(helper, survivor, C);
				})
				.thenIdle(1)
				.thenExecute(() -> {
					place(helper, survivor, picked(helper), A);
					breakBy(helper, survivor, A);
				})
				.thenIdle(2)
				.thenExecute(() -> place(helper, survivor, picked(helper), A))
				.thenWaitUntil(() -> check(helper, id(helper, A).equals(id.get()), "placed and broken at once: not lost"))
				.thenExecute(() -> {
					helper.setBlock(A, Blocks.AIR);
					leave(helper, survivor, creative);
				})
				.thenSucceed();
	}

	/** An operator recovers a destroyed item; a crash that lost the pickup leaves one laptop; one that lost the placing is mended. */
	@GameTest(maxTicks = 300)
	public void aLostLaptopIsRecovered(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = player(helper, GameType.SURVIVAL);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicReference<ItemStack> lost = new AtomicReference<>();
		AtomicReference<net.minecraft.nbt.CompoundTag> block = new AtomicReference<>();
		place(helper, player, new ItemStack(NetworkContent.LAPTOP), A);
		helper.startSequence()
				.thenWaitUntil(() -> id.set(id(helper, A)))
				.thenExecute(() -> {
					laptop(helper, A).setCharge(5_000);
					laptop(helper, A).rename("lost one");
					block.set(laptop(helper, A).saveWithFullMetadata(helper.getLevel().registryAccess()));
					breakBy(helper, player, A);
				})
				.thenIdle(2)
				.thenExecute(() -> {
					lost.set(picked(helper)); // burnt
					check(helper, command(helper, "nextech laptop carried") >= 1, "listed");
					player.getInventory().clearContent();
					check(helper, command(helper, "nextech laptop recover " + id.get().uuid() + " " + player.getGameProfile().name()) == 1, "recovered");
					ItemStack given = player.getInventory().getNonEquipmentItems().stream().filter(s -> s.has(NetworkContent.CARRIED_LAPTOP)).findFirst().orElseThrow();
					place(helper, player, given.copy(), B);
					place(helper, player, lost.get().copy(), C); // the burnt one turns up after all
				})
				.thenWaitUntil(() -> check(helper, id(helper, B).equals(id.get()) && laptop(helper, B).hostname().equals("lost one"), "it is back"))
				.thenExecute(() -> {
					check(helper, !id(helper, C).equals(id.get()), "the earlier item is void");
					check(helper, command(helper, "nextech laptop recover " + id.get().uuid() + " " + player.getGameProfile().name()) == 0, "a placed laptop is not handed out");
					block.set(laptop(helper, B).saveWithFullMetadata(helper.getLevel().registryAccess()));
					breakBy(helper, player, B);
				})
				.thenIdle(2)
				.thenExecute(() -> {
					lost.set(picked(helper));
					// the chunk is loaded as it was before the pickup
					helper.setBlock(B, NetworkContent.LAPTOP);
					laptop(helper, B).loadWithComponents(net.minecraft.world.level.storage.TagValueInput.create(
							net.minecraft.util.ProblemReporter.DISCARDING, helper.getLevel().registryAccess(), block.get()));
				})
				.thenWaitUntil(() -> check(helper, id(helper, B).equals(id.get()) && laptop(helper, B).hostname().equals("lost one"), "the block is the laptop again"))
				.thenExecute(() -> place(helper, player, lost.get().copy(), A))
				.thenWaitUntil(() -> check(helper, !id(helper, A).equals(id.get()), "and its item is void: never two"))
				.thenExecute(() -> {
					helper.setBlock(B, Blocks.AIR);
					leave(helper, player);
				})
				.thenSucceed();
	}

	/** Carried away it is unavailable, not gone; a message waits and arrives where it is put down; its cable stays, power cables join it. */
	@GameTest(maxTicks = 1200, environment = "nextech-gametest:isolated_carried_laptop_messages")
	public void messagesWaitForACarriedLaptop(GameTestHelper helper) {
		BlockPos desk = new BlockPos(1, 2, 1);
		BlockPos router = new BlockPos(3, 2, 1);
		BlockPos lab = new BlockPos(5, 2, 1);
		BlockPos moved = new BlockPos(3, 2, 3);
		floor(helper);
		ServerPlayer player = player(helper, GameType.SURVIVAL);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicReference<ItemStack> item = new AtomicReference<>();
		place(helper, player, new ItemStack(NetworkContent.LAPTOP), desk);
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.above());
		place(helper, player, new ItemStack(NetworkContent.LAPTOP), lab);
		CableService service = HiddenCables.service(helper);
		helper.startSequence()
				.thenWaitUntil(() -> id.set(id(helper, lab)))
				.thenIdle(10)
				.thenExecute(() -> {
					for (BlockPos c : List.of(new BlockPos(2, 2, 1), new BlockPos(4, 2, 1), new BlockPos(3, 2, 2))) {
						check(helper, service.place(HiddenCables.pos(helper, c), null).done(), "cable");
					}
					for (BlockPos l : List.of(desk, lab)) {
						laptop(helper, l).setCharge(LaptopBlockEntity.CAPACITY);
						laptop(helper, l).switchOn();
					}
				})
				.thenWaitUntil(() -> check(helper, reaches(helper, desk, id.get()), "reachable"))
				.thenExecute(() -> {
					laptop(helper, desk).addContact(id.get().uuid());
					laptop(helper, desk).message(id.get().uuid(), "before");
				})
				.thenWaitUntil(() -> check(helper, messages(helper, lab, id.get()) == 1, "delivered"))
				.thenExecute(() -> breakBy(helper, player, lab))
				.thenIdle(2)
				.thenExecute(() -> item.set(picked(helper)))
				.thenWaitUntil(() -> check(helper, !reaches(helper, desk, id.get()), "not reachable while carried"))
				.thenExecute(() -> {
					var contact = laptop(helper, desk).snapshot(player, false).contacts().getFirst();
					check(helper, contact.state() == dev.nextech.mod.sync.LaptopScreenPayload.UNAVAILABLE, "unavailable, not gone: " + contact);
					check(helper, Site.nearby(laptop(helper, desk), i -> i.id().equals(id.get())).isEmpty(), "not listed where it stood");
					laptop(helper, desk).message(id.get().uuid(), "while carried");
				})
				.thenIdle(60)
				.thenExecute(() -> {
					place(helper, player, item.get(), moved);
				})
				.thenWaitUntil(() -> check(helper, id(helper, moved).equals(id.get()), "put down elsewhere"))
				.thenExecute(() -> {
					service.addLink(HiddenCables.pos(helper, new BlockPos(3, 2, 2)), dev.nextech.core.network.cable.CableFace.of(Direction.SOUTH.ordinal()));
					check(helper, laptop(helper, moved).switchOn(), "on");
				})
				.thenWaitUntil(() -> check(helper, messages(helper, moved, id.get()) == 2, "the waiting message arrives, once, after the first"))
				.thenIdle(60)
				.thenExecute(() -> {
					check(helper, messages(helper, moved, id.get()) == 2, "still once");
					for (BlockPos c : List.of(new BlockPos(2, 2, 1), new BlockPos(4, 2, 1), new BlockPos(3, 2, 2))) {
						service.remove(HiddenCables.pos(helper, c));
					}
					helper.setBlock(moved, Blocks.AIR);
					helper.setBlock(desk, Blocks.AIR);
					leave(helper, player);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ in the hand

	private static LaptopBlockEntity held(ServerPlayer player) {
		return HeldLaptops.heard(player);
	}

	private static void useInAir(GameTestHelper helper, ServerPlayer player) {
		player.gameMode.useItem(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
	}

	private static void ask(ServerPlayer player, Action action, String text) {
		LaptopActions.handle(player, new LaptopActionPayload(LaptopActionPayload.HELD, action, java.util.Optional.empty(), 0, text));
	}

	private static CarriedLaptop inHand(ServerPlayer player) {
		return player.getMainHandItem().get(NetworkContent.CARRIED_LAPTOP);
	}

	private static String why(GameTestHelper helper, BlockPos ap, DeviceId laptop, ServerPlayer player) {
		var engine = NexTechRuntime.network().orElseThrow().engine();
		var blocks = NexTechRuntime.network().orElseThrow().blocks().orElseThrow();
		DeviceId a = helper.getBlockEntity(ap, dev.nextech.mod.device.DeviceHostBlockEntity.class).deviceId().orElseThrow();
		return "ap " + engine.info(a) + " range " + blocks.range(a) + " covers " + blocks.inRange(laptop, a) + " at " + helper.absolutePos(ap) + " player "
				+ player.blockPosition() + "; laptop " + engine.info(laptop) + " admitted " + NexTechRuntime.network().orElseThrow().admission().isAdmitted(laptop);
	}

	/** Used in the hand: wireless where the player stands, out of range when they walk off, messages both ways; asleep when the screen closes. */
	@GameTest(maxTicks = 1500, environment = "nextech-gametest:isolated_carried_laptop_hand")
	public void aLaptopWorksInTheHand(GameTestHelper helper) {
		BlockPos desk = new BlockPos(1, 2, 1);
		BlockPos router = new BlockPos(3, 2, 1);
		BlockPos ap = new BlockPos(5, 2, 1);
		floor(helper);
		ServerPlayer player = player(helper, GameType.SURVIVAL);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicReference<DeviceId> deskId = new AtomicReference<>();
		AtomicReference<Long> charge = new AtomicReference<>();
		CableService service = HiddenCables.service(helper);
		Vec3 near = player.position();
		place(helper, player, new ItemStack(NetworkContent.LAPTOP), desk);
		place(helper, player, new ItemStack(NetworkContent.LAPTOP), C);
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.above());
		TestPower.powered(helper, ap, NetworkContent.ACCESS_POINT, ap.above());
		helper.startSequence()
				.thenWaitUntil(() -> {
					id.set(id(helper, C));
					deskId.set(id(helper, desk));
				})
				.thenIdle(10)
				.thenExecute(() -> {
					for (BlockPos c : List.of(new BlockPos(2, 2, 1), new BlockPos(4, 2, 1))) {
						check(helper, service.place(HiddenCables.pos(helper, c), null).done(), "cable");
					}
					NexTechRuntime.network().orElseThrow().blocks().orElseThrow().setRange(
							helper.getBlockEntity(ap, dev.nextech.mod.device.DeviceHostBlockEntity.class).deviceId().orElseThrow(), 16);
					laptop(helper, desk).setCharge(LaptopBlockEntity.CAPACITY);
					laptop(helper, desk).switchOn();
					laptop(helper, C).setCharge(LaptopBlockEntity.CAPACITY / 2);
					laptop(helper, C).rename("pocket");
					player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
					breakBy(helper, player, C);
				})
				.thenIdle(2)
				.thenExecute(() -> {
					player.setItemInHand(InteractionHand.MAIN_HAND, picked(helper));
					check(helper, held(player) == null, "nothing runs in the pocket");
					useInAir(helper, player);
					check(helper, held(player) != null && held(player).isOn() && held(player).hostname().equals("pocket"), "on, in the hand");
					check(helper, player.getMainHandItem().has(NetworkContent.LAPTOP_OPEN), "everyone sees it open");
					check(helper, helper.getLevel().getBlockState(player.blockPosition()).isAir(), "no block at the player");
					check(helper, devices().find(id.get()).orElseThrow().status() == DeviceStatus.STOWED && devices().liveHost(id.get()).isPresent(), "carried and live");
				})
				.thenWaitUntil(() -> {
					ask(player, Action.REFRESH, "");
					check(helper, reaches(helper, desk, id.get()), "on the network by the access point: " + (held(player) == null ? "asleep" : held(player).connectionStatus())
							+ ", desk " + laptop(helper, desk).connectionStatus() + "; " + why(helper, ap, id.get(), player));
				})
				.thenExecute(() -> {
					laptop(helper, desk).addContact(id.get().uuid()); // only contacts can be written to while away
					laptop(helper, desk).message(id.get().uuid(), "to the hand");
					held(player).message(deskId.get().uuid(), "from the hand");
				})
				.thenWaitUntil(() -> {
					ask(player, Action.REFRESH, "");
					check(helper, messages(helper, C, id.get()) == 2 && messages(helper, desk, deskId.get()) == 2, "messages both ways");
				})
				.thenExecute(() -> {
					check(helper, NexTechRuntime.energy().orElseThrow().verify().isEmpty() && NexTechRuntime.energy().orElseThrow().node(id.get()).isEmpty(), "no part of the power grid");
					ask(player, Action.DESK, DESK + "|0|N|0");
					player.setPos(near.x + 40, near.y, near.z);
				})
				.thenWaitUntil(() -> {
					ask(player, Action.REFRESH, "");
					check(helper, held(player) != null && !reaches(helper, desk, id.get()), "walked out of range: still on, not reachable");
				})
				.thenExecute(() -> player.setPos(near))
				.thenWaitUntil(() -> {
					ask(player, Action.REFRESH, "");
					check(helper, reaches(helper, desk, id.get()), "back in range");
				})
				.thenExecute(() -> {
					charge.set(held(player).stored());
					check(helper, charge.get() < LaptopBlockEntity.CAPACITY / 2, "it runs on its battery");
					ask(player, Action.FOLD, "");
					check(helper, held(player) == null && devices().liveHost(id.get()).isEmpty(), "the screen closed: asleep");
					check(helper, !player.getMainHandItem().has(NetworkContent.LAPTOP_OPEN), "and shut");
					check(helper, inHand(player).desk().contains(DESK) && inHand(player).name().equals("pocket"), "the item keeps the windows: " + inHand(player));
				})
				.thenWaitUntil(() -> check(helper, !reaches(helper, desk, id.get()), "not reachable asleep"))
				.thenExecute(() -> laptop(helper, desk).message(id.get().uuid(), "while asleep"))
				.thenIdle(60)
				.thenExecute(() -> {
					check(helper, devices().states().get(id.get(), LaptopState.SPEC).stored() == charge.get(), "uses nothing asleep");
					check(helper, messages(helper, C, id.get()) == 2, "the message waits");
					useInAir(helper, player);
					check(helper, held(player) != null && held(player).desk().contains(DESK), "opened again, with its windows");
				})
				.thenWaitUntil(() -> {
					ask(player, Action.REFRESH, "");
					check(helper, messages(helper, C, id.get()) == 3, "and it arrives: held " + (held(player) == null ? "no" : held(player).connectionStatus() + " log " + held(player).log())
							+ "; reaches " + reaches(helper, desk, id.get()) + "; desk log " + laptop(helper, desk).log() + " " + laptop(helper, desk).state().conversations());
				})
				.thenExecute(() -> {
					// placed while in use (a client that never closed its screen)
					place(helper, player, player.getMainHandItem(), B);
				})
				.thenWaitUntil(() -> check(helper, id(helper, B).equals(id.get()) && held(player) == null, "placed: one laptop"))
				.thenExecute(() -> {
					check(helper, devices().liveHost(id.get()).orElseThrow() == laptop(helper, B) && !devices().isHeld(id.get()), "the block is it");
					check(helper, messages(helper, B, id.get()) == 3 && laptop(helper, B).hostname().equals("pocket"), "with everything");
					for (BlockPos c : List.of(new BlockPos(2, 2, 1), new BlockPos(4, 2, 1))) {
						service.remove(HiddenCables.pos(helper, c));
					}
					helper.setBlock(B, Blocks.AIR);
					helper.setBlock(desk, Blocks.AIR);
					leave(helper, player);
				})
				.thenSucceed();
	}

	/** What ends a use, and what never starts one: item gone from the hand, silence, death, leaving, empty battery, blank, a copy, a second user. */
	@GameTest(maxTicks = 600, environment = "nextech-gametest:isolated_carried_laptop_hand_end")
	public void aUseInTheHandEnds(GameTestHelper helper) {
		floor(helper);
		ServerPlayer player = player(helper, GameType.SURVIVAL);
		ServerPlayer other = player(helper, GameType.SURVIVAL);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicReference<ItemStack> item = new AtomicReference<>();
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(NetworkContent.LAPTOP));
		useInAir(helper, player);
		check(helper, held(player) == null && inHand(player) == null, "a blank laptop has no charge");
		place(helper, player, new ItemStack(NetworkContent.LAPTOP), A);
		helper.startSequence()
				.thenWaitUntil(() -> id.set(id(helper, A)))
				.thenExecute(() -> {
					laptop(helper, A).setCharge(10_000);
					breakBy(helper, player, A);
				})
				.thenIdle(2)
				.thenExecute(() -> {
					item.set(picked(helper));
					player.setItemInHand(InteractionHand.MAIN_HAND, item.get().copy());
					useInAir(helper, player);
					check(helper, held(player) != null, "in use");
					other.setItemInHand(InteractionHand.MAIN_HAND, item.get().copy());
					useInAir(helper, other);
					check(helper, held(other) == null, "one user at a time, copy or not");
					player.getInventory().setItem(20, player.getMainHandItem()); // put away while open
					player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
				})
				.thenIdle(2)
				.thenExecute(() -> {
					check(helper, devices().liveHost(id.get()).isEmpty(), "out of the hand: asleep");
					player.getInventory().tick(); // a real player's inventory does this each tick
					check(helper, !player.getInventory().getItem(20).has(NetworkContent.LAPTOP_OPEN), "and shut in the pocket");
					player.getInventory().setItem(20, ItemStack.EMPTY);
					player.setItemInHand(InteractionHand.MAIN_HAND, item.get().copy());
					useInAir(helper, player);
					check(helper, held(player) != null, "and again");
				})
				.thenIdle(110)
				.thenExecute(() -> {
					check(helper, devices().liveHost(id.get()).isEmpty(), "a screen that says nothing is gone");
					useInAir(helper, player);
					player.setHealth(0);
				})
				.thenIdle(1)
				.thenExecute(() -> {
					check(helper, devices().liveHost(id.get()).isEmpty(), "its player died");
					player.setHealth(20);
					player.setItemInHand(InteractionHand.MAIN_HAND, item.get().copy());
					useInAir(helper, player);
					check(helper, held(player) != null, "in use");
					held(player).setCharge(100);
				})
				.thenWaitUntil(() -> check(helper, devices().liveHost(id.get()).isEmpty(), "battery empty"))
				.thenExecute(() -> {
					check(helper, inHand(player).percent() == 0, "the item says so: " + inHand(player));
					useInAir(helper, player);
					check(helper, held(player) == null, "and it does not start");
					check(helper, command(helper, "nextech laptop recover " + id.get().uuid() + " " + other.getGameProfile().name()) == 1, "recovered to another player");
					useInAir(helper, player);
					check(helper, held(player) == null, "the old item is only a copy now");
					ServerPlayer gone = player(helper, GameType.SURVIVAL);
					gone.setItemInHand(InteractionHand.MAIN_HAND, other.getInventory().getNonEquipmentItems().stream()
							.filter(s -> s.has(NetworkContent.CARRIED_LAPTOP) && !s.get(NetworkContent.CARRIED_LAPTOP).equals(item.get().get(NetworkContent.CARRIED_LAPTOP)))
							.findFirst().orElseThrow().copy());
					devices().states().put(id.get(), LaptopState.SPEC, devices().states().get(id.get(), LaptopState.SPEC).withStored(5_000));
					useInAir(helper, gone);
					check(helper, held(gone) != null, "in use");
					gone.connection.onDisconnect(new net.minecraft.network.DisconnectionDetails(Component.literal("left")));
				})
				.thenIdle(1)
				.thenExecute(() -> {
					check(helper, devices().liveHost(id.get()).isEmpty(), "its player left");
					command(helper, "nextech laptop delete " + id.get().uuid() + " --confirm");
					leave(helper, player, other);
				})
				.thenSucceed();
	}

	private static boolean reaches(GameTestHelper helper, BlockPos from, DeviceId to) {
		return laptop(helper, from).peers().stream().anyMatch(p -> p.id().equals(to.uuid()));
	}

	private static long messages(GameTestHelper helper, BlockPos at, DeviceId id) {
		return devices().states().get(id, LaptopState.SPEC).conversations().stream().mapToLong(c -> c.messages().size()).sum();
	}
}
