package dev.bellum.test;

import dev.bellum.bench.Act;
import dev.bellum.bench.Bench;
import dev.bellum.bench.BenchEntity;
import dev.bellum.bench.Benches;
import dev.bellum.gun.BellumItems;
import dev.bellum.gun.Cartridge;
import dev.bellum.gun.Grip;
import dev.bellum.gun.GunItem;
import dev.bellum.gun.GunState;
import dev.bellum.gun.Guns;
import dev.bellum.gun.Handling;
import dev.bellum.gun.Made;
import dev.bellum.gun.Magazine;
import dev.bellum.net.BenchC2S;
import dev.bellum.wound.BulletWounds;
import dev.malady.api.Health;
import dev.malady.body.BodyStat;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Optional;

public final class BellumGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static ServerPlayer player(GameTestHelper helper, double x, double z, ItemStack held) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
		player.setNoGravity(true);
		Vec3 at = helper.absoluteVec(new Vec3(x, 2, z));
		player.snapTo(at.x, at.y, at.z);
		player.getInventory().clearContent();
		player.setItemInHand(InteractionHand.MAIN_HAND, held);
		return player;
	}

	private static void remove(ServerPlayer... players) {
		for (ServerPlayer player : players) {
			player.level().getServer().getPlayerList().remove(player);
		}
	}

	private static GunState gun(ServerPlayer player) {
		return GunItem.state(player.getMainHandItem());
	}

	@GameTest
	public void loadsBesideMaladyAndNexTech(GameTestHelper helper) {
		for (String mod : List.of("bellum", "malady", "nextech")) {
			check(helper, FabricLoader.getInstance().isModLoaded(mod), mod + " is not loaded");
		}
		helper.succeed();
	}

	@GameTest
	public void theSlideFeedsAndStaysOpen(GameTestHelper helper) {
		Magazine two = Magazine.empty(12).with(Cartridge.HOLLOW_9MM).with(Cartridge.FMJ_9MM);
		GunState state = GunState.EMPTY.withMagazine(Optional.of(two));
		check(helper, !state.canFire(), "nothing in the chamber yet");
		state = state.slideBack().slideForward();
		check(helper, state.chamber().equals(Optional.of(Cartridge.FMJ_9MM)) && state.canFire(), "the last one in is the first one out: " + state);
		state = state.fired();
		check(helper, state.chamber().equals(Optional.of(Cartridge.HOLLOW_9MM)) && !state.open(), "the next: " + state);
		check(helper, !state.withSafe(true).canFire(), "the safety");
		GunState loose = state.withMagazine(Optional.empty()).fired();
		check(helper, !loose.open() && !loose.canFire(), "without a magazine the slide closes: " + loose);
		state = state.fired();
		check(helper, state.open() && !state.canFire(), "stays open on the last: " + state);
		ItemStack stack = new ItemStack(BellumItems.CORVUS);
		GunItem.state(stack, GunState.EMPTY.withMagazine(Optional.of(two)).withSafe(true));
		var ops = helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
		ItemStack again = ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, stack).getOrThrow()).getOrThrow();
		check(helper, ItemStack.isSameItemSameComponents(stack, again), "saved and read: " + again.getComponents().get(BellumItems.GUN));
		helper.succeed();
	}

	@GameTest
	public void aNewOneIsEmptyAndOpen(GameTestHelper helper) {
		ServerPlayer player = player(helper, 1.5, 1.5, new ItemStack(BellumItems.CORVUS));
		GunState state = gun(player);
		check(helper, state.open() && state.chamber().isEmpty() && state.magazine().isEmpty() && !state.canFire(), "new: " + state);
		check(helper, !Guns.fire(player, new Vec3(0, 0, 1), List.of()), "does not fire");
		remove(player);
		GunState loaded = state.withMagazine(Optional.of(Magazine.full(12, Cartridge.FMJ_9MM))).slideForward();
		check(helper, loaded.canFire() && loaded.magazine().orElseThrow().rounds().size() == 11, "a magazine and the slide let go: " + loaded);
		helper.succeed();
	}

	/** Malady decides how an animal dies: a bullet tells it the way. */
	@GameTest
	public void animalsRunAndBleed(GameTestHelper helper) {
		ServerPlayer shooter = player(helper, 1.5, 0.5, BellumItems.loaded(Cartridge.FMJ_9MM));
		Mob cow = helper.spawnWithNoFreeWill(EntityType.COW, new Vec3(1.5, 2, 6.5));
		cow.setNoGravity(true);
		cow.setYRot(90);
		cow.yBodyRot = 90;
		check(helper, Guns.fire(shooter, cow.position().add(-0.3, 1.1, 0).subtract(shooter.getEyePosition()), List.of()), "fired");
		var trail = dev.malady.hunting.Hunting.trail(cow);
		check(helper, cow.isAlive() && trail != null && trail.kind() == dev.malady.hunting.Trail.Kind.LUNG, "hit in the lung: " + trail + ", " + cow.getHealth());
		cow.discard();
		remove(shooter);
		helper.succeed();
	}

	/** Shoots along +z at a mob without a mind. Returns the health it has lost. */
	private static float shoot(GameTestHelper helper, double x, Cartridge cartridge, EntityType<? extends Mob> type, double height, BlockState... walls) {
		return shoot(helper, x, cartridge, type, 0, height, walls);
	}

	/** @param beside how far beside its middle, where the spine is */
	private static float shoot(GameTestHelper helper, double x, Cartridge cartridge, EntityType<? extends Mob> type, double beside, double height, BlockState... walls) {
		ServerPlayer shooter = player(helper, x, 0.5, BellumItems.loaded(cartridge));
		Mob mob = helper.spawnWithNoFreeWill(type, new Vec3(x, 2, 6.5));
		mob.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(net.minecraft.world.item.Items.CARVED_PUMPKIN));
		mob.setNoGravity(true);
		for (int i = 0; i < walls.length; i++) {
			for (int y = 2; y < 5; y++) {
				helper.setBlock(BlockPos.containing(x, y, 2 + i), walls[i]);
			}
		}
		float before = mob.getHealth();
		Vec3 aim = mob.position().add(beside, height, 0).subtract(shooter.getEyePosition());
		boolean fired = Guns.fire(shooter, aim, List.of());
		float lost = before - mob.getHealth();
		check(helper, fired && gun(shooter).magazine().orElseThrow().rounds().size() == 11, "fired");
		mob.discard();
		remove(shooter);
		for (int i = 0; i < walls.length; i++) {
			for (int y = 2; y < 5; y++) {
				helper.setBlock(BlockPos.containing(x, y, 2 + i), Blocks.AIR);
			}
		}
		return lost;
	}

	/** A bullet flies farther in a tick than the world is deep here. */
	@GameTest
	public void hitsTheGroundNearTheBottomOfTheWorld(GameTestHelper helper) {
		ServerPlayer shooter = player(helper, 1.5, 1.5, BellumItems.loaded(Cartridge.FMJ_9MM));
		BlockPos glass = new BlockPos(1, 1, 1);
		helper.setBlock(glass, Blocks.GLASS);
		check(helper, shooter.getY() - Cartridge.FMJ_9MM.speed() < helper.getLevel().getMinY(), "is near enough to the bottom");
		check(helper, Guns.fire(shooter, new Vec3(0, -1, 0), List.of()), "fired");
		remove(shooter);
		helper.assertBlockPresent(Blocks.AIR, glass);
		helper.succeed();
	}

	@GameTest
	public void bodiesTakeWhatTheBulletGives(GameTestHelper helper) {
		float chest = shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 0.14, 0.88);
		check(helper, shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 1.1) > 14, "the spine");
		check(helper, shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.SLIME, 0.25) > 0, "a body of which nothing is known");
		float head = shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 1.75);
		check(helper, chest > 6 && chest < 11, "chest: " + chest);
		check(helper, head > 16, "head: " + head);
		float thinFull = shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.CHICKEN, 0.35);
		float thinHollow = shoot(helper, 1.5, Cartridge.HOLLOW_9MM, EntityType.CHICKEN, 0.35);
		check(helper, thinFull > 0 && thinHollow > 0, "a chicken: " + thinFull + ", " + thinHollow);
		helper.succeed();
	}

	@GameTest
	public void wallsStopItOrNot(GameTestHelper helper) {
		BlockState flap = Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.OPEN, true); // upright, three sixteenths
		BlockState iron = Blocks.IRON_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.OPEN, true);
		float free = shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 0.14, 0.88);
		float wood = shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 0.14, 0.88, flap);
		float hollow = shoot(helper, 1.5, Cartridge.HOLLOW_9MM, EntityType.ZOMBIE, 0.14, 0.88, flap);
		check(helper, wood > 1 && wood < 0.8f * free, "through a thin board, but slower: " + wood + " of " + free);
		check(helper, hollow > 0 && hollow < wood, "a hollow point suffers more: " + hollow + " of " + wood);
		check(helper, shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 0.14, 0.88, flap, flap, flap) == 0, "not through three");
		check(helper, shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 0.14, 0.88, iron) == 0, "not through iron");
		check(helper, shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 0.14, 0.88, Blocks.STONE.defaultBlockState()) == 0, "not through stone");
		check(helper, shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 0.14, 0.88, Blocks.OAK_PLANKS.defaultBlockState()) == 0, "not through a block of wood");
		check(helper, shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 0.14, 0.88, Blocks.GLASS.defaultBlockState()) > 5, "through glass");
		check(helper, shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 0.14, 0.88, Blocks.SHORT_GRASS.defaultBlockState()) > 0.9f * free, "grass is nothing");
		helper.succeed();
	}

	@GameTest
	public void aPlayerIsHurtThroughMalady(GameTestHelper helper) {
		ServerPlayer shooter = player(helper, 3.5, 0.5, BellumItems.loaded(Cartridge.FMJ_9MM));
		ServerPlayer hit = player(helper, 3.5, 5.5, ItemStack.EMPTY);
		check(helper, Guns.fire(shooter, new Vec3(0, -0.06, 1), List.of()), "fires");
		check(helper, Health.body(hit).get(BodyStat.VITALITY) < 85 && Health.injuries(hit).list().getFirst().type() == BulletWounds.GUNSHOT && hit.getHealth() == hit.getMaxHealth(), "wounded: " + Health.body(hit) + Health.injuries(hit));
		remove(shooter, hit);
		helper.succeed();
	}

	/** Straight along +z from three blocks before the target, past the spread of a hand. */
	private static void at(ServerPlayer shooter, ServerPlayer target, double left, double height, Cartridge cartridge) {
		dev.bellum.ballistics.Bullets.fire(shooter, cartridge, target.position().add(-left, height, -3), new Vec3(0, 0, cartridge.speed()), List.of());
	}

	private static ServerPlayer target(GameTestHelper helper, double x) {
		ServerPlayer target = player(helper, x, 5.5, ItemStack.EMPTY);
		target.setYRot(180); // looks at the shooter: its left is at -x
		target.yBodyRot = 180;
		target.yHeadRot = 180;
		return target;
	}

	private static List<dev.malady.injury.Injury> shot(ServerPlayer shooter, ServerPlayer target, double left, double height, Cartridge cartridge) {
		Health.healFully(target);
		target.invulnerableTime = 0;
		at(shooter, target, left, height, cartridge);
		return Health.injuries(target).list();
	}

	/** Without those of organs. */
	private static List<dev.malady.injury.Injury> outside(ServerPlayer target) {
		return Health.injuries(target).list().stream().filter(wound -> wound.type().organ() == null).toList();
	}

	@GameTest
	public void bulletsGoThroughOrStay(GameTestHelper helper) {
		ServerPlayer shooter = player(helper, 5.5, 0.5, ItemStack.EMPTY);
		ServerPlayer hit = target(helper, 5.5);
		for (int i = 0; i < 20; i++) {
			check(helper, shot(shooter, hit, 0.15, 0.8, Cartridge.FMJ_9MM).stream().anyMatch(wound -> wound.type() == dev.malady.injury.InjuryType.HURT_GUTS && wound.severity() > 35 && !wound.known()), "the guts: " + Health.injuries(hit));
			var wounds = outside(hit);
			check(helper, wounds.size() == 2 && wounds.getFirst().type() == BulletWounds.GUNSHOT && wounds.getLast().type() == BulletWounds.EXIT && wounds.getLast().severity() > wounds.getFirst().severity()
					&& wounds.stream().noneMatch(wound -> wound.care().lodged()), "through the belly: " + wounds);
			shot(shooter, hit, 0.15, 0.8, Cartridge.HOLLOW_9MM);
			wounds = outside(hit);
			check(helper, wounds.size() == 1 && wounds.getFirst().care().stuck().body() == BulletWounds.BULLET && wounds.getFirst().part() == dev.malady.injury.BodyPart.TORSO, "a hollow point stays: " + wounds);
			wounds = shot(shooter, hit, 0.117, 0.3, Cartridge.FMJ_9MM);
			check(helper, wounds.stream().anyMatch(wound -> wound.type() == dev.malady.injury.InjuryType.BROKEN_BONE) && wounds.stream().allMatch(wound -> wound.part() == dev.malady.injury.BodyPart.LEFT_LEG), "a broken leg: " + wounds);
			check(helper, hit.isAlive(), "alive");
		}
		var graze = shot(shooter, hit, 0.3, 1.65, Cartridge.FMJ_9MM);
		check(helper, graze.size() == 1 && graze.getFirst().type() == dev.malady.injury.InjuryType.LACERATION && graze.getFirst().severity() < 30, "grazed: " + graze);
		check(helper, shot(shooter, hit, 0.45, 1.65, Cartridge.FMJ_9MM).isEmpty() && Health.body(hit).get(BodyStat.VITALITY) == 100, "past the head, over the shoulder: " + Health.injuries(hit));
		remove(shooter, hit);
		helper.succeed();
	}

	/** Others are seen a little late. Who aims well at what they see has to hit, but only where the other one really was. */
	@GameTest(maxTicks = 60)
	public void hitsWhoIsSeen(GameTestHelper helper) {
		ServerPlayer shooter = player(helper, 1.5, 0.5, ItemStack.EMPTY);
		ServerPlayer hit = target(helper, 1.5);
		Vec3 start = hit.position();
		var cow = helper.spawnWithNoFreeWill(net.minecraft.world.entity.EntityType.COW, new net.minecraft.core.BlockPos(5, 2, 6));
		helper.onEachTick(() -> {
			if (hit.getX() - start.x < 2) {
				hit.snapTo(hit.getX() + 0.2, start.y, start.z);
			}
		});
		helper.runAfterDelay(8, () -> {
			Vec3 now = hit.position();
			Vec3 seen = now.subtract(0.8, 0, 0); // four ticks ago
			check(helper, seen.x > start.x, "walked: " + now.subtract(start));
			check(helper, !hits(shooter, hit, seen, List.of()), "nobody stands there now");
			check(helper, hits(shooter, hit, seen, List.of(new dev.bellum.net.FireC2S.Seen(hit.getId(), seen))), "but the shooter saw them there");
			Vec3 never = now.add(0, 0, 1.5).add(1.2, 0, 0);
			check(helper, !hits(shooter, hit, never, List.of(new dev.bellum.net.FireC2S.Seen(hit.getId(), never))), "nobody has ever been there");
			check(helper, !hits(shooter, hit, seen, List.of(new dev.bellum.net.FireC2S.Seen(hit.getId(), new Vec3(Double.NaN, 0, 0)), new dev.bellum.net.FireC2S.Seen(-5, seen))), "nonsense is ignored");
			Vec3 beside = cow.position().add(1.2, 0, 0);
			float health = cow.getHealth();
			dev.bellum.ballistics.Bullets.fire(shooter, Cartridge.FMJ_9MM, beside.add(0, 0.9, -3), new Vec3(0, 0, Cartridge.FMJ_9MM.speed()), List.of(new dev.bellum.net.FireC2S.Seen(cow.getId(), cow.position().add(9, 0, 0))));
			check(helper, cow.getHealth() == health, "no cow walks so fast");
			dev.bellum.ballistics.Bullets.fire(shooter, Cartridge.FMJ_9MM, beside.add(0, 0.9, -3), new Vec3(0, 0, Cartridge.FMJ_9MM.speed()), List.of(new dev.bellum.net.FireC2S.Seen(cow.getId(), beside)));
			check(helper, cow.getHealth() < health, "a cow that was seen there");
			remove(shooter, hit);
			helper.succeed();
		});
	}

	private static boolean hits(ServerPlayer shooter, ServerPlayer target, Vec3 place, List<dev.bellum.net.FireC2S.Seen> seen) {
		Health.healFully(target);
		target.invulnerableTime = 0;
		dev.bellum.ballistics.Bullets.fire(shooter, Cartridge.FMJ_9MM, place.add(0, 1, -3), new Vec3(0, 0, Cartridge.FMJ_9MM.speed()), seen);
		return !Health.injuries(target).list().isEmpty();
	}

	@GameTest
	public void brainAndHeartAreDeadly(GameTestHelper helper) {
		ServerPlayer shooter = player(helper, 7.5, 0.5, ItemStack.EMPTY);
		ServerPlayer heart = target(helper, 7.5);
		shot(shooter, heart, 0.03, 1.16, Cartridge.FMJ_9MM);
		check(helper, heart.isDeadOrDying(), "the heart: " + Health.body(heart));
		remove(heart);
		ServerPlayer brain = target(helper, 7.5);
		shot(shooter, brain, 0, 1.7, Cartridge.FMJ_9MM);
		check(helper, brain.isDeadOrDying(), "the brain: " + Health.body(brain));
		remove(brain);
		ServerPlayer lung = target(helper, 7.5);
		shot(shooter, lung, 0.18, 1.3, Cartridge.FMJ_9MM);
		check(helper, !lung.isDeadOrDying() && Health.injuries(lung).list().stream().anyMatch(wound -> wound.type() == dev.malady.injury.InjuryType.HURT_LUNG), "a lung gives time: " + Health.body(lung));
		remove(shooter, lung);
		helper.succeed();
	}

	@GameTest
	public void armorHoldsBullets(GameTestHelper helper) {
		ServerPlayer shooter = player(helper, 9.5, 0.5, ItemStack.EMPTY);
		ServerPlayer hit = target(helper, 9.5);
		var chest = net.minecraft.world.entity.EquipmentSlot.CHEST;
		hit.setItemSlot(chest, new ItemStack(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE));
		var wounds = shot(shooter, hit, 0.03, 1.16, Cartridge.FMJ_9MM);
		check(helper, hit.isAlive() && wounds.stream().allMatch(wound -> wound.type() != BulletWounds.GUNSHOT) && wounds.getFirst().type() == dev.malady.injury.InjuryType.BRUISE, "diamond holds: " + wounds);
		check(helper, hit.getItemBySlot(chest).getDamageValue() > 0, "and wears off");
		check(helper, shot(shooter, hit, 0.117, 0.3, Cartridge.FMJ_9MM).stream().anyMatch(wound -> wound.type() == BulletWounds.GUNSHOT), "not where it does not cover");
		hit.setItemSlot(chest, new ItemStack(net.minecraft.world.item.Items.IRON_CHESTPLATE));
		wounds = shot(shooter, hit, 0.15, 0.8, Cartridge.FMJ_9MM);
		check(helper, wounds.getFirst().type() == BulletWounds.GUNSHOT && wounds.getFirst().care().lodged(), "through iron from near, but not out again: " + wounds);
		check(helper, shot(shooter, hit, 0.15, 0.8, Cartridge.HOLLOW_9MM).stream().noneMatch(wound -> wound.type() == BulletWounds.GUNSHOT), "a hollow point is no good against iron");
		hit.setItemSlot(chest, new ItemStack(net.minecraft.world.item.Items.LEATHER_CHESTPLATE));
		check(helper, shot(shooter, hit, 0.15, 0.8, Cartridge.FMJ_9MM).getFirst().type() == BulletWounds.GUNSHOT, "leather is nothing");
		remove(shooter, hit);
		helper.succeed();
	}

	private static GunState loaded(dev.bellum.gun.Jam jam, int dirt, int luck) {
		return new GunState(Optional.of(Cartridge.FMJ_9MM), Optional.of(Magazine.full(12, Cartridge.FMJ_9MM)), false, false, jam, dirt, luck, dev.bellum.gun.Made.SOUND);
	}

	@GameTest
	public void dirtMakesJams(GameTestHelper helper) {
		int[] wrong = new int[3];
		int[][] kinds = new int[3][4];
		int[] dirts = {0, 500, 1000};
		for (int i = 0; i < 3; i++) {
			GunState state = loaded(dev.bellum.gun.Jam.NONE, dirts[i], 77);
			for (int shot = 0; shot < 40000; shot++) {
				GunState after = state.clicks() ? state.clicked() : state.fired();
				kinds[i][after.jam().ordinal()]++;
				wrong[i] += after.jam() == dev.bellum.gun.Jam.NONE ? 0 : 1;
				check(helper, after.luck() != state.luck(), "luck goes on");
				check(helper, after.jam() == dev.bellum.gun.Jam.NONE == after.canFire(), "fires on or not: " + after);
				int rounds = after.magazine().orElseThrow().rounds().size() + (after.chamber().isPresent() ? 1 : 0);
				check(helper, rounds == (after.jam() == dev.bellum.gun.Jam.DUD ? 13 : 12), "no round gets lost: " + after);
				state = loaded(dev.bellum.gun.Jam.NONE, dirts[i], after.luck());
			}
		}
		System.out.println("JAMS of 40000 shots, clean, half and all dirty: " + java.util.Arrays.deepToString(kinds));
		check(helper, wrong[0] < 30 && wrong[1] > 200 && wrong[1] < 500 && wrong[2] > 2400 && wrong[2] < 3200, "how often: " + java.util.Arrays.toString(wrong));
		check(helper, java.util.Arrays.stream(kinds[2]).allMatch(many -> many > 400), "all kinds: " + java.util.Arrays.toString(kinds[2]));
		GunState jammed = loaded(dev.bellum.gun.Jam.FEED, 321, -5);
		var ops = helper.getLevel().registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE);
		check(helper, GunState.CODEC.parse(ops, GunState.CODEC.encodeStart(ops, jammed).getOrThrow()).getOrThrow().equals(jammed), "is saved");
		helper.succeed();
	}

	@GameTest(maxTicks = 100)
	public void jamsAreClearedByHand(GameTestHelper helper) {
		var jams = List.of(dev.bellum.gun.Jam.STUCK, dev.bellum.gun.Jam.FEED, dev.bellum.gun.Jam.DUD);
		List<ServerPlayer> players = new java.util.ArrayList<>();
		for (int i = 0; i < jams.size(); i++) {
			ServerPlayer player = player(helper, 1.5 + 2 * i, 3.5, BellumItems.loaded(Cartridge.FMJ_9MM));
			GunState state = loaded(jams.get(i), 600, 5);
			GunItem.state(player.getMainHandItem(), jams.get(i) == dev.bellum.gun.Jam.STUCK ? new GunState(Optional.empty(), state.magazine(), false, false, jams.get(i), 600, 5, dev.bellum.gun.Made.SOUND) : state);
			check(helper, !Guns.fire(player, new Vec3(0, 1, 0.1), List.of()), "does not fire with " + jams.get(i));
			Guns.begin(player, Handling.CLEAR_STUCK);
			check(helper, !Guns.busy(player), "nobody asks for that");
			Guns.begin(player, i == 0 ? Handling.RELOAD : Handling.RACK);
			check(helper, Guns.busy(player), "clears " + jams.get(i));
			players.add(player);
		}
		helper.runAfterDelay(70, () -> {
			for (int i = 0; i < jams.size(); i++) {
				ServerPlayer player = players.get(i);
				GunState state = gun(player);
				check(helper, state.canFire() && state.dirt() == 600 && state.magazine().orElseThrow().rounds().size() == 11, jams.get(i) + " is cleared: " + state);
				int loose = player.getInventory().countItem(BellumItems.CARTRIDGE_9MM);
				check(helper, loose == (jams.get(i) == dev.bellum.gun.Jam.STUCK ? 0 : 1), "the round that was in the way of " + jams.get(i) + ": " + loose);
				check(helper, magazines(player) == 0, "no second magazine");
			}
			remove(players.toArray(ServerPlayer[]::new));
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 120)
	public void gunsGetDirty(GameTestHelper helper) {
		ServerPlayer shooter = player(helper, 5.5, 0.5, BellumItems.loaded(Cartridge.FMJ_9MM));
		check(helper, Guns.fire(shooter, new Vec3(0, 1, 0.1), List.of()) && gun(shooter).dirt() == dev.bellum.gun.Dirt.SHOT, "soot: " + gun(shooter));
		GunState state = loaded(dev.bellum.gun.Jam.NONE, 1000, 0);
		while (!state.clicks()) {
			state = state.withLuck(state.luck() + 1);
		}
		GunItem.state(shooter.getMainHandItem(), state);
		helper.runAfterDelay(5, () -> check(helper, !Guns.fire(shooter, new Vec3(0, 1, 0.1), List.of()) && gun(shooter).jam() == dev.bellum.gun.Jam.DUD && gun(shooter).chamber().isPresent(), "only clicks: " + gun(shooter)));
		ServerPlayer swims = player(helper, 2.5, 5.5, BellumItems.loaded(Cartridge.FMJ_9MM));
		for (int y = 2; y < 4; y++) {
			helper.setBlock(new net.minecraft.core.BlockPos(2, y, 5), net.minecraft.world.level.block.Blocks.WATER);
		}
		helper.onEachTick(() -> { // nobody ticks a player without a game
			swims.updateSwimming();
			swims.baseTick();
			swims.getInventory().tick();
			shooter.getInventory().tick();
		});
		helper.runAfterDelay(100, () -> {
			int dirt = gun(swims).dirt();
			check(helper, dirt >= 9 && dirt <= 24, "water brings dirt: " + dirt + ", in water: " + swims.isInWater());
			check(helper, gun(shooter).dirt() == 1000, "never more than all: " + gun(shooter));
			remove(shooter, swims);
			helper.succeed();
		});
	}

	@GameTest
	public void nobodyFiresFasterThanTheGun(GameTestHelper helper) {
		ServerPlayer shooter = player(helper, 5.5, 0.5, BellumItems.loaded(Cartridge.FMJ_9MM));
		int fired = 0;
		for (int i = 0; i < 10; i++) {
			fired += Guns.fire(shooter, new Vec3(0, 1, 0.1), List.of()) ? 1 : 0;
		}
		check(helper, fired >= 1 && fired <= 3, "in one tick: " + fired);
		check(helper, !Guns.fire(shooter, new Vec3(Double.NaN, 0, 0), List.of()) && !Guns.fire(shooter, Vec3.ZERO, List.of()), "nonsense is ignored");
		remove(shooter);
		helper.succeed();
	}

	private static long magazines(ServerPlayer player) {
		return player.getInventory().getNonEquipmentItems().stream().filter(stack -> stack.is(BellumItems.CORVUS_MAGAZINE)).count();
	}

	@GameTest(maxTicks = 100)
	public void reloadsWithTheFullestMagazine(GameTestHelper helper) {
		ItemStack empty = new ItemStack(BellumItems.CORVUS);
		GunItem.state(empty, new GunState(Optional.empty(), Optional.of(Magazine.empty(12)), true, false));
		ServerPlayer player = player(helper, 5.5, 5.5, empty);
		player.getInventory().setItem(10, BellumItems.magazine(Magazine.full(3, Cartridge.FMJ_9MM)));
		player.getInventory().setItem(11, BellumItems.magazine(Magazine.full(12, Cartridge.HOLLOW_9MM)));
		Guns.begin(player, Handling.RELOAD);
		check(helper, Guns.busy(player) && !Guns.fire(player, new Vec3(0, 1, 0), List.of()), "busy");
		helper.runAfterDelay(16, () -> check(helper, gun(player).magazine().isEmpty() && magazines(player) == 3, "the old one is out and kept"));
		helper.runAfterDelay(45, () -> {
			GunState state = gun(player);
			check(helper, !Guns.busy(player) && state.canFire() && state.chamber().equals(Optional.of(Cartridge.HOLLOW_9MM)) && state.magazine().orElseThrow().rounds().size() == 11, "reloaded: " + state);
			check(helper, magazines(player) == 2, "two left");
			Guns.begin(player, Handling.RACK);
		});
		helper.runAfterDelay(66, () -> {
			check(helper, gun(player).magazine().orElseThrow().rounds().size() == 10 && player.getInventory().contains(new ItemStack(BellumItems.CARTRIDGE_9MM_HOLLOW)), "racked, and the round is kept");
			Guns.begin(player, Handling.RELOAD);
			player.getInventory().setSelectedSlot(4);
		});
		helper.runAfterDelay(80, () -> {
			player.getInventory().setSelectedSlot(0);
			check(helper, !Guns.busy(player) && gun(player).magazine().isPresent(), "putting it away stops it");
			remove(player);
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 80)
	public void magazinesAreFilledByHand(GameTestHelper helper) {
		ServerPlayer player = player(helper, 7.5, 5.5, new ItemStack(BellumItems.CORVUS_MAGAZINE));
		player.getInventory().setItem(9, new ItemStack(BellumItems.CARTRIDGE_9MM, 3));
		BellumItems.CORVUS_MAGAZINE.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
		check(helper, player.isUsingItem(), "begins");
		for (int tick = 0; tick < 45; tick++) {
			player.doTick();
		}
		helper.runAfterDelay(1, () -> {
			Magazine magazine = player.getMainHandItem().get(BellumItems.MAGAZINE_CONTENTS);
			check(helper, magazine.rounds().size() == 3 && player.getInventory().getItem(9).isEmpty() && !player.isUsingItem(), "three rounds, then it ends: " + magazine);
			remove(player);
			helper.succeed();
		});
	}

	private static dev.malady.injury.Injury broken(dev.malady.injury.BodyPart part) {
		return dev.malady.injury.Injury.fresh(dev.malady.injury.InjuryType.BROKEN_BONE, part, 70);
	}

	/** Who is hurt, tired or pale aims badly, and what helps the body helps the aim. */
	@GameTest
	public void aHurtBodyAimsWorse(GameTestHelper helper) {
		ServerPlayer player = player(helper, 5.5, 0.5, BellumItems.loaded(Cartridge.FMJ_9MM));
		check(helper, Grip.unsteady(player) == 1 && Grip.pace(player) == 1 && !Grip.oneHanded(player), "sound: " + Grip.unsteady(player));
		Health.change(player, body -> body.with(BodyStat.STAMINA, 5));
		float tired = Grip.unsteady(player);
		Health.change(player, body -> body.with(BodyStat.STAMINA, 100).with(BodyStat.BLOOD, 60));
		float pale = Grip.unsteady(player);
		check(helper, tired > 2 && pale > 1.7f && Grip.pace(player) == 1, "tired " + tired + ", pale " + pale);
		Health.change(player, body -> body.with(BodyStat.BLOOD, 100));

		Health.injure(player, broken(dev.malady.injury.BodyPart.RIGHT_LEG));
		float leg = Grip.unsteady(player);
		check(helper, leg > 1.3f && !Grip.oneHanded(player) && Grip.pace(player) < 1.3f, "a leg only hurts: " + leg);
		Health.change(player, body -> body.with(BodyStat.PAIN_RELIEF, 100));
		check(helper, Grip.unsteady(player) == 1, "and not with painkillers");
		Health.healFully(player);

		Health.injure(player, broken(dev.malady.injury.BodyPart.RIGHT_ARM));
		float trigger = Grip.unsteady(player);
		check(helper, !Grip.oneHanded(player) && Grip.pace(player) > 1.4f, "the right arm holds the gun: " + trigger);
		Health.healFully(player);
		Health.injure(player, broken(dev.malady.injury.BodyPart.LEFT_ARM));
		check(helper, Grip.oneHanded(player) && Grip.unsteady(player) > 1.5f && Grip.unsteady(player) < trigger, "the left one hangs down: " + Grip.unsteady(player) + ", the right one " + trigger);
		float slow = Grip.pace(player);
		Health.changeInjuries(player, all -> all.with(0, dev.malady.treatment.Treatment.SPLINT.apply(all.list().getFirst())));
		check(helper, !Grip.oneHanded(player) && Grip.pace(player) < slow, "a splint gives the hand back");
		Health.healFully(player);
		remove(player);
		helper.succeed();
	}

	@GameTest(maxTicks = 140)
	public void hurtHandsReloadSlowly(GameTestHelper helper) {
		ItemStack empty = new ItemStack(BellumItems.CORVUS);
		GunItem.state(empty, new GunState(Optional.empty(), Optional.of(Magazine.empty(12)), true, false));
		ServerPlayer player = player(helper, 5.5, 5.5, empty);
		player.getInventory().setItem(11, BellumItems.magazine(Magazine.full(12, Cartridge.FMJ_9MM)));
		Health.injure(player, broken(dev.malady.injury.BodyPart.LEFT_ARM));
		int sound = Handling.RELOAD_EMPTY.ticks();
		int takes = (int) Math.ceil(sound * Grip.pace(player));
		check(helper, takes > 1.6f * sound && takes <= 2.5f * sound, "takes " + takes);
		Guns.begin(player, Handling.RELOAD);
		helper.runAfterDelay(sound + 3, () -> check(helper, Guns.busy(player) && !gun(player).canFire(), "not ready when sound hands are"));
		helper.runAfterDelay(takes + 4, () -> {
			check(helper, !Guns.busy(player) && gun(player).canFire() && gun(player).magazine().orElseThrow().rounds().size() == 11, "but in the end: " + gun(player));
			Health.healFully(player);
			remove(player);
			helper.succeed();
		});
	}

	private static final BlockPos BENCH = new BlockPos(3, 2, 3);

	/** Faces south, so its right half is at the east. */
	private static BenchEntity bench(GameTestHelper helper) {
		helper.setBlock(BENCH.below(), Blocks.STONE);
		BlockState left = Benches.BENCH.defaultBlockState().setValue(Bench.FACING, net.minecraft.core.Direction.SOUTH);
		helper.getLevel().setBlock(helper.absolutePos(BENCH), left, 18); // both halves before either looks for the other
		helper.getLevel().setBlock(helper.absolutePos(BENCH.east()), left.setValue(Bench.HALF, Bench.Half.RIGHT), 3);
		return helper.getBlockEntity(BENCH, BenchEntity.class);
	}

	private static void say(ServerPlayer player, BenchEntity bench, BenchC2S.What what, int act, int value) {
		bench.hear(player, new BenchC2S(bench.getBlockPos(), what, act, value));
	}

	private static void materials(ServerPlayer player) {
		player.getInventory().setItem(9, new ItemStack(Items.IRON_INGOT, 5));
		player.getInventory().setItem(10, new ItemStack(Items.IRON_INGOT, 5));
		player.getInventory().setItem(11, new ItemStack(Items.IRON_NUGGET, 6));
		player.getInventory().setItem(12, new ItemStack(Items.OAK_PLANKS, 3));
	}

	private static void use(GameTestHelper helper, ServerPlayer player, BlockPos at) {
		BlockPos pos = helper.absolutePos(at);
		helper.getLevel().getBlockState(pos).useWithoutItem(helper.getLevel(), player, new net.minecraft.world.phys.BlockHitResult(pos.getCenter(), net.minecraft.core.Direction.UP, pos, false));
	}

	@GameTest(maxTicks = 700)
	public void aGunIsMadeAtTheBench(GameTestHelper helper) {
		BenchEntity bench = bench(helper);
		ServerPlayer smith = player(helper, 4, 5.2, ItemStack.EMPTY);
		ServerPlayer other = player(helper, 3, 5.2, ItemStack.EMPTY);
		say(smith, bench, BenchC2S.What.BEGIN, -1, 0);
		check(helper, bench.act() == null, "nobody has stepped up yet");
		use(helper, smith, BENCH.east()); // either half will do
		say(smith, bench, BenchC2S.What.BEGIN, -1, 0);
		check(helper, bench.act() == null, "nothing comes of nothing");
		materials(smith);
		materials(other);
		use(helper, other, BENCH);
		say(other, bench, BenchC2S.What.BEGIN, -1, 0);
		check(helper, bench.act() == null, "someone else works here");
		say(smith, bench, BenchC2S.What.BEGIN, -1, 0);
		check(helper, bench.act() == Act.DRILL && smith.getInventory().countItem(Items.IRON_INGOT) == 2 && smith.getInventory().countItem(Items.IRON_NUGGET) == 0 && smith.getInventory().countItem(Items.OAK_PLANKS) == 1,
				"takes what it needs, no more: " + smith.getInventory().countItem(Items.IRON_INGOT));
		say(smith, bench, BenchC2S.What.DONE, 0, 100);
		check(helper, bench.act() == Act.DRILL, "nobody drills in no time");
		int at = 2;
		for (Act each = Act.DRILL; each != null; each = each.next()) {
			Act act = each;
			at += act.fastest() + 1;
			helper.runAtTickTime(at, () -> {
				say(other, bench, BenchC2S.What.DONE, act.ordinal(), 100);
				say(smith, bench, BenchC2S.What.DONE, act.ordinal() + 1, 100);
				check(helper, bench.act() == act, "only the worker, and only this: " + bench.act() + " at " + act);
				say(smith, bench, BenchC2S.What.DONE, act.ordinal(), act.part() == Act.Part.BARREL ? 300 : 40);
			});
		}
		helper.runAtTickTime(at + 1, () -> {
			GunState gun = gun(smith);
			check(helper, smith.getMainHandItem().is(BellumItems.CORVUS) && gun.made().equals(new Made(100, 40)), "a gun with a good barrel that fits badly: " + gun.made());
			check(helper, gun.chamber().isEmpty() && gun.magazine().orElseThrow().rounds().isEmpty() && gun.dirt() == 0, "empty and clean");
			check(helper, bench.act() == null, "the bench is free again");
			remove(smith, other);
			helper.succeed();
		});
	}

	@GameTest
	public void aBrokenBenchGivesTheMaterialsBack(GameTestHelper helper) {
		BenchEntity bench = bench(helper);
		ServerPlayer smith = player(helper, 4, 5.2, ItemStack.EMPTY);
		materials(smith);
		use(helper, smith, BENCH);
		say(smith, bench, BenchC2S.What.BEGIN, -1, 0);
		say(smith, bench, BenchC2S.What.LEAVE, 0, 0);
		check(helper, bench.act() == Act.DRILL && bench.worker() == null, "the work waits");
		var saved = bench.saveWithFullMetadata(helper.getLevel().registryAccess());
		check(helper, saved.toString().contains("iron_ingot"), "and is saved with what it was made of");
		remove(smith);
		helper.getLevel().destroyBlock(helper.absolutePos(BENCH.east()), true);
		helper.runAfterDelay(3, () -> {
			helper.assertBlockPresent(Blocks.AIR, BENCH);
			helper.assertItemEntityCountIs(Items.IRON_INGOT, BENCH, 4, 8);
			helper.assertItemEntityCountIs(Items.OAK_PLANKS, BENCH, 4, 2);
			helper.assertItemEntityCountIs(Benches.ITEM, BENCH, 4, 1);
			helper.succeed();
		});
	}

	@GameTest
	public void goodWorkShootsStraighterAndJamsLess(GameTestHelper helper) {
		double[] astray = new double[3];
		int[] jams = new int[3];
		Vec3 way = new Vec3(0.3, 0.1, 1).normalize();
		for (int i = 0; i < 3; i++) {
			GunState gun = new GunState(Optional.of(Cartridge.FMJ_9MM), Optional.of(Magazine.full(12, Cartridge.FMJ_9MM)), false, false).withDirt(300).withMade(new Made(20 + 40 * i, 20 + 40 * i));
			for (int luck = 0; luck < 4000; luck++) {
				GunState now = gun.withLuck(luck * 7919);
				astray[i] += Math.toDegrees(Math.acos(Math.min(1, now.strays(way).dot(way)))) / 4000;
				jams[i] += now.fired().jam() == dev.bellum.gun.Jam.NONE ? 0 : 1;
			}
		}
		check(helper, astray[0] > 2 * astray[1] && astray[1] > 2 * astray[2] && astray[0] < 1 && astray[2] < 0.05, "degrees astray: " + java.util.Arrays.toString(astray));
		check(helper, jams[0] > 1.5 * jams[1] && jams[1] > 1.3 * jams[2], "jams in 4000: " + java.util.Arrays.toString(jams));
		System.out.println("MADE astray " + java.util.Arrays.toString(astray) + " jams " + java.util.Arrays.toString(jams));
		helper.succeed();
	}

	@GameTest(maxTicks = 300)
	public void aGunIsCleanedAtTheBench(GameTestHelper helper) {
		BenchEntity bench = bench(helper);
		ItemStack dirty = new ItemStack(BellumItems.CORVUS);
		GunItem.state(dirty, new GunState(Optional.of(Cartridge.HOLLOW_9MM), Optional.empty(), false, true, dev.bellum.gun.Jam.NONE, 800, 5, new Made(91, 33)));
		ServerPlayer smith = player(helper, 4, 5.2, dirty);
		materials(smith);
		use(helper, smith, BENCH);
		say(smith, bench, BenchC2S.What.BEGIN, -1, BenchC2S.CLEAN);
		check(helper, bench.act() == Act.SLIDE_OFF, "no magazine to be taken out: " + bench.act());
		check(helper, smith.getMainHandItem().isEmpty() && smith.getInventory().countItem(Items.IRON_INGOT) == 10,
				"the gun lies on the bench, no iron is taken");
		var saved = bench.saveWithFullMetadata(helper.getLevel().registryAccess());
		check(helper, saved.toString().contains("bellum:corvus"), "the gun is saved with the bench");
		int at = 2;
		for (Act each = Act.SLIDE_OFF; each != Act.MAGAZINE_IN; each = each.next()) {
			Act act = each;
			at += act.fastest() + 1;
			helper.runAtTickTime(at, () -> {
				check(helper, bench.act() == act, "at " + bench.act() + " and not " + act);
				say(smith, bench, BenchC2S.What.DONE, act.ordinal(), act.part() == null ? 100 : 75);
			});
		}
		helper.runAtTickTime(at + 1, () -> {
			GunState gun = gun(smith);
			check(helper, bench.act() == null && gun.dirt() == 200 && gun.made().equals(new Made(91, 33)) && gun.magazine().isEmpty() && gun.chamber().isEmpty(), "three quarters of the dirt are gone, and it is the same gun: " + gun);
			check(helper, smith.getInventory().countItem(BellumItems.cartridge(Cartridge.HOLLOW_9MM)) == 1, "with the round that was in it");
			say(smith, bench, BenchC2S.What.BEGIN, -1, BenchC2S.CLEAN);
			check(helper, bench.act() == Act.SLIDE_OFF, "and once more");
			remove(smith);
			helper.getLevel().destroyBlock(helper.absolutePos(BENCH), true);
			helper.assertItemEntityCountIs(BellumItems.CORVUS, BENCH, 4, 1);
			helper.succeed();
		});
	}
}
