package dev.malady.test;

import dev.malady.Malady;
import dev.malady.anatomy.Anatomy;
import dev.malady.anatomy.Organ;
import dev.malady.anatomy.Passage;
import dev.malady.api.Health;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Injury;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Where organs are, and what a line goes through. */
public final class AnatomyGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	/** Through a point of the body, given in blocks to its own left, up and to the front; the way likewise. */
	private static Passage through(net.minecraft.world.entity.LivingEntity body, Vec3 point, Vec3 way) {
		float turn = (float) Math.toRadians(-body.yBodyRot);
		Vec3 along = way.yRot(turn).normalize();
		return Anatomy.passage(body, body.position().add(point.yRot(turn)).subtract(along.scale(3)), along);
	}

	private static final Vec3 FROM_BEFORE = new Vec3(0, 0, -1);
	private static final Vec3 FROM_ITS_LEFT = new Vec3(-1, 0, 0);

	private static void face(net.minecraft.world.entity.LivingEntity body, float yaw) {
		body.setYRot(yaw);
		body.yBodyRot = yaw;
		body.yHeadRot = yaw;
	}

	@GameTest
	public void organsOfAPlayer(GameTestHelper helper) {
		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		for (float yaw : new float[] {0, 90, 215}) {
			face(player, yaw);
			Passage heart = through(player, new Vec3(0.02, 1.16, 0), FROM_BEFORE);
			check(helper, heart.hits(Organ.HEART) && heart.hits(Organ.SPINE) && heart.hits(Organ.RIBS) && !heart.hits(Organ.LIVER) && heart.vital(), "the heart at " + yaw + ": " + heart);
			check(helper, Math.abs(heart.out() - heart.in() - 0.234) < 0.01 && Math.abs(heart.in() - 2.883) < 0.01, "as thick as the chest: " + heart);
			var order = heart.organs().stream().map(Passage.Stretch::organ).toList();
			check(helper, order.indexOf(Organ.RIBS) < order.indexOf(Organ.HEART) && order.indexOf(Organ.HEART) < order.indexOf(Organ.SPINE), "in order: " + order);
			check(helper, !heart.until(heart.in() + 0.03).vital() && heart.until(heart.in() + 0.03).hits(Organ.RIBS), "not that far: " + heart.until(heart.in() + 0.03));
			Passage right = through(player, new Vec3(-0.15, 1.2, 0), FROM_BEFORE);
			check(helper, right.hits(Organ.RIGHT_LUNG) && !right.hits(Organ.LEFT_LUNG) && !right.vital(), "the right lung: " + right);
			check(helper, through(player, new Vec3(-0.1, 0.94, 0), FROM_BEFORE).hits(Organ.LIVER) && through(player, new Vec3(0.1, 0.78, 0), FROM_BEFORE).hits(Organ.GUTS), "liver and guts");
			check(helper, through(player, new Vec3(0, 1.7, 0), FROM_BEFORE).hits(Organ.BRAIN), "the brain");
			Passage side = through(player, new Vec3(0, 1.2, 0), FROM_ITS_LEFT);
			check(helper, side.parts().stream().map(Passage.Stretch::part).toList().equals(java.util.List.of(BodyPart.LEFT_ARM, BodyPart.TORSO, BodyPart.RIGHT_ARM)) && side.hits(Organ.LEFT_LUNG) && side.hits(Organ.RIGHT_LUNG), "from the side: " + side);
			check(helper, through(player, new Vec3(0.117, 0.3, 0), FROM_BEFORE).hits(Organ.BONE) && through(player, new Vec3(0.117, 0.3, 0), FROM_BEFORE).in() > 2.8, "a leg");
			check(helper, through(player, new Vec3(0.9, 1, 0), FROM_BEFORE).missed() && through(player, new Vec3(0, 2.2, 0), FROM_BEFORE).missed(), "beside and above");
			Passage graze = through(player, new Vec3(0, 1.93, 0), FROM_BEFORE);
			check(helper, graze.stretches().size() == 1 && graze.stretches().getFirst().part() == BodyPart.HEAD && graze.organs().isEmpty() && graze.out() - graze.in() < 0.05, "just grazed: " + graze);
		}
		player.setPose(Pose.SWIMMING);
		Passage lying = through(player, new Vec3(0, 0.3, 0.3), new Vec3(0, -1, 0));
		check(helper, lying.hits(Organ.BRAIN), "crawling, the head is up and in front: " + lying);
		player.setPose(Pose.STANDING);
		player.hurtServer(helper.getLevel(), helper.getLevel().damageSources().generic(), 21);
		check(helper, Health.collapsed(player), "collapses: " + Health.body(player));
		Passage back = through(player, new Vec3(0, 0.1, -1), new Vec3(0, -1, 0));
		check(helper, back.hits(Organ.BRAIN) && back.parts().size() == 1, "on the back, the head is behind: " + back);
		Passage chest = through(player, new Vec3(0.02, 0.1, -0.45), new Vec3(0, -1, 0));
		var from = chest.organs().stream().map(Passage.Stretch::organ).toList();
		check(helper, from.contains(Organ.HEART) && from.indexOf(Organ.HEART) < from.indexOf(Organ.SPINE), "the chest is up: " + chest);
		ApiGameTests.remove(player);
		helper.succeed();
	}

	@GameTest
	public void organsOfMobs(GameTestHelper helper) {
		record Aim(EntityType<? extends Mob> type, double y, double z, Organ organ) {
		}
		for (Aim aim : new Aim[] {new Aim(EntityType.COW, 0.92, 0.3, Organ.HEART), new Aim(EntityType.COW, 1.1, 0.3, Organ.LEFT_LUNG), new Aim(EntityType.COW, 0.98, -0.3, Organ.GUTS), new Aim(EntityType.COW, 1.33, 0.65, Organ.BRAIN),
				new Aim(EntityType.PIG, 0.5, 0.32, Organ.HEART), new Aim(EntityType.SHEEP, 0.85, 0.32, Organ.HEART), new Aim(EntityType.WOLF, 0.55, 0.2, Organ.HEART), new Aim(EntityType.HORSE, 0.95, 0.55, Organ.HEART),
				new Aim(EntityType.CHICKEN, 0.42, 0.15, Organ.HEART), new Aim(EntityType.GOAT, 0.55, 0.36, Organ.HEART), new Aim(EntityType.CAMEL, 1.5, 0.5, Organ.HEART), new Aim(EntityType.SPIDER, 0.62, 0.38, Organ.BRAIN), new Aim(EntityType.CREEPER, 1.42, 0, Organ.BRAIN), new Aim(EntityType.ENDERMAN, 2.6, 0, Organ.BRAIN), new Aim(EntityType.ZOMBIE, 1.8, 0, Organ.BRAIN)}) {
			Mob mob = helper.spawnWithNoFreeWill(aim.type, new Vec3(3.5, 2, 3.5));
			for (float yaw : new float[] {0, 130}) {
				face(mob, yaw);
				Passage passage = through(mob, new Vec3(0, aim.y, aim.z), FROM_ITS_LEFT);
				check(helper, passage != null && passage.hits(aim.organ), aim + ": " + passage);
			}
			mob.discard();
		}
		Mob zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new Vec3(3.5, 2, 3.5));
		face(zombie, 0);
		check(helper, through(zombie, new Vec3(0.02, 1.25, 0), FROM_BEFORE).organs().stream().allMatch(stretch -> stretch.organ().bone()), "only bones");
		zombie.discard();
		Mob slime = helper.spawnWithNoFreeWill(EntityType.SLIME, new Vec3(3.5, 2, 3.5));
		check(helper, Anatomy.of(slime) == null && Anatomy.passage(slime, Vec3.ZERO, FROM_BEFORE) == null, "nothing is known of slimes");
		slime.discard();
		helper.succeed();
	}

	/** Each organ lies in its part, so that nobody is hit where nothing is seen. */
	@GameTest
	public void everythingIsInside(GameTestHelper helper) {
		var all = helper.getLevel().registryAccess().lookupOrThrow(Anatomy.REGISTRY);
		check(helper, all.size() >= 32, "all are loaded: " + all.keySet());
		all.entrySet().forEach(entry -> entry.getValue().parts().forEach(part -> part.inside().forEach(inside -> {
			for (int axis = 0; axis < 3; axis++) {
				check(helper, inside.box().from().get(axis) >= part.box().from().get(axis) - 0.01 && inside.box().to().get(axis) <= part.box().to().get(axis) + 0.01 && inside.box().from().get(axis) < inside.box().to().get(axis),
						entry.getKey().location() + " " + part.part() + " " + inside);
			}
		})));
		check(helper, all.keySet().stream().allMatch(id -> id.getNamespace().equals(Malady.ID)), "ids");
		helper.succeed();
	}

	@GameTest
	public void arrowsHitWhereTheyHit(GameTestHelper helper) {
		ServerPlayer player = ApiGameTests.player(helper, 2.5);
		face(player, 0);
		double[][] at = {{0, 1.6}, {0, 1}, {0.12, 0.3}, {-0.12, 0.3}};
		BodyPart[] parts = {BodyPart.HEAD, BodyPart.TORSO, BodyPart.LEFT_LEG, BodyPart.RIGHT_LEG};
		for (int i = 0; i < at.length; i++) {
			Vec3 place = player.position().add(at[i][0], at[i][1], 0.3);
			Arrow arrow = new Arrow(helper.getLevel(), place.x, place.y, place.z, new ItemStack(Items.ARROW), null);
			arrow.setDeltaMovement(0, 0, -2);
			player.invulnerableTime = 0;
			player.hurtServer(helper.getLevel(), helper.getLevel().damageSources().arrow(arrow, null), 3);
			Injury last = Health.injuries(player).list().getLast();
			check(helper, last.part() == parts[i] && last.care().lodged(), parts[i] + ": " + last);
		}
		ApiGameTests.remove(player);
		helper.succeed();
	}
}
