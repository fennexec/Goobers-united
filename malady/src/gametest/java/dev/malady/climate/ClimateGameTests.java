package dev.malady.climate;

import dev.malady.body.Bodies;
import dev.malady.body.Body;
import dev.malady.body.BodyStat;
import dev.malady.food.MaladyItems;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Trauma;
import dev.malady.needs.Condition;
import dev.malady.needs.Needs;
import dev.malady.treatment.Treatment;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

/** Weather and body temperature. In this package to reach the calculations: time and weather are the same for all tests that run at once. */
public final class ClimateGameTests {
	private static final long NOON = 8500;
	private static final long NIGHT = 20500;

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	@SuppressWarnings("removal")
	private static ServerPlayer player(GameTestHelper helper, double x, double y, double z) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
		player.setNoGravity(true);
		Vec3 at = helper.absoluteVec(new Vec3(x, y, z));
		player.snapTo(at.x, at.y, at.z);
		return player;
	}

	private static void remove(ServerPlayer player) {
		player.level().getServer().getPlayerList().remove(player);
	}

	private static float stat(ServerPlayer player, BodyStat stat) {
		return Bodies.get(player).get(stat);
	}

	private static void pass(ServerPlayer player, int seconds, Runnable before) {
		int ticks = player.tickCount;
		for (int i = 0; i < seconds && player.isAlive(); i++) {
			player.tickCount = (player.tickCount / 20 + 1) * 20;
			before.run();
			Climate.tick(player);
		}
		player.tickCount = ticks;
	}

	private static float outside(GameTestHelper helper, ResourceKey<Biome> biome, long time, int y, float rain) {
		return Weather.outside(Weather.zone(helper.getLevel().registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(biome)), time, y, rain, 0);
	}

	/** The core temperature after minutes in some weather. */
	private static float after(float minutes, float feels, float warmth, float wetness) {
		float core = 37;
		for (int second = 0; second < minutes * 60; second++) {
			core = Climate.core(core, Climate.strain(feels, warmth, wetness), 0, false, 1);
		}
		return core;
	}

	@GameTest
	public void desertsScorchByDayAndFreezeAtNight(GameTestHelper helper) {
		check(helper, outside(helper, Biomes.DESERT, NOON, 64, 0) > 40, "noon: " + outside(helper, Biomes.DESERT, NOON, 64, 0));
		check(helper, outside(helper, Biomes.DESERT, NIGHT, 64, 0) < 0, "night: " + outside(helper, Biomes.DESERT, NIGHT, 64, 0));
		float day = outside(helper, Biomes.PLAINS, NOON, 64, 0);
		float night = outside(helper, Biomes.PLAINS, NIGHT, 64, 0);
		check(helper, day > 18 && day < 28 && night > 5 && night < 14, "plains are mild: " + day + ", " + night);
		check(helper, outside(helper, Biomes.SNOWY_PLAINS, NOON, 64, 0) < 4, "snow stays");
		check(helper, outside(helper, Biomes.PLAINS, NOON, 200, 0) < day - 8, "mountains are colder");
		check(helper, outside(helper, Biomes.PLAINS, NOON, 64, 1) < day - 5, "rain too");
		for (var biome : helper.getLevel().registryAccess().lookupOrThrow(Registries.BIOME).listElements().toList()) {
			Weather.Zone zone = Weather.zone(biome);
			check(helper, zone.mean() >= -35 && zone.mean() <= 30, biome.key() + ": " + zone);
		}
		helper.succeed();
	}

	@GameTest
	public void windRisesInStormsAndChills(GameTestHelper helper) {
		float calm = 0;
		float storm = 0;
		for (int time = 0; time < 100_000; time += 50) {
			float now = Weather.wind(time, 64, 0, 0);
			check(helper, now >= 0 && now < 12, "wind " + now);
			calm += now;
			storm += Weather.wind(time, 64, 1, 1);
		}
		check(helper, storm > 2.5f * calm, "a storm: " + storm + ", else " + calm);
		check(helper, Climate.chillOfWind(0, 10) > 4 && Climate.chillOfWind(35, 10) == 0, "chills, but not in the heat");
		helper.succeed();
	}

	@GameTest
	public void hatsAndSunglassesKeepTheSunOff(GameTestHelper helper) {
		ServerPlayer player = player(helper, 2.5, 2, 2.5);
		var level = helper.getLevel();
		long before = level.getDayTime();
		level.setDayTime(6000);
		BlockPos eye = BlockPos.containing(player.getEyePosition()).atY(level.getMaxY());
		float bare = Climate.sun(player, level, eye);
		dev.malady.wear.Wearing.set(player, dev.malady.wear.WearSlots.EYES, new ItemStack(MaladyItems.SUNGLASSES));
		float shaded = Climate.sun(player, level, eye);
		dev.malady.wear.Wearing.set(player, dev.malady.wear.WearSlots.HEAD, new ItemStack(MaladyItems.WOOL_CAP));
		float hat = Climate.sun(player, level, eye);
		level.setDayTime(before);
		check(helper, bare > 5.9f && Math.abs(shaded - 0.75f * bare) < 0.01f && Math.abs(hat - 0.5f * shaded) < 0.01f, "sun " + bare + ", " + shaded + ", " + hat);
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void aScarfKeepsFrostOffTheFace(GameTestHelper helper) {
		ServerPlayer player = player(helper, 2.5, 2, 2.5);
		dev.malady.wear.Wearing.set(player, dev.malady.wear.WearSlots.NECK, new ItemStack(MaladyItems.SCARF));
		Clothing.Outfit outfit = Clothing.Outfit.of(player);
		check(helper, outfit.at(EquipmentSlot.HEAD) == 3 && outfit.total() == 3, "warms the head: " + outfit);
		check(helper, Climate.frostRisk(-14, 2 * outfit.at(EquipmentSlot.HEAD), 0) < 0.3f * Climate.frostRisk(-14, 0, 0), "less frostbite");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void clothesAndDrynessDecide(GameTestHelper helper) {
		check(helper, after(20, 24, 0, 0) == 37 && after(20, 15, 0, 0) == 37, "a mild day is fine without anything");
		float bare = after(10, -17, 0, 0);
		float wool = after(10, -17, 21, 0);
		float soaked = after(10, -17, 21, 100);
		check(helper, bare < 32, "a night in the snow: " + bare);
		check(helper, wool > 34.5f, "in wool: " + wool);
		check(helper, soaked < wool - 2, "soaked: " + soaked);
		float hot = after(10, 50, 0, 0);
		check(helper, hot > 39 && hot < 40.7f, "the desert sun: " + hot);
		check(helper, after(10, 50, 21, 0) > hot + 0.5f, "worse in wool");
		check(helper, after(10, 50, 0, 90) < hot - 0.8f, "better when wet");
		float core = 33;
		for (int second = 0; second < 300; second++) {
			core = Climate.core(core, 0, 0, false, 1);
		}
		check(helper, core > 36, "warm again after five minutes: " + core);
		helper.succeed();
	}

	@GameTest
	public void clothingHasData(GameTestHelper helper) {
		var registries = helper.getLevel().registryAccess();
		check(helper, Clothing.of(new ItemStack(MaladyItems.WOOL_COAT), registries).orElseThrow().warmth() == 9, "wool coat");
		check(helper, Clothing.of(new ItemStack(Items.LEATHER_CHESTPLATE), registries).orElseThrow().dryness() > 0.3f, "leather keeps rain off");
		check(helper, Clothing.of(new ItemStack(Items.STICK), registries).isEmpty(), "a stick is no clothing");
		check(helper, Clothing.of(new ItemStack(Items.CARVED_PUMPKIN), registries).orElseThrow().warmth() == 1, "anything else on the head warms a little");
		ServerPlayer player = player(helper, 1.5, 2, 1.5);
		player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(MaladyItems.WOOL_COAT));
		player.setItemSlot(EquipmentSlot.FEET, new ItemStack(MaladyItems.WOOL_BOOTS));
		check(helper, Clothing.Outfit.of(player).total() == 12, "worn together");
		player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(MaladyItems.WOOL_CAP));
		check(helper, Clothing.Outfit.of(player).total() == 12, "not in the hand");
		remove(player);
		helper.succeed();
	}

	/** Light takes a moment to follow the blocks. */
	@GameTest(maxTicks = 60)
	public void wallsAndFiresHelp(GameTestHelper helper) {
		for (int x = 0; x < 5; x++) {
			for (int y = 1; y < 6; y++) {
				for (int z = 0; z < 5; z++) {
					boolean wall = x == 0 || x == 4 || y == 1 || y == 5 || z == 0 || z == 4;
					helper.setBlock(new BlockPos(x, y, z), wall ? Blocks.STONE : Blocks.AIR);
				}
			}
		}
		Vec3 eye = helper.absoluteVec(new Vec3(2.5, 3.6, 2.5));
		Vec3 above = helper.absoluteVec(new Vec3(2.5, 14, 2.5));
		helper.runAfterDelay(20, () -> {
			var level = helper.getLevel();
			check(helper, Weather.open(level, eye) == 0, "no wind in a room: " + Weather.open(level, eye));
			check(helper, Weather.open(level, above) > 0.6f, "but above it: " + Weather.open(level, above));
			check(helper, Weather.heat(level, eye, false) == 0, "no fire");
			helper.setBlock(new BlockPos(3, 2, 3), Blocks.CAMPFIRE.defaultBlockState().setValue(BlockStateProperties.LIT, false));
			check(helper, Weather.heat(level, eye, false) == 0, "a fire that is out");
			helper.setBlock(new BlockPos(3, 2, 3), Blocks.CAMPFIRE);
			float warm = Weather.heat(level, eye, false);
			check(helper, warm > 12, "a campfire: " + warm);
			helper.setBlock(new BlockPos(3, 2, 3), Blocks.AIR);
			helper.setBlock(new BlockPos(5, 3, 2), Blocks.LAVA);
			check(helper, Weather.heat(level, eye, false) == 0, "not through a wall");
			helper.setBlock(new BlockPos(4, 3, 2), Blocks.AIR);
			check(helper, Weather.heat(level, eye, false) > 15, "but through a hole in it");
			helper.setBlock(new BlockPos(5, 3, 2), Blocks.AIR);
			helper.setBlock(new BlockPos(3, 2, 3), Blocks.PACKED_ICE);
			check(helper, Weather.heat(level, eye, false) < 0, "ice cools");
			helper.succeed();
		});
	}

	/** Whether the air stays in. A test stands in a box of barriers, so what gets out finds a larger room. */
	private static boolean closed(net.minecraft.world.level.Level level, BlockPos inside) {
		Room room = Room.find(level, inside);
		return room != null && room.volume() <= 48 + 16;
	}

	/** A cave is remembered as no room for a second, wherever one stands in it, and a small room beside it still is one. */
	@GameTest(maxTicks = 100)
	public void cavesAreNoRooms(GameTestHelper helper) {
		var level = helper.getLevel();
		BlockPos low = helper.absolutePos(new BlockPos(0, 40, 0));
		for (BlockPos pos : BlockPos.betweenClosed(low, low.offset(25, 9, 17))) {
			int x = pos.getX() - low.getX();
			int y = pos.getY() - low.getY();
			int z = pos.getZ() - low.getZ();
			boolean wall = x == 0 || x == 21 || x == 25 || y == 0 || y == 9 || z == 0 || z == 17;
			level.setBlock(pos, (wall ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 2);
		}
		check(helper, Room.around(level, low.offset(2, 2, 2)) == null && Room.around(level, low.offset(19, 7, 15)) == null && Room.around(level, low.offset(3, 2, 2)) == null, "too large");
		Room room = Room.around(level, low.offset(23, 3, 3));
		check(helper, room != null && room.volume() == 3 * 8 * 16, "the one beside it: " + (room == null ? null : room.volume()));
		for (BlockPos pos : BlockPos.betweenClosed(low.offset(5, 1, 1), low.offset(5, 8, 16))) { // a wall makes a room of its end
			level.setBlock(pos, Blocks.STONE.defaultBlockState(), 2);
		}
		check(helper, Room.at(level, low.offset(2, 2, 2)) != null, "a device knows at once");
		helper.runAfterDelay(25, () -> {
			Room end = Room.around(level, low.offset(2, 2, 2));
			check(helper, end != null && end.volume() == 4 * 8 * 16, "a second later it is known: " + (end == null ? null : end.volume()));
			for (BlockPos pos : BlockPos.betweenClosed(low, low.offset(25, 9, 17))) {
				level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
			}
			helper.succeed();
		});
	}

	/** Closed, and what opens it: doors, holes, leaves, bars. */
	@GameTest
	public void closedRoomsAreFound(GameTestHelper helper) {
		var level = helper.getLevel();
		for (int x = 0; x < 6; x++) {
			for (int y = 1; y < 6; y++) {
				for (int z = 0; z < 6; z++) {
					boolean wall = x == 0 || x == 5 || y == 1 || y == 5 || z == 0 || z == 5;
					helper.setBlock(new BlockPos(x, y, z), wall ? Blocks.STONE : Blocks.AIR);
				}
			}
		}
		BlockPos inside = helper.absolutePos(new BlockPos(2, 3, 2));
		Room room = Room.find(level, inside);
		check(helper, room != null && room.volume() == 48, "4 x 4 x 3: " + (room == null ? "none" : room.volume()));
		check(helper, room.contains(helper.absolutePos(new BlockPos(4, 2, 4))) && !room.contains(helper.absolutePos(new BlockPos(5, 2, 4))), "up to its walls");
		check(helper, Room.at(level, inside) == Room.at(level, inside.above()), "the same for everyone in it");
		check(helper, Room.find(level, helper.absolutePos(new BlockPos(2, 20, 2))) == null, "not under the sky");
		check(helper, Room.find(level, helper.absolutePos(new BlockPos(0, 3, 2))) == null, "not in the wall");

		BlockPos hole = new BlockPos(5, 3, 2);
		Object[][] fillings = {{Blocks.AIR, false}, {Blocks.GLASS, true}, {Blocks.GLASS_PANE, true}, {Blocks.IRON_BARS, false}, {Blocks.OAK_FENCE, false},
				{Blocks.OAK_LEAVES, false}, {Blocks.COPPER_GRATE, false}};
		for (Object[] filling : fillings) {
			var block = (net.minecraft.world.level.block.Block) filling[0];
			helper.setBlock(hole, block);
			check(helper, closed(level, inside) == (boolean) filling[1], block + " closes: " + filling[1]);
		}
		helper.setBlock(hole, Blocks.STONE);

		BlockPos foot = new BlockPos(5, 2, 2);
		for (var facing : net.minecraft.core.Direction.Plane.HORIZONTAL) {
			for (boolean open : new boolean[] {false, true}) {
				var door = Blocks.OAK_DOOR.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing).setValue(BlockStateProperties.OPEN, open);
				level.setBlock(helper.absolutePos(foot), door, 2 | 16);
				level.setBlock(helper.absolutePos(hole), door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER), 2 | 16);
				boolean across = facing.getAxis() == net.minecraft.core.Direction.Axis.X; // as one is placed in this wall
				if (across) {
					check(helper, closed(level, inside) == !open, "a door to the " + facing + ", open " + open);
				}
			}
		}
		helper.setBlock(hole, Blocks.STONE);
		helper.setBlock(foot, Blocks.STONE);

		for (int x = 1; x < 5; x++) {
			for (int z = 1; z < 5; z++) {
				helper.setBlock(new BlockPos(x, 5, z), z < 3 ? Blocks.OAK_SLAB : Blocks.OAK_STAIRS);
			}
		}
		check(helper, closed(level, inside), "a roof of slabs and stairs");
		helper.setBlock(new BlockPos(3, 5, 3), Blocks.AIR);
		check(helper, !closed(level, inside), "a hole in the roof");
		helper.succeed();
	}

	@GameTest
	public void roomsKeepWarmthAndCold(GameTestHelper helper) {
		var level = helper.getLevel();
		for (int x = 0; x < 7; x++) {
			for (int y = 1; y < 6; y++) {
				for (int z = 0; z < 7; z++) {
					boolean wall = x == 0 || x == 6 || y == 1 || y == 5 || z == 0 || z == 6;
					helper.setBlock(new BlockPos(x, y, z), wall ? Blocks.STONE : Blocks.AIR);
				}
			}
		}
		BlockPos inside = helper.absolutePos(new BlockPos(3, 3, 3));
		check(helper, Room.find(level, inside).warming() == 0, "nothing in it");
		helper.setBlock(new BlockPos(0, 3, 3), Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.LIT, true));
		float furnace = Room.find(level, inside).warming();
		check(helper, furnace > 3 && furnace < 9, "a furnace in the wall: " + furnace);
		helper.setBlock(new BlockPos(1, 2, 1), Blocks.CAMPFIRE);
		float both = Room.find(level, inside).warming();
		check(helper, both > furnace + 6, "and a campfire in the corner: " + both);
		helper.setBlock(new BlockPos(0, 3, 3), Blocks.STONE);
		helper.setBlock(new BlockPos(1, 2, 1), Blocks.PACKED_ICE);
		float ice = Room.find(level, inside).warming();
		check(helper, ice < 0, "ice: " + ice);
		check(helper, Climate.inRoom(3, 0, ice) == 0 && Climate.inRoom(30, 0, ice) == ice, "which cools only what is warm");
		check(helper, Climate.inRoom(0, 18, 10) == 21 && Climate.inRoom(0, 2, 10) == 10, "by the fire it is warmest");
		var biome = level.getBiome(inside);
		float outside = Weather.outside(Weather.zone(biome), level.getDayTime(), inside.getY(), 0, 0);
		float mean = Weather.zone(biome).mean();
		float room = Weather.air(level, inside, 0, true);
		check(helper, Math.abs(room - 3 - mean) <= Math.abs(outside - mean) + 0.01f, "a room swings less than the day: " + room + ", outside " + outside);
		ServerPlayer player = player(helper, 3.5, 2, 3.5);
		Surroundings around = Climate.measure(player);
		check(helper, around.room() > 70 && around.shelter().equals("room") && around.wind() == 0, "a player knows it: " + around);
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void waterSoaksAndClothesDry(GameTestHelper helper) {
		for (int x = 0; x < 3; x++) {
			for (int z = 0; z < 3; z++) {
				for (int y = 1; y < 5; y++) {
					helper.setBlock(new BlockPos(x, y, z), x == 1 && z == 1 && y > 1 ? Blocks.WATER : Blocks.STONE);
				}
			}
		}
		ServerPlayer player = player(helper, 1.5, 2.1, 1.5);
		player.baseTick();
		pass(player, 4, () -> { });
		check(helper, stat(player, BodyStat.WETNESS) == 100, "soaked in seconds: " + stat(player, BodyStat.WETNESS));
		check(helper, Condition.WET.severity(Bodies.get(player)) == 3, "and an icon");
		Vec3 out = helper.absoluteVec(new Vec3(1.5, 7, 1.5));
		player.snapTo(out.x, out.y, out.z);
		player.baseTick();
		pass(player, 60, () -> { });
		float later = stat(player, BodyStat.WETNESS);
		check(helper, later < 92 && later > 40, "a minute later it dries: " + later);
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void coldAndHeatWeakenHarmButSpareTheCollapsed(GameTestHelper helper) {
		ServerPlayer player = player(helper, 1.5, 3, 1.5);
		double speed = player.getAttributeValue(Attributes.MOVEMENT_SPEED);
		pass(player, 30, () -> {
			player.invulnerableTime = 0;
			Bodies.update(player, body -> body.with(BodyStat.TEMPERATURE, 31));
		});
		check(helper, player.getAttributeValue(Attributes.MOVEMENT_SPEED) < 0.8 * speed, "slow");
		check(helper, stat(player, BodyStat.VITALITY) < 85, "it hurts: " + stat(player, BodyStat.VITALITY));
		check(helper, Condition.COLD.severity(Bodies.get(player)) == 3, "and an icon");
		Bodies.update(player, body -> Body.HEALTHY.with(BodyStat.VITALITY, 4));
		pass(player, 60, () -> {
			player.invulnerableTime = 0;
			Bodies.update(player, body -> body.with(BodyStat.TEMPERATURE, 42));
		});
		check(helper, player.isAlive() && Trauma.collapsed(player), "collapses, and heat alone does not kill who lies there");
		Trauma.healFully(player);
		pass(player, 1, () -> { });
		check(helper, player.getAttributeValue(Attributes.MOVEMENT_SPEED) == speed, "all well again");
		check(helper, Climate.staminaFactor(Body.HEALTHY) == 1 && Climate.staminaFactor(Body.HEALTHY.with(BodyStat.TEMPERATURE, 33)) < 0.7f, "less breath in the cold");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void infectionsBringFever(GameTestHelper helper) {
		ServerPlayer player = player(helper, 1.5, 3, 1.5);
		Injury bite = Injury.fresh(InjuryType.BITE, BodyPart.LEFT_ARM, 40);
		Trauma.injure(player, bite.withCare(bite.care().withInfection(80)));
		pass(player, 600, () -> { });
		float core = stat(player, BodyStat.TEMPERATURE);
		check(helper, core > 38.8f && core < 41, "fever: " + core);
		check(helper, Condition.HOT.severity(Bodies.get(player), Trauma.injuries(player)) == 0, "which has its own icon");
		check(helper, Climate.thirstFactor(player, Bodies.get(player)) > 1.2f, "and makes thirsty");
		Trauma.change(player, injuries -> dev.malady.injury.Injuries.NONE);
		pass(player, 600, () -> { });
		check(helper, stat(player, BodyStat.TEMPERATURE) < 37.6f, "gone with the infection: " + stat(player, BodyStat.TEMPERATURE));
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void frostbiteComesFromColdAndHealsWarm(GameTestHelper helper) {
		check(helper, Climate.frostRisk(0, 0, 0) == 0, "not at 0 °C");
		check(helper, Climate.frostRisk(-20, 0, 0) > 0.02f, "but at -20");
		check(helper, Climate.frostRisk(-20, 14, 0) == 0, "not in a warm coat");
		check(helper, Climate.frostRisk(-20, 14, 100) > 0, "unless it is wet");
		ServerPlayer player = player(helper, 1.5, 3, 1.5);
		player.invulnerableTime = 0;
		player.hurtServer(player.level(), player.damageSources().freeze(), 2);
		Injury frozen = Trauma.injuries(player).list().getFirst();
		check(helper, frozen.type() == InjuryType.FROSTBITE, "powder snow: " + frozen);
		check(helper, Treatment.WARM.applies(frozen) && !Treatment.STITCH.applies(frozen), "to be warmed");
		Injury warmed = Treatment.WARM.apply(frozen, 1);
		check(helper, warmed.care().closed() && !Treatment.WARM.applies(warmed), "once");
		check(helper, !Treatment.WARM.applies(Injury.fresh(InjuryType.BURN, BodyPart.HEAD, 40)), "not burns");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void creativePlayersFeelNothing(GameTestHelper helper) {
		ServerPlayer player = player(helper, 1.5, 3, 1.5);
		player.setGameMode(GameType.CREATIVE);
		Bodies.update(player, body -> body.with(BodyStat.TEMPERATURE, 30).with(BodyStat.WETNESS, 80));
		pass(player, 1, () -> { });
		check(helper, Bodies.get(player).equals(Body.HEALTHY), "warm and dry");
		check(helper, !Needs.active(player), "no needs");
		remove(player);
		helper.succeed();
	}
}
