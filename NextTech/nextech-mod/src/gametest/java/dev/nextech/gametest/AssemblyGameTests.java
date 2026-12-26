package dev.nextech.gametest;

import dev.nextech.mod.api.machine.Fastening;
import dev.nextech.mod.api.machine.MachineKitBlock;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.api.machine.MachineSize;
import dev.nextech.mod.content.diesel.DieselContent;
import dev.nextech.mod.content.kit.Assembly;
import dev.nextech.mod.content.kit.KitContent;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Panels on machines, and parts that players fasten by hand. */
public final class AssemblyGameTests {
	private static final int ALL = 19;
	private static final BlockPos AT = new BlockPos(3, 1, 3);

	private static void check(GameTestHelper helper, boolean ok, String what) {
		helper.assertTrue(ok, Component.literal(what));
	}

	private static ItemStack item(String name) {
		return new ItemStack(BuiltInRegistries.ITEM.getValue(ResourceLocation.fromNamespaceAndPath("nextech", name)));
	}

	private static MachineKitBlockEntity machine(GameTestHelper helper, Direction facing, int parts) {
		helper.setBlock(AT, DieselContent.GENERATOR.block().defaultBlockState().setValue(MachineKitBlock.FACING, facing));
		MachineKitBlockEntity machine = helper.getBlockEntity(AT, MachineKitBlockEntity.class);
		for (int i = 0; i < parts; i++) {
			check(helper, machine.addNext(), "piece " + i);
		}
		return machine;
	}

	/** Uses what is in the hand on the outside of the block that is aimed at. */
	private static InteractionResult use(GameTestHelper helper, Player player, BlockPos at, Direction side) {
		BlockPos pos = helper.absolutePos(at);
		BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos).relative(side, 0.5), side, pos, false);
		InteractionResult r = helper.getLevel().getBlockState(pos).useItemOn(player.getMainHandItem(), helper.getLevel(), player, InteractionHand.MAIN_HAND, hit);
		return r instanceof InteractionResult.TryEmptyHandInteraction ? helper.getLevel().getBlockState(pos).useWithoutItem(helper.getLevel(), player, hit) : r;
	}

	private static int dropped(GameTestHelper helper, Item item) {
		return helper.getEntities(net.minecraft.world.entity.EntityType.ITEM).stream().map(ItemEntity::getItem).filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
	}

	/** Whichever way the machine faces, a panel goes on exactly the block and the side aimed at. */
	@GameTest(maxTicks = 20)
	public void aPanelGoesWhereThePlayerAims(GameTestHelper helper) {
		for (Direction facing : Direction.Plane.HORIZONTAL) {
			MachineKitBlockEntity machine = machine(helper, facing, ALL);
			Player player = helper.makeMockPlayer(GameType.SURVIVAL);
			int outside = 0;
			MachineSize size = machine.kit().size();
			for (BlockPos cell : BlockPos.betweenClosed(0, 0, 0, size.width() - 1, size.height() - 1, size.depth() - 1)) {
				BlockPos at = MachineSize.place(AT, facing, cell);
				for (Direction side : Direction.values()) {
					Direction local = side.getAxis() == Direction.Axis.Y ? side : null;
					for (Direction d : Direction.Plane.HORIZONTAL) { // the slow way, to compare with
						if (MachineSize.place(BlockPos.ZERO, facing, BlockPos.ZERO.relative(d)).equals(BlockPos.ZERO.relative(side))) {
							local = d;
						}
					}
					if (local == Direction.DOWN || size.contains(cell.relative(local))) {
						continue;
					}
					player.setItemInHand(InteractionHand.MAIN_HAND, item("machine_panel"));
					use(helper, player, at, side);
					MachineKitBlockEntity.Panel last = machine.panels().isEmpty() ? null : machine.panels().getLast();
					check(helper, player.getMainHandItem().isEmpty() && machine.panels().size() == ++outside && last.cell().equals(cell) && last.side() == local,
							"facing " + facing + ", cell " + cell.toShortString() + ", side " + side + ": " + last);
				}
			}
			check(helper, outside == 6 + 6 + 4 + 4 + 6, outside + " places around it");
			helper.getLevel().destroyBlock(helper.absolutePos(AT), false);
			helper.killAllEntities();
		}
		helper.succeed();
	}

	/** Swapped, taken off, kept in the save and what clients get, and all back when the machine breaks. */
	@GameTest(maxTicks = 20)
	public void panelsAreSwappedKeptAndGivenBack(GameTestHelper helper) {
		MachineKitBlockEntity machine = machine(helper, Direction.NORTH, ALL - 1);
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		Item plain = KitContent.PANEL;
		Item vented = KitContent.VENTED_PANEL;
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(plain, 5));
		use(helper, player, AT, Direction.NORTH);
		check(helper, machine.panels().isEmpty() && player.getMainHandItem().getCount() == 5, "not before the machine is finished");
		machine.addNext();
		use(helper, player, AT, Direction.NORTH);
		use(helper, player, AT, Direction.NORTH);
		use(helper, player, AT, Direction.DOWN);
		check(helper, machine.panels().size() == 1 && player.getMainHandItem().getCount() == 4, "one is used, once, none below");
		use(helper, player, AT.above(), Direction.UP);
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(vented, 1));
		use(helper, player, AT, Direction.NORTH);
		check(helper, machine.panels().size() == 2 && player.getInventory().countItem(plain) == 1 && player.getInventory().countItem(vented) == 0, "swapped, the old one is back");
		check(helper, machine.finished(), "it is still finished");

		CompoundTag saved = machine.saveWithoutMetadata(helper.getLevel().registryAccess());
		for (CompoundTag tag : List.of(saved, machine.getUpdateTag(helper.getLevel().registryAccess()))) {
			MachineKitBlockEntity copy = (MachineKitBlockEntity) DieselContent.GENERATOR.block().newBlockEntity(machine.getBlockPos(), machine.getBlockState());
			copy.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, helper.getLevel().registryAccess(), tag));
			check(helper, copy.panels().size() == 2 && copy.panels().getLast().item().is(vented) && copy.panels().getLast().side() == Direction.NORTH, "kept: " + copy.panels());
		}
		player.setShiftKeyDown(true);
		player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
		use(helper, player, AT, Direction.NORTH);
		check(helper, machine.panels().size() == 1 && player.getInventory().countItem(vented) == 1, "sneak-use takes the one aimed at off");
		player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
		var redstone = machine.redstone();
		use(helper, player, AT, Direction.NORTH);
		check(helper, machine.panels().size() == 1 && machine.redstone() != redstone, "without a panel there it is the redstone mode again");
		helper.getLevel().destroyBlock(helper.absolutePos(AT), true);
		helper.runAfterDelay(2, () -> {
			check(helper, dropped(helper, plain) == 1 && dropped(helper, vented) == 0, "the last one drops, once");
			helper.succeed();
		});
	}

	/** A player on the server in survival mode; the game's own mock player always says it is in creative mode, and so pays for nothing. */
	static ServerPlayer survivor(GameTestHelper helper) {
		var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "test-builder"), false);
		var server = helper.getLevel().getServer();
		ServerPlayer player = new ServerPlayer(server, helper.getLevel(), cookie.gameProfile(), cookie.clientInformation());
		var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
		new io.netty.channel.embedded.EmbeddedChannel(connection);
		server.getPlayerList().placeNewPlayer(connection, player, cookie);
		player.setGameMode(GameType.SURVIVAL);
		return player;
	}

	private static ServerPlayer builder(GameTestHelper helper) {
		ServerPlayer player = survivor(helper);
		player.snapTo(Vec3.atBottomCenterOf(helper.absolutePos(AT.north(2))));
		List.of(new ItemStack(item("circuit_board").getItem(), 1), new ItemStack(item("iron_plate").getItem(), 2), new ItemStack(net.minecraft.world.item.Items.GLASS_PANE), new ItemStack(item("copper_wire").getItem(), 3))
				.forEach(player.getInventory()::add);
		return player;
	}

	private static void say(GameTestHelper helper, ServerPlayer player, Assembly.Word word, int spot) {
		Assembly.hear(player, new Assembly.Payload(helper.absolutePos(AT), word, spot, Vec3.atCenterOf(helper.absolutePos(AT))));
	}

	private static void leave(GameTestHelper helper, ServerPlayer player) {
		helper.getLevel().getServer().getPlayerList().remove(player);
	}

	/** A piece put in by a player is loose until all its spots are done; nothing the client says makes it faster. */
	@GameTest(maxTicks = 100)
	public void aPieceHoldsOnceAllItsSpotsAreDone(GameTestHelper helper) {
		MachineKitBlockEntity machine = machine(helper, Direction.NORTH, ALL - 1);
		ServerPlayer player = builder(helper);
		use(helper, player, AT, Direction.NORTH);
		check(helper, machine.part("panel").isPresent() && machine.loose().orElseThrow().fasten() == Fastening.WIRES && !machine.finished(), "in, but loose");
		check(helper, player.getAttached(Assembly.WORK).kind() == Fastening.NONE && player.getInventory().isEmpty(), "pushed in, and paid for");
		check(helper, machine.change("cover", "turbo") == null, "nothing else fits meanwhile");
		say(helper, player, Assembly.Word.DONE, 0);
		say(helper, player, Assembly.Word.BEGIN, 0);
		say(helper, player, Assembly.Word.DONE, 0);
		check(helper, !machine.worked(0) && player.getAttached(Assembly.WORK).spot() == 0, "nobody is that fast");
		helper.runAfterDelay(6, () -> {
			say(helper, player, Assembly.Word.DONE, 1);
			check(helper, !machine.worked(1) && !machine.worked(0), "another spot than the one worked at");
			say(helper, player, Assembly.Word.DONE, 0);
			check(helper, machine.worked(0) && machine.loose().isPresent() && !player.hasAttached(Assembly.WORK), "one of three");
			CompoundTag saved = machine.saveWithoutMetadata(helper.getLevel().registryAccess());
			check(helper, saved.getStringOr("loose", "").equals("panel") && saved.getIntOr("worked", 0) == 1, "saved as it is");
			for (int bad : new int[] {-1, 0, 3, 99}) {
				say(helper, player, Assembly.Word.BEGIN, bad);
				check(helper, !player.hasAttached(Assembly.WORK), "no work at spot " + bad);
			}
			Assembly.hear(player, new Assembly.Payload(helper.absolutePos(AT), Assembly.Word.BEGIN, 1, new Vec3(Double.NaN, 1e30, 0)));
			check(helper, player.getAttached(Assembly.WORK).place().equals(machine.middle()), "hands are never anywhere else");
			say(helper, player, Assembly.Word.STOP, 1);
			check(helper, !player.hasAttached(Assembly.WORK) && !machine.worked(1), "stopped: not done");
			say(helper, player, Assembly.Word.BEGIN, 1);
			helper.runAfterDelay(6, () -> {
				say(helper, player, Assembly.Word.DONE, 1);
				say(helper, player, Assembly.Word.BEGIN, 2);
				helper.runAfterDelay(6, () -> {
					say(helper, player, Assembly.Word.DONE, 2);
					check(helper, machine.finished() && machine.loose().isEmpty() && !player.hasAttached(Assembly.WORK), "now it holds");
					leave(helper, player);
					helper.succeed();
				});
			});
		});
	}

	/** Two players at two spots of one piece; who walks away stops, who may not build cannot begin. */
	@GameTest(maxTicks = 100)
	public void twoWorkOnOnePiece(GameTestHelper helper) {
		MachineKitBlockEntity machine = machine(helper, Direction.NORTH, ALL - 1);
		ServerPlayer one = builder(helper);
		ServerPlayer two = builder(helper);
		use(helper, one, AT, Direction.NORTH);
		say(helper, one, Assembly.Word.BEGIN, 0);
		say(helper, two, Assembly.Word.BEGIN, 2);
		helper.runAfterDelay(6, () -> {
			say(helper, one, Assembly.Word.DONE, 0);
			say(helper, two, Assembly.Word.DONE, 2);
			check(helper, machine.worked(0) && machine.worked(2) && machine.loose().isPresent(), "each did theirs");
			say(helper, one, Assembly.Word.BEGIN, 1);
			one.snapTo(one.position().add(0, 30, 0));
			two.setGameMode(GameType.ADVENTURE);
			say(helper, two, Assembly.Word.BEGIN, 1);
			check(helper, !two.hasAttached(Assembly.WORK), "not in adventure mode");
			helper.runAfterDelay(3, () -> {
				check(helper, !one.hasAttached(Assembly.WORK) && !machine.worked(1), "too far away: stopped");
				leave(helper, one);
				leave(helper, two);
				helper.succeed();
			});
		});
	}

	/** A loose piece can be taken out again, with all it was made of. */
	@GameTest(maxTicks = 20)
	public void aLoosePieceComesOutFirst(GameTestHelper helper) {
		MachineKitBlockEntity machine = machine(helper, Direction.NORTH, ALL - 1);
		ServerPlayer player = builder(helper);
		use(helper, player, AT, Direction.NORTH);
		check(helper, machine.loose().isPresent(), "loose");
		check(helper, machine.takeLast().stream().mapToInt(ItemStack::getCount).sum() == 7 && machine.loose().isEmpty() && machine.part("panel").isEmpty(), "it comes out with its materials");
		check(helper, machine.addNext() && machine.finished(), "and what machines put in holds at once");
		leave(helper, player);
		helper.succeed();
	}
}
