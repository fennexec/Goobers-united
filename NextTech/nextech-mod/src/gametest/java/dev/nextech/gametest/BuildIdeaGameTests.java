package dev.nextech.gametest;

import dev.nextech.mod.api.machine.BuildIdea;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import org.jetbrains.annotations.Nullable;

import java.util.List;

/** The building ideas of the build menu are true: built like a player would, they become what the guide shows, and work. */
public final class BuildIdeaGameTests {
	private static final BlockPos AT = new BlockPos(2, 1, 2);

	private static void check(GameTestHelper helper, boolean ok, String what) {
		helper.assertTrue(ok, Component.literal(what));
	}

	private static BuildIdea idea(GameTestHelper helper, String name) {
		return helper.getLevel().registryAccess().lookupOrThrow(BuildIdea.KEY).getValueOrThrow(net.minecraft.resources.ResourceKey.create(BuildIdea.KEY, ResourceLocation.fromNamespaceAndPath("nextech", name)));
	}

	/** Places an idea's blocks in their order, by hand: only the way the player looks is taken from the file. */
	private static BuildIdea build(GameTestHelper helper, String name) {
		BuildIdea idea = idea(helper, name);
		Player player = helper.makeMockPlayer(GameType.CREATIVE);
		for (BuildIdea.Step step : idea.steps()) {
			for (BuildIdea.Placed placed : step.blocks()) {
				for (BlockPos at : placed.at()) {
					BlockPos pos = helper.absolutePos(AT.offset(at));
					ItemStack stack = new ItemStack(placed.state().getBlock());
					BlockState state = null;
					for (Direction look : Direction.Plane.HORIZONTAL) {
						player.setYRot(look.toYRot());
						player.setYHeadRot(look.toYRot());
						state = placed.state().getBlock().getStateForPlacement(new BlockPlaceContext(helper.getLevel(), player, InteractionHand.MAIN_HAND, stack,
								new BlockHitResult(Vec3.atBottomCenterOf(pos), Direction.UP, pos, false)));
						if (state == null || facing(state) == facing(placed.state())) {
							break;
						}
					}
					check(helper, state != null, name + ": can be placed at " + at);
					helper.getLevel().setBlockAndUpdate(pos, state);
					state.getBlock().setPlacedBy(helper.getLevel(), pos, state, player, stack);
				}
			}
		}
		return idea;
	}

	private static @Nullable Direction facing(BlockState state) {
		return state.getOptionalValue(BlockStateProperties.HORIZONTAL_FACING).or(() -> state.getOptionalValue(BlockStateProperties.FACING)).orElse(null);
	}

	/** What the guide draws is a model: a chest or a sign, which the game draws by code, would be missing. */
	private static void seen(GameTestHelper helper, String name, BuildIdea idea) {
		idea.steps().stream().flatMap(s -> s.blocks().stream()).forEach(p -> check(helper, !(p.state().getBlock() instanceof net.minecraft.world.level.block.AbstractChestBlock<?>), name + ": the guide cannot draw " + p.state()));
	}

	private static void matches(GameTestHelper helper, String name, BuildIdea idea) {
		seen(helper, name, idea);
		for (BuildIdea.Step step : idea.steps()) {
			for (BuildIdea.Placed placed : step.blocks()) {
				for (BlockPos at : placed.at()) {
					BlockState real = helper.getBlockState(AT.offset(at));
					check(helper, real.is(placed.state().getBlock()), name + ": " + at + " is " + real);
					for (Property<?> property : real.getProperties()) {
						if (!List.of("active", "fuel", "enabled").contains(property.getName())) { // what changes by itself
							check(helper, real.getValue(property).equals(placed.state().getValue(property)), name + ": " + at + " is " + real + ", written as " + placed.state());
						}
					}
				}
			}
		}
	}

	private static void looksAsShown(GameTestHelper helper, String name) {
		BuildIdea idea = build(helper, name);
		helper.runAfterDelay(5, () -> {
			matches(helper, name, idea);
			helper.succeed();
		});
	}

	@GameTest
	public void theQuadGeneratorBecomesOne(GameTestHelper helper) {
		looksAsShown(helper, "quad_generator");
	}

	@GameTest
	public void theSolarRoofIsSlanted(GameTestHelper helper) {
		looksAsShown(helper, "solar_roof");
	}

	@GameTest
	public void everyIdeaHasATest(GameTestHelper helper) {
		List<String> names = helper.getLevel().registryAccess().lookupOrThrow(BuildIdea.KEY).keySet().stream().filter(k -> k.getNamespace().equals("nextech")).map(ResourceLocation::getPath).sorted().toList();
		check(helper, names.equals(List.of("magma_cream_tower", "quad_generator", "solar_roof")), "ideas: " + names);
		helper.succeed();
	}

	/** Coal, lava and slime balls in: Magma Cream in the barrel, without a pipe or cable. */
	@GameTest(maxTicks = 1200)
	public void theMagmaCreamTowerWorks(GameTestHelper helper) {
		BuildIdea idea = build(helper, "magma_cream_tower");
		helper.runAfterDelay(5, () -> {
			matches(helper, "magma_cream_tower", idea);
			for (int y = 0; y < 3; y++) {
				try (Transaction transaction = Transaction.openOuter()) {
					long in = ItemStorage.SIDED.find(helper.getLevel(), helper.absolutePos(AT.offset(0, y, 0)), Direction.UP).insert(ItemVariant.of(Items.COAL), 8, transaction);
					check(helper, in == 8, "coal goes in: " + in);
					transaction.commit();
				}
			}
			try (Transaction transaction = Transaction.openOuter()) {
				long in = FluidStorage.SIDED.find(helper.getLevel(), helper.absolutePos(AT.offset(2, 1, 0)), Direction.UP).insert(FluidVariant.of(Fluids.LAVA), 4000 * 81, transaction);
				check(helper, in == 4000 * 81, "lava goes in: " + in);
				transaction.commit();
			}
			helper.getBlockEntity(AT.offset(1, 3, 0), net.minecraft.world.level.block.entity.HopperBlockEntity.class).setItem(0, new ItemStack(Items.SLIME_BALL, 4));
		});
		helper.succeedWhen(() -> helper.assertContainerContains(AT.offset(1, 0, 1), Items.MAGMA_CREAM));
	}
}
