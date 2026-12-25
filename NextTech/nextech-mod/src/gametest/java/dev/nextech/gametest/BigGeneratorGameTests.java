package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.EnergyDeviceTypes;
import dev.nextech.mod.content.energy.GeneratorBlock;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.GeneratorMenu;
import dev.nextech.mod.content.energy.GeneratorPart;
import dev.nextech.mod.content.energy.GeneratorStarter;
import dev.nextech.mod.content.energy.RedstoneControl;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.DeviceManagerApp;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.laptop.Site;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Twin and quad generators: how they form and come apart, that they are one device in the grid and on the
 * laptop, that they must be started, and what they give. Fronts face north, so the left cell has the higher x.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class BigGeneratorGameTests {
	private static final BlockPos RIGHT = new BlockPos(3, 1, 3);
	private static final BlockPos LEFT = new BlockPos(4, 1, 3);
	private static final List<BlockPos> QUAD = List.of(LEFT, RIGHT, LEFT.above(), RIGHT.above());

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static GeneratorBlockEntity at(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockEntity(pos, GeneratorBlockEntity.class);
	}

	private static GeneratorPart part(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(GeneratorPart.PROPERTY);
	}

	private static EnergyWorld energy() {
		return NexTechRuntime.energy().orElseThrow();
	}

	private static Runnable size(GameTestHelper helper, BlockPos pos, int size) {
		return () -> {
			check(helper, at(helper, pos).ready(), "bound");
			check(helper, at(helper, pos).size() == size, pos + " is part of a generator of " + at(helper, pos).size() + ", expected " + size);
		};
	}

	private static void noProblems(GameTestHelper helper) {
		List<String> problems = energy().verify();
		check(helper, problems.isEmpty(), "energy invariants violated: " + problems);
	}

	private static String text(AppView view) {
		StringBuilder out = new StringBuilder(view.title()).append('\n');
		for (AppView.Line line : view.lines()) {
			line.spans().forEach(s -> out.append(s.text()));
			out.append('\n');
		}
		return out.toString();
	}

	private static void owned(GameTestHelper helper, BlockPos pos, net.minecraft.world.level.block.Block block, UUID owner) {
		helper.setBlock(pos, block);
		helper.getBlockEntity(pos, DeviceHostBlockEntity.class).setPendingOwner(owner);
	}

	@GameTest(maxTicks = 200)
	public void twoGeneratorsBecomeATwinThatMustBeStartedAndGivesMoreThanTwo(GameTestHelper helper) {
		TestPower.generator(helper, RIGHT);
		TestPower.generator(helper, LEFT);
		helper.setBlock(LEFT.east(), EnergyContent.BATTERY); // touches one cell only, takes 512 FE/t
		AtomicLong fuel = new AtomicLong();
		helper.startSequence()
				.thenWaitUntil(size(helper, LEFT, 2))
				.thenExecute(() -> {
					check(helper, part(helper, LEFT) == GeneratorPart.LEFT && part(helper, RIGHT) == GeneratorPart.RIGHT, "left and right as seen from the front");
					check(helper, at(helper, LEFT).group() == at(helper, RIGHT).group(), "one generator");
					check(helper, at(helper, LEFT).fuel() == 2 * GeneratorBlockEntity.MAX_FUEL && at(helper, RIGHT).fuel() == at(helper, LEFT).fuel(), "one store");
					noProblems(helper);
				})
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, at(helper, LEFT).produced() == 0 && !at(helper, LEFT).started(), "nothing before it is started");
					fuel.set(at(helper, LEFT).fuel());
					check(helper, at(helper, RIGHT).start(), "starts");
					check(helper, !at(helper, LEFT).start(), "only once");
				})
				.thenWaitUntil(() -> check(helper, at(helper, LEFT).produced() == GeneratorBlockEntity.TWIN_OUTPUT, "full output, more than 2 x 128: "
						+ at(helper, LEFT).produced()))
				.thenIdle(10)
				.thenExecute(() -> {
					long stored = helper.getBlockEntity(LEFT.east(), BatteryBlockEntity.class).capabilities()
							.get(dev.nextech.api.capability.NexTechCapabilities.ENERGY_STORAGE).orElseThrow().stored();
					check(helper, fuel.get() - at(helper, LEFT).fuel() == stored, "every FE burned is in the battery: " + stored);
					check(helper, helper.getBlockState(LEFT).getValue(GeneratorBlock.ACTIVE) && helper.getBlockState(RIGHT).getValue(GeneratorBlock.ACTIVE), "both burn");
					noProblems(helper);
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 300)
	public void twoByTwoBecomesAQuadAndComesApartWithItsFuel(GameTestHelper helper) {
		QUAD.forEach(p -> TestPower.generator(helper, p));
		helper.setBlock(LEFT.east(), EnergyContent.BATTERY);
		helper.setBlock(RIGHT.above().west(), EnergyContent.BATTERY);
		AtomicLong fuel = new AtomicLong();
		helper.startSequence()
				.thenWaitUntil(size(helper, LEFT, 4))
				.thenExecute(() -> {
					check(helper, part(helper, LEFT) == GeneratorPart.BOTTOM_LEFT && part(helper, RIGHT) == GeneratorPart.BOTTOM_RIGHT
							&& part(helper, LEFT.above()) == GeneratorPart.TOP_LEFT && part(helper, RIGHT.above()) == GeneratorPart.TOP_RIGHT, "four corners");
					check(helper, at(helper, LEFT).start(), "starts");
					noProblems(helper);
				})
				.thenWaitUntil(() -> check(helper, at(helper, LEFT).produced() == GeneratorBlockEntity.QUAD_OUTPUT, "full output: " + at(helper, LEFT).produced()))
				.thenExecute(() -> {
					fuel.set(at(helper, LEFT).fuel());
					helper.setBlock(RIGHT.above(), Blocks.AIR);
				})
				.thenWaitUntil(size(helper, LEFT, 2))
				.thenExecute(() -> {
					check(helper, part(helper, LEFT.above()) == GeneratorPart.SINGLE && at(helper, LEFT.above()).size() == 1, "the block left over is a generator");
					long left = at(helper, LEFT).fuel() + at(helper, LEFT.above()).fuel();
					long most = fuel.get() * 3 / 4;
					check(helper, left <= most + 4 && left > most - 5 * GeneratorBlockEntity.QUAD_OUTPUT, "three quarters of the fuel are left: " + left + " of " + fuel.get());
					check(helper, !at(helper, LEFT).started(), "the smaller one must be started again");
					noProblems(helper);
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 200)
	public void generatorsFacingDifferentWaysOrOfDifferentOwnersStayApart(GameTestHelper helper) {
		helper.setBlock(LEFT, EnergyContent.GENERATOR);
		helper.setBlock(RIGHT, EnergyContent.GENERATOR.defaultBlockState().setValue(GeneratorBlock.FACING, Direction.SOUTH));
		BlockPos a = LEFT.south(2);
		BlockPos b = RIGHT.south(2);
		owned(helper, a, EnergyContent.GENERATOR, UUID.randomUUID());
		owned(helper, b, EnergyContent.GENERATOR, UUID.randomUUID());
		// in front of each other: not side by side
		helper.setBlock(LEFT.north(), EnergyContent.GENERATOR);
		helper.startSequence()
				.thenWaitUntil(size(helper, b, 1))
				.thenIdle(10)
				.thenExecute(() -> {
					for (BlockPos p : List.of(LEFT, RIGHT, a, b, LEFT.north())) {
						check(helper, at(helper, p).size() == 1 && part(helper, p) == GeneratorPart.SINGLE, p + " stays single");
					}
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 300)
	public void aLaptopListsABigGeneratorOnceAndItActsAsOne(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		BlockPos laptop = new BlockPos(1, 1, 1);
		owned(helper, laptop, NetworkContent.LAPTOP, owner.getUUID());
		QUAD.forEach(p -> owned(helper, p, EnergyContent.GENERATOR, owner.getUUID()));
		helper.startSequence()
				.thenWaitUntil(size(helper, LEFT, 4))
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(laptop, LaptopBlockEntity.class).deviceId().isPresent(), "laptop bound"))
				.thenExecute(() -> {
					LaptopBlockEntity lap = helper.getBlockEntity(laptop, LaptopBlockEntity.class);
					List<DeviceInfo> listed = Site.devices(lap).stream().filter(i -> i.typeId().equals(EnergyDeviceTypes.GENERATOR.id())).toList();
					check(helper, listed.size() == 1, "one device for four blocks: " + listed.size());
					AppSession session = new AppSession(owner, lap, DeviceManagerApp.ID);
					String list = text(LaptopApps.find(DeviceManagerApp.ID).orElseThrow().view(session));
					check(helper, list.split("Quad Generator", -1).length == 2, "listed by its name, once:\n" + list);

					// fuel through a hopper's side of any cell, one store; the switch and redstone are the whole generator's
					try (Transaction t = Transaction.openOuter()) {
						check(helper, at(helper, RIGHT).fuelInput().insert(ItemVariant.of(Items.COAL), 64, t) == 64, "64 coal fit into four blocks");
						t.commit();
					}
					check(helper, at(helper, LEFT.above()).fuel() == 64 * 1600 * GeneratorBlockEntity.FE_PER_BURN_TICK, "every cell knows it");
					try (Transaction t = Transaction.openOuter()) {
						at(helper, LEFT).fuelInput().insert(ItemVariant.of(Items.COAL), 5, t); // not committed
					}
					check(helper, at(helper, LEFT).fuel() == 64 * 1600 * GeneratorBlockEntity.FE_PER_BURN_TICK, "an aborted transfer changes nothing");
					check(helper, at(helper, RIGHT.above()).setEnabled(false) && !at(helper, LEFT).isEnabled(), "switched off as one");
					GeneratorBlock.setRedstone(helper.getLevel(), helper.absolutePos(LEFT), RedstoneControl.ON_WHEN_POWERED);
					QUAD.forEach(p -> check(helper, helper.getBlockState(p).getValue(RedstoneControl.PROPERTY) == RedstoneControl.ON_WHEN_POWERED, "one redstone mode"));
					helper.setBlock(RIGHT.west(), Blocks.REDSTONE_BLOCK);
				})
				.thenWaitUntil(() -> check(helper, at(helper, LEFT.above()).isEnabled(), "a signal at one block switches the whole generator on"))
				.thenSucceed();
	}

	@GameTest(maxTicks = 200)
	public void aBigGeneratorStopsWhenItsFuelIsUsedUp(GameTestHelper helper) {
		helper.setBlock(RIGHT, EnergyContent.GENERATOR);
		helper.setBlock(LEFT, EnergyContent.GENERATOR);
		helper.setBlock(RIGHT.west(), EnergyContent.BATTERY);
		helper.startSequence()
				.thenWaitUntil(size(helper, LEFT, 2))
				.thenExecute(() -> {
					check(helper, !at(helper, LEFT).start(), "no start without fuel");
					at(helper, LEFT).addFuel(1_001);
					check(helper, at(helper, LEFT).start(), "starts");
				})
				.thenWaitUntil(() -> check(helper, at(helper, LEFT).fuel() == 0, "burns the last FE"))
				.thenExecute(() -> {
					at(helper, LEFT).addFuel(100_000);
					check(helper, !at(helper, LEFT).started() && !at(helper, RIGHT).started(), "it stands still until it is started again");
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 600)
	public void theStartingGameStartsIt(GameTestHelper helper) {
		TestPower.generator(helper, RIGHT);
		TestPower.generator(helper, LEFT);
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		BlockPos front = helper.absolutePos(LEFT.north());
		player.snapTo(front.getX() + 0.5, front.getY(), front.getZ() + 0.5, 0, 0);
		AtomicReference<GeneratorMenu> menu = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(size(helper, LEFT, 2))
				.thenExecute(() -> {
					helper.useBlock(LEFT, player);
					check(helper, player.containerMenu instanceof GeneratorMenu, "the screen opens");
					menu.set((GeneratorMenu) player.containerMenu);
					menu.get().broadcastChanges();
					check(helper, menu.get().playing() && menu.get().size() == 2 && menu.get().fuel() == 2 * GeneratorBlockEntity.MAX_FUEL, "the game is on");
					// at once, and at a moment that has not come yet: both judged by the server's own time, needle at 0
					menu.get().clickMenuButton(player, GeneratorMenu.PULL);
					menu.get().clickMenuButton(player, GeneratorMenu.PULL + 15 * GeneratorMenu.PULL_STEPS);
					check(helper, menu.get().pulls() == 0 && !at(helper, LEFT).started(), "blind pulls do nothing");
				})
				.thenWaitUntil(() -> {
					GeneratorMenu m = menu.get();
					if (m.playing()) {
						float needle = GeneratorStarter.needle(2, m.pulls(), m.turn());
						if (needle >= m.zone() && needle <= m.zone() + GeneratorStarter.zoneWidth(2, m.pulls())) {
							m.clickMenuButton(player, GeneratorMenu.PULL + m.turn() * GeneratorMenu.PULL_STEPS);
						}
					}
					check(helper, at(helper, RIGHT).started(), "started after three good pulls, now " + m.pulls());
				})
				.thenExecute(() -> {
					menu.get().broadcastChanges();
					check(helper, menu.get().started() && !menu.get().playing(), "the game is over");
					check(helper, !menu.get().clickMenuButton(player, GeneratorMenu.PULL), "no more pulls");
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 200, environment = "nextech-gametest:chunk_isolated_big_generator")
	public void aBigGeneratorRestsWhilePartOfItIsUnloadedAndGoesOnAfterwards(GameTestHelper helper) {
		TestPower.generator(helper, RIGHT);
		TestPower.generator(helper, LEFT);
		helper.setBlock(LEFT.east(), EnergyContent.BATTERY);
		AtomicReference<GeneratorBlockEntity> gone = new AtomicReference<>();
		AtomicReference<DeviceId> lead = new AtomicReference<>();
		AtomicLong fuel = new AtomicLong();
		helper.startSequence()
				.thenWaitUntil(size(helper, LEFT, 2))
				.thenExecute(() -> {
					at(helper, LEFT).start();
					lead.set(at(helper, LEFT).group().leadId());
					gone.set(at(helper, RIGHT));
					fuel.set(at(helper, LEFT).fuel());
					NexTechRuntime.devices().orElseThrow().hostUnloaded(helper.getLevel(), gone.get());
				})
				.thenWaitUntil(() -> check(helper, at(helper, LEFT).waiting(), "it waits for its other half"))
				.thenIdle(3)
				.thenExecute(() -> {
					check(helper, at(helper, LEFT).produced() == 0 && part(helper, LEFT) == GeneratorPart.LEFT, "it rests and stays what it is");
					noProblems(helper);
					NexTechRuntime.queueHost(gone.get());
				})
				.thenWaitUntil(size(helper, LEFT, 2))
				.thenExecute(() -> {
					check(helper, at(helper, LEFT).started() && at(helper, LEFT).group().leadId().equals(lead.get()), "still started, same device");
					check(helper, fuel.get() - at(helper, LEFT).fuel() <= 5 * GeneratorBlockEntity.TWIN_OUTPUT, "its fuel is kept");
				})
				.thenWaitUntil(() -> check(helper, at(helper, LEFT).produced() == GeneratorBlockEntity.TWIN_OUTPUT, "and it goes on"))
				.thenExecute(() -> noProblems(helper))
				.thenSucceed();
	}

	@GameTest
	public void aGeneratorPutAgainstAnotherFacesTheSameWay(GameTestHelper helper) {
		helper.setBlock(LEFT, EnergyContent.GENERATOR.defaultBlockState().setValue(GeneratorBlock.FACING, Direction.SOUTH));
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		player.setYRot(Direction.EAST.toYRot()); // looking at its side
		BlockPos there = helper.absolutePos(LEFT);
		BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(there).add(-0.5, 0, 0), Direction.WEST, there, false);
		var context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(EnergyContent.GENERATOR), hit);
		check(helper, EnergyContent.GENERATOR.getStateForPlacement(context).getValue(GeneratorBlock.FACING) == Direction.SOUTH, "side by side: same way");
		BlockPos floor = helper.absolutePos(new BlockPos(1, 0, 1));
		var alone = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(EnergyContent.GENERATOR),
				new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false));
		check(helper, EnergyContent.GENERATOR.getStateForPlacement(alone).getValue(GeneratorBlock.FACING) == Direction.WEST, "alone: towards the player");
		helper.succeed();
	}
}
