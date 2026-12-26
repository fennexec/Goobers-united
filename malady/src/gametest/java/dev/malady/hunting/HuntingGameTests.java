package dev.malady.hunting;

import dev.malady.anatomy.Anatomy;
import dev.malady.anatomy.Organ;
import dev.malady.anatomy.Passage;
import dev.malady.api.Health;
import dev.malady.hearth.Work;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** What becomes of animals that are shot. */
public final class HuntingGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static Mob animal(GameTestHelper helper, EntityType<? extends Mob> type) {
		Mob mob = helper.spawnWithNoFreeWill(type, new Vec3(3.5, 2, 3.5));
		mob.setYRot(0);
		mob.yBodyRot = 0;
		mob.yHeadRot = 0;
		return mob;
	}

	/** From its left through this point, in blocks up and to the front. */
	private static Passage shoot(GameTestHelper helper, LivingEntity body, double y, double z, double depth, float damage) {
		var hunter = helper.makeMockPlayer(GameType.SURVIVAL);
		hunter.setPos(body.position().add(3, 0, 0));
		Vec3 way = new Vec3(-1, 0, 0);
		Vec3 from = body.position().add(3, y, z);
		Passage passage = Anatomy.passage(body, from, way);
		passage = passage.until(passage.in() + depth);
		body.invulnerableTime = 0;
		body.hurtServer((net.minecraft.server.level.ServerLevel) body.level(), body.damageSources().generic(), Health.struck(body, hunter, passage, from, way, damage));
		return passage;
	}

	/** How many seconds it lives, at most 600. */
	private static int lives(LivingEntity body) {
		int seconds = 0;
		while (body.isAlive() && seconds < 600) {
			Hunting.second(body);
			seconds++;
		}
		return seconds;
	}

	@GameTest
	public void organsDecideHowLongItLives(GameTestHelper helper) {
		record Aim(String name, double y, double z, Organ organ, int least, int most, Trail.Kind trail) {
		}
		for (Aim aim : new Aim[] {new Aim("heart", 0.92, 0.3, Organ.HEART, 2, 6, Trail.Kind.ARTERY), new Aim("lungs", 1.1, 0.3, Organ.LEFT_LUNG, 8, 30, Trail.Kind.LUNG),
				new Aim("guts", 0.98, -0.3, Organ.GUTS, 60, 200, Trail.Kind.GUTS)}) {
			Mob cow = animal(helper, EntityType.COW);
			Passage passage = shoot(helper, cow, aim.y, aim.z, 2, 20);
			check(helper, passage.hits(aim.organ), aim + ": " + passage);
			check(helper, cow.isAlive() && cow.getHealth() > 5, aim.name + ": it runs first, " + cow.getHealth());
			check(helper, Hunting.trail(cow) != null && Hunting.trail(cow).kind() == aim.trail, aim.name + ": " + Hunting.trail(cow));
			int seconds = lives(cow);
			check(helper, seconds >= aim.least && seconds <= aim.most, aim.name + ": lived for " + seconds);
			Carcass carcass = Hunting.carcass(cow);
			check(helper, carcass != null && carcass.shots().size() == 1 && carcass.shots().getFirst().organs().contains(aim.organ), aim.name + ": " + carcass);
			check(helper, carcass.clean() == (aim.organ != Organ.GUTS) && Hunting.trail(cow) == null, aim.name + ": clean or not, " + carcass);
			cow.discard();
		}
		helper.succeed();
	}

	@GameTest
	public void theBrainAtOnceAndMuscleHeals(GameTestHelper helper) {
		Mob cow = animal(helper, EntityType.COW);
		check(helper, shoot(helper, cow, 1.33, 0.65, 2, 3).hits(Organ.BRAIN) && cow.isDeadOrDying(), "drops at once: " + cow.getHealth());
		cow.discard();

		Mob hurt = animal(helper, EntityType.COW);
		Passage passage = shoot(helper, hurt, 1.0, -0.55, 0.05, 4);
		check(helper, !passage.missed() && passage.organs().isEmpty(), "only muscle: " + passage);
		check(helper, lives(hurt) == 600 && Hunting.trail(hurt) == null && hurt.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED) > 0.19, "it is well again");
		hurt.discard();

		Mob lame = animal(helper, EntityType.COW);
		double before = lame.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
		Passage leg = shoot(helper, lame, 0.4, 0.3125, 0.25, 4);
		double limping = lame.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
		check(helper, leg.hits(Organ.BONE) && limping < 0.7 * before && limping > 0.2 * before, "limps: " + leg + ", " + limping + " of " + before);
		lame.discard();

		Mob fallen = animal(helper, EntityType.COW);
		Passage spine = shoot(helper, fallen, 1.32, -0.2, 2, 4);
		check(helper, spine.hits(Organ.SPINE) && Hunting.down(fallen) && fallen.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED) == 0, "cannot get up: " + spine);
		check(helper, Anatomy.passage(fallen, fallen.position().add(3, 0.5, 0.3), new Vec3(-1, 0, 0)).hits(Organ.LEFT_LUNG), "and is lower now");
		fallen.discard();
		helper.succeed();
	}

	@GameTest
	public void othersAreHurtAsWell(GameTestHelper helper) {
		Mob zombie = animal(helper, EntityType.ZOMBIE);
		shoot(helper, zombie, 1.25, 0, 2, 4);
		check(helper, Hunting.trail(zombie) == null && zombie.isAlive(), "the dead do not bleed");
		shoot(helper, zombie, 1.8, 0, 2, 6);
		check(helper, zombie.isDeadOrDying() && Hunting.carcass(zombie) == null, "but have a brain");
		zombie.discard();
		Mob villager = animal(helper, EntityType.VILLAGER);
		shoot(helper, villager, 0.9, 0.05, 2, 4);
		check(helper, Hunting.trail(villager) != null && !Hunting.down(villager), "villagers bleed");
		lives(villager);
		check(helper, villager.isDeadOrDying() && Hunting.carcass(villager) == null, "and die, but nobody dresses them");
		villager.discard();
		Wolf pet = (Wolf) animal(helper, EntityType.WOLF);
		pet.setTame(true, false);
		shoot(helper, pet, 0.55, 0.2, 2, 4);
		lives(pet);
		check(helper, pet.isDeadOrDying() && Hunting.carcass(pet) == null, "nor pets");
		pet.discard();
		helper.succeed();
	}

	@GameTest
	public void arrowsAreShotsToo(GameTestHelper helper) {
		Mob cow = animal(helper, EntityType.COW);
		Vec3 at = cow.position().add(0.5, 1.1, 0.3);
		Arrow arrow = new Arrow(helper.getLevel(), at.x, at.y, at.z, new ItemStack(Items.ARROW), null);
		arrow.setDeltaMovement(-2, 0, 0);
		cow.hurtServer(helper.getLevel(), helper.getLevel().damageSources().arrow(arrow, null), 6);
		check(helper, cow.isAlive() && Hunting.trail(cow) != null && Hunting.trail(cow).kind() == Trail.Kind.LUNG, "in the lung: " + Hunting.trail(cow) + " " + cow.getHealth());
		lives(cow);
		check(helper, cow.isDeadOrDying() && Hunting.carcass(cow) == null, "nobody has shot it, so it drops its loot as ever");
		cow.discard();
		helper.succeed();
	}

	@GameTest(maxTicks = 60)
	public void itRunsAway(GameTestHelper helper) {
		for (int x = 0; x < 8; x++) {
			for (int z = 0; z < 8; z++) {
				helper.setBlock(x, 1, z, net.minecraft.world.level.block.Blocks.STONE);
			}
		}
		Mob cow = helper.spawn(EntityType.COW, new net.minecraft.core.BlockPos(6, 2, 4));
		cow.setYRot(0);
		cow.yBodyRot = 0;
		double before = cow.getX();
		// The shooter stands at its left, which is x + 3
		shoot(helper, cow, 1.1, 0.3, 2, 4);
		check(helper, Hunting.fleeing((net.minecraft.world.entity.PathfinderMob) cow), "it flees");
		helper.runAfterDelay(30, () -> {
			check(helper, cow.getX() < before - 1, "away from there: " + (cow.getX() - before));
			cow.discard();
			helper.succeed();
		});
	}

	private static int found(GameTestHelper helper, Vec3 at, Item item) {
		int count = 0;
		for (ItemEntity each : helper.getLevel().getEntitiesOfClass(ItemEntity.class, AABB.ofSize(at, 5, 5, 5))) {
			count += each.getItem().is(item) ? each.getItem().getCount() : 0;
		}
		return count;
	}

	@GameTest(maxTicks = 200)
	public void theCarcassIsDressed(GameTestHelper helper) {
		Mob cow = animal(helper, EntityType.COW);
		shoot(helper, cow, 0.92, 0.3, 2, 20);
		lives(cow);
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
		player.setNoGravity(true);
		player.snapTo(cow.getX(), cow.getY(), cow.getZ() - 1.5);
		helper.runAfterDelay(45, () -> { // longer than others stay
			check(helper, !cow.isRemoved() && found(helper, cow.position(), Items.BEEF) == 0, "it lies there");
			check(helper, cow.getBbWidth() > 1.3 && cow.getBbHeight() < 1, "flat: " + cow.getBbWidth() + " x " + cow.getBbHeight());
			check(helper, Anatomy.passage(cow, cow.position().add(0, 3, 0.3), new Vec3(0, -1, 0)).hits(Organ.LEFT_LUNG) || Anatomy.passage(cow, cow.position().add(0.3, 3, 0.3), new Vec3(0, -1, 0)).hits(Organ.RIGHT_LUNG), "on its side");
			player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
			UseEntityCallback.EVENT.invoker().interact(player, player.level(), InteractionHand.MAIN_HAND, cow, null);
			check(helper, Work.of(player) == null, "not with a stick");
			player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Hunting.KNIFE));
			UseEntityCallback.EVENT.invoker().interact(player, player.level(), InteractionHand.MAIN_HAND, cow, null);
			check(helper, Work.of(player) != null && Work.of(player).kind() == Work.Kind.DRESS, "works");
			helper.runAfterDelay(Work.Kind.DRESS.ticks, () -> {
				check(helper, cow.isRemoved() && found(helper, cow.position(), Items.BEEF) >= 1 && player.getMainHandItem().getDamageValue() == 1, "beef: " + found(helper, cow.position(), Items.BEEF));
				player.level().getServer().getPlayerList().remove(player);
				helper.succeed();
			});
		});
	}

	@GameTest
	public void theWayStaysTheSame(GameTestHelper helper) {
		Mob cow = animal(helper, EntityType.COW);
		cow.yBodyRot = 70; // the shot is kept in the body, wherever that turns
		Vec3 from = cow.position().add(3, 1.0, 0);
		Passage passage = Anatomy.passage(cow, from, new Vec3(-1, 0, 0));
		var hunter = helper.makeMockPlayer(GameType.SURVIVAL);
		hunter.setPos(from);
		Health.struck(cow, hunter, passage, from, new Vec3(-1, 0, 0), 1);
		cow.hurtServer(helper.getLevel(), cow.damageSources().generic(), 1000);
		Shot shot = Hunting.carcass(cow).shots().getFirst();
		check(helper, Math.abs(shot.in().y - 16) < 0.1 && Math.abs(shot.far() - 3) < 0.2, "at the height of one block: " + shot);
		check(helper, Math.abs(shot.in().distance(shot.out()) / 16 - (passage.out() - passage.in())) < 0.01, "as long: " + shot);
		cow.discard();
		helper.succeed();
	}
}
