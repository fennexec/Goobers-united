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
	private static final List<String> PARTS = List.of("diesel_engine", "electrical_generator", "drive_shaft", "fuel_line", "exhaust_pipe", "control_panel");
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
		PARTS.subList(0, parts).forEach(p -> check(helper, machine.fit(item(p)) != null, p + " fits"));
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
			MachineKitBlockEntity machine = machine(helper, facing, 6);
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
		MachineKitBlockEntity machine = machine(helper, Direction.NORTH, 5);
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		Item plain = KitContent.PANEL;
		Item vented = KitContent.VENTED_PANEL;
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(plain, 5));
		use(helper, player, AT, Direction.NORTH);
		check(helper, machine.panels().isEmpty() && player.getMainHandItem().getCount() == 5, "not before the machine is finished");
		machine.fit(item("control_panel"));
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

	@SuppressWarnings("removal")
	private static ServerPlayer builder(GameTestHelper helper, String holds) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		player.snapTo(Vec3.atBottomCenterOf(helper.absolutePos(AT.north(2))));
		player.setItemInHand(InteractionHand.MAIN_HAND, item(holds));
		return player;
	}

	private static void say(GameTestHelper helper, ServerPlayer player, Assembly.Word word) {
		Assembly.hear(player, new Assembly.Payload(helper.absolutePos(AT), word));
	}

	private static void leave(GameTestHelper helper, ServerPlayer player) {
		helper.getLevel().getServer().getPlayerList().remove(player);
	}

	/** A part put in by a player is loose until they have worked at it; nothing the client says makes it faster. */
	@GameTest(maxTicks = 100)
	public void aPartHoldsOnceItIsFastened(GameTestHelper helper) {
		MachineKitBlockEntity machine = machine(helper, Direction.NORTH, 5);
		ServerPlayer player = builder(helper, "control_panel");
		use(helper, player, AT, Direction.NORTH);
		Assembly.Work work = player.getAttached(Assembly.WORK);
		check(helper, work != null && work.kind() == Fastening.WIRES && machine.part("panel").isPresent() && machine.loose().isPresent() && !machine.finished(), "in, but loose: " + work);
		check(helper, machine.fit(item("turbo_diesel_engine")) == null, "nothing else fits meanwhile");
		say(helper, player, Assembly.Word.DONE);
		check(helper, machine.loose().isPresent() && player.hasAttached(Assembly.WORK), "nobody is that fast");
		CompoundTag saved = machine.saveWithoutMetadata(helper.getLevel().registryAccess());
		check(helper, saved.getStringOr("loose", "").equals("panel"), "saved as loose");
		helper.runAfterDelay(30, () -> {
			say(helper, player, Assembly.Word.STOP);
			check(helper, !player.hasAttached(Assembly.WORK) && machine.loose().isPresent(), "stopped: still loose");
			say(helper, player, Assembly.Word.DONE);
			check(helper, machine.loose().isPresent(), "done without working is nothing");
			player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
			use(helper, player, AT, Direction.NORTH);
			check(helper, player.hasAttached(Assembly.WORK), "an empty hand goes on with it");
			helper.runAfterDelay(30, () -> {
				Assembly.hear(player, new Assembly.Payload(helper.absolutePos(AT.above()), Assembly.Word.DONE));
				check(helper, machine.loose().isPresent(), "another machine is not this one");
				say(helper, player, Assembly.Word.DONE);
				check(helper, machine.finished() && machine.loose().isEmpty() && !player.hasAttached(Assembly.WORK), "now it holds");
				leave(helper, player);
				helper.succeed();
			});
		});
	}

	/** Left to itself it takes four seconds; who walks away stops. */
	@GameTest(maxTicks = 160)
	public void itCanBeDoneWithoutTheGameButNotFromAfar(GameTestHelper helper) {
		MachineKitBlockEntity machine = machine(helper, Direction.NORTH, 4);
		ServerPlayer player = builder(helper, "exhaust_pipe");
		use(helper, player, AT, Direction.NORTH);
		check(helper, player.getAttached(Assembly.WORK).kind() == Fastening.PIPES, "pipes are connected");
		player.snapTo(player.position().add(0, 30, 0));
		helper.runAfterDelay(3, () -> {
			check(helper, !player.hasAttached(Assembly.WORK) && machine.loose().isPresent(), "too far away: stopped");
			player.snapTo(Vec3.atBottomCenterOf(helper.absolutePos(AT.north(2))));
			player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
			use(helper, player, AT, Direction.NORTH);
			say(helper, player, Assembly.Word.ITSELF);
			helper.runAfterDelay(Assembly.BY_ITSELF - 10, () -> {
				say(helper, player, Assembly.Word.DONE);
				check(helper, machine.loose().isPresent(), "it takes its time");
			});
			helper.runAfterDelay(Assembly.BY_ITSELF + 5, () -> {
				check(helper, machine.loose().isEmpty() && machine.part("exhaust").isPresent() && !player.hasAttached(Assembly.WORK), "done by itself");
				leave(helper, player);
				helper.succeed();
			});
		});
	}

	/** A loose part can be taken out again. */
	@GameTest(maxTicks = 20)
	public void aLoosePartComesOutFirst(GameTestHelper helper) {
		MachineKitBlockEntity machine = machine(helper, Direction.NORTH, 6);
		ServerPlayer player = builder(helper, "turbo_diesel_engine");
		use(helper, player, AT, Direction.NORTH);
		check(helper, machine.loose().orElseThrow().id().equals("engine") && !machine.finished(), "the better engine is loose");
		check(helper, machine.takeLast().is(item("turbo_diesel_engine").getItem()) && machine.loose().isEmpty(), "it comes out, not the last step's part");
		check(helper, machine.fit(item("diesel_engine")) != null && machine.finished(), "and what machines put in holds at once");
		leave(helper, player);
		helper.succeed();
	}
}
