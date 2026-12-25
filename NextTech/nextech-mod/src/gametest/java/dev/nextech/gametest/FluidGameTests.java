package dev.nextech.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Codec;
import dev.nextech.core.fluid.PipeGrid;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.api.StoredFluid;
import dev.nextech.mod.content.fluid.FluidContent;
import dev.nextech.mod.content.fluid.FluidMachineBlockEntity;
import dev.nextech.mod.content.fluid.PipeBlock;
import dev.nextech.mod.content.fluid.PumpBlock;
import dev.nextech.mod.content.fluid.PumpBlockEntity;
import dev.nextech.mod.content.fluid.TankBlockEntity;
import dev.nextech.mod.fluid.FluidData;
import dev.nextech.mod.fluid.FluidWorld;
import dev.nextech.mod.fluid.LevelFluids;
import dev.nextech.mod.fluid.Pipe;
import dev.nextech.mod.fluid.PipeChunk;
import dev.nextech.mod.fluid.TankBanks;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributes;
import net.fabricmc.fabric.api.transfer.v1.fluid.base.SingleFluidStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/** Pipes, tanks, pumps and the fluid machines (docs/FLUID_SYSTEM.md). */
public final class FluidGameTests {
	private static final long BUCKET = FluidConstants.BUCKET;

	private static void check(GameTestHelper helper, boolean ok, String what) {
		helper.assertTrue(ok, Component.literal(what));
	}

	private static LevelFluids fluids(GameTestHelper helper) {
		return NexTechRuntime.fluids().orElseThrow().of(helper.getLevel());
	}

	private static Pipe pipe(GameTestHelper helper, BlockPos at) {
		Pipe pipe = fluids(helper).pipe(helper.absolutePos(at));
		check(helper, pipe != null, "a pipe at " + at);
		return pipe;
	}

	private static boolean hasPipe(GameTestHelper helper, BlockPos at) {
		return fluids(helper).pipe(helper.absolutePos(at)) != null;
	}

	private static TankBlockEntity tank(GameTestHelper helper, BlockPos at) {
		return helper.getBlockEntity(at, TankBlockEntity.class);
	}

	private static FluidMachineBlockEntity machine(GameTestHelper helper, BlockPos at) {
		return helper.getBlockEntity(at, FluidMachineBlockEntity.class);
	}

	private static Storage<FluidVariant> storage(GameTestHelper helper, BlockPos at, Direction side) {
		return FluidStorage.SIDED.find(helper.getLevel(), helper.absolutePos(at), side);
	}

	private static long insert(GameTestHelper helper, BlockPos at, Fluid fluid, long amount) {
		try (Transaction transaction = Transaction.openOuter()) {
			long in = storage(helper, at, Direction.UP).insert(FluidVariant.of(fluid), amount, transaction);
			transaction.commit();
			return in;
		}
	}

	private static ServerPlayer player(GameTestHelper helper) {
		// not in the level's player list: tests nearby count players
		ServerPlayer player = FakePlayer.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "fluid-test"));
		Vec3 at = Vec3.atCenterOf(helper.absolutePos(new BlockPos(3, 4, 3)));
		player.snapTo(at.x, at.y, at.z, 0, 0);
		player.setGameMode(GameType.SURVIVAL);
		player.getInventory().clearContent();
		return player;
	}

	private static void use(GameTestHelper helper, ServerPlayer player, BlockPos at, Item item, boolean sneak) {
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
		use(helper, player, at, sneak);
	}

	private static void use(GameTestHelper helper, ServerPlayer player, BlockPos at, boolean sneak) {
		player.setShiftKeyDown(sneak);
		BlockPos p = helper.absolutePos(at);
		player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND,
				new BlockHitResult(Vec3.atCenterOf(p).add(0, 0.2, 0), Direction.UP, p, false));
		player.setShiftKeyDown(false);
	}

	// ------------------------------------------------------------------ pipes

	/** Fluid put in at one end is in every pipe on the way, and a full line fills the tank. */
	@GameTest(maxTicks = 400)
	public void fluidTravelsAlongThePipesIntoATank(GameTestHelper helper) {
		long[] put = {0};
		for (int x = 1; x <= 5; x++) {
			helper.setBlock(new BlockPos(x, 2, 3), FluidContent.GLASS_PIPE);
		}
		helper.setBlock(new BlockPos(6, 2, 3), FluidContent.TANK);
		helper.startSequence().thenIdle(2).thenExecute(() -> {
			check(helper, helper.getBlockState(new BlockPos(5, 2, 3)).getValue(PipeBlock.SIDES.get(Direction.EAST)), "an arm to the tank");
			check(helper, !helper.getBlockState(new BlockPos(1, 2, 3)).getValue(PipeBlock.SIDES.get(Direction.WEST)), "none into the air");
			check(helper, insert(helper, new BlockPos(1, 2, 3), Fluids.WATER, BUCKET) == PipeGrid.CAPACITY, "a pipe holds 500 mB");
			check(helper, pipe(helper, new BlockPos(5, 2, 3)).amount() == 0, "it does not jump");
		}).thenWaitUntil(() -> check(helper, pipe(helper, new BlockPos(3, 2, 3)).amount() > 0 && pipe(helper, new BlockPos(1, 2, 3)).amount() > 0, "under way"))
				.thenExecute(() -> check(helper, insert(helper, new BlockPos(3, 2, 3), Fluids.LAVA, BUCKET) == 0, "no lava into water"))
				.thenWaitUntil(() -> {
					put[0] += insert(helper, new BlockPos(1, 2, 3), Fluids.WATER, 50 * FluidData.MB);
					long left = 0;
					for (int x = 1; x <= 5; x++) {
						left += pipe(helper, new BlockPos(x, 2, 3)).amount();
					}
					long there = tank(helper, new BlockPos(6, 2, 3)).amount();
					check(helper, left + there == PipeGrid.CAPACITY + put[0], "nothing is lost: " + left + " + " + there + " of " + put[0]);
					check(helper, there >= 2 * BUCKET, "in the tank: " + there);
				}).thenSucceed();
	}

	/** A block used on a pipe hides it; fluid still passes; mining the block shows it again; sneak-use takes it out. */
	@GameTest(maxTicks = 400)
	public void aBlockHidesAPipeAndSneakUseTakesItOut(GameTestHelper helper) {
		BlockPos mid = new BlockPos(3, 2, 3);
		for (int x = 2; x <= 4; x++) {
			helper.setBlock(new BlockPos(x, 2, 3), FluidContent.GLASS_PIPE);
		}
		helper.setBlock(new BlockPos(5, 2, 3), FluidContent.TANK);
		ServerPlayer player = player(helper);
		helper.startSequence().thenIdle(2).thenExecute(() -> {
			use(helper, player, mid, Items.STONE, true);
			helper.assertBlockPresent(Blocks.STONE, mid.above()); // sneaking places beside
			use(helper, player, mid, Items.OAK_FENCE, false);
			helper.assertBlockPresent(FluidContent.GLASS_PIPE, mid); // too thin to hide it
			helper.setBlock(mid.above(), Blocks.AIR);
			use(helper, player, mid, Items.STONE, false);
			helper.assertBlockPresent(Blocks.STONE, mid);
		}).thenIdle(2).thenExecute(() -> {
			check(helper, pipe(helper, mid).hidden(), "hidden");
			check(helper, helper.getBlockState(new BlockPos(2, 2, 3)).getValue(PipeBlock.SIDES.get(Direction.EAST)), "still joined");
		}).thenWaitUntil(() -> {
			insert(helper, new BlockPos(2, 2, 3), Fluids.LAVA, BUCKET);
			check(helper, tank(helper, new BlockPos(5, 2, 3)).amount() > BUCKET / 4, "through the stone");
		})
				.thenExecute(() -> helper.getLevel().destroyBlock(helper.absolutePos(mid), true, player)).thenIdle(2).thenExecute(() -> {
					helper.assertBlockPresent(FluidContent.GLASS_PIPE, mid);
					check(helper, !pipe(helper, mid).hidden(), "seen again");
					check(helper, helper.getBlockState(mid).getValue(PipeBlock.SIDES.get(Direction.EAST)), "with its arms");
					helper.assertItemEntityCountIs(FluidContent.GLASS_PIPE.asItem(), mid, 3, 0);
					use(helper, player, mid, Items.OAK_PLANKS, false);
				}).thenIdle(2).thenExecute(() -> {
					player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
					use(helper, player, mid, false);
					check(helper, hasPipe(helper, mid), "a plain use leaves it");
					use(helper, player, mid, Items.STICK, true);
					check(helper, hasPipe(helper, mid), "so does one with something else in hand");
					player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
					use(helper, player, mid, true);
					check(helper, !hasPipe(helper, mid), "sneaking takes it out");
					helper.assertBlockPresent(Blocks.OAK_PLANKS, mid);
				}).thenIdle(2).thenExecute(() -> {
					check(helper, !helper.getBlockState(new BlockPos(2, 2, 3)).getValue(PipeBlock.SIDES.get(Direction.EAST)), "the others let go");
					int out = helper.getEntities(net.minecraft.world.entity.EntityType.ITEM, mid, 3).stream().map(ItemEntity::getItem)
							.filter(i -> i.is(FluidContent.GLASS_PIPE.asItem())).mapToInt(ItemStack::getCount).sum() + player.getInventory().countItem(FluidContent.GLASS_PIPE.asItem());
					check(helper, out == 1, "one pipe back: " + out);
				}).thenSucceed();
	}

	/** A piston takes the covering block away: the pipe stays where it is. Machines cannot cover one. */
	@GameTest(maxTicks = 100)
	public void aPipeStaysWhenItsBlockIsPushedAway(GameTestHelper helper) {
		BlockPos at = new BlockPos(3, 2, 3);
		helper.setBlock(at, FluidContent.GLASS_PIPE);
		ServerPlayer player = player(helper);
		helper.startSequence().thenIdle(2).thenExecute(() -> {
			use(helper, player, at, Items.FURNACE, false);
			helper.assertBlockPresent(FluidContent.GLASS_PIPE, at);
			helper.setBlock(at.above(), Blocks.AIR);
			use(helper, player, at, Items.STONE, false);
		}).thenIdle(2).thenExecute(() -> {
			insert(helper, at, Fluids.WATER, 1000);
			helper.setBlock(at.west(), Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST));
			helper.setBlock(at.west(2), Blocks.REDSTONE_BLOCK);
		}).thenIdle(10).thenExecute(() -> {
			helper.assertBlockPresent(Blocks.STONE, at.east());
			helper.setBlock(at.west(2), Blocks.AIR);
		}).thenIdle(10).thenExecute(() -> {
			helper.assertBlockPresent(FluidContent.GLASS_PIPE, at);
			check(helper, pipe(helper, at).amount() == 1000, "with its water");
			check(helper, !hasPipe(helper, at.east()), "the stone took none along");
		}).thenSucceed();
	}

	/** Under water a pipe is waterlogged, also after it was covered; its own fluid is another matter. */
	@GameTest(maxTicks = 100)
	public void aPipeUnderWater(GameTestHelper helper) {
		BlockPos at = new BlockPos(3, 2, 3);
		for (BlockPos p : BlockPos.betweenClosed(new BlockPos(2, 1, 2), new BlockPos(4, 2, 4))) {
			helper.setBlock(p, p.equals(at) ? Blocks.WATER : Blocks.STONE);
		}
		ServerPlayer player = player(helper);
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(FluidContent.GLASS_PIPE));
		use(helper, player, at.below(), false);
		check(helper, helper.getBlockState(at).is(FluidContent.GLASS_PIPE) && helper.getBlockState(at).getValue(BlockStateProperties.WATERLOGGED), "waterlogged");
		helper.startSequence().thenIdle(2).thenExecute(() -> {
			check(helper, pipe(helper, at).amount() == 0, "empty inside");
			helper.getLevel().destroyBlock(helper.absolutePos(at), true);
		}).thenIdle(2).thenExecute(() -> {
			check(helper, !hasPipe(helper, at), "gone");
			helper.assertBlockPresent(Blocks.WATER, at);
		}).thenSucceed();
	}

	/** What a chunk saves is what it loads, also a fluid whose mod is missing and data of a newer version. */
	@GameTest(maxTicks = 100)
	public void pipesAreSavedWithTheirChunk(GameTestHelper helper) {
		BlockPos at = new BlockPos(3, 2, 3);
		helper.setBlock(at, FluidContent.GLASS_PIPE);
		helper.startSequence().thenIdle(2).thenExecute(() -> {
			insert(helper, at, FluidContent.LIQUID_SLIME, 12_345);
			helper.setBlock(at, Blocks.STONE);
		}).thenIdle(2).thenExecute(() -> {
			LevelChunk chunk = helper.getLevel().getChunkAt(helper.absolutePos(at));
			Codec<PipeChunk> codec = PipeChunk.TYPE.persistenceCodec();
			var ops = helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
			Tag saved = codec.encodeStart(ops, chunk.getAttachedOrThrow(PipeChunk.TYPE)).getOrThrow();
			PipeChunk loaded = codec.parse(ops, saved).getOrThrow();
			Pipe pipe = loaded.pipes(chunk.getPos()).stream().filter(p -> p.pos().equals(helper.absolutePos(at))).findFirst().orElseThrow();
			check(helper, pipe.hidden() && pipe.amount() == 12_345 && pipe.fluid().isOf(FluidContent.LIQUID_SLIME), "the same pipe: " + pipe.fluid() + " " + pipe.amount());

			CompoundTag gone = ((CompoundTag) saved).copy();
			for (Tag fluid : gone.getListOrEmpty("fluids")) {
				((CompoundTag) fluid).putString("fluid", "missingmod:diesel");
			}
			PipeChunk without = codec.parse(ops, gone).getOrThrow();
			check(helper, without.pipes(chunk.getPos()).stream().allMatch(p -> p.amount() == 0), "an unknown fluid does not flow");
			check(helper, codec.encodeStart(ops, without).getOrThrow().equals(gone), "but is kept");

			CompoundTag newer = gone.copy();
			newer.putInt("version", 99);
			PipeChunk future = codec.parse(ops, newer).getOrThrow();
			check(helper, future.pipes(chunk.getPos()).isEmpty() && codec.encodeStart(ops, future).getOrThrow().equals(newer), "newer data is left alone");
		}).thenSucceed();
	}

	// ------------------------------------------------------------------ pumps

	/** The pump uses up lava sources, all it can reach, and the fluid arrives through a pipe. */
	@GameTest(maxTicks = 600)
	public void aPumpEmptiesALavaPool(GameTestHelper helper) {
		for (BlockPos p : BlockPos.betweenClosed(new BlockPos(1, 1, 1), new BlockPos(6, 2, 3))) {
			helper.setBlock(p, Blocks.STONE);
		}
		for (int x = 2; x <= 4; x++) {
			helper.setBlock(new BlockPos(x, 2, 2), Blocks.LAVA);
		}
		BlockPos pump = new BlockPos(3, 3, 2);
		helper.setBlock(pump, FluidContent.PUMP);
		helper.setBlock(pump.above(), FluidContent.GLASS_PIPE);
		helper.setBlock(pump.above().east(), FluidContent.TANK);
		helper.startSequence().thenIdle(30).thenExecute(() -> {
			check(helper, helper.getBlockState(new BlockPos(2, 2, 2)).is(Blocks.LAVA), "nothing without power");
			check(helper, helper.getBlockEntity(pump, PumpBlockEntity.class).status().equals("NO POWER"), "says so: " + helper.getBlockEntity(pump, PumpBlockEntity.class).status());
			TestPower.generator(helper, pump.south());
		}).thenWaitUntil(() -> {
			TankBlockEntity tank = tank(helper, pump.above().east());
			long all = tank.amount() + pipe(helper, pump.above()).amount();
			check(helper, tank.fluid().isOf(Fluids.LAVA) && all == 3 * BUCKET, "three buckets: " + all);
		}).thenIdle(20).thenExecute(() -> {
			for (int x = 2; x <= 4; x++) {
				check(helper, helper.getBlockState(new BlockPos(x, 2, 2)).getFluidState().isSource() == false, "no source left at " + x);
			}
			PumpBlockEntity p = helper.getBlockEntity(pump, PumpBlockEntity.class);
			check(helper, !p.working(), "it rests: " + p.status());
			check(helper, helper.getBlockState(pump).getValue(PumpBlock.NECKS.get(Direction.UP)) && !helper.getBlockState(pump).getValue(PumpBlock.NECKS.get(Direction.EAST)), "one neck, to the pipe");
		}).thenSucceed();
	}

	/** Water is used up too: one source gives one bucket. With a pool that refills itself the pump goes on. */
	@GameTest(maxTicks = 600)
	public void aPumpTakesWaterAsItIs(GameTestHelper helper) {
		for (BlockPos p : BlockPos.betweenClosed(new BlockPos(0, 1, 0), new BlockPos(7, 2, 3))) {
			helper.setBlock(p, Blocks.STONE);
		}
		helper.setBlock(new BlockPos(1, 2, 1), Blocks.WATER);
		for (BlockPos p : BlockPos.betweenClosed(new BlockPos(4, 2, 1), new BlockPos(6, 2, 2))) {
			helper.setBlock(p, Blocks.WATER);
		}
		for (int x : new int[] {1, 5}) {
			BlockPos pump = new BlockPos(x, 3, 1);
			helper.setBlock(pump, FluidContent.PUMP);
			helper.setBlock(pump.above(), FluidContent.TANK);
			TestPower.generator(helper, pump.north());
		}
		helper.startSequence().thenWaitUntil(() -> check(helper, tank(helper, new BlockPos(5, 4, 1)).amount() >= 8 * BUCKET, "more than was in the pool"))
				.thenExecute(() -> {
					check(helper, tank(helper, new BlockPos(1, 4, 1)).amount() == BUCKET, "one bucket: " + tank(helper, new BlockPos(1, 4, 1)).amount());
					check(helper, helper.getBlockState(new BlockPos(1, 2, 1)).isAir(), "the single source is gone");
				}).thenSucceed();
	}

	/** From tank to tank, and in and out of a vanilla cauldron, which knows nothing of NexTech. */
	@GameTest(maxTicks = 600)
	public void aPumpMovesBetweenStorages(GameTestHelper helper) {
		BlockPos pump = new BlockPos(3, 3, 3);
		helper.setBlock(pump, FluidContent.PUMP);
		helper.setBlock(pump.below(), Blocks.LAVA_CAULDRON);
		helper.setBlock(pump.east(), Blocks.CAULDRON);
		TestPower.generator(helper, pump.south());
		helper.startSequence().thenWaitUntil(() -> {
			helper.assertBlockPresent(Blocks.CAULDRON, pump.below());
			helper.assertBlockPresent(Blocks.LAVA_CAULDRON, pump.east());
		}).thenExecute(() -> {
			helper.setBlock(pump.east(), FluidContent.TANK);
			helper.setBlock(pump.below(), FluidContent.TANK);
		}).thenIdle(2).thenExecute(() -> insert(helper, pump.below(), Fluids.LAVA, 5 * BUCKET))
				.thenWaitUntil(() -> check(helper, tank(helper, pump.below()).amount() == 0 && tank(helper, pump.east()).amount() >= 5 * BUCKET, "all across")).thenSucceed();
	}

	// ------------------------------------------------------------------ tanks

	/** Tanks that touch hold together, lowest first; one that is broken takes its own part along in the item. */
	@GameTest(maxTicks = 100)
	public void tanksThatTouchAreOne(GameTestHelper helper) {
		BlockPos low = new BlockPos(2, 2, 2);
		for (BlockPos p : List.of(low, low.east(), low.above(), low.east().above())) {
			helper.setBlock(p, FluidContent.TANK);
		}
		helper.startSequence().thenIdle(2).thenExecute(() -> {
			check(helper, insert(helper, low.above(), Fluids.WATER, 100 * BUCKET) == 64 * BUCKET, "four tanks: 64 buckets");
			SingleFluidStorage all = tank(helper, low).storage();
			check(helper, storage(helper, low.east().above(), Direction.NORTH) == all, "the same storage everywhere");
			FluidWorld.move(all, SingleFluidStorage.withFixedCapacity(100 * BUCKET, () -> {
			}), FluidVariant.of(Fluids.WATER), 24 * BUCKET);
			check(helper, tank(helper, low).amount() == TankBanks.CAPACITY && tank(helper, low.above()).amount() == 4 * BUCKET, "the lower ones are full");
			helper.getLevel().destroyBlock(helper.absolutePos(low), true);
			try (Transaction transaction = Transaction.openOuter()) {
				check(helper, all.extract(FluidVariant.of(Fluids.WATER), BUCKET, transaction) == 0 && all.insert(FluidVariant.of(Fluids.WATER), BUCKET, transaction) == 0,
						"a storage kept from before does nothing");
			}
		}).thenIdle(2).thenExecute(() -> {
			check(helper, tank(helper, low.above()).storage().amount == 24 * BUCKET && tank(helper, low.east()).amount() == TankBanks.CAPACITY, "the others keep theirs");
			ItemStack item = helper.getEntities(net.minecraft.world.entity.EntityType.ITEM, low, 3).stream().map(ItemEntity::getItem).filter(i -> i.is(FluidContent.TANK.asItem()))
					.findFirst().orElseThrow();
			check(helper, item.get(FluidContent.CONTENTS) != null && item.get(FluidContent.CONTENTS).amount() == TankBanks.CAPACITY, "the item holds 16 buckets");
			ServerPlayer player = player(helper);
			player.setItemInHand(InteractionHand.MAIN_HAND, item.copy());
			helper.setBlock(low.below(), Blocks.STONE);
			use(helper, player, low.below(), false);
			check(helper, tank(helper, low).amount() == TankBanks.CAPACITY && tank(helper, low).storage().amount == 40 * BUCKET, "back again");
		}).thenSucceed();
	}

	/** Two fluids never share a bank; an empty tank between them stays on its own. */
	@GameTest(maxTicks = 100)
	public void tanksOfTwoFluidsStayApart(GameTestHelper helper) {
		BlockPos a = new BlockPos(2, 2, 2);
		helper.setBlock(a, FluidContent.TANK);
		helper.setBlock(a.east(2), FluidContent.TANK);
		helper.startSequence().thenIdle(2).thenExecute(() -> {
			insert(helper, a, Fluids.WATER, BUCKET);
			insert(helper, a.east(2), Fluids.LAVA, BUCKET);
			helper.setBlock(a.east(), FluidContent.TANK);
		}).thenIdle(3).thenExecute(() -> {
			check(helper, tank(helper, a.east()).amount() == 0 && tank(helper, a).amount() == BUCKET && tank(helper, a.east(2)).amount() == BUCKET, "nobody lost any");
			insert(helper, a.east(), Fluids.WATER, 2 * BUCKET);
			check(helper, tank(helper, a.east()).storage().amount == 3 * BUCKET && tank(helper, a.east(2)).storage().amount == BUCKET, "now it goes with the water");
		}).thenSucceed();
	}

	/** Buckets by hand, also those of NexTech's own fluids. */
	@GameTest(maxTicks = 100)
	public void bucketsFillAndEmptyATank(GameTestHelper helper) {
		BlockPos at = new BlockPos(3, 2, 3);
		helper.setBlock(at, FluidContent.TANK);
		ServerPlayer player = player(helper);
		helper.startSequence().thenIdle(2).thenExecute(() -> {
			use(helper, player, at, FluidContent.MAGMA_CREAM.getBucket(), false);
			check(helper, tank(helper, at).amount() == BUCKET && player.getMainHandItem().is(Items.BUCKET), "in: " + player.getMainHandItem());
			use(helper, player, at, Items.WATER_BUCKET, false);
			check(helper, player.getMainHandItem().is(Items.WATER_BUCKET) && helper.getBlockState(at.above()).isAir(), "water does not fit, nor is it spilled");
			use(helper, player, at, Items.BUCKET, false);
			check(helper, tank(helper, at).amount() == 0 && player.getMainHandItem().is(FluidContent.MAGMA_CREAM.getBucket()), "out: " + player.getMainHandItem());
			use(helper, player, at.below(), false);
			check(helper, helper.getBlockState(at.below().above()).is(FluidContent.TANK), "such a bucket cannot be poured out");
		}).thenSucceed();
	}

	/** One bucket of lava in a tank and slime in another, led to a mixer by pipe and by touch: all of it is used, without a pump. */
	@GameTest(maxTicks = 1200)
	public void tanksFeedAMixer(GameTestHelper helper) {
		BlockPos mixer = new BlockPos(5, 2, 3); // looks north
		TestPower.powered(helper, mixer, FluidContent.MIXER, mixer.below());
		helper.setBlock(new BlockPos(1, 2, 3), FluidContent.TANK);
		for (int x = 2; x <= 4; x++) {
			helper.setBlock(new BlockPos(x, 2, 3), FluidContent.GLASS_PIPE);
		}
		helper.setBlock(mixer.east(), FluidContent.TANK);
		helper.setBlock(mixer.south(), FluidContent.TANK);
		ServerPlayer player = player(helper);
		helper.startSequence().thenIdle(2).thenExecute(() -> {
			use(helper, player, new BlockPos(1, 2, 3), Items.LAVA_BUCKET, false);
			use(helper, player, mixer.east(), FluidContent.LIQUID_SLIME.getBucket(), false);
		}).thenWaitUntil(() -> {
			TankBlockEntity out = tank(helper, mixer.south());
			check(helper, out.fluid().isOf(FluidContent.MAGMA_CREAM) && out.amount() >= 3 * BUCKET / 2, "magma cream: " + out.amount());
		}).thenExecute(() -> check(helper, tank(helper, new BlockPos(1, 2, 3)).amount() == 0, "the lava tank is empty")).thenSucceed();
	}

	/** A tank beside a line at rest settles: it gives half a pipe and then nothing moves to and fro. */
	@GameTest(maxTicks = 300)
	public void aTankAndAPipeComeToRest(GameTestHelper helper) {
		BlockPos at = new BlockPos(2, 2, 3);
		helper.setBlock(at, FluidContent.TANK);
		helper.setBlock(at.east(), FluidContent.GLASS_PIPE);
		helper.setBlock(at.east(2), FluidContent.GLASS_PIPE);
		long[] was = {0};
		helper.startSequence().thenIdle(2).thenExecute(() -> insert(helper, at, Fluids.WATER, 5 * BUCKET)).thenIdle(100)
				.thenExecute(() -> was[0] = tank(helper, at).amount()).thenIdle(60).thenExecute(() -> {
					check(helper, tank(helper, at).amount() == was[0] && was[0] < 5 * BUCKET, "at rest: " + was[0] + ", " + tank(helper, at).amount());
					check(helper, pipe(helper, at.east(2)).amount() > PipeGrid.CAPACITY / 3, "the line stands ready: " + pipe(helper, at.east(2)).amount());
				}).thenSucceed();
	}

	// ------------------------------------------------------------------ machines

	/** Slime balls and a block become liquid slime, with lava liquid magma cream, and in the bottler magma cream. */
	@GameTest(maxTicks = 1200)
	public void slimeToMagmaCream(GameTestHelper helper) {
		BlockPos melter = new BlockPos(3, 5, 3);
		BlockPos mixer = melter.below();
		BlockPos bottler = mixer.below();
		TestPower.powered(helper, melter, FluidContent.MELTER, melter.south());
		TestPower.powered(helper, mixer, FluidContent.MIXER, mixer.south());
		TestPower.powered(helper, bottler, FluidContent.BOTTLER, bottler.south());
		helper.setBlock(bottler.below(), Blocks.HOPPER);
		helper.setBlock(mixer.west(), FluidContent.GLASS_PIPE);
		helper.startSequence().thenIdle(2).thenExecute(() -> {
			check(helper, !machine(helper, melter).canPlaceItem(FluidMachineBlockEntity.INPUT, new ItemStack(Items.STICK)), "only what melts");
			check(helper, insert(helper, mixer, Fluids.WATER, BUCKET) == 0, "only what mixes");
			check(helper, storage(helper, melter, Direction.UP) == null, "no fluid into the melter");
			machine(helper, melter).setItem(FluidMachineBlockEntity.INPUT, new ItemStack(Items.SLIME_BALL, 2));
		}).thenWaitUntil(() -> {
			insert(helper, mixer.west(), Fluids.LAVA, BUCKET);
			var hopper = helper.getBlockEntity(bottler.below(), net.minecraft.world.level.block.entity.HopperBlockEntity.class);
			check(helper, hopper.countItem(Items.MAGMA_CREAM) == 4, "four balls: " + hopper.countItem(Items.MAGMA_CREAM));
		}).thenExecute(() -> {
			check(helper, machine(helper, melter).isEmpty() && machine(helper, melter).tank(FluidMachineBlockEntity.OUT).amount == 0, "all of the slime used");
			helper.setBlock(mixer, Blocks.STONE);
			machine(helper, melter).setItem(FluidMachineBlockEntity.INPUT, new ItemStack(Items.SLIME_BLOCK));
		}).thenWaitUntil(() -> check(helper, machine(helper, melter).tank(FluidMachineBlockEntity.OUT).amount == 2250 * FluidData.MB, "a block is nine balls"))
				.thenExecute(() -> {
					CompoundTag saved = machine(helper, melter).saveWithoutMetadata(helper.getLevel().registryAccess());
					helper.setBlock(melter, Blocks.AIR);
					helper.setBlock(melter, FluidContent.MELTER);
					machine(helper, melter).loadWithComponents(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,
							helper.getLevel().registryAccess(), saved));
					check(helper, machine(helper, melter).tank(FluidMachineBlockEntity.OUT).variant.isOf(FluidContent.LIQUID_SLIME)
							&& machine(helper, melter).tank(FluidMachineBlockEntity.OUT).amount == 2250 * FluidData.MB, "saved and loaded");
				}).thenSucceed();
	}

	/** Pipes left and right bring lava and slime, one at the back takes the mixture to a bottler, whose items go into a chest. */
	@GameTest(maxTicks = 1200)
	public void aLineOfPipesMakesMagmaCream(GameTestHelper helper) {
		BlockPos mixer = new BlockPos(3, 2, 1); // both look north: left is east
		BlockPos bottler = new BlockPos(3, 2, 4);
		TestPower.powered(helper, mixer, FluidContent.MIXER, mixer.below());
		TestPower.powered(helper, bottler, FluidContent.BOTTLER, bottler.below());
		helper.setBlock(mixer.east(), FluidContent.METAL_PIPE);
		helper.setBlock(mixer.west(), FluidContent.GLASS_PIPE);
		helper.setBlock(mixer.south(), FluidContent.METAL_PIPE);
		helper.setBlock(mixer.south().above(), FluidContent.GLASS_PIPE);
		helper.setBlock(mixer.south().above().south(), FluidContent.METAL_PIPE);
		helper.setBlock(bottler.above(), FluidContent.METAL_PIPE);
		helper.setBlock(bottler.south(), Blocks.CHEST);
		helper.startSequence().thenIdle(2).thenExecute(() -> {
			check(helper, storage(helper, mixer, Direction.NORTH) == null && storage(helper, bottler, Direction.SOUTH) == null, "no port in the window, no fluid out of the bottler");
			check(helper, !storage(helper, mixer, Direction.SOUTH).supportsInsertion() && storage(helper, mixer, Direction.EAST).supportsInsertion(), "in at the side, out at the back");
		}).thenWaitUntil(() -> {
			insert(helper, mixer.east(), Fluids.LAVA, BUCKET);
			insert(helper, mixer.west(), FluidContent.LIQUID_SLIME, BUCKET);
			var chest = helper.getBlockEntity(bottler.south(), net.minecraft.world.level.block.entity.ChestBlockEntity.class);
			check(helper, chest.countItem(Items.MAGMA_CREAM) >= 2, "in the chest: " + chest.countItem(Items.MAGMA_CREAM));
		}).thenExecute(() -> check(helper, machine(helper, mixer).view() != null && helper.getBlockState(mixer.south()).getValue(PipeBlock.SIDES.get(Direction.NORTH)), "joined"))
				.thenSucceed();
	}

	/** A metal pipe joins a glass one, and stays metal when it was hidden. */
	@GameTest(maxTicks = 100)
	public void metalAndGlassPipesJoin(GameTestHelper helper) {
		BlockPos at = new BlockPos(3, 2, 3);
		helper.setBlock(at, FluidContent.METAL_PIPE);
		helper.setBlock(at.east(), FluidContent.GLASS_PIPE);
		ServerPlayer player = player(helper);
		helper.startSequence().thenIdle(2).thenExecute(() -> {
			check(helper, helper.getBlockState(at).getValue(PipeBlock.SIDES.get(Direction.EAST)), "joined");
			use(helper, player, at, Items.STONE, false);
		}).thenIdle(2).thenExecute(() -> {
			check(helper, pipe(helper, at).hidden() && pipe(helper, at).metal(), "hidden, metal");
			helper.getLevel().destroyBlock(helper.absolutePos(at), false);
		}).thenIdle(2).thenExecute(() -> {
			helper.assertBlockPresent(FluidContent.METAL_PIPE, at);
			use(helper, player, at, Items.STONE, false);
		}).thenIdle(2).thenExecute(() -> {
			player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
			use(helper, player, at, true);
		}).thenIdle(2).thenExecute(() -> helper.assertItemEntityCountIs(FluidContent.METAL_PIPE.asItem(), at, 3, 1)).thenSucceed();
	}

	// ------------------------------------------------------------------ for addons

	/** A fluid registered through the public class has a bucket, a name and a thickness, and thick fluids flow slower. */
	@GameTest(maxTicks = 200)
	public void addonFluidsWorkLikeOurOwn(GameTestHelper helper) {
		StoredFluid diesel = TestFeatureContent.DIESEL;
		FluidVariant variant = FluidVariant.of(diesel);
		check(helper, StoredFluid.all().contains(diesel) && variant.isOf(diesel), "known");
		check(helper, FluidVariantAttributes.getName(variant).getString().equals("fluid.nextech-gametest.diesel"), "named: " + FluidVariantAttributes.getName(variant).getString());
		check(helper, FluidVariantAttributes.getViscosity(variant, helper.getLevel()) == 9000, "thick");
		check(helper, FluidStorage.ITEM.find(new ItemStack(diesel.getBucket()), net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext.withConstant(new ItemStack(diesel.getBucket())))
				.iterator().next().getAmount() == BUCKET, "its bucket holds it");
		for (int z : new int[] {1, 5}) {
			for (int x = 1; x <= 5; x++) {
				helper.setBlock(new BlockPos(x, 2, z), FluidContent.GLASS_PIPE);
			}
		}
		helper.startSequence().thenIdle(2).thenExecute(() -> {
			insert(helper, new BlockPos(1, 2, 1), Fluids.WATER, BUCKET);
			insert(helper, new BlockPos(1, 2, 5), diesel, BUCKET);
		}).thenIdle(8).thenExecute(() -> {
			int thin = pipe(helper, new BlockPos(4, 2, 1)).amount() + pipe(helper, new BlockPos(5, 2, 1)).amount();
			int thick = pipe(helper, new BlockPos(4, 2, 5)).amount() + pipe(helper, new BlockPos(5, 2, 5)).amount();
			check(helper, thin > thick, "water is ahead: " + thin + " > " + thick);
		}).thenSucceed();
	}

	/** A mined pipe drops itself and its fluid is gone; the block states never keep a stale arm. */
	@GameTest(maxTicks = 100)
	public void aBrokenPipeLeavesNoTrace(GameTestHelper helper) {
		BlockPos at = new BlockPos(3, 2, 3);
		helper.setBlock(at, FluidContent.GLASS_PIPE);
		helper.setBlock(at.east(), FluidContent.GLASS_PIPE);
		helper.startSequence().thenIdle(2).thenExecute(() -> {
			insert(helper, at, Fluids.WATER, 100);
			helper.getLevel().destroyBlock(helper.absolutePos(at), true);
		}).thenIdle(2).thenExecute(() -> {
			check(helper, !hasPipe(helper, at) && storage(helper, at, Direction.UP) == null, "gone");
			Block block = helper.getBlockState(at.east()).getBlock();
			check(helper, block == FluidContent.GLASS_PIPE && !helper.getBlockState(at.east()).getValue(PipeBlock.SIDES.get(Direction.WEST)), "no arm to nothing");
			helper.assertItemEntityCountIs(FluidContent.GLASS_PIPE.asItem(), at, 2, 1);
		}).thenSucceed();
	}
}
