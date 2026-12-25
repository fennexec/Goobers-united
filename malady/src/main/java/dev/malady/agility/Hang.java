package dev.malady.agility;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * A place where a player hangs with both hands on an edge.
 *
 * @param feet where the feet are
 * @param yaw  to the wall
 * @param top  how high the edge is, in the world
 */
public record Hang(Vec3 feet, float yaw, float top) {
	/** From the feet to the edge. */
	public static final float LENGTH = 1.85f;
	/** From the middle of the body to the hands. */
	public static final float AHEAD = 0.4f;
	private static final float REACH = 0.5f;
	/** The edge has to be so far above the feet to be caught. */
	private static final float LOWEST = 1.35f;
	private static final float HIGHEST = 2.15f;
	private static final float HANDS_APART = 0.24f;
	private static final float SPACE_FOR_HANDS = 0.15f;

	/** What a player in the air can hold on to where they look, or null. */
	@Nullable
	public static Hang find(Player player) {
		float yaw = Direction.fromYRot(player.getYRot()).toYRot();
		Vec3 from = player.position();
		double half = player.getDimensions(Pose.STANDING).width() / 2 - 1e-3;
		AABB chest = new AABB(from.x - half, from.y + LOWEST - 0.1, from.z - half, from.x + half, from.y + HIGHEST, from.z + half);
		float contact = -1;
		for (float far = 0; far <= REACH && contact < 0; far += 0.02f) {
			if (!player.level().noCollision(player, chest.move(Move.at(Vec3.ZERO, yaw, far, 0)))) {
				contact = Math.max(0, far - 0.02f);
			}
		}
		if (contact < 0) {
			return null;
		}
		for (float top = Mth.floor((from.y + HIGHEST) * 16) / 16f; top >= from.y + LOWEST; top -= 0.0625f) {
			for (int aside = 0; aside < 7; aside++) { // a little to the side, if only one hand would hold
				Vec3 feet = Move.at(Move.at(from, yaw, contact, 0), yaw + 90, (aside % 2 == 0 ? 0.1f : -0.1f) * ((aside + 1) / 2), 0);
				Hang hang = new Hang(new Vec3(feet.x, top - LENGTH, feet.z), yaw, top);
				if (hang.holds(player)) {
					return hang;
				}
			}
		}
		return null;
	}

	/** Further along the edge, or null where it ends. */
	@Nullable
	public Hang along(Player player, float toTheRight) {
		Hang hang = new Hang(Move.at(feet, yaw + 90, toTheRight, 0), yaw, top);
		return hang.holds(player) ? hang : null;
	}

	/** Between the hands. */
	Vec3 edge() {
		Vec3 ahead = Move.at(feet, yaw, AHEAD, 0);
		return new Vec3(ahead.x, top, ahead.z);
	}

	/** Whether there is an edge for both hands, and room for the body. */
	private boolean holds(Player player) {
		return hand(player, HANDS_APART) && hand(player, -HANDS_APART) && Move.free(player, feet);
	}

	/** Whether a hand finds hold there. */
	public boolean hand(Player player, float toTheRight) {
		Vec3 hand = Move.at(Move.at(feet, yaw, AHEAD, 0), yaw + 90, toTheRight, 0);
		AABB palm = new AABB(hand.x - 0.05, top, hand.z - 0.05, hand.x + 0.05, top, hand.z + 0.05);
		if (player.level().noCollision(player, palm.expandTowards(0, -0.05, 0).move(0, -0.01, 0)) || !player.level().noCollision(player, palm.expandTowards(0, SPACE_FOR_HANDS, 0).move(0, 0.01, 0))) {
			return false;
		}
		BlockPos pos = BlockPos.containing(hand.x, top - 0.03, hand.z); // what holds is seen as well, unlike the upper half of a fence
		VoxelShape shape = player.level().getBlockState(pos).getShape(player.level(), pos);
		return !shape.isEmpty();
	}
}
