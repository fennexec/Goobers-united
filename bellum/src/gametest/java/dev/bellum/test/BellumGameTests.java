package dev.bellum.test;

import dev.bellum.gun.BellumItems;
import dev.bellum.gun.Cartridge;
import dev.bellum.gun.GunItem;
import dev.bellum.gun.GunState;
import dev.bellum.gun.Guns;
import dev.bellum.gun.Handling;
import dev.bellum.gun.Magazine;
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
		check(helper, !Guns.fire(player, new Vec3(0, 0, 1)), "does not fire");
		remove(player);
		GunState loaded = state.withMagazine(Optional.of(Magazine.full(12, Cartridge.FMJ_9MM))).slideForward();
		check(helper, loaded.canFire() && loaded.magazine().orElseThrow().rounds().size() == 11, "a magazine and the slide let go: " + loaded);
		helper.succeed();
	}

	/** Shoots along +z at a mob without a mind. Returns the health it has lost. */
	private static float shoot(GameTestHelper helper, double x, Cartridge cartridge, EntityType<? extends Mob> type, double height, BlockState... walls) {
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
		Vec3 aim = mob.position().add(0, height, 0).subtract(shooter.getEyePosition());
		boolean fired = Guns.fire(shooter, aim);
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
		check(helper, Guns.fire(shooter, new Vec3(0, -1, 0)), "fired");
		remove(shooter);
		helper.assertBlockPresent(Blocks.AIR, glass);
		helper.succeed();
	}

	@GameTest
	public void bodiesTakeWhatTheBulletGives(GameTestHelper helper) {
		float chest = shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 1);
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
		float free = shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 1.4);
		float wood = shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 1.4, flap);
		float hollow = shoot(helper, 1.5, Cartridge.HOLLOW_9MM, EntityType.ZOMBIE, 1.4, flap);
		check(helper, wood > 1 && wood < 0.8f * free, "through a thin board, but slower: " + wood + " of " + free);
		check(helper, hollow > 0 && hollow < wood, "a hollow point suffers more: " + hollow + " of " + wood);
		check(helper, shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 1.4, flap, flap, flap) == 0, "not through three");
		check(helper, shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 1.4, iron) == 0, "not through iron");
		check(helper, shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 1.4, Blocks.STONE.defaultBlockState()) == 0, "not through stone");
		check(helper, shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 1.4, Blocks.OAK_PLANKS.defaultBlockState()) == 0, "not through a block of wood");
		check(helper, shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 1.4, Blocks.GLASS.defaultBlockState()) > 5, "through glass");
		check(helper, shoot(helper, 1.5, Cartridge.FMJ_9MM, EntityType.ZOMBIE, 1.4, Blocks.SHORT_GRASS.defaultBlockState()) == free, "grass is nothing");
		helper.succeed();
	}

	@GameTest
	public void aPlayerIsHurtThroughMalady(GameTestHelper helper) {
		ServerPlayer shooter = player(helper, 3.5, 0.5, BellumItems.loaded(Cartridge.FMJ_9MM));
		ServerPlayer hit = player(helper, 3.5, 5.5, ItemStack.EMPTY);
		check(helper, Guns.fire(shooter, new Vec3(0, -0.06, 1)), "fires");
		check(helper, Health.body(hit).get(BodyStat.VITALITY) < 85 && Health.injuries(hit).list().getFirst().type() == BulletWounds.GUNSHOT && Health.injuries(hit).list().getFirst().care().stuck().body() == BulletWounds.BULLET && hit.getHealth() == hit.getMaxHealth(), "wounded: " + Health.body(hit) + Health.injuries(hit));
		remove(shooter, hit);
		helper.succeed();
	}

	@GameTest
	public void nobodyFiresFasterThanTheGun(GameTestHelper helper) {
		ServerPlayer shooter = player(helper, 5.5, 0.5, BellumItems.loaded(Cartridge.FMJ_9MM));
		int fired = 0;
		for (int i = 0; i < 10; i++) {
			fired += Guns.fire(shooter, new Vec3(0, 1, 0.1)) ? 1 : 0;
		}
		check(helper, fired >= 1 && fired <= 3, "in one tick: " + fired);
		check(helper, !Guns.fire(shooter, new Vec3(Double.NaN, 0, 0)) && !Guns.fire(shooter, Vec3.ZERO), "nonsense is ignored");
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
		check(helper, Guns.busy(player) && !Guns.fire(player, new Vec3(0, 1, 0)), "busy");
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
}
