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
import dev.nextech.mod.content.kit.Assembly;
import dev.nextech.mod.content.kit.FrameSite;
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
		machine.complete();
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

	/** Pieces go in one after the other, only in their order; a better one is swapped; the last one comes out again. */
	@GameTest(maxTicks = 20)
	public void piecesGoInInOrderAndAreSwapped(GameTestHelper helper) {
		DieselGeneratorBlockEntity machine = frame(helper, AT, Direction.NORTH);
		int all = machine.plan().steps().size();
		check(helper, all == 19, "the plan is loaded: " + all);
		check(helper, machine.change("shaft", "basic") == null, "the shaft comes later");
		check(helper, machine.change("block", "golden") == null, "there is no such block");
		for (int i = 0; i < all; i++) {
			check(helper, !machine.finished() && machine.nextStep().orElseThrow() == machine.plan().steps().get(i) && machine.addNext(), "piece " + i);
		}
		check(helper, machine.finished() && !machine.addNext() && machine.weakest("output") == 1024, "finished");
		check(helper, machine.change("cover", "basic") == null, "the same again does nothing");
		check(helper, machine.change("cover", "turbo") != null && machine.finished() && machine.weakest("output") == 1024, "the coils are the weaker ones now");
		check(helper, machine.change("coils", "heavy") != null && machine.weakest("output") == 2048 && machine.total("output") == 4096, "both better: twice the output");
		machine.takeLast();
		check(helper, machine.part("panel").isEmpty() && !machine.finished(), "the panel comes out");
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

	private static net.minecraft.server.level.ServerPlayer builder(GameTestHelper helper, BlockPos at, float yaw) {
		var player = AssemblyGameTests.survivor(helper);
		player.snapTo(Vec3.atBottomCenterOf(helper.absolutePos(at)), yaw, 0);
		return player;
	}

	private static void leave(GameTestHelper helper, net.minecraft.server.level.ServerPlayer player) {
		helper.getLevel().getServer().getPlayerList().remove(player);
	}

	private static void choose(GameTestHelper helper, net.minecraft.server.level.ServerPlayer player, BlockPos at, String kit) {
		FrameSite.choose(player, new Assembly.Choice(helper.absolutePos(at), ResourceLocation.fromNamespaceAndPath("nextech", kit)));
	}

	private static void work(GameTestHelper helper, net.minecraft.server.level.ServerPlayer player, BlockPos at, MachineKitBlockEntity machine) {
		int spots = machine.loose().orElseThrow().work();
		for (int i = 0; i < spots; i++) {
			machine.work(player, i);
		}
	}

	/** What a player does: a box of frames, the choice, materials out of the inventory, and taking all out until it is frames again. */
	@GameTest(maxTicks = 20)
	public void aPlayerBuildsIt(GameTestHelper helper) {
		var player = builder(helper, AT.north(2), 0); // looks south: the front faces north
		BlockPos far = AT.offset(2, 1, 1);
		frames(helper, AT, far);
		helper.setBlock(far, Blocks.AIR);
		choose(helper, player, AT, "diesel_generator");
		check(helper, helper.getBlockState(AT).is(KitContent.FRAME), "one frame is missing: nothing happens");
		helper.setBlock(far, KitContent.FRAME);
		choose(helper, player, AT, "no_such_machine");
		check(helper, helper.getBlockState(AT).is(KitContent.FRAME), "what is not known is not built");
		choose(helper, player, far, "diesel_generator");
		DieselGeneratorBlockEntity machine = helper.getBlockEntity(AT, DieselGeneratorBlockEntity.class);
		check(helper, machine.facing() == Direction.NORTH && machine.part("block").isEmpty() && helper.getBlockState(far).is(KitContent.SPACE), "it faces the player and fills the box");
		Item plate = part("iron_plate").getItem();
		Item bolts = part("bolts").getItem();
		player.getInventory().add(new ItemStack(plate, 10));
		player.getInventory().add(new ItemStack(bolts, 3));
		use(helper, player, far);
		check(helper, machine.part("block").isEmpty() && player.getInventory().countItem(plate) == 10, "a bolt is missing: nothing is taken");
		player.getInventory().add(new ItemStack(bolts, 2));
		check(helper, machine.useItem(part("metal_pipe"), player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(helper.absolutePos(far)), Direction.NORTH, helper.absolutePos(far), false)).consumesAction(),
				"a pipe is a material of a later piece: it is not placed beside the machine, the block goes in");
		check(helper, machine.loose().orElseThrow().id().equals("block") && player.getInventory().countItem(plate) == 4 && player.getInventory().countItem(bolts) == 1, "the block goes in and takes its materials");
		use(helper, player, far);
		check(helper, machine.part("pistons").isEmpty(), "it is to be fastened first");
		work(helper, player, AT, machine);
		check(helper, machine.loose().isEmpty() && machine.part("block").isPresent(), "now it holds");
		player.getInventory().setSelectedSlot(8); // an empty hand
		player.setShiftKeyDown(true);
		use(helper, player, AT);
		check(helper, player.getInventory().countItem(plate) == 10 && player.getInventory().countItem(bolts) == 5, "sneak-use takes it out, all materials are back");
		use(helper, player, AT);
		for (BlockPos pos : BlockPos.betweenClosed(AT, far)) {
			check(helper, helper.getBlockState(pos).equals(KitContent.FRAME.at(helper.getLevel(), helper.absolutePos(pos))), "without pieces it is frames again, joined, at " + pos);
		}
		check(helper, helper.getEntities(net.minecraft.world.entity.EntityType.ITEM).isEmpty(), "and nothing dropped");
		leave(helper, player);
		helper.succeed();
	}

	/** Better pieces go into the finished machine with their own material; what the old ones were made of comes back, and all of it once when it breaks. */
	@GameTest(maxTicks = 20)
	public void aBetterPieceGoesInByHand(GameTestHelper helper) {
		DieselGeneratorBlockEntity machine = built(helper, AT);
		var player = builder(helper, AT.north(2), 0);
		Item turbo = part("turbocharger").getItem();
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(turbo, 2));
		use(helper, player, AT);
		check(helper, machine.finished() && player.getMainHandItem().getCount() == 2, "it needs bolts too");
		player.getInventory().add(new ItemStack(part("bolts").getItem(), 4));
		use(helper, player, AT);
		check(helper, machine.part("cover").orElseThrow().stats().get("output") == 2048 && !machine.finished() && player.getMainHandItem().getCount() == 1, "in, but loose: the machine stands still");
		work(helper, player, AT, machine);
		check(helper, machine.finished(), "fastened: it is finished again");
		use(helper, player, AT);
		check(helper, player.getMainHandItem().getCount() == 1, "the same again is not used up");
		leave(helper, player);
		helper.getLevel().destroyBlock(helper.absolutePos(AT), true);
		helper.runAfterDelay(2, () -> {
			check(helper, dropped(helper, turbo) == 1 && dropped(helper, part("bolts").getItem()) == 2, "its materials drop once");
			helper.succeed();
		});
	}

	/** Every older block can be built in one frame; it then is that block, faces the same way, and nothing of the site is left. */
	@GameTest(maxTicks = 40)
	public void theOlderBlocksAreBuiltInOneFrame(GameTestHelper helper) {
		List<String> names = List.of("melter", "mixer", "bottler", "crusher", "electric_furnace", "solar_panel", "battery", "generator");
		var player = builder(helper, new BlockPos(3, 1, 0), 0);
		for (int i = 0; i < names.size(); i++) {
			BlockPos at = new BlockPos(i % 4 * 2, 1, 2 + i / 4 * 2);
			helper.setBlock(at, KitContent.FRAME);
			choose(helper, player, at, names.get(i) + "_site");
			MachineKitBlockEntity site = helper.getBlockEntity(at, MachineKitBlockEntity.class);
			check(helper, site.plan().steps().size() >= 4, names.get(i) + " has a plan");
			while (site.nextStep().isPresent()) {
				check(helper, helper.getBlockState(at).getBlock() instanceof MachineKitBlock, names.get(i) + " is not done yet");
				site.addNext();
			}
			BlockState state = helper.getBlockState(at);
			check(helper, BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().equals(names.get(i)), "it became " + state);
			var facing = net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
			check(helper, !state.hasProperty(facing) || state.getValue(facing) == Direction.NORTH, "towards the player: " + state);
		}
		leave(helper, player);
		helper.runAfterDelay(5, () -> {
			for (int i = 0; i < names.size(); i++) {
				var host = helper.getBlockEntity(new BlockPos(i % 4 * 2, 1, 2 + i / 4 * 2), dev.nextech.mod.device.DeviceHostBlockEntity.class);
				check(helper, host.deviceId().isPresent(), names.get(i) + " is a device");
			}
			check(helper, helper.getEntities(net.minecraft.world.entity.EntityType.ITEM).isEmpty(), "nothing dropped");
			helper.succeed();
		});
	}

	/** Three solar panels by hand, and the fourth is done in one go: with all materials, or not at all. */
	@GameTest(maxTicks = 20)
	public void whoHasBuiltAFewDoesItInOneGo(GameTestHelper helper) {
		var player = builder(helper, AT.north(2), 0);
		for (int i = 0; i <= dev.nextech.mod.content.kit.BuildingSite.LEARN; i++) {
			boolean knows = i == dev.nextech.mod.content.kit.BuildingSite.LEARN;
			List.of(part("iron_rod"), new ItemStack(part("bolts").getItem(), knows ? 2 : 3), part("copper_plate"), part("copper_wire"),
					new ItemStack(part("solar_cell").getItem(), 4), new ItemStack(Items.GLASS_PANE)).forEach(player.getInventory()::add);
			helper.setBlock(AT, KitContent.FRAME);
			choose(helper, player, AT, "solar_panel_site");
			MachineKitBlockEntity site = helper.getBlockEntity(AT, MachineKitBlockEntity.class);
			while (!knows && helper.getBlockState(AT).getBlock() instanceof MachineKitBlock) {
				use(helper, player, AT);
				work(helper, player, AT, site);
			}
			check(helper, knows || player.getInventory().isEmpty(), "all is used up");
		}
		check(helper, helper.getBlockState(AT).getBlock() instanceof MachineKitBlock && player.getInventory().countItem(part("solar_cell").getItem()) == 4, "a bolt is missing: nothing is taken, the site stays");
		String lacks = dev.nextech.mod.content.kit.Materials.missing(new net.minecraft.world.entity.player.Inventory(player, new net.minecraft.world.entity.EntityEquipment()), helper.getBlockEntity(AT, MachineKitBlockEntity.class).plan().steps().stream()
				.flatMap(s -> s.parts().getFirst().needs().stream()).toList()).getString();
		check(helper, lacks.contains("3 more Bolts") && lacks.indexOf("Bolts") == lacks.lastIndexOf("Bolts"), "each material is named once: " + lacks);
		player.getInventory().add(part("bolts"));
		helper.setBlock(AT, KitContent.FRAME);
		choose(helper, player, AT, "solar_panel_site");
		check(helper, helper.getBlockState(AT).is(EnergyContent.SOLAR_PANEL) && player.getInventory().isEmpty(), "done at once: " + helper.getBlockState(AT));
		leave(helper, player);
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
				BlockPos aimed = far;
				FrameSite site = FrameSite.find(helper.getLevel(), helper.absolutePos(aimed), DieselContent.GENERATOR, player);
				check(helper, site.missing().isEmpty(), "all frames are there");
				site.build(helper.getLevel(), player);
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
			check(helper, dropped(helper, part("iron_plate").getItem()) == 0, "pieces that cost nothing give nothing back");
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
		machine.complete();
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
		check(helper, update.getBooleanOr("whole", false) && !update.contains("tank_fuel"), "players are told of the pieces, not of the tank");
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
				check(helper, !part.needs().isEmpty() && part.needs().stream().noneMatch(n -> n.shown().isEmpty()) && !(part.models().isEmpty() && part.moving().isEmpty() && step.spots().isEmpty()), step.id() + " takes something and is seen"))));
		helper.succeed();
	}
}
