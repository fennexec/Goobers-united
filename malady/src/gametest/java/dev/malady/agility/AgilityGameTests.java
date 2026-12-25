package dev.malady.agility;

import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Trauma;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** What can be vaulted, climbed and crawled through, and by whom. The movement itself is in the pictures: only a real client moves. */
public final class AgilityGameTests {
	private static void check(GameTestHelper helper, boolean ok, String message) {
		helper.assertTrue(ok, Component.literal(message));
	}

	private static ServerPlayer player(GameTestHelper helper, double x, double z, float yaw) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
		player.setNoGravity(true);
		Vec3 at = helper.absoluteVec(new Vec3(x, 2, z));
		player.snapTo(at.x, at.y, at.z, yaw, 0);
		return player;
	}

	private static void remove(ServerPlayer player) {
		player.level().getServer().getPlayerList().remove(player);
	}

	private static void floorAndRow(GameTestHelper helper, Block row, int high) {
		for (int x = 0; x < 8; x++) {
			for (int z = 0; z < 8; z++) {
				helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
			}
			for (int y = 0; y < high; y++) {
				helper.setBlock(new BlockPos(x, 2 + y, 3), row);
			}
		}
	}

	@GameTest
	public void whatIsVaulted(GameTestHelper helper) {
		ServerPlayer player = player(helper, 3.5, 2, 0);
		check(helper, Move.find(player, true) == null, "nothing there");
		floorAndRow(helper, Blocks.STONE, 1);
		Move block = Move.find(player, true);
		check(helper, block != null && block.kind() == Move.Kind.VAULT && Math.abs(block.lift() - 1) < 0.1, "a block: " + block);
		Vec3 end = block.at(block.ticks());
		check(helper, end.z > helper.absoluteVec(new Vec3(0, 0, 4.25)).z, "all the way over: " + end);
		check(helper, Move.find(player, false) == null, "a block is jumped onto without running");
		floorAndRow(helper, Blocks.OAK_FENCE, 1);
		Move fence = Move.find(player, true);
		check(helper, fence != null && fence.kind() == Move.Kind.VAULT && Math.abs(fence.lift() - 1.5) < 0.1 && fence.top() == 1, "a fence: " + fence);
		player.setYRot(25);
		check(helper, Move.find(player, true) != null, "at an angle");
		player.setYRot(180);
		check(helper, Move.find(player, true) == null, "not behind one");
		player.setYRot(0);
		helper.setBlock(new BlockPos(3, 4, 3), Blocks.STONE);
		check(helper, Move.find(player, true) == null, "no room above it");
		helper.setBlock(new BlockPos(3, 4, 3), Blocks.AIR);
		floorAndRow(helper, Blocks.STONE_SLAB, 1);
		check(helper, Move.find(player, true) == null, "a slab is a step");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void whatIsClimbed(GameTestHelper helper) {
		ServerPlayer player = player(helper, 3.5, 2.5, 20);
		floorAndRow(helper, Blocks.STONE, 2);
		for (boolean running : new boolean[] {true, false}) {
			Move wall = Move.find(player, running);
			check(helper, wall != null && wall.kind() == Move.Kind.CLIMB && Math.abs(wall.lift() - 2) < 0.1 && wall.yaw() == 0, "two blocks: " + wall);
			Vec3 end = wall.at(wall.ticks());
			check(helper, !player.level().noCollision(player.getDimensions(Pose.STANDING).makeBoundingBox(end.subtract(0, 0.1, 0))), "stands on it: " + end);
		}
		floorAndRow(helper, Blocks.STONE, 3);
		check(helper, Move.find(player, true) == null, "three are too high");
		floorAndRow(helper, Blocks.AIR, 3);
		floorAndRow(helper, Blocks.STONE, 2);
		helper.setBlock(new BlockPos(3, 5, 3), Blocks.STONE);
		check(helper, Move.find(player, false) == null, "no room to stand on it");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void whatIsHeldOnTo(GameTestHelper helper) {
		floorAndRow(helper, Blocks.STONE, 3);
		ServerPlayer player = player(helper, 3.5, 2.4, 10);
		double floor = player.getY();
		check(helper, Hang.find(player) == null, "too high from the ground");
		player.setPos(player.getX(), floor + 1.1, player.getZ());
		Hang hang = Hang.find(player);
		check(helper, hang != null && Math.abs(hang.top() - floor - 3) < 0.01 && hang.yaw() == 0, "three blocks: " + hang);
		player.setPos(hang.feet());
		Move up = Move.pull(player, hang);
		check(helper, up != null && Math.abs(up.at(up.ticks()).y - floor - 3) < 0.1, "up: " + up);
		check(helper, !Agility.start(player, up), "only who hangs pulls up");
		Hang end = hang;
		int steps = 0;
		for (Hang next = hang; next != null && steps < 200; next = next.along(player, 0.05f), steps++) {
			end = next;
		}
		check(helper, steps > 40 && steps < 200, "along to the end of the wall: " + steps);
		Agility.hang(player, new HangPayload(HangPayload.Action.CATCH, 0, hang.top()));
		check(helper, Agility.hanging(player) != null && Agility.start(player, up) && Agility.hanging(player) == null, "hangs, and then not any more");
		helper.setBlock(new BlockPos(3, 6, 3), Blocks.STONE);
		check(helper, Hang.find(player) != null && Move.pull(player, hang) == null, "a gap for the hands only");
		helper.setBlock(new BlockPos(3, 5, 3), Blocks.STONE);
		check(helper, Move.pull(player, hang) == null && hang.along(player, 0) == null, "no edge");
		Trauma.injure(player, Injury.fresh(InjuryType.BROKEN_BONE, BodyPart.RIGHT_ARM, 80));
		check(helper, !Agility.canHang(player, true), "a broken arm holds nobody");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void whoIsAble(GameTestHelper helper) {
		floorAndRow(helper, Blocks.STONE, 2);
		ServerPlayer player = player(helper, 3.5, 2.5, 0);
		Move wall = Move.find(player, false);
		check(helper, Agility.able(player, Move.Kind.CLIMB), "anyone healthy");
		check(helper, !Agility.start(player, new Move(Move.Kind.CLIMB, wall.from().add(9, 0, 0), 0, wall.contact(), wall.lift(), wall.top(), wall.end())), "not from somewhere else");
		check(helper, !Agility.start(player, new Move(Move.Kind.CLIMB, wall.from(), 0, wall.contact(), 40, 40, wall.end())), "not as high as that");
		check(helper, Agility.start(player, wall) && Agility.of(player) != null && !Agility.start(player, wall), "one at a time");
		Bodies.update(player, body -> body.with(BodyStat.STAMINA, 3));
		check(helper, !Agility.able(player, Move.Kind.CLIMB) && !Agility.able(player, Move.Kind.VAULT), "out of breath");
		Bodies.update(player, body -> body.with(BodyStat.STAMINA, 100));
		Trauma.injure(player, Injury.fresh(InjuryType.BROKEN_BONE, BodyPart.LEFT_ARM, 80));
		check(helper, !Agility.able(player, Move.Kind.CLIMB) && Agility.able(player, Move.Kind.VAULT), "a broken arm");
		remove(player);
		helper.succeed();
	}

	@GameTest(maxTicks = 80)
	public void sliding(GameTestHelper helper) {
		floorAndRow(helper, Blocks.AIR, 1);
		ServerPlayer player = player(helper, 3.5, 2.5, 0);
		Agility.slide(player, new SlidePayload(true, 0, true));
		check(helper, Agility.sliding(player) == null, "not in the air");
		player.setOnGround(true);
		Agility.slide(player, new SlidePayload(true, 0, true));
		check(helper, Agility.sliding(player) != null && player.getPose() == Pose.SWIMMING && player.getBbHeight() < 0.7, "low at once: " + player.getPose());
		Agility.slide(player, new SlidePayload(false, 0, true));
		player.doTick();
		check(helper, Agility.sliding(player) == null && player.getPose() == Pose.STANDING, "up again: " + player.getPose());
		player.setOnGround(true);
		Bodies.update(player, body -> body.with(BodyStat.STAMINA, 1));
		check(helper, !Agility.canSlide(player), "out of breath");
		Bodies.update(player, body -> body.with(BodyStat.STAMINA, 100));
		Agility.slide(player, new SlidePayload(true, 0, false));
		check(helper, Agility.sliding(player) != null, "once more");
		helper.runAfterDelay(Agility.SLIDE_TICKS + 12, () -> { // a client that never says that it is over
			check(helper, Agility.sliding(player) == null, "it ends");
			remove(player);
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 60)
	public void crawling(GameTestHelper helper) {
		floorAndRow(helper, Blocks.AIR, 1);
		ServerPlayer player = player(helper, 3.5, 2.5, 0);
		Agility.crawl(player, true);
		player.doTick();
		check(helper, Agility.crawls(player) && player.getPose() == Pose.SWIMMING && player.getBbHeight() < 0.7 && !Agility.able(player, Move.Kind.VAULT), "down: " + player.getPose());
		Agility.crawl(player, false);
		player.doTick();
		check(helper, player.getPose() == Pose.STANDING, "up again");
		Agility.crawl(player, true);
		player.getAbilities().flying = true;
		helper.runAfterDelay(3, () -> {
			check(helper, !Agility.crawls(player), "nobody crawls in the air");
			remove(player);
			helper.succeed();
		});
	}

	/** A jog is Minecraft's sprint, a sprint is faster and costs more. */
	@GameTest
	public void paces(GameTestHelper helper) {
		ServerPlayer player = player(helper, 3.5, 2, 0);
		double walk = player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
		player.setSprinting(true);
		Pace.update(player, false);
		check(helper, Pace.jogs(player) && Math.abs(speed(player) / walk - 1.3) < 1e-3, "jogs");
		float jog = Pace.effort(player);
		Pace.update(player, true);
		check(helper, Pace.sprints(player) && Math.abs(speed(player) / walk - 1.625) < 1e-3 && Pace.effort(player) > 2 * jog, "sprints");
		player.setSprinting(false);
		Pace.update(player, true);
		check(helper, !Pace.sprints(player) && speed(player) == walk, "walks");
		helper.succeed();
	}

	private static double speed(ServerPlayer player) {
		return player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
	}
}
