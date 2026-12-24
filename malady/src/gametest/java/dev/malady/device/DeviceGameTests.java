package dev.malady.device;

import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.body.Vitals;
import dev.malady.climate.Climate;
import dev.malady.climate.Room;
import dev.malady.food.MaladyItems;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Trauma;
import dev.malady.wear.WearSlots;
import dev.malady.wear.Wearing;
import dev.malady.treatment.Kept;
import dev.malady.treatment.Treating;
import dev.malady.treatment.Treatment;
import dev.nextech.api.NexTechApi;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.laptop.AppContext;
import dev.nextech.api.laptop.AppPage;
import dev.nextech.api.machine.RedstoneMode;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The electrical devices, with a real generator beside them. In this package to let time pass by hand. */
public final class DeviceGameTests {
	private static final BlockPos GENERATOR = new BlockPos(1, 2, 1);
	private static final BlockPos DEVICE = new BlockPos(2, 2, 1);

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	@SuppressWarnings("removal")
	private static ServerPlayer player(GameTestHelper helper, double x, double y, double z) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		player.setNoGravity(true);
		Vec3 at = helper.absoluteVec(new Vec3(x, y, z));
		player.snapTo(at.x, at.y, at.z);
		return player;
	}

	private static void remove(ServerPlayer player) {
		player.level().getServer().getPlayerList().remove(player);
	}

	private static <T extends DeviceBlockEntity> T device(GameTestHelper helper, Block block, Class<T> kind) {
		helper.setBlock(GENERATOR, BuiltInRegistries.BLOCK.getValue(ResourceLocation.fromNamespaceAndPath("nextech", "generator")));
		helper.setBlock(DEVICE, block);
		return helper.getBlockEntity(DEVICE, kind);
	}

	/** With NexTech's operator command; the generator has to be a device first. */
	private static void fuel(GameTestHelper helper) {
		BlockPos p = helper.absolutePos(GENERATOR);
		var server = helper.getLevel().getServer();
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withLevel(helper.getLevel()).withSuppressedOutput(),
				"nextech energy fuel " + p.getX() + " " + p.getY() + " " + p.getZ() + " 1000000");
	}

	@GameTest(maxTicks = 400)
	public void thePurifierMakesCleanWater(GameTestHelper helper) {
		WaterPurifier purifier = device(helper, Devices.WATER_PURIFIER, WaterPurifier.class);
		ServerPlayer player = player(helper, 2.5, 2, 3.5);
		ItemStack bottle = PotionContents.createItemStack(Items.POTION, Potions.WATER);
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
		check(helper, purifier.accepts(player.getMainHandItem()) && purifier.accepts(bottle) && !purifier.accepts(new ItemStack(Items.POTION)), "takes water only");
		purifier.put(player, InteractionHand.MAIN_HAND, player.getMainHandItem());
		check(helper, purifier.raw() == 3 && player.getMainHandItem().is(Items.BUCKET), "a bucket is three bottles, not " + purifier.raw());
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
		purifier.put(player, InteractionHand.MAIN_HAND, player.getMainHandItem());
		check(helper, purifier.raw() == 3 && player.getMainHandItem().is(Items.WATER_BUCKET), "no room for another one");
		helper.startSequence().thenIdle(3).thenExecute(() -> {
			check(helper, purifier.clean() == 0 && purifier.status().equals("NO POWER"), "nothing without energy: " + purifier.status());
			fuel(helper);
		}).thenWaitUntil(() -> check(helper, purifier.clean() == 1, "not clean yet")).thenExecute(() -> {
			check(helper, purifier.raw() == 2, "from one tank into the other");
			player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GLASS_BOTTLE));
			purifier.put(player, InteractionHand.MAIN_HAND, player.getMainHandItem());
			check(helper, player.getMainHandItem().is(MaladyItems.CLEAN_WATER_BOTTLE) && purifier.clean() == 0, "filled a bottle");
			player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GLASS_BOTTLE));
			purifier.put(player, InteractionHand.MAIN_HAND, player.getMainHandItem());
			check(helper, player.getMainHandItem().is(Items.GLASS_BOTTLE), "not from an empty tank");
			remove(player);
		}).thenSucceed();
	}

	@GameTest(maxTicks = 100)
	public void thePurifierDrawsWaterAndGivesADrink(GameTestHelper helper) {
		WaterPurifier purifier = device(helper, Devices.WATER_PURIFIER, WaterPurifier.class);
		helper.setBlock(DEVICE.below(), Blocks.WATER);
		helper.getLevel().setBlockAndUpdate(helper.absolutePos(DEVICE), purifier.getBlockState().setValue(WaterPurifierBlock.CLEAN, 1));
		ServerPlayer player = player(helper, 2.5, 2, 3.5);
		Bodies.update(player, body -> body.with(BodyStat.HYDRATION, 20));
		purifier.use(player);
		check(helper, Bodies.get(player).get(BodyStat.HYDRATION) == 55 && purifier.clean() == 0, "drank");
		purifier.use(player);
		check(helper, Bodies.get(player).get(BodyStat.HYDRATION) == 55, "nothing left");
		remove(player);
		helper.succeedWhen(() -> check(helper, purifier.raw() == WaterPurifier.TANK, "full by itself, not " + purifier.raw()));
	}

	@GameTest(maxTicks = 700)
	public void theSterilizerMakesThingsSterile(GameTestHelper helper) {
		Sterilizer sterilizer = device(helper, Devices.STERILIZER, Sterilizer.class);
		ServerPlayer player = player(helper, 2.5, 2, 3.5);
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(MaladyItems.DIRTY_RAG, 3));
		sterilizer.put(player, InteractionHand.MAIN_HAND, player.getMainHandItem());
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(MaladyItems.TWEEZERS));
		sterilizer.put(player, InteractionHand.MAIN_HAND, player.getMainHandItem());
		check(helper, player.getMainHandItem().isEmpty() && sterilizer.phase() == Sterilizer.Phase.WAITING, "both are in it");
		check(helper, !sterilizer.accepts(new ItemStack(Items.DIRT)), "no dirt");
		helper.startSequence().thenIdle(3).thenExecute(() -> fuel(helper))
				.thenWaitUntil(() -> check(helper, sterilizer.phase() == Sterilizer.Phase.RUNNING, "should run"))
				.thenExecute(() -> check(helper, !sterilizer.canPlaceItem(3, new ItemStack(MaladyItems.RAG)), "closed while it runs"))
				.thenWaitUntil(() -> check(helper, sterilizer.phase() == Sterilizer.Phase.DONE, "should finish"))
				.thenExecute(() -> {
					check(helper, sterilizer.wanted() == 0, "takes no more energy");
					sterilizer.use(player);
					var inventory = player.getInventory();
					check(helper, inventory.contains(stack -> stack.is(MaladyItems.RAG) && stack.getCount() == 3 && stack.has(Kept.STERILE)), "three sterile rags");
					check(helper, inventory.contains(stack -> stack.is(MaladyItems.TWEEZERS) && stack.has(Kept.STERILE)), "sterile tweezers");
					check(helper, sterilizer.phase() == Sterilizer.Phase.EMPTY, "empty again");
					remove(player);
				}).thenSucceed();
	}

	@GameTest(maxTicks = 100)
	public void sterileThingsKeepWoundsClean(GameTestHelper helper) {
		ServerPlayer player = player(helper, 2.5, 2, 3.5);
		Trauma.injure(player, Injury.fresh(InjuryType.LACERATION, BodyPart.LEFT_LEG, 30));
		player.getInventory().add(new ItemStack(MaladyItems.BANDAGE, 2));
		player.getInventory().add(Sterilizer.result(new ItemStack(MaladyItems.BANDAGE)));
		Treating.start(player, player, 0, Treatment.BANDAGE, false);
		Treating.result(player, 1);
		helper.succeedWhen(() -> {
			var care = Trauma.injuries(player).list().getFirst().care();
			check(helper, care.dressed(), "not bandaged yet");
			check(helper, care.cleaned() == 1, "the wound is clean");
			check(helper, !player.getInventory().contains(stack -> stack.has(Kept.STERILE)) && player.getInventory().countItem(MaladyItems.BANDAGE) == 2, "the sterile one was used");
			remove(player);
		});
	}

	@GameTest(maxTicks = 200)
	public void theFridgeKeepsBloodAndChills(GameTestHelper helper) {
		MedicalFridge fridge = device(helper, Devices.MEDICAL_FRIDGE, MedicalFridge.class);
		long now = helper.getLevel().getGameTime();
		ItemStack blood = new ItemStack(MaladyItems.BLOOD_BAG);
		blood.set(Kept.UNTIL, now + 1000);
		ItemStack spoiled = new ItemStack(MaladyItems.BLOOD_BAG);
		spoiled.set(Kept.UNTIL, now - 1);
		fridge.setItem(0, blood);
		fridge.setItem(1, spoiled);
		fridge.setItem(2, new ItemStack(MaladyItems.COLD_PACK));
		helper.startSequence().thenIdle(40).thenExecute(() -> {
			check(helper, Kept.left(fridge.getItem(0), helper.getLevel().getGameTime()) <= 960, "ages without energy");
			check(helper, fridge.state("inside").equals("warm"), "warm");
			fuel(helper);
		}).thenIdle(100).thenExecute(() -> {
			long later = helper.getLevel().getGameTime();
			check(helper, Kept.left(fridge.getItem(0), later) > 900, "does not age in the cold: " + Kept.left(fridge.getItem(0), later));
			check(helper, !Kept.fresh(fridge.getItem(1), later), "spoiled is spoiled");
			check(helper, Kept.left(fridge.getItem(2), later) > 500, "the pack gets cold: " + Kept.left(fridge.getItem(2), later));
			check(helper, fridge.state("inside").equals("cold"), "cold");
		}).thenSucceed();
	}

	@GameTest
	public void bloodAndColdPacksHelp(GameTestHelper helper) {
		ServerPlayer player = player(helper, 2.5, 2, 3.5);
		player.setXRot(-60);
		ItemStack bag = MaladyItems.EMPTY_BLOOD_BAG.finishUsingItem(new ItemStack(MaladyItems.EMPTY_BLOOD_BAG), helper.getLevel(), player);
		check(helper, bag.is(MaladyItems.BLOOD_BAG) && Kept.fresh(bag, helper.getLevel().getGameTime()), "a fresh bag");
		check(helper, Bodies.get(player).get(BodyStat.BLOOD) == 80, "gave a fifth");
		Bodies.update(player, body -> body.with(BodyStat.BLOOD, 50));
		ItemStack none = MaladyItems.EMPTY_BLOOD_BAG.finishUsingItem(new ItemStack(MaladyItems.EMPTY_BLOOD_BAG), helper.getLevel(), player);
		check(helper, none.is(MaladyItems.EMPTY_BLOOD_BAG) && Bodies.get(player).get(BodyStat.BLOOD) == 50, "too weak to give");
		ItemStack used = MaladyItems.BLOOD_BAG.finishUsingItem(bag, helper.getLevel(), player);
		check(helper, used.isEmpty() && Bodies.get(player).get(BodyStat.BLOOD) == 70, "got it back");
		MaladyItems.BLOOD_BAG.finishUsingItem(new ItemStack(MaladyItems.BLOOD_BAG), helper.getLevel(), player);
		check(helper, Bodies.get(player).get(BodyStat.BLOOD) == 80 && Bodies.get(player).get(BodyStat.VITALITY) == 70, "spoiled blood harms");

		ItemStack pack = new ItemStack(MaladyItems.COLD_PACK);
		Bodies.update(player, body -> body.with(BodyStat.TEMPERATURE, 39.5f));
		MaladyItems.COLD_PACK.finishUsingItem(pack, helper.getLevel(), player);
		check(helper, Bodies.get(player).get(BodyStat.TEMPERATURE) == 39.5f, "a warm pack does nothing");
		pack.set(Kept.UNTIL, helper.getLevel().getGameTime() + 100);
		MaladyItems.COLD_PACK.finishUsingItem(pack, helper.getLevel(), player);
		check(helper, Math.abs(Bodies.get(player).get(BodyStat.TEMPERATURE) - 38.7f) < 0.01f && !pack.has(Kept.UNTIL) && pack.getCount() == 1, "cools, and is warm then");
		Bodies.update(player, body -> body.with(BodyStat.TEMPERATURE, 35));
		pack.set(Kept.UNTIL, helper.getLevel().getGameTime() + 100);
		MaladyItems.COLD_PACK.finishUsingItem(pack, helper.getLevel(), player);
		check(helper, Bodies.get(player).get(BodyStat.TEMPERATURE) == 35, "makes nobody colder or warmer");
		remove(player);
		helper.succeed();
	}

	/** Whoever one looks at gets the blood. */
	@GameTest(maxTicks = 40)
	public void bloodGoesToAnotherPlayer(GameTestHelper helper) {
		ServerPlayer giver = player(helper, 2.5, 2, 2.5);
		ServerPlayer patient = player(helper, 2.5, 2, 4.5);
		giver.snapTo(giver.getX(), giver.getY(), giver.getZ(), 0, 0);
		Bodies.update(patient, body -> body.with(BodyStat.BLOOD, 48));
		helper.runAfterDelay(2, () -> {
			ItemStack bag = MaladyItems.EMPTY_BLOOD_BAG.finishUsingItem(new ItemStack(MaladyItems.EMPTY_BLOOD_BAG), helper.getLevel(), giver);
			check(helper, bag.is(MaladyItems.EMPTY_BLOOD_BAG), "the patient has none to give");
			ItemStack full = new ItemStack(MaladyItems.BLOOD_BAG);
			full.set(Kept.UNTIL, helper.getLevel().getGameTime() + 100);
			MaladyItems.BLOOD_BAG.finishUsingItem(full, helper.getLevel(), giver);
			float blood = Bodies.get(patient).get(BodyStat.BLOOD);
			check(helper, blood > 67 && blood < 69 && full.isEmpty() && Bodies.get(giver).get(BodyStat.BLOOD) > 99, "the patient has " + blood);
			remove(giver);
			remove(patient);
			helper.succeed();
		});
	}

	@GameTest
	public void vitalsFollowTheBody(GameTestHelper helper) {
		ServerPlayer player = player(helper, 2.5, 2, 3.5);
		Vitals well = Vitals.of(player);
		check(helper, well.state() == Vitals.State.STABLE && well.pulse() > 55 && well.pulse() < 80 && well.oxygen() > 96, "well: " + well);
		Bodies.update(player, body -> body.with(BodyStat.BLOOD, 70));
		check(helper, Vitals.of(player).state() == Vitals.State.WEAK && Vitals.of(player).pulse() > well.pulse() + 20, "the heart races: " + Vitals.of(player));
		Bodies.update(player, body -> body.with(BodyStat.BLOOD, 50));
		check(helper, Vitals.of(player).state() == Vitals.State.CRITICAL, "critical");
		Bodies.update(player, body -> body.with(BodyStat.BLOOD, 100).with(BodyStat.TEMPERATURE, 30));
		check(helper, Vitals.of(player).pulse() < 50 && Vitals.of(player).state() == Vitals.State.CRITICAL, "a cold heart is slow: " + Vitals.of(player));
		remove(player);
		helper.succeed();
	}

	@GameTest(maxTicks = 140)
	public void theMonitorWatchesWhoeverIsNear(GameTestHelper helper) {
		PatientMonitor monitor = device(helper, Devices.PATIENT_MONITOR, PatientMonitor.class);
		ServerPlayer player = player(helper, 3.5, 2, 3.5);
		Bodies.update(player, body -> body.with(BodyStat.BLOOD, 52));
		helper.startSequence().thenIdle(3).thenExecute(() -> fuel(helper)).thenIdle(45).thenExecute(() -> {
			check(helper, monitor.patient() == null && monitor.getBlockState().getValue(DeviceBlock.LIT), "standing beside it is not enough");
			Wearing.set(player, WearSlots.LEFT_WRIST, new ItemStack(MaladyItems.SMART_WATCH));
		}).thenIdle(25).thenExecute(() -> {
			check(helper, monitor.patient() == player, "watches the player, not " + monitor.patient());
			check(helper, monitor.state("patient").equals("critical") && monitor.signal() == 15, "critical: " + monitor.state("patient"));
			check(helper, monitor.level("blood") > 45 && monitor.level("blood") < 56, "reads the blood");
			remove(player);
		}).thenIdle(25).thenExecute(() -> check(helper, monitor.state("patient").equals("none"), "nobody any more")).thenSucceed();
	}

	/** Lets seconds pass for a device with full energy, without waiting. */
	private static void pass(GameTestHelper helper, ClimateDevice device, int seconds) {
		for (int i = 0; i < seconds; i++) {
			for (int tick = 0; tick < 20 && device.wanted() > 0; tick++) {
				device.work(helper.getLevel(), 1);
			}
			device.second(helper.getLevel());
		}
	}

	private static float air(GameTestHelper helper, BlockPos pos) {
		return Climate.air(helper.getLevel(), helper.absolutePos(pos), Room.at(helper.getLevel(), helper.absolutePos(pos)));
	}

	@GameTest
	public void aHeaterWarmsARoomSlowly(GameTestHelper helper) {
		for (BlockPos pos : BlockPos.betweenClosed(1, 1, 1, 7, 5, 7)) {
			boolean wall = pos.getX() == 1 || pos.getX() == 7 || pos.getZ() == 1 || pos.getZ() == 7 || pos.getY() == 1 || pos.getY() == 5;
			helper.setBlock(pos, wall ? Blocks.STONE : Blocks.AIR);
		}
		BlockPos at = new BlockPos(4, 2, 4);
		BlockPos far = new BlockPos(2, 4, 2);
		helper.setBlock(at, Devices.ROOM_HEATER);
		ClimateDevice heater = helper.getBlockEntity(at, ClimateDevice.class);
		Room room = Room.at(helper.getLevel(), helper.absolutePos(far));
		check(helper, room != null && room.volume() == 75, "a room of 75 blocks: " + (room == null ? "none" : room.volume()));
		float before = air(helper, far);
		check(helper, before < 20, "cool at first: " + before);
		heater.set("target", "high");
		pass(helper, heater, 5);
		float soon = air(helper, far);
		pass(helper, heater, 240);
		float later = air(helper, far);
		check(helper, soon > before && soon < before + 4, "not at once: " + before + ", then " + soon);
		check(helper, Math.abs(later - 23) < 0.5f, "and then as it should be: " + later);
		check(helper, heater.wanted() < ClimateDevice.RATE / 2, "holding it takes little: " + heater.wanted());
		heater.set("target", "low");
		check(helper, heater.wanted() == 0, "too warm already");
		pass(helper, heater, 5);
		check(helper, air(helper, far) > 21, "and it does not cool down at once either: " + air(helper, far));
		pass(helper, heater, 600);
		check(helper, Math.abs(air(helper, far) - 17) < 0.8f || before > 17, "holds the lower one: " + air(helper, far));
		helper.succeed();
	}

	@GameTest(maxTicks = 140)
	public void anAirConditionerCoolsUntilTheRoomIsOpened(GameTestHelper helper) {
		for (BlockPos pos : BlockPos.betweenClosed(1, 1, 1, 5, 5, 5)) {
			boolean wall = pos.getX() == 1 || pos.getX() == 5 || pos.getZ() == 1 || pos.getZ() == 5 || pos.getY() == 1 || pos.getY() == 5;
			helper.setBlock(pos, wall ? Blocks.STONE : Blocks.AIR);
		}
		helper.setBlock(new BlockPos(2, 2, 2), Blocks.CAMPFIRE); // a hot little room
		BlockPos at = new BlockPos(3, 4, 2);
		helper.setBlock(at, Devices.AIR_CONDITIONER.defaultBlockState().setValue(DeviceBlock.FACING, Direction.SOUTH));
		ClimateDevice cooler = helper.getBlockEntity(at, ClimateDevice.class);
		float before = air(helper, at);
		cooler.set("target", "low");
		pass(helper, cooler, 300);
		check(helper, air(helper, at) == before && cooler.wanted() == 0 && cooler.state("supply").equals("none"), "nothing by itself: " + cooler.status());
		BlockPos wall = new BlockPos(3, 4, 1);
		helper.setBlock(new BlockPos(3, 4, 0), Devices.CENTRAL_AIR.defaultBlockState().setValue(DeviceBlock.FACING, Direction.NORTH));
		CentralAir unit = helper.getBlockEntity(new BlockPos(3, 4, 0), CentralAir.class);
		check(helper, unit.network().coolers().isEmpty(), "no duct yet");
		check(helper, HiddenDucts.put(helper.getLevel(), helper.absolutePos(wall)) && unit.network().coolers().equals(List.of(cooler)), "through a duct inside of the wall");
		unit.set("mode", "heat");
		blow(helper, unit, 5);
		check(helper, cooler.supply() == ClimateDevice.Supply.HEATS && cooler.wanted() == 0, "no cold from a unit that heats: " + cooler.status());
		unit.set("mode", "auto");
		blow(helper, unit, 400);
		check(helper, cooler.state("supply").equals("on") && cooler.wanted() == ClimateDevice.FAN_RATE && unit.working() == -1 && unit.vents() == 1, "the unit does the work: " + unit.status());
		check(helper, before > 25 && Math.abs(air(helper, at) - 18) < 0.6f, "cooled from " + before + " to " + air(helper, at));
		check(helper, cooler.heat() < 0 && cooler.closed(), "takes heat out");
		float cold = cooler.heat();
		for (BlockPos pos : BlockPos.betweenClosed(1, 5, 1, 5, 20, 5)) {
			helper.setBlock(pos, Blocks.AIR); // no roof, nor the barriers over it
		}
		helper.runAfterDelay(25, () -> { // rooms are looked up again after a second
			blow(helper, unit, 40);
			check(helper, !cooler.closed() && cooler.heat() > 0.1f * cold && cooler.wanted() == 0, "all gone, and it rests: " + cooler.heat());
			unit.setEnabled(false);
		});
		helper.runAfterDelay(100, () -> {
			check(helper, cooler.state("supply").equals("off"), "the unit is off: " + cooler.status());
			helper.succeed();
		});
	}

	/** Lets seconds pass for a central unit with full energy and its vents. */
	private static void blow(GameTestHelper helper, CentralAir unit, int seconds) {
		for (int i = 0; i < seconds; i++) {
			for (int tick = 0; tick < 20 && unit.wanted() > 0; tick++) {
				unit.work(helper.getLevel(), 1);
			}
			unit.second(helper.getLevel());
			unit.network().vents().forEach(vent -> vent.second(helper.getLevel()));
			unit.network().coolers().forEach(cooler -> pass(helper, cooler, 1));
		}
	}

	/** Into a wall by sneaking, out when the block is broken, and in again with a block placed over it. */
	@GameTest(maxTicks = 60)
	public void ductsHideInBlocks(GameTestHelper helper) {
		var level = helper.getLevel();
		BlockPos wall = new BlockPos(3, 2, 3);
		BlockPos beside = new BlockPos(4, 2, 3);
		BlockPos glass = new BlockPos(3, 2, 5);
		helper.setBlock(wall, Blocks.STONE);
		helper.setBlock(glass, Blocks.GLASS);
		helper.setBlock(beside, Devices.AIR_DUCT);
		ServerPlayer player = player(helper, 3.5, 2, 1.5);
		player.setShiftKeyDown(true);
		ItemStack ducts = new ItemStack(Devices.AIR_DUCT, 5);
		click(helper, player, ducts, wall);
		check(helper, HiddenDucts.at(level, helper.absolutePos(wall)) && ducts.getCount() == 4 && helper.getBlockState(wall).is(Blocks.STONE), "in the stone");
		check(helper, helper.getBlockState(beside).getValue(AirDuct.WEST), "the one beside it joins");
		click(helper, player, ducts, wall);
		check(helper, ducts.getCount() == 4, "only one fits");
		check(helper, !HiddenDucts.put(level, helper.absolutePos(glass)), "not in glass");
		helper.setBlock(new BlockPos(2, 2, 3), Devices.AIR_VENT.defaultBlockState().setValue(AirVent.FACING, Direction.WEST));
		check(helper, DuctNetwork.around(level, helper.absolutePos(beside)).vents().size() == 1, "air goes through it to a vent on the wall");
		helper.setBlock(wall, Blocks.BRICKS);
		helper.runAfterDelay(2, () -> {
			check(helper, HiddenDucts.at(level, helper.absolutePos(wall)), "another wall around it");
			level.destroyBlock(helper.absolutePos(wall), false);
		});
		helper.runAfterDelay(5, () -> {
			check(helper, helper.getBlockState(wall).is(Devices.AIR_DUCT) && !HiddenDucts.at(level, helper.absolutePos(wall)), "comes to light: " + helper.getBlockState(wall));
			check(helper, helper.getBlockState(wall).getValue(AirDuct.EAST) && helper.getBlockState(wall).getValue(AirDuct.WEST), "and is still joined");
			ItemStack planks = new ItemStack(Items.OAK_PLANKS, 3);
			player.setShiftKeyDown(false);
			click(helper, player, planks, wall);
			check(helper, helper.getBlockState(wall).is(Devices.AIR_DUCT) && helper.getBlockState(wall.north()).is(Blocks.OAK_PLANKS), "without sneaking a block goes beside it");
			helper.setBlock(wall.north(), Blocks.AIR);
			player.setShiftKeyDown(true);
			click(helper, player, new ItemStack(Items.GLASS), wall);
			check(helper, helper.getBlockState(wall).is(Devices.AIR_DUCT), "glass does not cover it");
			helper.setBlock(wall.north(), Blocks.AIR);
			click(helper, player, planks, wall);
			check(helper, helper.getBlockState(wall).is(Blocks.OAK_PLANKS) && HiddenDucts.at(level, helper.absolutePos(wall)) && planks.getCount() == 1, "covered");
			helper.setBlock(wall, Blocks.OAK_SLAB); // neither hides it nor leaves room
		});
		helper.runAfterDelay(8, () -> {
			check(helper, !HiddenDucts.at(level, helper.absolutePos(wall)), "gone");
			helper.assertItemEntityCountIs(Devices.AIR_DUCT.asItem(), wall, 3, 1);
			remove(player);
			helper.succeed();
		});
	}

	private static void click(GameTestHelper helper, ServerPlayer player, ItemStack stack, BlockPos on) {
		player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, stack);
		BlockPos pos = helper.absolutePos(on);
		player.gameMode.useItemOn(player, helper.getLevel(), stack, net.minecraft.world.InteractionHand.MAIN_HAND,
				new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos).relative(Direction.NORTH, 0.5), Direction.NORTH, pos, false));
	}

	/** Two small rooms side by side, with a unit in the first and a duct through the wall into the second. */
	@GameTest(maxTicks = 120)
	public void oneUnitKeepsTwoRooms(GameTestHelper helper) {
		for (BlockPos pos : BlockPos.betweenClosed(1, 1, 1, 7, 5, 7)) {
			boolean wall = pos.getX() == 1 || pos.getX() == 4 || pos.getX() == 7 || pos.getZ() == 1 || pos.getZ() == 7 || pos.getY() == 1 || pos.getY() == 5;
			helper.setBlock(pos, wall ? Blocks.STONE : Blocks.AIR);
		}
		BlockPos through = new BlockPos(4, 4, 3);
		BlockPos first = new BlockPos(3, 3, 3);
		BlockPos second = new BlockPos(5, 4, 3);
		helper.setBlock(new BlockPos(3, 4, 3), Devices.AIR_DUCT);
		helper.setBlock(through, Devices.AIR_DUCT);
		helper.setBlock(first, Devices.AIR_VENT.defaultBlockState().setValue(AirVent.FACING, Direction.DOWN));
		helper.setBlock(second, Devices.AIR_VENT.defaultBlockState().setValue(AirVent.FACING, Direction.EAST));
		helper.setBlock(new BlockPos(2, 4, 3), Devices.CENTRAL_AIR);
		CentralAir unit = helper.getBlockEntity(new BlockPos(2, 4, 3), CentralAir.class);
		check(helper, helper.getBlockState(through).getValue(AirDuct.THROUGH) == AirDuct.Through.X, "fills the hole in the wall: " + helper.getBlockState(through));
		check(helper, unit.network().vents().size() == 2 && unit.network().units().equals(List.of(unit)), "reaches two vents: " + unit.network());
		Room room = Room.at(helper.getLevel(), helper.absolutePos(second));
		check(helper, room != null && room.volume() == 30 && !room.contains(helper.absolutePos(first)), "the rooms are apart");
		unit.set("target", "high");
		blow(helper, unit, 5);
		check(helper, air(helper, second) < 22, "not at once");
		blow(helper, unit, 300);
		check(helper, Math.abs(air(helper, first) - 24) < 0.6f && Math.abs(air(helper, second) - 24) < 0.6f, "both warm: " + air(helper, first) + ", " + air(helper, second));
		check(helper, unit.working() == 1 && unit.vents() == 2 && unit.state("work").equals("heating"), "says so");
		check(helper, helper.getBlockState(second).getValue(AirVent.FLOW) == AirVent.Flow.WARM, "warm air comes out");

		helper.setBlock(new BlockPos(6, 2, 6), Blocks.CAMPFIRE); // and now one too hot, one too cold
		helper.runAfterDelay(25, () -> {
			unit.set("target", "low");
			unit.set("target", "medium");
			check(helper, air(helper, second) > 28, "hot: " + air(helper, second));
			blow(helper, unit, 500);
			check(helper, Math.abs(air(helper, first) - 21) < 0.7f && Math.abs(air(helper, second) - 23) < 0.7f, "each room as it needs: " + air(helper, first) + ", " + air(helper, second));
			unit.set("mode", "heat");
			blow(helper, unit, 500);
			check(helper, air(helper, second) > 26, "it may only heat now: " + air(helper, second));
			unit.set("mode", "auto");
			blow(helper, unit, 500);
			DeviceId id = unit.deviceId().orElseThrow();
			Laptop laptop = new Laptop(UUID.randomUUID(), NexTechApi.get().devices().orElseThrow().find(id).stream().toList(), new StringBuilder("Rooms"));
			AppPage page = new HealthApp().page(laptop);
			check(helper, text(page).contains("Central air") && text(page).split("Vent at").length == 3 && page.offers("mode:" + id), "on the laptop: " + text(page));
			new HealthApp().press(laptop, "mode:" + id, Map.of());
			check(helper, unit.mode().equals("heat"), "mode " + unit.mode());
			unit.set("mode", "auto");
			helper.setBlock(through, Blocks.STONE); // cut off
			check(helper, unit.network().vents().size() == 1, "one is left");
		});
		helper.runAfterDelay(80, () -> {
			var vent = helper.getBlockEntity(second, AirVentEntity.class);
			for (int i = 0; i < 600; i++) {
				vent.second(helper.getLevel());
			}
			check(helper, vent.heat() > -30 && helper.getBlockState(second).getValue(AirVent.FLOW) == AirVent.Flow.NONE, "nothing comes any more: " + vent.heat());
			helper.succeed();
		});
	}

	/** What one unit cannot do is shared out, and a second one helps. */
	@GameTest
	public void unitsAddUp(GameTestHelper helper) {
		for (BlockPos pos : BlockPos.betweenClosed(1, 1, 1, 7, 5, 7)) {
			boolean wall = pos.getX() == 1 || pos.getX() == 7 || pos.getZ() == 1 || pos.getZ() == 7 || pos.getY() == 1 || pos.getY() == 5;
			helper.setBlock(pos, wall ? Blocks.STONE : Blocks.AIR);
		}
		for (int x = 2; x <= 6; x++) {
			helper.setBlock(new BlockPos(x, 4, 4), Devices.AIR_DUCT);
			helper.setBlock(new BlockPos(x, 3, 4), Devices.AIR_VENT.defaultBlockState().setValue(AirVent.FACING, Direction.DOWN));
		}
		helper.setBlock(new BlockPos(2, 4, 3), Devices.CENTRAL_AIR.defaultBlockState().setValue(DeviceBlock.FACING, Direction.NORTH));
		helper.setBlock(new BlockPos(6, 4, 3), Devices.CENTRAL_AIR.defaultBlockState().setValue(DeviceBlock.FACING, Direction.NORTH));
		CentralAir one = helper.getBlockEntity(new BlockPos(2, 4, 3), CentralAir.class);
		CentralAir two = helper.getBlockEntity(new BlockPos(6, 4, 3), CentralAir.class);
		check(helper, one.network().units().size() == 2 && one.network().equals(two.network()) && one.network().vents().size() == 5, "one system");
		one.set("target", "high");
		two.set("target", "high");
		for (int i = 0; i < 4; i++) {
			for (CentralAir unit : List.of(one, two)) {
				for (int tick = 0; tick < 20; tick++) {
					unit.work(helper.getLevel(), 1);
				}
				unit.second(helper.getLevel());
			}
		}
		check(helper, one.wanted() > 0 && one.wanted() == two.wanted(), "they share the work: " + one.wanted() + ", " + two.wanted());
		long before = two.wanted();
		one.setEnabled(false);
		one.second(helper.getLevel());
		two.second(helper.getLevel());
		check(helper, one.wanted() == 0 && two.wanted() > before, "one has to do it alone: " + two.wanted() + " after " + before);
		helper.succeed();
	}

	@GameTest(maxTicks = 100)
	public void switchAndRedstone(GameTestHelper helper) {
		MedicalFridge fridge = device(helper, Devices.MEDICAL_FRIDGE, MedicalFridge.class);
		helper.startSequence().thenIdle(3).thenExecute(() -> fuel(helper)).thenIdle(8).thenExecute(() -> {
			check(helper, fridge.getBlockState().getValue(DeviceBlock.LIT), "runs");
			fridge.setRedstone(RedstoneMode.OFF_WHEN_POWERED);
			helper.setBlock(DEVICE.above(), Blocks.REDSTONE_BLOCK);
		}).thenIdle(6).thenExecute(() -> {
			check(helper, !fridge.getBlockState().getValue(DeviceBlock.LIT) && fridge.request() == 0 && fridge.status().equals("off by redstone"), "off: " + fridge.status());
			helper.setBlock(DEVICE.above(), Blocks.AIR);
		}).thenIdle(8).thenExecute(() -> {
			check(helper, fridge.getBlockState().getValue(DeviceBlock.LIT), "on again");
			DeviceId id = fridge.deviceId().orElseThrow();
			var machine = NexTechApi.get().devices().orElseThrow().capability(id, NexTechCapabilities.MACHINE).orElseThrow();
			check(helper, machine.setEnabled(false) && fridge.request() == 0, "switched off from a laptop");
		}).thenSucceed();
	}

	@GameTest
	public void devicesAreSaved(GameTestHelper helper) {
		var registries = helper.getLevel().registryAccess();
		MedicalFridge fridge = device(helper, Devices.MEDICAL_FRIDGE, MedicalFridge.class);
		fridge.setItem(4, new ItemStack(MaladyItems.BLOOD_BAG));
		fridge.setEnabled(false);
		fridge.setRedstone(RedstoneMode.ON_WHEN_POWERED);
		var tag = fridge.saveWithFullMetadata(registries);
		check(helper, BlockEntity.loadStatic(fridge.getBlockPos(), fridge.getBlockState(), tag, registries) instanceof MedicalFridge again && again.getItem(4).is(MaladyItems.BLOOD_BAG)
				&& !again.isEnabled() && again.redstone() == RedstoneMode.ON_WHEN_POWERED, "the fridge");
		check(helper, !fridge.getUpdateTag(registries).contains("nextech:placement_claim"), "clients are not told who placed it");
		helper.setBlock(DEVICE, Devices.ROOM_HEATER);
		ClimateDevice heater = helper.getBlockEntity(DEVICE, ClimateDevice.class);
		heater.set("target", "high");
		tag = heater.saveWithFullMetadata(registries);
		check(helper, BlockEntity.loadStatic(heater.getBlockPos(), heater.getBlockState(), tag, registries) instanceof ClimateDevice again && again.target() == 23, "the heater");
		helper.setBlock(DEVICE, Devices.CENTRAL_AIR);
		CentralAir unit = helper.getBlockEntity(DEVICE, CentralAir.class);
		unit.set("target", "low");
		unit.set("mode", "cool");
		tag = unit.saveWithFullMetadata(registries);
		check(helper, BlockEntity.loadStatic(unit.getBlockPos(), unit.getBlockState(), tag, registries) instanceof CentralAir again && again.target() == 18 && again.mode().equals("cool"), "the central unit");
		helper.succeed();
	}

	@GameTest
	public void everyDeviceCanBeMadeMinedAndPickedUp(GameTestHelper helper) {
		var level = helper.getLevel();
		check(helper, Devices.items().size() == 9, "nine blocks");
		for (var item : Devices.items()) {
			ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
			check(helper, level.getServer().getRecipeManager().getRecipes().stream().anyMatch(recipe -> recipe.id().location().equals(id)), "no recipe: " + id);
			Block block = Block.byItem(item);
			var state = block.defaultBlockState();
			check(helper, new ItemStack(Items.IRON_PICKAXE).isCorrectToolForDrops(state), "no pickaxe works: " + id);
			helper.setBlock(DEVICE, block);
			var drops = Block.getDrops(state, level, helper.absolutePos(DEVICE), level.getBlockEntity(helper.absolutePos(DEVICE)), null, new ItemStack(Items.IRON_PICKAXE));
			check(helper, drops.size() == 1 && drops.getFirst().is(item), "drops " + drops);
		}
		helper.succeed();
	}

	/** A laptop beside the devices, as NexTech would ask for the page. */
	private record Laptop(UUID player, List<DeviceInfo> devices, StringBuilder memory) implements AppContext {
		@Override
		public String playerName() {
			return "tester";
		}

		@Override
		public DeviceId laptop() {
			return new DeviceId(player);
		}

		@Override
		public boolean mayChange(DeviceId device) {
			return true;
		}

		@Override
		public String state() {
			return memory.toString();
		}

		@Override
		public void state(String state) {
			memory.replace(0, memory.length(), state);
		}

		@Override
		public void message(String text, boolean good) {
		}
	}

	private static String text(AppPage page) {
		StringBuilder all = new StringBuilder();
		page.lines().forEach(line -> line.texts().forEach(text -> all.append(text.text())));
		return all.toString();
	}

	@GameTest(maxTicks = 100)
	public void theHealthAppShowsBodyAndRooms(GameTestHelper helper) {
		ClimateDevice heater = device(helper, Devices.ROOM_HEATER, ClimateDevice.class);
		ServerPlayer player = player(helper, 3.5, 2, 3.5);
		Trauma.injure(player, Injury.fresh(InjuryType.BROKEN_BONE, BodyPart.LEFT_LEG, 60));
		helper.runAfterDelay(5, () -> {
			DeviceId id = heater.deviceId().orElseThrow();
			Laptop laptop = new Laptop(player.getUUID(), NexTechApi.get().devices().orElseThrow().find(id).stream().toList(), new StringBuilder());
			HealthApp app = new HealthApp();
			String me = text(app.page(laptop));
			check(helper, me.contains("Broken Bone") && me.contains("Splint") && me.contains("Water") && !me.contains("Pulse") && me.contains("smart watch"), "my body: " + me);
			Wearing.set(player, WearSlots.RIGHT_WRIST, new ItemStack(MaladyItems.SMART_WATCH));
			check(helper, text(app.page(laptop)).contains("Pulse"), "with a watch: " + text(app.page(laptop)));
			app.press(laptop, "tab:Rooms", Map.of());
			AppPage rooms = app.page(laptop);
			check(helper, text(rooms).contains("Heater") && rooms.offers("up:" + id), "the heater: " + text(rooms));
			app.press(laptop, "up:" + id, Map.of());
			check(helper, heater.target() == 23, "warmer: " + heater.target());
			app.press(laptop, "power:" + id, Map.of());
			check(helper, !heater.isEnabled(), "off");
			for (String tab : List.of("Patients", "Supplies")) {
				app.press(laptop, "tab:" + tab, Map.of());
				check(helper, text(app.page(laptop)).contains("No "), tab);
			}
			remove(player);
			helper.succeed();
		});
	}
}
