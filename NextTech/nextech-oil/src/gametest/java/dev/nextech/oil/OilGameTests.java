package dev.nextech.oil;

import dev.nextech.api.NexTechApi;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.energy.EnergyStorage;
import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.MachineKit;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.api.machine.MachineTank;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** The oil mod in a real server world. */
public final class OilGameTests {
	private static final BlockPos AT = new BlockPos(1, 1, 3);
	/** Regions no real field has: tests run side by side, each with a small field of its own. */
	private static int region = 1_000_000;

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static Block nextech(String name) {
		return BuiltInRegistries.BLOCK.getValue(ResourceLocation.fromNamespaceAndPath("nextech", name));
	}

	static ItemStack part(String name) {
		Item item = BuiltInRegistries.ITEM.getValue(NexTechOil.id(name));
		return new ItemStack(item);
	}

	/** A field of this test's own, one block wide: the next test is near. */
	private static OilField field(GameTestHelper helper, BlockPos middle, float size) {
		BlockPos at = helper.absolutePos(middle);
		OilField field = new OilField(region++, 0, at.getX(), at.getZ(), 1, size, 0, List.of());
		OilFields.of(helper.getLevel()).add(field);
		return field;
	}

	private static PumpjackBlockEntity jack(GameTestHelper helper, BlockPos at, String motor) {
		helper.setBlock(at, NexTechOil.PUMPJACK.block().defaultBlockState());
		PumpjackBlockEntity jack = helper.getBlockEntity(at, PumpjackBlockEntity.class);
		jack.complete();
		jack.change("motor", motor);
		check(helper, jack.finished(), "all parts are in");
		return jack;
	}

	/** Full batteries: 512 FE/t each. */
	private static void battery(GameTestHelper helper, BlockPos at) {
		helper.setBlock(at, nextech("battery"));
		helper.runAfterDelay(1, () -> {
			EnergyStorage storage = helper.getBlockEntity(at, DeviceHostBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow();
			for (int i = 0; i < 100; i++) {
				if (storage.chargeLimit() > 0) {
					storage.charge(storage.chargeLimit());
				}
			}
			check(helper, storage.stored() > 0, "the battery is charged");
		});
	}

	/** On rich ground it lifts what its motor can, takes it out of the field, and presses it into a tank beside the wellhead. */
	@GameTest(maxTicks = 200)
	public void aPumpjackLiftsOilIntoATank(GameTestHelper helper) {
		OilField field = field(helper, AT.offset(PumpjackBlockEntity.WELL), 1);
		OilUse use = OilFields.of(helper.getLevel()).use(field);
		PumpjackBlockEntity jack = jack(helper, AT, "heavy");
		battery(helper, AT.west());
		helper.setBlock(AT.east(5), nextech("tank"));
		long before = use.taken();
		helper.runAfterDelay(60, () -> {
			long inTank = 0;
			Storage<FluidVariant> tank = FluidStorage.SIDED.find(helper.getLevel(), helper.absolutePos(AT.east(5)), Direction.WEST);
			for (StorageView<FluidVariant> view : tank) {
				check(helper, view.isResourceBlank() || view.getResource().isOf(NexTechOil.CRUDE_OIL), "crude oil in the tank");
				inTank += view.getAmount();
			}
			long lifted = use.taken() - before;
			check(helper, inTank > 0 && inTank + jack.tanks().getFirst().amount() == lifted, "nothing is made or lost: " + inTank + " + " + jack.tanks().getFirst().amount() + " of " + lifted);
			check(helper, lifted > 45 * 20 * 81 && lifted <= 60 * 20 * 81, "20 mB a tick: " + lifted / 81);
			check(helper, jack.running() && jack.status().startsWith("20.0 mB/t"), jack.status());
			helper.succeed();
		});
	}

	/** Beside a field it takes no power and says why. */
	@GameTest(maxTicks = 40)
	public void withoutOilItStandsStill(GameTestHelper helper) {
		field(helper, AT.west(30), 0.5f);
		PumpjackBlockEntity jack = jack(helper, AT, "basic");
		battery(helper, AT.west());
		helper.runAfterDelay(20, () -> {
			check(helper, !jack.running() && jack.energy() == 0 && jack.tanks().getFirst().amount() == 0, "nothing");
			check(helper, jack.status().equals("No oil below it"), jack.status());
			helper.succeed();
		});
	}

	/** The tank holds what nobody takes; when it is full the pump stops and the field is spared. */
	@GameTest(maxTicks = 60)
	public void aFullTankStopsIt(GameTestHelper helper) {
		OilField field = field(helper, AT.offset(PumpjackBlockEntity.WELL), 0.5f);
		PumpjackBlockEntity jack = jack(helper, AT, "basic");
		MachineTank tank = jack.tanks().getFirst();
		tank.add(FluidVariant.of(NexTechOil.CRUDE_OIL), tank.capacity() - 100);
		battery(helper, AT.west());
		helper.runAfterDelay(30, () -> {
			check(helper, tank.amount() == tank.capacity() && OilFields.of(helper.getLevel()).use(field).taken() == 100, "just what fits: " + (tank.capacity() - tank.amount()) + " free, taken " + OilFields.of(helper.getLevel()).use(field).taken());
			check(helper, jack.status().equals("Its tank is full"), jack.status());
			try (var transaction = net.fabricmc.fabric.api.transfer.v1.transaction.Transaction.openOuter()) {
				Storage<FluidVariant> outside = FluidStorage.SIDED.find(helper.getLevel(), helper.absolutePos(AT.above(2)), Direction.UP);
				check(helper, outside.insert(FluidVariant.of(NexTechOil.CRUDE_OIL), 1, transaction) == 0, "nothing goes in");
				check(helper, outside.extract(FluidVariant.of(NexTechOil.CRUDE_OIL), 81_000, transaction) == 81_000, "a pump or bucket takes it at any block");
			}
			helper.succeed();
		});
	}

	private static RefineryBlockEntity refinery(GameTestHelper helper, BlockPos at, String furnace) {
		helper.setBlock(at, NexTechOil.REFINERY.block().defaultBlockState());
		RefineryBlockEntity refinery = helper.getBlockEntity(at, RefineryBlockEntity.class);
		refinery.complete();
		refinery.change("burner", furnace);
		check(helper, refinery.finished(), "all parts are in");
		return refinery;
	}

	private static long inTank(GameTestHelper helper, BlockPos at, net.minecraft.world.level.material.Fluid fluid) {
		long sum = 0;
		for (StorageView<FluidVariant> view : FluidStorage.SIDED.find(helper.getLevel(), helper.absolutePos(at), Direction.UP)) {
			check(helper, view.isResourceBlank() || view.getResource().isOf(fluid), "the right fluid at " + at + ": " + view.getResource());
			sum += view.getAmount();
		}
		return sum;
	}

	/** Every droplet of crude oil becomes diesel, petrol or bitumen, and each comes out at its own connection. */
	@GameTest(maxTicks = 100)
	public void aRefineryPartsCrudeOil(GameTestHelper helper) {
		RefineryBlockEntity refinery = refinery(helper, AT, "heavy");
		BlockPos diesel = AT.offset(1, 0, 2);
		BlockPos petrol = AT.offset(3, 0, 2);
		BlockPos bitumen = AT.offset(-1, 0, 1);
		List.of(diesel, petrol, bitumen).forEach(at -> helper.setBlock(at, nextech("tank")));
		long given = 1_000 * MachineTank.MB;
		try (var transaction = net.fabricmc.fabric.api.transfer.v1.transaction.Transaction.openOuter()) {
			Storage<FluidVariant> side = FluidStorage.SIDED.find(helper.getLevel(), helper.absolutePos(AT.offset(3, 0, 0)), Direction.EAST);
			check(helper, side.insert(FluidVariant.of(NexTechOil.PETROL), 1, transaction) == 0, "only crude oil goes in");
			check(helper, side.insert(FluidVariant.of(NexTechOil.CRUDE_OIL), given, transaction) == given, "crude oil goes in");
			transaction.commit();
		}
		battery(helper, AT.west());
		helper.runAfterDelay(12, () -> check(helper, refinery.status().equals("40.0 mB/t") && refinery.energy() == 512, refinery.status() + " for " + refinery.energy()));
		helper.runAfterDelay(60, () -> {
			check(helper, refinery.tanks().stream().allMatch(t -> t.amount() == 0), "all of it is used and has gone out: " + refinery.tanks().stream().map(t -> t.id() + " " + t.amount()).toList() + refinery.status());
			check(helper, inTank(helper, diesel, NexTechOil.diesel()) == given / 2, "half is diesel");
			check(helper, inTank(helper, petrol, NexTechOil.PETROL) == given * 3 / 10, "three tenths are petrol");
			check(helper, inTank(helper, bitumen, NexTechOil.BITUMEN) == given / 5, "a fifth is bitumen");
			check(helper, refinery.energy() == 0 && refinery.status().equals("No crude oil"), refinery.status());
			helper.succeed();
		});
	}

	/** By-products without room are burnt; a full diesel tank stops it and spares the oil. */
	@GameTest(maxTicks = 60)
	public void aRefineryFlaresWhatNobodyTakes(GameTestHelper helper) {
		RefineryBlockEntity refinery = refinery(helper, AT, "basic");
		List<MachineTank> tanks = refinery.tanks();
		tanks.get(0).add(FluidVariant.of(NexTechOil.CRUDE_OIL), tanks.get(0).capacity());
		tanks.get(1).add(FluidVariant.of(NexTechOil.diesel()), tanks.get(1).capacity() - 100 * MachineTank.MB - 3);
		tanks.get(2).add(FluidVariant.of(NexTechOil.PETROL), tanks.get(2).capacity());
		tanks.get(3).add(FluidVariant.of(NexTechOil.BITUMEN), tanks.get(3).capacity());
		battery(helper, AT.west());
		helper.runAfterDelay(6, () -> check(helper, refinery.status().equals("20.0 mB/t, flaring"), refinery.status()));
		helper.runAfterDelay(40, () -> {
			check(helper, tanks.get(1).capacity() - tanks.get(1).amount() == 3, "the diesel tank is full but for less than a portion");
			check(helper, tanks.get(0).capacity() - tanks.get(0).amount() == 200 * MachineTank.MB, "just the oil for it was used");
			check(helper, refinery.energy() == 0 && refinery.status().equals("Diesel tank is full"), refinery.status());
			helper.succeed();
		});
	}

	/** What was taken is saved with the world, and only that. */
	@GameTest(maxTicks = 5)
	public void whatWasTakenIsSaved(GameTestHelper helper) {
		OilFields oil = OilFields.of(helper.getLevel());
		OilMap map = OilFields.map(helper.getLevel());
		OilField field = null;
		for (int x = 5000; field == null; x++) {
			field = map.field(x, 77).orElse(null);
		}
		OilUse use = oil.use(field);
		use.taken(field.capacity() / 2);
		oil.setDirty();
		helper.getLevel().getDataStorage().saveAndJoin();
		try {
			CompoundTag file = helper.getLevel().getDataStorage().readTagFromDisk("nextech_oil_fields", net.minecraft.util.datafix.DataFixTypes.SAVED_DATA_COMMAND_STORAGE, net.minecraft.SharedConstants.getCurrentVersion().dataVersion().version());
			String saved = file.getCompoundOrEmpty("data").getListOrEmpty("fields").toString();
			check(helper, saved.contains("" + field.capacity() / 2) && saved.contains("" + field.regionX()), "saved: " + saved);
		} catch (java.io.IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
		check(helper, Math.abs(oil.left(field) - 0.5) < 1e-6, "half is left");
		helper.succeed();
	}

	/** It takes energy, then knows the field nearby, and keeps that when the world is loaded again. */
	@GameTest(maxTicks = 300)
	public void aSurveyorFindsAField(GameTestHelper helper) {
		OilField field = field(helper, AT, 0.6f);
		helper.setBlock(AT, NexTechOil.SURVEYOR.block());
		OilSurveyorBlockEntity surveyor = helper.getBlockEntity(AT, OilSurveyorBlockEntity.class);
		check(helper, surveyor.finished() && surveyor.finds().isEmpty() && surveyor.map().isEmpty(), "it knows nothing yet");
		battery(helper, AT.west());
		helper.succeedWhen(() -> {
			check(helper, surveyor.percent() == 100, surveyor.percent() + " %");
			Survey.Find find = surveyor.finds().stream().filter(f -> f.field().equals(field)).findFirst().orElseThrow();
			check(helper, find.richness() == 1 && find.left() == 1 && surveyor.status().equals(Survey.way(helper.absolutePos(AT), surveyor.nearest().orElseThrow().best())), surveyor.status());
			check(helper, surveyor.map().get(Survey.CELLS * Survey.CELLS / 2) > 0, "the map shows it");
			CompoundTag saved = surveyor.saveWithoutMetadata(helper.getLevel().registryAccess());
			saved.remove("nextech:device_id");
			helper.setBlock(AT.south(2), NexTechOil.SURVEYOR.block());
			OilSurveyorBlockEntity copy = helper.getBlockEntity(AT.south(2), OilSurveyorBlockEntity.class);
			copy.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, helper.getLevel().registryAccess(), saved));
			check(helper, copy.percent() == 100, "still done after loading");
			var app = NexTechApi.get().devices().orElseThrow().capability(surveyor.deviceId().orElseThrow(), OilPlugin.SURVEY);
			check(helper, app.orElseThrow() == surveyor, "the app finds it");
		});
	}

	/** A puddle takes the place of the ground, not of anything else; a bucket takes the oil. */
	@SuppressWarnings("removal") // the only mock player that is a real server player
	@GameTest(maxTicks = 20)
	public void aSeepIsAPuddleAndFillsABucket(GameTestHelper helper) {
		for (BlockPos pos : BlockPos.betweenClosed(0, 1, 0, 7, 1, 7)) {
			helper.setBlock(pos, pos.getX() < 6 ? Blocks.GRASS_BLOCK : Blocks.OAK_PLANKS);
		}
		helper.setBlock(new BlockPos(3, 2, 4), Blocks.SHORT_GRASS);
		BlockPos middle = helper.absolutePos(new BlockPos(4, 1, 4));
		check(helper, OilSeepFeature.puddle(helper.getLevel(), new OilField.Seep(middle.getX(), middle.getZ(), 2.5f), (x, z) -> middle.getY()), "there is one");
		int seeps = 0;
		for (BlockPos pos : BlockPos.betweenClosed(0, 1, 0, 7, 1, 7)) {
			seeps += helper.getBlockState(pos).is(NexTechOil.SEEP) ? 1 : 0;
			check(helper, pos.getX() < 6 || helper.getBlockState(pos).is(Blocks.OAK_PLANKS), "planks stay");
		}
		check(helper, seeps >= 8 && seeps <= 30, seeps + " blocks");
		check(helper, helper.getBlockState(new BlockPos(3, 2, 4)).isAir() || !helper.getBlockState(new BlockPos(3, 1, 4)).is(NexTechOil.SEEP), "no grass on oil");
		var player = helper.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		player.snapTo(Vec3.atBottomCenterOf(middle.above(2)));
		player.setXRot(90);
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BUCKET));
		player.gameMode.useItem(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
		check(helper, player.getMainHandItem().is(NexTechOil.CRUDE_OIL.getBucket()), "a bucket of " + player.getMainHandItem());
		check(helper, helper.getLevel().getBlockState(middle).is(Blocks.DIRT), "and the oil is gone");
		helper.getLevel().getServer().getPlayerList().remove(player);
		helper.succeed();
	}

	/** The world generator puts a seep where the map says, in the chunk it belongs to. */
	@GameTest(maxTicks = 5)
	public void theFeatureIsPartOfTheOverworld(GameTestHelper helper) {
		var level = helper.getLevel().getServer().getLevel(Level.OVERWORLD);
		var feature = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.PLACED_FEATURE).getValueOrThrow(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.PLACED_FEATURE, NexTechOil.id("oil_seep")));
		var plains = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BIOME).getValueOrThrow(net.minecraft.world.level.biome.Biomes.PLAINS);
		check(helper, plains.getGenerationSettings().features().stream().flatMap(s -> s.stream()).anyMatch(f -> f.value() == feature), "plains have it");
		var desert = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BIOME).getValueOrThrow(net.minecraft.world.level.biome.Biomes.NETHER_WASTES);
		check(helper, desert.getGenerationSettings().features().stream().flatMap(s -> s.stream()).noneMatch(f -> f.value() == feature), "the Nether has not");
		check(helper, OilFields.hasOil(level), "the overworld has oil");
		helper.succeed();
	}

	/** Its parts, its place in the box of frames, and what comes back when it is broken. */
	@GameTest(maxTicks = 20)
	public void itFallsApartIntoItsParts(GameTestHelper helper) {
		jack(helper, AT, "basic");
		BuildPlan plan = helper.getLevel().registryAccess().lookupOrThrow(BuildPlan.KEY).getValue(NexTechOil.PUMPJACK.id());
		check(helper, plan.steps().size() == 16 && plan.steps().getLast().parts().size() == 1 && plan.steps().stream().filter(s -> s.id().equals("pump_rod")).findFirst().orElseThrow().parts().getFirst().moving().getFirst().slide().y < 0, "the plan is loaded");
		helper.getLevel().destroyBlock(helper.absolutePos(AT.offset(4, 3, 0)), true);
		helper.runAfterDelay(2, () -> {
			helper.assertItemEntityCountIs(MachineKit.all().getFirst().item(), AT.offset(2, 1, 0), 6, 20);
			helper.succeed();
		});
	}

	/** Its machines, parts and recipes have what every machine needs. */
	@GameTest(maxTicks = 5)
	public void everythingHasARecipe(GameTestHelper helper) {
		var recipes = helper.getLevel().recipeAccess();
		for (String name : List.of("oil_surveyor", "heavy_burner", "asphalt", "bottling/bitumen_lump")) {
			check(helper, recipes.byKey(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE, NexTechOil.id(name))).isPresent(), "a recipe for " + name);
		}
		check(helper, MachineKit.all().contains(NexTechOil.PUMPJACK) && NexTechOil.CRUDE_OIL.defaultFluidState().is(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.FLUID,
				ResourceLocation.fromNamespaceAndPath("c", "crude_oil"))), "registered, and crude oil to other mods too");
		helper.succeed();
	}
}
