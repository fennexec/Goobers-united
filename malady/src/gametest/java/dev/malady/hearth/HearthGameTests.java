package dev.malady.hearth;

import dev.malady.water.HangingBucketBlock;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Trees, split logs, campfires, fireplaces and chimneys. */
public final class HearthGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	@SuppressWarnings("removal")
	private static ServerPlayer player(GameTestHelper helper, double x, double z) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
		player.setNoGravity(true);
		Vec3 at = helper.absoluteVec(new Vec3(x, 2, z));
		player.snapTo(at.x, at.y, at.z, 0, 0);
		return player;
	}

	private static void remove(ServerPlayer player) {
		player.level().getServer().getPlayerList().remove(player);
	}

	private static void hold(ServerPlayer player, ItemStack stack) {
		player.setItemInHand(InteractionHand.MAIN_HAND, stack);
	}

	private static void use(GameTestHelper helper, ServerPlayer player, BlockPos where, Direction side) {
		BlockPos pos = helper.absolutePos(where);
		player.gameMode.useItemOn(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos).relative(side, 0.5), side, pos, false));
	}

	/** Does the work that has begun at once. */
	private static void finish(ServerPlayer player, GameTestHelper helper, Runnable then) {
		Work.Doing doing = Work.of(player);
		check(helper, doing != null, "at work");
		helper.runAfterDelay(doing.kind().ticks + 2, () -> {
			check(helper, Work.of(player) == null, "done");
			then.run();
		});
	}

	private static void tree(GameTestHelper helper, BlockPos foot, int high) {
		for (int y = 0; y < high; y++) {
			helper.setBlock(foot.above(y), Blocks.BIRCH_LOG);
		}
		for (Direction side : Direction.values()) {
			if (side != Direction.DOWN) {
				helper.setBlock(foot.above(high - 1).relative(side), Blocks.BIRCH_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE, 1));
			}
		}
	}

	private static int count(GameTestHelper helper, net.minecraft.world.item.Item item) {
		return helper.getEntities(EntityType.ITEM).stream().map(ItemEntity::getItem).filter(stack -> stack.is(item)).mapToInt(ItemStack::getCount).sum();
	}

	@GameTest(maxTicks = 300)
	public void aTreeIsFelledHitByHit(GameTestHelper helper) {
		BlockPos foot = new BlockPos(2, 2, 2);
		tree(helper, foot, 4);
		ServerPlayer player = player(helper, 2.5, 0.7);
		hold(player, new ItemStack(Items.IRON_AXE));
		BlockPos log = helper.absolutePos(foot.above());
		int needed = Felling.hitsNeeded(player.getMainHandItem(), Blocks.BIRCH_LOG.defaultBlockState());
		check(helper, needed > 3 && needed < 8, "a few hits: " + needed);
		for (int i = 0; i < needed; i++) {
			int hit = i;
			helper.runAfterDelay(2 + 20 * i, () -> {
				if (hit == 2) {
					check(helper, helper.getBlockEntity(foot.above(), NotchedLog.Entity.class).hits() == 2, "two holes");
				}
				check(helper, helper.getBlockState(foot.above(3)).is(Blocks.BIRCH_LOG), "still stands");
				Felling.swing(player, log, Direction.NORTH, new Vec3(0.5, 0.5, 0));
				Felling.swing(player, log, Direction.NORTH, new Vec3(0.5, 0.5, 0)); // not two at once
			});
		}
		helper.runAfterDelay(20 * needed, () -> {
			for (int y = 1; y < 5; y++) {
				check(helper, helper.getBlockState(foot.above(y)).isAir(), "gone at " + y);
			}
			check(helper, helper.getBlockState(foot).is(Blocks.BIRCH_LOG), "the stump is left");
			check(helper, count(helper, Items.BIRCH_LOG) == 0, "it falls first");
		});
		helper.runAfterDelay(20 * needed + 100, () -> {
			List<ItemEntity> logs = helper.getLevel().getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(log).inflate(12), item -> item.getItem().is(Items.BIRCH_LOG));
			check(helper, logs.stream().mapToInt(item -> item.getItem().getCount()).sum() == 3, "three logs: " + logs);
			check(helper, logs.stream().anyMatch(item -> item.getZ() > log.getZ() + 1.5), "away from who felled it");
			logs.forEach(ItemEntity::discard);
			remove(player);
			helper.succeed();
		});
	}

	@GameTest
	public void treesFallAsTheyShould(GameTestHelper helper) {
		TreeFall fall = new TreeFall(new Vec3(0.5, 0, 1), (float) Math.PI / 2, (float) Math.PI / 2, 6); // to +z, down to the ground
		Vec3 top = fall.turned(new Vec3(0.5, 6, 0.5), fall.end());
		check(helper, Math.abs(top.z - 7) < 0.01 && Math.abs(top.y - 0.5) < 0.01 && Math.abs(top.x - 0.5) < 0.01, "lies on the ground: " + top);
		check(helper, fall.ticks() > 25 && fall.ticks() < 80, "takes a while: " + fall.ticks());
		check(helper, new TreeFall(Vec3.ZERO, 0, 1.5f, 25).ticks() > fall.ticks(), "tall ones longer");
		helper.succeed();
	}

	@GameTest
	public void onlyGrownTreesAreChopped(GameTestHelper helper) {
		ServerPlayer player = player(helper, 2.5, 0.7);
		hold(player, new ItemStack(Items.STONE_AXE));
		BlockPos wall = new BlockPos(2, 2, 2);
		helper.setBlock(wall, Blocks.OAK_LOG);
		helper.setBlock(wall.above(), Blocks.OAK_LOG);
		helper.setBlock(wall.above(2), Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
		check(helper, !Felling.chops(player, helper.absolutePos(wall), Direction.NORTH), "a wall with a hedge is no tree");
		helper.setBlock(wall.above(2), Blocks.OAK_LEAVES);
		check(helper, Felling.chops(player, helper.absolutePos(wall), Direction.NORTH), "a tree is");
		player.setShiftKeyDown(true);
		check(helper, !Felling.chops(player, helper.absolutePos(wall), Direction.NORTH), "not while sneaking");
		player.setShiftKeyDown(false);
		hold(player, new ItemStack(Items.STICK));
		check(helper, !Felling.chops(player, helper.absolutePos(wall), Direction.NORTH), "not without an axe");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void holesGetDeeperAndAreSaved(GameTestHelper helper) {
		BlockPos pos = new BlockPos(2, 2, 2);
		helper.setBlock(pos, Hearths.NOTCHED_LOG);
		NotchedLog.Entity notched = helper.getBlockEntity(pos, NotchedLog.Entity.class);
		notched.set(Blocks.CHERRY_LOG.defaultBlockState());
		notched.chop(Direction.WEST, new Vec3(0, 0.5, 0.5));
		int first = ((NotchedLog.Look) notched.getRenderData()).holes().cardinality();
		check(helper, first > 20 && first < 150, "a small hole: " + first);
		notched.chop(Direction.WEST, new Vec3(0, 0.5, 0.5));
		var holes = ((NotchedLog.Look) notched.getRenderData()).holes();
		check(helper, holes.cardinality() > first && holes.get(NotchedLog.cell(4, 8, 8)) && !holes.get(NotchedLog.cell(12, 8, 8)), "a deeper one");
		var copy = new NotchedLog.Entity(pos, helper.getBlockState(pos));
		copy.loadWithComponents(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING, helper.getLevel().registryAccess(),
				notched.getUpdateTag(helper.getLevel().registryAccess())));
		check(helper, copy.getRenderData().equals(notched.getRenderData()) && copy.hits() == 2, "the same after loading");
		helper.succeed();
	}

	@GameTest(maxTicks = 200)
	public void aLogIsSplitIntoFour(GameTestHelper helper) {
		BlockPos pos = new BlockPos(2, 2, 2);
		helper.setBlock(pos, Blocks.SPRUCE_LOG);
		ServerPlayer player = player(helper, 2.5, 0.7);
		hold(player, new ItemStack(Items.IRON_AXE));
		BlockPos log = helper.absolutePos(pos);
		check(helper, !Felling.chops(player, log, Direction.NORTH), "from the side it breaks as ever");
		Felling.swing(player, log, Direction.UP, new Vec3(0.5, 1, 0.5));
		finish(player, helper, () -> {
			check(helper, helper.getBlockState(pos).is(Hearths.NOTCHED_LOG), "cracked");
			Felling.swing(player, log, Direction.UP, new Vec3(0.5, 1, 0.5));
			helper.runAfterDelay(13, () -> {
				List<ItemEntity> pieces = helper.getEntities(EntityType.ITEM);
				check(helper, helper.getBlockState(pos).isAir() && pieces.stream().mapToInt(item -> item.getItem().getCount()).sum() == 4, "four: " + pieces);
				check(helper, SplitLog.wood(pieces.getFirst().getItem()).equals(ResourceLocation.withDefaultNamespace("spruce_log")), "of spruce");
				remove(player);
				helper.succeed();
			});
		});
	}

	@GameTest(maxTicks = 400)
	public void aCampfireIsLaidAndBurnsDown(GameTestHelper helper) {
		BlockPos ground = new BlockPos(2, 1, 2);
		BlockPos pos = ground.above();
		helper.setBlock(ground, Blocks.STONE);
		ServerPlayer player = player(helper, 2.5, 0.7);
		hold(player, SplitLog.of(ResourceLocation.withDefaultNamespace("birch_log")).copyWithCount(6));
		use(helper, player, ground, Direction.UP);
		check(helper, helper.getBlockState(pos).isAir(), "not before one has knelt down");
		finish(player, helper, () -> {
			CampfireSite.Entity fire = helper.getBlockEntity(pos, CampfireSite.Entity.class);
			check(helper, fire.fuel().size() == 1 && player.getMainHandItem().getCount() == 5, "the first");
			ItemStack rest = player.getMainHandItem();
			hold(player, new ItemStack(Items.FLINT_AND_STEEL));
			use(helper, player, pos, Direction.UP);
			check(helper, !helper.getBlockState(pos).getValue(CampfireSite.LIT), "one does not burn");
			hold(player, rest);
			use(helper, player, pos, Direction.UP);
			finish(player, helper, () -> {
				hold(player, ItemStack.EMPTY);
				use(helper, player, pos, Direction.UP);
				finish(player, helper, () -> {
					check(helper, fire.fuel().size() == 1 && player.getMainHandItem().getItem() instanceof SplitLog, "taken off again");
					for (int i = 0; i < 3; i++) {
						fire.lay(player, SplitLog.of(ResourceLocation.withDefaultNamespace("oak_log")));
					}
					hold(player, new ItemStack(Items.FLINT_AND_STEEL));
					use(helper, player, pos, Direction.UP);
					finish(player, helper, () -> {
					check(helper, helper.getBlockState(pos).getValue(CampfireSite.LIT), "burns");
					hold(player, new ItemStack(Items.WATER_BUCKET));
					use(helper, player, pos, Direction.UP);
					check(helper, helper.getBlockState(pos.above()).is(HangingBucketBlock.BLOCK), "a bucket hangs over it");
					int ticks = 0;
					int before = 0;
					while (fire.fuel().size() == 4) { // all of them, little by little
						if (fire.fuel().burn(3600) && fire.fuel().size() == 4) {
							int burnt = fire.fuel().pieces().getLast().burnt();
							check(helper, burnt > before && burnt - before < 60 && fire.fuel().pieces().stream().allMatch(piece -> piece.burnt() == burnt), "all alike: " + fire.fuel().pieces());
							before = burnt;
						}
						ticks++;
					}
					check(helper, fire.fuel().size() == 0, "and gone together");
					check(helper, Math.abs(ticks - 14400) < 50, "12 minutes: " + ticks);
					helper.runAfterDelay(3, () -> {
						check(helper, !helper.getBlockState(pos).getValue(CampfireSite.LIT) && fire.fuel().ash(), "out, only ash");
						hold(player, ItemStack.EMPTY);
						use(helper, player, pos, Direction.UP);
						finish(player, helper, () -> {
							check(helper, player.getMainHandItem().is(Items.CHARCOAL) && player.getMainHandItem().getCount() == 2, "and charcoal: " + player.getMainHandItem());
							remove(player);
							helper.succeed();
						});
					});
					});
				});
			});
		});
	}

	private static Fireplace.Entity fireplace(GameTestHelper helper, BlockPos pos, Direction facing) {
		helper.setBlock(pos, Hearths.FIREPLACE.defaultBlockState().setValue(Fireplace.FACING, facing));
		Fireplace.Entity made = helper.getBlockEntity(pos, Fireplace.Entity.class);
		made.make(Blocks.BRICKS.defaultBlockState());
		Fireplace.join(helper.getLevel(), helper.absolutePos(pos), facing);
		return made;
	}

	@GameTest(maxTicks = 500, skyAccess = true)
	public void aTrowelMakesAFireplaceAndItsChimney(GameTestHelper helper) {
		BlockPos pos = new BlockPos(2, 2, 3);
		for (int y = 0; y < 3; y++) {
			helper.setBlock(pos.above(y), Blocks.RED_CONCRETE);
		}
		ServerPlayer player = player(helper, 2.5, 1);
		hold(player, new ItemStack(Hearths.TROWEL));
		use(helper, player, pos, Direction.NORTH);
		finish(player, helper, () -> {
			BlockState made = helper.getBlockState(pos);
			check(helper, made.is(Hearths.FIREPLACE) && made.getValue(Fireplace.FACING) == Direction.NORTH && Masonry.material(helper.getLevel(), helper.absolutePos(pos)).is(Blocks.RED_CONCRETE), "a fireplace: " + made);
			Fireplace.Entity fireplace = helper.getBlockEntity(pos, Fireplace.Entity.class);
			fireplace.fuel().add(SplitLog.of(ResourceLocation.withDefaultNamespace("oak_log")));
			hold(player, new ItemStack(Items.FLINT_AND_STEEL));
			use(helper, player, pos, Direction.NORTH);
			check(helper, !helper.getBlockState(pos).getValue(Fireplace.LIT), "not without a chimney");
			hold(player, new ItemStack(Hearths.TROWEL));
			use(helper, player, pos.above(), Direction.NORTH);
			finish(player, helper, () -> {
				hold(player, new ItemStack(Items.FLINT_AND_STEEL));
				use(helper, player, pos, Direction.NORTH);
				check(helper, helper.getBlockState(pos.above()).is(Hearths.CHIMNEY) && !helper.getBlockState(pos).getValue(Fireplace.LIT), "not while a block is on it");
				hold(player, new ItemStack(Hearths.TROWEL));
				use(helper, player, pos.above(2), Direction.NORTH);
				finish(player, helper, () -> {
					hold(player, new ItemStack(Items.FLINT_AND_STEEL));
					use(helper, player, pos, Direction.NORTH);
					finish(player, helper, () -> {
					check(helper, helper.getBlockState(pos).getValue(Fireplace.LIT), "burns");
					check(helper, helper.getBlockState(pos).is(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("malady", "strong_heat"))), "warms");
					helper.runAfterDelay(25, () -> {
						check(helper, helper.getBlockState(pos.above(2)).getValue(Chimney.SMOKING) && !helper.getBlockState(pos.above()).getValue(Chimney.SMOKING), "smoke comes out at the top");
						hold(player, new ItemStack(Hearths.TROWEL));
						player.setShiftKeyDown(true);
						use(helper, player, pos.above(), Direction.NORTH);
						finish(player, helper, () -> {
							check(helper, helper.getBlockState(pos.above()).is(Blocks.RED_CONCRETE), "a whole block again");
							helper.runAfterDelay(65, () -> {
								check(helper, !helper.getBlockState(pos.above(2)).getValue(Chimney.SMOKING), "no more smoke");
								remove(player);
								helper.succeed();
							});
						});
					});
					});
				});
			});
		});
	}

	@GameTest
	public void aFireplaceInTheWallClosesAndWarmsARoom(GameTestHelper helper) {
		for (BlockPos pos : BlockPos.betweenClosed(1, 1, 1, 5, 5, 5)) {
			boolean inside = pos.getX() > 1 && pos.getX() < 5 && pos.getY() > 1 && pos.getY() < 5 && pos.getZ() > 1 && pos.getZ() < 5;
			helper.setBlock(pos, inside ? Blocks.AIR : Blocks.STONE);
		}
		BlockPos pos = new BlockPos(3, 2, 5);
		fireplace(helper, pos, Direction.NORTH);
		helper.setBlock(pos, helper.getBlockState(pos).setValue(Fireplace.LIT, true));
		var room = dev.malady.climate.Room.at(helper.getLevel(), helper.absolutePos(new BlockPos(3, 3, 3)));
		check(helper, room != null, "closed");
		check(helper, room.contains(helper.absolutePos(pos)) && room.warming() > 0, "warm");
		helper.succeed();
	}

	@GameTest(maxTicks = 400)
	public void withoutAirTheFireGoesOut(GameTestHelper helper) {
		BlockPos pos = new BlockPos(2, 2, 3);
		Fireplace.Entity fireplace = fireplace(helper, pos, Direction.NORTH);
		fireplace.fuel().add(SplitLog.of(ResourceLocation.withDefaultNamespace("oak_log")));
		helper.setBlock(pos, helper.getBlockState(pos).setValue(Fireplace.LIT, true));
		helper.runAfterDelay(100, () -> check(helper, helper.getBlockState(pos).getValue(Fireplace.LIT), "it takes a while"));
		helper.runAfterDelay(300, () -> {
			check(helper, !helper.getBlockState(pos).getValue(Fireplace.LIT), "out");
			helper.succeed();
		});
	}

	@GameTest
	public void threeBesideEachOtherAreOne(GameTestHelper helper) {
		Fireplace.Part[][] expected = {{Fireplace.Part.SINGLE}, {Fireplace.Part.LEFT_OF_TWO, Fireplace.Part.RIGHT_OF_TWO}, {Fireplace.Part.LEFT_OF_THREE, Fireplace.Part.MIDDLE, Fireplace.Part.RIGHT_OF_THREE},
				{Fireplace.Part.LEFT_OF_THREE, Fireplace.Part.MIDDLE, Fireplace.Part.RIGHT_OF_THREE, Fireplace.Part.SINGLE}};
		for (int many = 1; many <= 4; many++) {
			fireplace(helper, new BlockPos(many, 2, 3), Direction.SOUTH); // seen from the south, the west is left
			for (int i = 0; i < many; i++) {
				Fireplace.Part part = helper.getBlockState(new BlockPos(1 + i, 2, 3)).getValue(Fireplace.PART);
				check(helper, part == expected[many - 1][i], many + " beside each other, number " + i + ": " + part);
			}
		}
		check(helper, Fireplace.members(helper.getLevel(), helper.absolutePos(new BlockPos(2, 2, 3))).size() == 3, "three belong together");
		helper.setBlock(new BlockPos(2, 2, 3), Blocks.AIR);
		check(helper, helper.getBlockState(new BlockPos(1, 2, 3)).getValue(Fireplace.PART) == Fireplace.Part.SINGLE
				&& helper.getBlockState(new BlockPos(3, 2, 3)).getValue(Fireplace.PART) == Fireplace.Part.LEFT_OF_TWO, "and are parted again");
		helper.succeed();
	}

	@GameTest(maxTicks = 200)
	public void doorsGoOverTheWholeWidth(GameTestHelper helper) {
		Fireplace.Entity left = fireplace(helper, new BlockPos(3, 2, 3), Direction.NORTH);
		Fireplace.Entity right = fireplace(helper, new BlockPos(2, 2, 3), Direction.NORTH);
		ServerPlayer player = player(helper, 2.5, 1);
		hold(player, new ItemStack(Items.GLASS_PANE));
		use(helper, player, new BlockPos(2, 2, 3), Direction.NORTH);
		check(helper, Work.of(player) == null, "one is not enough for two");
		hold(player, new ItemStack(Items.GLASS_PANE, 3));
		use(helper, player, new BlockPos(2, 2, 3), Direction.NORTH);
		finish(player, helper, () -> {
			check(helper, left.closed() && right.closed() && player.getMainHandItem().getCount() == 1, "doors");
			hold(player, ItemStack.EMPTY);
			use(helper, player, new BlockPos(3, 2, 3), Direction.NORTH);
			check(helper, !left.closed() && !right.closed(), "both open");
			Fireplace.Entity third = fireplace(helper, new BlockPos(1, 2, 3), Direction.NORTH);
			check(helper, left.front() == Fireplace.Front.OPEN && third.front() == Fireplace.Front.OPEN, "not over two of three");
			hold(player, new ItemStack(Items.OAK_SLAB));
			use(helper, player, new BlockPos(3, 2, 3), Direction.NORTH);
			finish(player, helper, () -> {
				check(helper, ((Fireplace.Look) left.getRenderData()).mantel().is(Items.OAK_SLAB), "a mantel");
				remove(player);
				helper.succeed();
			});
		});
	}

	private static void chimney(GameTestHelper helper, BlockPos pos, int high) {
		for (int y = high - 1; y >= 0; y--) {
			helper.setBlock(pos.above(y), Hearths.CHIMNEY.defaultBlockState().setValue(Chimney.TOP, y == high - 1));
		}
	}

	@GameTest(maxTicks = 100, skyAccess = true)
	public void aWideFireplaceIsOneFireAndSmokesFromAllChimneys(GameTestHelper helper) {
		for (int x = 1; x <= 3; x++) {
			fireplace(helper, new BlockPos(x, 2, 3), Direction.SOUTH);
		}
		chimney(helper, new BlockPos(1, 3, 3), 2);
		chimney(helper, new BlockPos(3, 3, 3), 3);
		ServerPlayer player = player(helper, 3.5, 5);
		hold(player, SplitLog.of(ResourceLocation.withDefaultNamespace("oak_log")).copyWithCount(2));
		use(helper, player, new BlockPos(3, 2, 3), Direction.SOUTH);
		finish(player, helper, () -> {
			Fireplace.Entity hearth = helper.getBlockEntity(new BlockPos(1, 2, 3), Fireplace.Entity.class);
			check(helper, hearth.fuel().size() == 1, "one pile for all");
			hold(player, new ItemStack(Items.FLINT_AND_STEEL));
			use(helper, player, new BlockPos(2, 2, 3), Direction.SOUTH);
			finish(player, helper, () -> {
				for (int x = 1; x <= 3; x++) {
					check(helper, helper.getBlockState(new BlockPos(x, 2, 3)).getValue(Fireplace.LIT), "all of it burns");
				}
				helper.runAfterDelay(25, () -> {
					check(helper, helper.getBlockState(new BlockPos(1, 4, 3)).getValue(Chimney.SMOKING) && helper.getBlockState(new BlockPos(3, 5, 3)).getValue(Chimney.SMOKING), "both chimneys smoke");
					helper.setBlock(new BlockPos(1, 2, 3), Blocks.AIR); // where the pile is
					helper.runAfterDelay(5, () -> {
						check(helper, !helper.getBlockState(new BlockPos(3, 2, 3)).getValue(Fireplace.LIT), "no wood, no fire");
						remove(player);
						helper.succeed();
					});
				});
			});
		});
	}

	@GameTest(maxTicks = 300, skyAccess = true)
	public void theChimneyCanBeBehind(GameTestHelper helper) {
		BlockPos pos = new BlockPos(2, 2, 2);
		fireplace(helper, pos, Direction.NORTH).fuel().add(SplitLog.of(ResourceLocation.withDefaultNamespace("oak_log")));
		helper.setBlock(pos.above(), Blocks.BRICKS); // something stands on it
		helper.setBlock(pos.south(), Blocks.BRICKS);
		helper.setBlock(pos.south().above(), Blocks.STONE);
		ServerPlayer player = player(helper, 2.5, 0.5);
		hold(player, new ItemStack(Hearths.TROWEL));
		use(helper, player, pos, Direction.NORTH);
		finish(player, helper, () -> {
			check(helper, helper.getBlockState(pos.south()).is(Hearths.CHIMNEY) && helper.getBlockState(pos.south().above()).is(Blocks.STONE), "first the one behind it");
			use(helper, player, pos, Direction.NORTH);
			finish(player, helper, () -> {
				check(helper, helper.getBlockState(pos.south().above()).is(Hearths.CHIMNEY) && Masonry.material(helper.getLevel(), helper.absolutePos(pos.south().above())).is(Blocks.STONE), "then the one over that");
				use(helper, player, pos, Direction.NORTH);
				check(helper, Work.of(player) == null, "there is no more");
				hold(player, new ItemStack(Items.FIRE_CHARGE));
				use(helper, player, pos, Direction.NORTH);
				finish(player, helper, () -> helper.runAfterDelay(25, () -> {
					check(helper, helper.getBlockState(pos).getValue(Fireplace.LIT) && helper.getBlockState(pos.south().above()).getValue(Chimney.SMOKING), "burns, and smokes behind");
					remove(player);
					helper.succeed();
				}));
			});
		});
	}

	@GameTest(maxTicks = 100)
	public void dyedGlassFitsAndIsChanged(GameTestHelper helper) {
		BlockPos pos = new BlockPos(2, 2, 3);
		Fireplace.Entity fireplace = fireplace(helper, pos, Direction.NORTH);
		ServerPlayer player = player(helper, 2.5, 1);
		hold(player, new ItemStack(Items.ORANGE_STAINED_GLASS_PANE));
		use(helper, player, pos, Direction.NORTH);
		finish(player, helper, () -> {
			check(helper, fireplace.closed() && ((Fireplace.Look) fireplace.getRenderData()).glass().is(Items.ORANGE_STAINED_GLASS_PANE), "dyed doors");
			hold(player, new ItemStack(Items.BLUE_STAINED_GLASS));
			use(helper, player, pos, Direction.NORTH);
			finish(player, helper, () -> {
				check(helper, ((Fireplace.Look) fireplace.getRenderData()).glass().is(Items.BLUE_STAINED_GLASS) && player.getInventory().contains(new ItemStack(Items.ORANGE_STAINED_GLASS_PANE)), "changed, and the old one back");
				remove(player);
				helper.succeed();
			});
		});
	}

	private static void useAt(GameTestHelper helper, ServerPlayer player, BlockPos where, Direction side, double across, double y) {
		BlockPos pos = helper.absolutePos(where);
		Direction right = side.getCounterClockWise();
		Vec3 at = Vec3.atCenterOf(pos).relative(side, 0.5).add(across * right.getStepX(), y - 0.5, across * right.getStepZ());
		player.gameMode.useItemOn(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(at, side, pos, false));
	}

	@GameTest(maxTicks = 300)
	public void whatWasAddedComesOffAgain(GameTestHelper helper) {
		BlockPos leftPos = new BlockPos(3, 2, 3);
		BlockPos rightPos = new BlockPos(2, 2, 3);
		Fireplace.Entity left = fireplace(helper, leftPos, Direction.NORTH);
		Fireplace.Entity right = fireplace(helper, rightPos, Direction.NORTH);
		ServerPlayer player = player(helper, 3, 1);
		hold(player, new ItemStack(Items.RED_STAINED_GLASS_PANE, 2));
		use(helper, player, leftPos, Direction.NORTH);
		finish(player, helper, () -> {
			hold(player, new ItemStack(Items.SPRUCE_SLAB));
			use(helper, player, leftPos, Direction.NORTH);
			finish(player, helper, () -> {
				hold(player, new ItemStack(Items.COPPER_INGOT));
				use(helper, player, leftPos, Direction.NORTH);
				finish(player, helper, () -> {
					player.setShiftKeyDown(true);
					hold(player, ItemStack.EMPTY);
					useAt(helper, player, leftPos, Direction.NORTH, 0, 0.95);
					finish(player, helper, () -> {
						check(helper, player.getMainHandItem().is(Items.SPRUCE_SLAB) && left.closed(), "the mantel: " + player.getMainHandItem());
						hold(player, ItemStack.EMPTY);
						useAt(helper, player, leftPos, Direction.NORTH, -0.45, 0.5);
						finish(player, helper, () -> {
							check(helper, player.getMainHandItem().is(Items.COPPER_INGOT) && left.closed(), "the metal: " + player.getMainHandItem());
							hold(player, ItemStack.EMPTY);
							useAt(helper, player, rightPos, Direction.NORTH, 0, 0.5);
							finish(player, helper, () -> {
								check(helper, player.getMainHandItem().is(Items.RED_STAINED_GLASS_PANE) && player.getMainHandItem().getCount() + player.getInventory().countItem(Items.RED_STAINED_GLASS_PANE)
										>= 2 && left.front() == Fireplace.Front.OPEN && right.front() == Fireplace.Front.OPEN, "the doors of both");
								hold(player, ItemStack.EMPTY);
								useAt(helper, player, rightPos, Direction.NORTH, 0, 0.5);
								check(helper, Work.of(player) == null && helper.getBlockState(rightPos).is(Hearths.FIREPLACE), "nothing more");
								remove(player);
								helper.succeed();
							});
						});
					});
				});
			});
		});
	}

	/** The door that is grabbed slides, also from the block beside. */
	@GameTest(maxTicks = 100)
	public void doorsSlideFromTheSideTheyAreGrabbedAt(GameTestHelper helper) {
		BlockPos leftPos = new BlockPos(3, 2, 3);
		BlockPos rightPos = new BlockPos(2, 2, 3);
		Fireplace.Entity left = fireplace(helper, leftPos, Direction.NORTH);
		Fireplace.Entity right = fireplace(helper, rightPos, Direction.NORTH);
		ServerPlayer player = player(helper, 3, 1);
		hold(player, new ItemStack(Items.GLASS_PANE, 2));
		use(helper, player, leftPos, Direction.NORTH);
		finish(player, helper, () -> {
			hold(player, ItemStack.EMPTY);
			useAt(helper, player, leftPos, Direction.NORTH, 0.3, 0.5); // still the left half of the two
			check(helper, !left.closed() && !left.rightDoor() && !right.closed() && !right.rightDoor(), "the left one");
			useAt(helper, player, rightPos, Direction.NORTH, 0.3, 0.5);
			check(helper, left.closed() && right.closed() && !left.rightDoor(), "it slides back, wherever it is grabbed");
			useAt(helper, player, rightPos, Direction.NORTH, -0.3, 0.5);
			check(helper, !left.closed() && left.rightDoor() && right.rightDoor(), "the right one");
			remove(player);
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 100)
	public void ashLiesUnderAWholeFireplace(GameTestHelper helper) {
		List<Fireplace.Entity> row = java.util.stream.IntStream.of(3, 2, 1).mapToObj(x -> fireplace(helper, new BlockPos(x, 2, 3), Direction.NORTH)).toList();
		row.getFirst().fuel().add(new ItemStack(Hearths.SPLIT_LOG));
		check(helper, row.stream().noneMatch(each -> ((Fireplace.Look) each.getRenderData()).ash()), "none before it burns");
		for (Fireplace.Entity each : row) {
			helper.getLevel().setBlockAndUpdate(each.getBlockPos(), each.getBlockState().setValue(Fireplace.LIT, true));
		}
		helper.runAfterDelay(60, () -> {
			check(helper, row.stream().allMatch(each -> ((Fireplace.Look) each.getRenderData()).ash()), "under all three");
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 100)
	public void minecraftsCampfiresBecomeOurs(GameTestHelper helper) {
		BlockPos soul = new BlockPos(1, 2, 1);
		BlockPos out = new BlockPos(3, 2, 1);
		BlockPos generated = new BlockPos(5, 2, 1);
		helper.setBlock(soul, Blocks.SOUL_CAMPFIRE);
		helper.getBlockEntity(soul, net.minecraft.world.level.block.entity.CampfireBlockEntity.class).placeFood(helper.getLevel(), null, new ItemStack(Items.BEEF));
		helper.setBlock(out, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireSite.LIT, false));
		helper.getLevel().setBlock(helper.absolutePos(generated), Blocks.CAMPFIRE.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS | net.minecraft.world.level.block.Block.UPDATE_SKIP_ON_PLACE);
		helper.runAfterDelay(5, () -> {
			check(helper, helper.getBlockState(generated).is(Blocks.CAMPFIRE), "as from a structure");
			OldCampfires.search(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(generated)));
		});
		helper.runAfterDelay(10, () -> {
			for (BlockPos pos : List.of(soul, out, generated)) {
				CampfireSite.Entity fire = helper.getBlockEntity(pos, CampfireSite.Entity.class);
				check(helper, fire.fuel().size() == 4 && helper.getBlockState(pos).getValue(CampfireSite.LIT) == !pos.equals(out), "of split logs: " + helper.getBlockState(pos));
			}
			check(helper, helper.getBlockEntity(soul, CampfireSite.Entity.class).getItems().getFirst().is(Items.BEEF), "with what cooks on it");
			var recipes = helper.getLevel().getServer().getRecipeManager();
			check(helper, recipes.getRecipes().stream().noneMatch(recipe -> recipe.id().location().getPath().matches("(soul_)?campfire")), "no recipes");
			var villager = helper.spawn(EntityType.VILLAGER, new BlockPos(3, 2, 3));
			for (var listings : net.minecraft.world.entity.npc.VillagerTrades.TRADES.get(net.minecraft.world.entity.npc.VillagerProfession.FISHERMAN).values()) {
				for (var listing : listings) {
					var offer = listing.getOffer(villager, villager.getRandom());
					check(helper, offer == null || !offer.getResult().is(Items.CAMPFIRE), "nobody sells them");
				}
			}
			villager.discard();
			helper.succeed();
		});
	}
}
