package dev.nextech.gametest;

import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.MachineKitBlock;
import dev.nextech.mod.api.machine.MachineTank;
import dev.nextech.mod.content.diesel.DieselContent;
import dev.nextech.mod.content.diesel.DieselGeneratorBlockEntity;
import dev.nextech.mod.content.kit.Assembly;
import dev.nextech.mod.content.workbench.BenchPlanner;
import dev.nextech.mod.content.workbench.BenchRecipe;
import dev.nextech.mod.content.workbench.WorkbenchBlockEntity;
import dev.nextech.mod.content.workbench.WorkbenchContent;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Set;

/** The workbench (docs/WORKBENCH.md): its upgrades, what it works out, and that no item is lost or made twice. */
public final class WorkbenchGameTests {
	private static final BlockPos AT = new BlockPos(3, 1, 3);
	private static final List<String> UPGRADES = List.of("press", "winder", "soldering", "motor", "drawers");

	private static void check(GameTestHelper helper, boolean ok, String what) {
		helper.assertTrue(ok, Component.literal(what));
	}

	private static Item item(String name) {
		return BuiltInRegistries.ITEM.getValue(ResourceLocation.fromNamespaceAndPath("nextech", name));
	}

	private static ResourceLocation recipe(String name) {
		return ResourceLocation.fromNamespaceAndPath("nextech", "workbench/" + name);
	}

	private static WorkbenchBlockEntity bench(GameTestHelper helper, Direction facing, String... upgrades) {
		helper.setBlock(AT, WorkbenchContent.WORKBENCH.block().defaultBlockState().setValue(MachineKitBlock.FACING, facing));
		WorkbenchBlockEntity bench = helper.getBlockEntity(AT, WorkbenchBlockEntity.class);
		bench.complete();
		for (String upgrade : upgrades) {
			check(helper, bench.change(upgrade, "basic") != null && bench.has(upgrade), upgrade + " is added to the finished bench");
		}
		return bench;
	}

	private static ServerPlayer player(GameTestHelper helper, ItemStack... items) {
		ServerPlayer player = AssemblyGameTests.survivor(helper);
		player.getInventory().clearContent();
		player.snapTo(Vec3.atBottomCenterOf(helper.absolutePos(AT.north(2))));
		for (ItemStack stack : items) {
			player.getInventory().add(stack);
		}
		return player;
	}

	private static void leave(GameTestHelper helper, ServerPlayer player) {
		helper.getLevel().getServer().getPlayerList().remove(player);
	}

	/** The use key on the bench, once, with an empty hand. */
	private static void use(GameTestHelper helper, WorkbenchBlockEntity bench, ServerPlayer player) {
		bench.useHand(player, new BlockHitResult(Vec3.atCenterOf(helper.absolutePos(AT)), Direction.NORTH, helper.absolutePos(AT), false));
	}

	private static int dropped(GameTestHelper helper, Item item) {
		return helper.getEntities(net.minecraft.world.entity.EntityType.ITEM).stream().map(ItemEntity::getItem).filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
	}

	/** Every part of a machine is made here, and every upgrade a recipe names is one of the bench. */
	@GameTest(maxTicks = 20)
	public void everyRecipeFitsTheBench(GameTestHelper helper) {
		WorkbenchBlockEntity bench = bench(helper, Direction.NORTH);
		List<BenchRecipe.Entry> all = bench.recipes();
		check(helper, all.size() == 15, "fifteen recipes: " + all.size());
		List<String> steps = bench.plan().steps().stream().filter(BuildPlan.Step::optional).map(BuildPlan.Step::id).toList();
		check(helper, steps.equals(UPGRADES), "its upgrades: " + steps);
		for (BenchRecipe.Entry entry : all) {
			check(helper, entry.recipe().station().isEmpty() || steps.contains(entry.recipe().station()), entry.id() + " needs something the bench has");
			for (BuildPlan.Need need : entry.recipe().needs()) {
				check(helper, !need.shown().isEmpty(), entry.id() + ": every material exists");
			}
		}
		check(helper, all.stream().filter(e -> e.recipe().required()).map(e -> e.id().getPath().replace("workbench/", "")).collect(java.util.stream.Collectors.toSet())
				.equals(Set.of("circuit_board", "solar_cell", "turbocharger", "heavy_coil")), "four of them need an upgrade");
		helper.succeed();
	}

	/** The bench is finished without its upgrades; one is added with materials, is fastened, and is still there after loading and for clients. */
	@GameTest(maxTicks = 40)
	public void anUpgradeIsMountedByHand(GameTestHelper helper) {
		WorkbenchBlockEntity bench = bench(helper, Direction.NORTH);
		check(helper, bench.finished() && bench.plan().pieces() == 5 && UPGRADES.stream().noneMatch(bench::has), "finished, without upgrades");
		ServerPlayer player = player(helper, new ItemStack(item("wire_coil"), 2), new ItemStack(Items.REDSTONE, 4), new ItemStack(item("iron_plate"), 2));
		check(helper, !bench.mount(player, "motor") && player.getInventory().countItem(item("wire_coil")) == 2, "not without bolts, and nothing is taken");
		check(helper, !bench.mount(player, "top") && !bench.mount(player, "nonsense"), "only what is optional");
		player.getInventory().add(new ItemStack(item("bolts"), 1));
		check(helper, bench.mount(player, "motor") && player.getInventory().isEmpty(), "with all of it, it goes in");
		check(helper, !bench.finished() && !bench.has("motor") && !bench.order(player, recipe("iron_plate"), 1), "while it is loose nothing is made");
		int spots = bench.loose().orElseThrow().work();
		for (int i = 0; i < spots; i++) {
			bench.work(player, i);
		}
		check(helper, bench.finished() && bench.has("motor") && !bench.mount(player, "motor"), "it holds, and is there once only");
		for (CompoundTag tag : List.of(bench.saveWithoutMetadata(helper.getLevel().registryAccess()), bench.getUpdateTag(helper.getLevel().registryAccess()))) {
			WorkbenchBlockEntity copy = (WorkbenchBlockEntity) WorkbenchContent.WORKBENCH.block().newBlockEntity(bench.getBlockPos(), bench.getBlockState());
			copy.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, helper.getLevel().registryAccess(), tag));
			copy.setLevel(helper.getLevel());
			check(helper, copy.finished() && copy.has("motor") && !copy.has("press"), "kept");
		}
		helper.getLevel().destroyBlock(bench.getBlockPos(), true);
		check(helper, dropped(helper, item("wire_coil")) == 2 && dropped(helper, item("bolts")) == 1 && dropped(helper, item("machine_frame")) == 4, "its materials and frames come back");
		leave(helper, player);
		helper.succeed();
	}

	/** What a part is made of is made too; without the upgrade it cannot be, and what is missing is named in raw materials. */
	@GameTest(maxTicks = 20)
	public void itWorksOutWhatComesFirst(GameTestHelper helper) {
		WorkbenchBlockEntity bench = bench(helper, Direction.NORTH);
		BenchRecipe.Entry board = bench.recipes().stream().filter(e -> e.id().equals(recipe("circuit_board"))).findFirst().orElseThrow();
		List<ItemStack> have = List.of(new ItemStack(Items.COPPER_INGOT, 5), new ItemStack(Items.REDSTONE, 9), new ItemStack(Items.GOLD_NUGGET, 9));
		check(helper, !BenchPlanner.plan(bench.recipes(), s -> false, have, board, 1).possible(), "not without the soldering station");
		BenchPlanner.Plan plan = BenchPlanner.plan(bench.recipes(), s -> true, have, board, 2);
		// 2 boards take 4 wires (1 plate) and 2 plates: 3 ingots
		check(helper, plan.possible() && plan.stages().getLast().out() && plan.stages().getLast().runs() == 2 && plan.stages().stream().filter(BenchPlanner.Stage::out).count() == 1, "plates, wire, then boards: " + plan.stages());
		check(helper, plan.taken().stream().filter(s -> s.is(Items.COPPER_INGOT)).mapToInt(ItemStack::getCount).sum() == 3, "three ingots: " + plan.taken());
		check(helper, have.getFirst().getCount() == 5, "asking changes nothing");
		BenchPlanner.Plan more = BenchPlanner.plan(bench.recipes(), s -> true, have, board, 9);
		check(helper, !more.possible() && more.missing().stream().allMatch(s -> !s.isEmpty() && !s.is(item("copper_wire"))) && more.missing().stream().anyMatch(s -> s.is(Items.COPPER_INGOT)), "raw materials are missing: " + more.missing());
		helper.succeed();
	}

	/** Holding the key makes it; the player gets it, and exactly the materials are gone. */
	@GameTest(maxTicks = 400)
	public void handsMakeAPistonFromIngots(GameTestHelper helper) {
		WorkbenchBlockEntity bench = bench(helper, Direction.NORTH);
		ServerPlayer player = player(helper, new ItemStack(Items.IRON_INGOT, 10));
		check(helper, !bench.order(player, recipe("circuit_board"), 1) && player.getInventory().countItem(Items.IRON_INGOT) == 10, "what cannot be made takes nothing");
		check(helper, bench.order(player, recipe("engine_piston"), 2), "two times two pistons");
		// 6 plates and 2 rods, of 7 ingots
		check(helper, player.getInventory().countItem(Items.IRON_INGOT) == 3, "seven ingots are taken: " + player.getInventory().countItem(Items.IRON_INGOT));
		int[] rested = {0};
		helper.onEachTick(() -> {
			if (bench.stages().isEmpty()) {
				return;
			}
			if (rested[0]++ < 20) {
				check(helper, bench.stages().size() == 3 && player.getAttached(Assembly.WORK) == null, "nothing happens by itself");
			} else if (rested[0] % 4 == 0) {
				use(helper, bench, player);
				check(helper, bench.workedBy(player) && player.getAttached(Assembly.WORK).spot() == Assembly.AT_BENCH, "others see it");
			}
		});
		helper.succeedWhen(() -> {
			check(helper, bench.stages().isEmpty(), "it is done");
			check(helper, player.getInventory().countItem(item("engine_piston")) == 4 && player.getInventory().countItem(Items.IRON_INGOT) == 3, "four pistons, three ingots left");
			check(helper, player.getInventory().countItem(item("iron_plate")) == 0 && player.getInventory().countItem(item("iron_rod")) == 0, "nothing else");
			check(helper, player.getAttached(Assembly.WORK) == null, "the hands rest");
			check(helper, player.containerMenu == player.inventoryMenu, "the screen did not jump at them");
			leave(helper, player);
		});
	}

	/** Giving up, and breaking the bench, give back what was taken: also in the middle, after loading. */
	@GameTest(maxTicks = 200)
	public void nothingIsLostWhenItIsGivenUp(GameTestHelper helper) {
		WorkbenchBlockEntity bench = bench(helper, Direction.NORTH);
		ServerPlayer player = player(helper, new ItemStack(Items.IRON_INGOT, 64), new ItemStack(Items.IRON_INGOT, 64));
		check(helper, bench.order(player, recipe("iron_plate"), 100), "a hundred plates");
		check(helper, player.getInventory().countItem(Items.IRON_INGOT) == 28, "more than a stack is taken");
		bench.cancel(player);
		check(helper, player.getInventory().countItem(Items.IRON_INGOT) == 128 && bench.stages().isEmpty(), "and comes back");
		check(helper, bench.order(player, recipe("iron_plate"), 100), "once more");
		helper.onEachTick(() -> {
			if (helper.getTick() < 90 && helper.getTick() % 4 == 0) {
				use(helper, bench, player);
			}
		});
		helper.runAfterDelay(100, () -> {
			int plates = player.getInventory().countItem(item("iron_plate"));
			check(helper, plates > 0 && plates < 100, "some are done: " + plates);
			bench.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, helper.getLevel().registryAccess(), bench.saveWithoutMetadata(helper.getLevel().registryAccess())));
			helper.getLevel().destroyBlock(bench.getBlockPos(), true);
			check(helper, dropped(helper, Items.IRON_INGOT) == 100 - plates, "the rest falls out: " + dropped(helper, Items.IRON_INGOT) + " and " + plates + " plates");
			leave(helper, player);
			helper.succeed();
		});
	}

	/** With a motor and power it makes what is in its slots again and again, and stops when its output is full. */
	@GameTest(maxTicks = 400)
	public void theMotorWorksByItself(GameTestHelper helper) {
		WorkbenchBlockEntity bench = bench(helper, Direction.SOUTH, "press", "motor"); // it reaches to the west, the generator to the east
		check(helper, bench.canPlaceItem(0, new ItemStack(Items.IRON_INGOT)) && !bench.canPlaceItem(0, new ItemStack(Items.DIRT)), "hoppers put in what is good for something");
		check(helper, !bench.canPlaceItem(6, new ItemStack(Items.IRON_INGOT)) && !bench.canPlaceItem(12, new ItemStack(Items.IRON_INGOT)), "not into missing drawers, nor where things come out");
		bench.setItem(0, new ItemStack(Items.IRON_INGOT, 64));
		bench.setItem(1, new ItemStack(Items.IRON_INGOT, 64));
		bench.setItem(2, new ItemStack(Items.IRON_INGOT, 64));
		bench.setItem(3, new ItemStack(Items.IRON_INGOT, 20));
		bench.repeat(recipe("iron_plate").toString());
		helper.runAfterDelay(40, () -> {
			check(helper, bench.getItem(12).isEmpty(), "not without power");
			helper.setBlock(AT.east(), DieselContent.GENERATOR.block().defaultBlockState().setValue(MachineKitBlock.FACING, Direction.NORTH));
			DieselGeneratorBlockEntity generator = helper.getBlockEntity(AT.east(), DieselGeneratorBlockEntity.class);
			generator.complete();
			try (Transaction t = Transaction.openOuter()) {
				FluidStorage.SIDED.find(helper.getLevel(), helper.absolutePos(AT.east()), Direction.UP).insert(FluidVariant.of(DieselContent.DIESEL), 8000 * MachineTank.MB, t);
				t.commit();
			}
		});
		bench.setItem(13, new ItemStack(Items.STONE, 64));
		bench.setItem(14, new ItemStack(Items.STONE, 64));
		helper.succeedWhen(() -> {
			check(helper, bench.getItem(12).getCount() == 64, "the free place is full of plates: " + bench.getItem(12));
			int left = bench.stages().stream().mapToInt(BenchPlanner.Stage::runs).sum();
			for (int i = 0; i < 6; i++) {
				left += bench.getItem(i).getCount();
			}
			check(helper, left == 212 - 64, "every ingot is a plate or still there: " + left);
		});
	}
}
