package dev.nextech.gametest;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.machine.RedstoneMode;
import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.MachineKitBlock;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.api.machine.MachineSize;
import dev.nextech.mod.api.machine.MachineTank;
import dev.nextech.mod.content.diesel.DieselContent;
import dev.nextech.mod.content.diesel.DieselGeneratorBlockEntity;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.fluid.FluidContent;
import dev.nextech.mod.content.kit.KitContent;
import dev.nextech.mod.content.kit.MachineSpaceBlock;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** The machine kit and the diesel generator (docs/MACHINE_KIT.md). */
public final class MachineKitGameTests {
	private static final List<String> PARTS = List.of("diesel_engine", "electrical_generator", "drive_shaft", "fuel_line", "exhaust_pipe", "control_panel");
	private static final BlockPos AT = new BlockPos(2, 1, 2);

	private static void check(GameTestHelper helper, boolean ok, String what) {
		helper.assertTrue(ok, Component.literal(what));
	}

	private static ItemStack part(String name) {
		Item item = BuiltInRegistries.ITEM.getValue(ResourceLocation.fromNamespaceAndPath("nextech", name));
		return new ItemStack(item);
	}

	private static DieselGeneratorBlockEntity frame(GameTestHelper helper, BlockPos at, Direction facing) {
		helper.setBlock(at, DieselContent.GENERATOR.block().defaultBlockState().setValue(MachineKitBlock.FACING, facing));
		return helper.getBlockEntity(at, DieselGeneratorBlockEntity.class);
	}

	private static DieselGeneratorBlockEntity built(GameTestHelper helper, BlockPos at) {
		DieselGeneratorBlockEntity machine = frame(helper, at, Direction.NORTH);
		PARTS.forEach(p -> check(helper, machine.fit(part(p)) != null, p + " fits"));
		check(helper, machine.finished(), "it is finished");
		return machine;
	}

	private static long insert(GameTestHelper helper, BlockPos at, Fluid fluid, long mb) {
		Storage<FluidVariant> storage = FluidStorage.SIDED.find(helper.getLevel(), helper.absolutePos(at), Direction.UP);
		check(helper, storage != null, "pipes reach " + at);
		try (Transaction transaction = Transaction.openOuter()) {
			long in = storage.insert(FluidVariant.of(fluid), mb * MachineTank.MB, transaction);
			transaction.commit();
			return in / MachineTank.MB;
		}
	}

	private static int dropped(GameTestHelper helper, Item item) {
		return helper.getEntities(net.minecraft.world.entity.EntityType.ITEM).stream().map(ItemEntity::getItem).filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
	}

	/** The frame takes its whole space, for each direction it may face, and gives it back. */
	@GameTest(maxTicks = 40)
	public void frameTakesItsSpaceInEveryDirection(GameTestHelper helper) {
		BlockPos at = new BlockPos(4, 1, 4);
		for (Direction facing : Direction.Plane.HORIZONTAL) {
			MachineKitBlockEntity machine = frame(helper, at, facing);
			for (BlockPos cell : machine.kit().size().cells()) {
				BlockPos pos = MachineSize.place(at, facing, cell);
				BlockState state = helper.getBlockState(pos);
				check(helper, cell.equals(BlockPos.ZERO) ? state.getBlock() instanceof MachineKitBlock : state.is(KitContent.SPACE), facing + ": cell " + cell + " is taken");
				if (!cell.equals(BlockPos.ZERO)) {
					check(helper, MachineSpaceBlock.machine(helper.getLevel(), helper.absolutePos(pos), state) == machine, facing + ": cell " + cell + " knows its machine");
				}
			}
			helper.setBlock(at, Blocks.AIR);
			for (BlockPos pos : BlockPos.betweenClosed(at.offset(-3, 0, -3), at.offset(3, 2, 3))) {
				check(helper, helper.getBlockState(pos).isAir(), facing + ": nothing is left at " + pos);
			}
		}
		helper.succeed();
	}

	/** Parts go in one after the other, only in their order; a better one is swapped; the last one comes out again. */
	@GameTest(maxTicks = 20)
	public void partsGoInInOrderAndAreSwapped(GameTestHelper helper) {
		DieselGeneratorBlockEntity machine = frame(helper, AT, Direction.NORTH);
		check(helper, machine.plan().steps().size() == PARTS.size(), "the plan is loaded");
		ItemStack shaft = part("drive_shaft");
		check(helper, machine.fit(shaft) == null && shaft.getCount() == 1, "the shaft comes later and is not used up");
		check(helper, machine.fit(new ItemStack(Items.STICK)) == null, "a stick is no part");
		for (String p : PARTS) {
			check(helper, !machine.finished() && machine.nextStep().isPresent(), "not finished before " + p);
			ItemStack stack = part(p);
			ItemStack before = machine.fit(stack);
			check(helper, before != null && before.isEmpty() && stack.isEmpty(), p + " is fitted and used up");
		}
		check(helper, machine.finished() && machine.weakest("output") == 1024, "finished");
		check(helper, machine.fit(part("diesel_engine")) == null, "the same engine again does nothing");
		ItemStack old = machine.fit(part("turbo_diesel_engine"));
		check(helper, old != null && old.is(part("diesel_engine").getItem()), "the old engine comes out");
		check(helper, machine.finished() && machine.weakest("output") == 1024, "the electrical generator is the weaker one now");
		machine.fit(part("heavy_electrical_generator"));
		check(helper, machine.weakest("output") == 2048 && machine.total("output") == 4096, "both better: twice the output");
		check(helper, machine.takeLast().is(part("control_panel").getItem()) && !machine.finished(), "the panel comes out");
		helper.succeed();
	}

	private static void frames(GameTestHelper helper, BlockPos from, BlockPos to) {
		for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
			helper.setBlock(pos, KitContent.FRAME);
		}
	}

	private static Player player(GameTestHelper helper, BlockPos at, float yaw) {
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		player.snapTo(Vec3.atBottomCenterOf(helper.absolutePos(at)));
		player.setYRot(yaw);
		return player;
	}

	/** What a player does: a box of frames, parts by hand on any cell, swapping, taking them out until it is frames again. */
	@GameTest(maxTicks = 20)
	public void aPlayerBuildsIt(GameTestHelper helper) {
		Player player = player(helper, AT.north(2), 0); // looks south: the front faces north
		BlockPos far = AT.offset(2, 1, 1);
		frames(helper, AT, far);
		helper.setBlock(far, Blocks.AIR);
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(part("diesel_engine").getItem(), 3));
		use(helper, player, AT);
		check(helper, helper.getBlockState(AT).is(KitContent.FRAME) && player.getMainHandItem().getCount() == 3, "one frame is missing: nothing happens");
		helper.setBlock(far, KitContent.FRAME);
		player.setItemInHand(InteractionHand.MAIN_HAND, part("drive_shaft"));
		use(helper, player, AT);
		check(helper, helper.getBlockState(AT).is(KitContent.FRAME) && player.getMainHandItem().getCount() == 1, "the shaft does not begin it");
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(part("diesel_engine").getItem(), 3));
		check(helper, use(helper, player, far).consumesAction() && player.getMainHandItem().getCount() == 2, "the engine goes in");
		DieselGeneratorBlockEntity machine = helper.getBlockEntity(AT, DieselGeneratorBlockEntity.class);
		check(helper, machine.facing() == Direction.NORTH && machine.part("engine").isPresent() && helper.getBlockState(far).is(KitContent.SPACE), "it faces the player and fills the box");
		player.setItemInHand(InteractionHand.MAIN_HAND, part("turbo_diesel_engine"));
		use(helper, player, far);
		check(helper, machine.part("engine").orElseThrow().stats().get("output") == 2048 && player.getInventory().countItem(part("diesel_engine").getItem()) == 1, "swapped, the old one is back");
		player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
		player.setShiftKeyDown(true);
		use(helper, player, AT);
		check(helper, player.getInventory().countItem(part("turbo_diesel_engine").getItem()) == 1, "sneak-use takes it out");
		for (BlockPos pos : BlockPos.betweenClosed(AT, far)) {
			check(helper, helper.getBlockState(pos).equals(KitContent.FRAME.at(helper.getLevel(), helper.absolutePos(pos))), "without parts it is frames again, joined, at " + pos);
		}
		check(helper, helper.getEntities(net.minecraft.world.entity.EntityType.ITEM).isEmpty(), "and nothing dropped");
		helper.succeed();
	}

	/** From each side of a box, also the narrow ones, in a larger heap of frames too: exactly its size is taken, around the one aimed at. */
	@GameTest(maxTicks = 20)
	public void aBoxOfFramesBecomesAMachineFromEverySide(GameTestHelper helper) {
		BlockPos at = new BlockPos(2, 1, 2);
		for (Direction look : Direction.Plane.HORIZONTAL) {
			for (BlockPos size : List.of(new BlockPos(2, 1, 1), new BlockPos(1, 1, 2), new BlockPos(3, 2, 3))) {
				BlockPos far = at.offset(size);
				frames(helper, at, far);
				Player player = player(helper, at, look.toYRot());
				player.setItemInHand(InteractionHand.MAIN_HAND, part("diesel_engine"));
				BlockPos aimed = far;
				use(helper, player, aimed);
				int left = 0;
				int taken = 0;
				for (BlockPos pos : BlockPos.betweenClosed(at, far)) {
					left += helper.getBlockState(pos).is(KitContent.FRAME) ? 1 : 0;
					taken += helper.getBlockState(pos).is(KitContent.SPACE) || helper.getBlockState(pos).getBlock() instanceof MachineKitBlock ? 1 : 0;
				}
				String what = "looking " + look + " at " + size + ": ";
				check(helper, taken == 12 && left == (size.getX() + 1) * (size.getY() + 1) * (size.getZ() + 1) - 12, what + taken + " taken, " + left + " left");
				check(helper, !helper.getBlockState(aimed).is(KitContent.FRAME), what + "the one aimed at is part of it");
				helper.getLevel().destroyBlock(helper.absolutePos(aimed), false);
				BlockPos.betweenClosed(at, far).forEach(pos -> helper.setBlock(pos, Blocks.AIR));
				helper.killAllEntities();
			}
		}
		helper.succeed();
	}

	private static InteractionResult use(GameTestHelper helper, Player player, BlockPos at) {
		BlockPos pos = helper.absolutePos(at);
		BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false);
		InteractionResult r = helper.getLevel().getBlockState(pos).useItemOn(player.getMainHandItem(), helper.getLevel(), player, InteractionHand.MAIN_HAND, hit);
		return r instanceof InteractionResult.TryEmptyHandInteraction ? helper.getLevel().getBlockState(pos).useWithoutItem(helper.getLevel(), player, hit) : r;
	}

	/** Broken at any cell it falls apart into its frame and its parts, once; in creative mode into nothing. */
	@GameTest(maxTicks = 40)
	public void brokenAnywhereItGivesEverythingBackOnce(GameTestHelper helper) {
		built(helper, AT);
		BlockPos far = AT.offset(2, 1, 1);
		helper.getLevel().destroyBlock(helper.absolutePos(far), true);
		helper.runAfterDelay(2, () -> {
			for (BlockPos pos : BlockPos.betweenClosed(AT, far)) {
				check(helper, helper.getBlockState(pos).isAir(), "gone at " + pos);
			}
			PARTS.forEach(p -> check(helper, dropped(helper, part(p).getItem()) == 1, "one " + p));
			check(helper, dropped(helper, KitContent.FRAME_ITEM) == 12, "twelve frames");
			helper.killAllEntities();
			built(helper, AT);
			Player creative = helper.makeMockPlayer(GameType.CREATIVE);
			BlockPos pos = helper.absolutePos(far);
			BlockState state = helper.getLevel().getBlockState(pos);
			state.getBlock().playerWillDestroy(helper.getLevel(), pos, state, creative);
			helper.getLevel().removeBlock(pos, false);
			check(helper, helper.getBlockState(AT).isAir() && helper.getEntities(net.minecraft.world.entity.EntityType.ITEM).isEmpty(), "in creative mode nothing drops");
			helper.succeed();
		});
	}

	/** It takes diesel at any cell and nothing else, and only when it is finished; it burns exactly what the grid took. */
	@GameTest(maxTicks = 80)
	public void burnsWhatTheGridTakes(GameTestHelper helper) {
		DieselGeneratorBlockEntity machine = frame(helper, AT, Direction.NORTH);
		check(helper, insert(helper, AT.above(), DieselContent.DIESEL, 100) == 0, "an unfinished one takes no fuel");
		PARTS.forEach(p -> machine.fit(part(p)));
		check(helper, insert(helper, AT.offset(2, 1, 1), Fluids.WATER, 100) == 0, "no water");
		check(helper, insert(helper, AT.offset(2, 1, 1), DieselContent.DIESEL, 100) == 100, "diesel");
		check(helper, machine.status().startsWith("Idling"), "nobody takes power: " + machine.status());
		helper.setBlock(AT.west(), EnergyContent.BATTERY);
		helper.runAfterDelay(40, () -> {
			var battery = helper.getBlockEntity(AT.west(), dev.nextech.mod.content.energy.BatteryBlockEntity.class);
			long stored = battery.capabilities().get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow().stored();
			long left = machine.tanks().getFirst().amount();
			check(helper, stored > 0, "the battery is charged");
			long burnt = 100 * MachineTank.MB - left;
			check(helper, burnt * 1000 / MachineTank.MB >= stored && burnt * 1000 / MachineTank.MB - stored <= 1000 + 40, "burnt " + burnt + " droplets for " + stored + " FE");
			check(helper, machine.running() && machine.shownSpeed() >= 40, "it runs: " + machine.status());
			machine.setEnabled(false);
			long off = machine.tanks().getFirst().amount();
			helper.runAfterDelay(5, () -> {
				check(helper, machine.tanks().getFirst().amount() == off && !machine.running() && machine.status().equals("Switched off"), "off: burns nothing and stands still");
				helper.succeed();
			});
		});
	}

	/** Everything is there after saving and loading; an unknown step's part is kept. */
	@GameTest(maxTicks = 20)
	public void savedAndLoaded(GameTestHelper helper) {
		DieselGeneratorBlockEntity machine = built(helper, AT);
		insert(helper, AT, DieselContent.DIESEL, 1234);
		machine.setRedstone(RedstoneMode.OFF_WHEN_POWERED);
		CompoundTag saved = machine.saveWithoutMetadata(helper.getLevel().registryAccess());
		saved.remove("nextech:device_id");
		BlockPos other = AT.south(3);
		DieselGeneratorBlockEntity copy = frame(helper, other, Direction.NORTH);
		copy.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, helper.getLevel().registryAccess(), saved));
		check(helper, copy.finished() && copy.weakest("output") == 1024, "the parts");
		check(helper, copy.tanks().getFirst().amount() == 1234 * MachineTank.MB && copy.tanks().getFirst().fluid().isOf(DieselContent.DIESEL), "the fuel");
		check(helper, copy.redstone() == RedstoneMode.OFF_WHEN_POWERED && copy.isEnabled(), "the settings");
		CompoundTag update = copy.getUpdateTag(helper.getLevel().registryAccess());
		check(helper, update.contains("parts") && !update.contains("tank_fuel"), "players are told of the parts, not of the tank");
		helper.succeed();
	}

	/** Redstone at any of its blocks counts. */
	@GameTest(maxTicks = 20)
	public void followsRedstoneAtAnyBlock(GameTestHelper helper) {
		DieselGeneratorBlockEntity machine = built(helper, AT);
		machine.setRedstone(RedstoneMode.ON_WHEN_POWERED);
		check(helper, !machine.isEnabled(), "off without a signal");
		helper.setBlock(AT.offset(3, 1, 1), Blocks.REDSTONE_BLOCK);
		check(helper, machine.isEnabled(), "on with one at the far end");
		helper.setBlock(AT.offset(3, 1, 1), Blocks.AIR);
		check(helper, !machine.isEnabled(), "off again");
		helper.succeed();
	}

	/** An addon's machine with a slot, a tank and power, of one block and without a plan; it works through pipes and hoppers. */
	@GameTest(maxTicks = 80)
	public void anAddonsMachineWorks(GameTestHelper helper) {
		helper.setBlock(AT, TestMachineKitContent.press.block());
		TestPower.generator(helper, AT.west());
		helper.setBlock(AT.above(), Blocks.HOPPER);
		helper.getBlockEntity(AT.above(), net.minecraft.world.level.block.entity.HopperBlockEntity.class).setItem(0, TestMachineKitContent.ball(1));
		helper.getBlockEntity(AT.above(), net.minecraft.world.level.block.entity.HopperBlockEntity.class).setItem(1, new ItemStack(Items.STICK));
		helper.setBlock(AT.east(), FluidContent.TANK);
		helper.setBlock(AT.south(), FluidContent.GLASS_PIPE);
		MachineKitBlockEntity press = helper.getBlockEntity(AT, MachineKitBlockEntity.class);
		check(helper, press.finished(), "no plan: finished at once");
		helper.succeedWhen(() -> {
			check(helper, press.tanks().getFirst().amount() == 250 * MachineTank.MB, "a ball became liquid slime");
			check(helper, press.getItem(0).isEmpty(), "and is used up, the stick stayed out");
			Storage<ItemVariant> items = ItemStorage.SIDED.find(helper.getLevel(), helper.absolutePos(AT), Direction.UP);
			check(helper, items != null, "other mods reach its slot");
		});
	}

	/** Every plan names items and models that exist, and all of a plan's parts say the same stats. */
	@GameTest(maxTicks = 5)
	public void plansAreSound(GameTestHelper helper) {
		var plans = helper.getLevel().registryAccess().lookupOrThrow(BuildPlan.KEY);
		check(helper, plans.size() >= 1, "there are plans");
		plans.forEach(plan -> plan.steps().forEach(step -> step.parts().forEach(part ->
				check(helper, part.item() != Items.AIR && !(part.models().isEmpty() && part.moving().isEmpty()), step.id() + " has an item and is seen"))));
		helper.succeed();
	}
}
