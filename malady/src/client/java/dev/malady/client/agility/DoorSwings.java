package dev.malady.client.agility;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.agility.Doors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Doors swing on their hinges instead of being open at once, whoever opens them. Only seen: for everything else they are open or closed as ever. */
public final class DoorSwings {
	private static final float BY_HAND = 7;
	/** The shoulder is there a moment later, and then it is quick. */
	private static final float HIT = 1.5f;
	private static final float BURST = 3.5f;
	/** Others are seen where they were a moment ago: their door waits for them, but not for longer than this. */
	private static final int WAITS = 5;
	/** The arm and the head go so far ahead of the body, see {@link DoorHands}. */
	private static final double AHEAD = 0.5;
	/** Drawn a little longer, until it is in the picture of its chunk again. */
	private static final int OVERLAP = 3;
	/** The hand still wants to know where the handle is. */
	private static final int REMEMBERED = 10;
	/** From the hinge to the handle, in blocks. */
	private static final float HANDLE = 0.74f;

	private static final class Swing {
		private final BlockState closed;
		private final boolean opens;
		private final int since;
		/** How open it was before: it may be turned around on its way. */
		private final float from;
		private final Vec3 hinge;
		private final Vec3 leaf;
		private final float turn;
		private volatile boolean done;
		private boolean burst;
		/** When the shoulder is there, in ticks after it was opened. */
		private float hit = HIT;

		private Swing(BlockState closed, boolean opens, int since, float from, Vec3 hinge, Vec3 leaf, float turn) {
			this.closed = closed;
			this.opens = opens;
			this.since = since;
			this.from = from;
			this.hinge = hinge;
			this.leaf = leaf;
			this.turn = turn;
		}

		private float length() {
			return burst ? hit + BURST : BY_HAND;
		}

		/** How open it is, 0 to 1. */
		private float open(float now) {
			float at = burst ? Mth.clamp((now - since - hit) / BURST, 0, 1) : Mth.clamp((now - since) / BY_HAND, 0, 1);
			return Mth.lerp(burst ? 1 - (1 - at) * (1 - at) : (float) Mth.smoothstep(at), from, opens ? 1 : 0);
		}
	}

	/** Also read by the threads that draw chunks. */
	private static final Map<BlockPos, Swing> SWINGS = new ConcurrentHashMap<>();
	private static int ticks;

	private DoorSwings() {
	}

	static void clear() {
		SWINGS.clear();
	}

	/** Before its chunk is drawn again. */
	public static void changed(Level level, BlockPos pos, BlockState before, BlockState after) {
		if (!(after.getBlock() instanceof DoorBlock) || before.getBlock() != after.getBlock()) {
			SWINGS.remove(pos);
			return;
		}
		boolean opens = after.getValue(DoorBlock.OPEN);
		if (before.getValue(DoorBlock.OPEN) == opens || before.getValue(DoorBlock.FACING) != after.getValue(DoorBlock.FACING) || before.getValue(DoorBlock.HINGE) != after.getValue(DoorBlock.HINGE)) {
			return;
		}
		BlockState closed = after.setValue(DoorBlock.OPEN, false);
		var closedShape = closed.getShape(level, pos);
		var openShape = after.setValue(DoorBlock.OPEN, true).getShape(level, pos);
		if (closedShape.isEmpty() || openShape.isEmpty() || !closedShape.bounds().intersects(openShape.bounds())) {
			return;
		}
		AABB leaf = closedShape.bounds();
		Vec3 hinge = leaf.intersect(openShape.bounds()).getCenter(); // where both are
		Vec3 from = leaf.getCenter().subtract(hinge);
		Vec3 to = openShape.bounds().getCenter().subtract(hinge);
		float turn = from.z * to.x - from.x * to.z > 0 ? Mth.HALF_PI : -Mth.HALF_PI;
		Swing old = SWINGS.get(pos);
		Swing other = SWINGS.get(after.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER ? pos.above() : pos.below());
		int since = other != null && other.opens == opens && ticks - other.since < 5 ? other.since : ticks; // both halves are one
		SWINGS.put(pos.immutable(), new Swing(closed, opens, since, old == null || old.done ? opens ? 0 : 1 : old.open(ticks), hinge, from.multiply(1, 0, 1).normalize(), turn));
	}

	/** Whether a chunk leaves it out. */
	public static boolean hides(BlockPos pos) {
		if (SWINGS.isEmpty()) {
			return false;
		}
		Swing swing = SWINGS.get(pos);
		return swing != null && !swing.done;
	}

	static void tick(Minecraft client) {
		ticks++;
		if (SWINGS.isEmpty()) {
			return;
		}
		for (Player player : client.level.players()) {
			Doors.Touch touch = Doors.of(player);
			if (touch != null && touch.barges() && client.level.getGameTime() - touch.since() < 6) {
				double near = 2.1 * 2.1; // the other leaf as well
				var leaves = SWINGS.entrySet().stream().filter(each -> each.getValue().opens && each.getKey().distSqr(touch.door()) < near && each.getValue().since > ticks - 6).toList();
				boolean arrives = player == client.player || leaves.stream().anyMatch(each -> touches(player, client.level, each.getKey(), each.getValue().closed));
				for (var each : leaves) {
					Swing swing = each.getValue();
					if (player != client.player && !(swing.burst && swing.hit < WAITS)) {
						swing.hit = arrives ? Math.min(ticks - swing.since, WAITS) : WAITS;
					}
					swing.burst = true;
				}
			}
		}
		SWINGS.forEach((pos, swing) -> {
			float age = ticks - swing.since;
			if (!swing.done && age >= swing.length()) {
				swing.done = true;
				client.levelRenderer.setBlocksDirty(pos.getX(), pos.getY(), pos.getZ(), pos.getX(), pos.getY(), pos.getZ());
			}
			if (age > swing.length() + REMEMBERED) {
				SWINGS.remove(pos);
			}
		});
	}

	private static boolean touches(Player player, Level level, BlockPos pos, BlockState closed) {
		var leaf = closed.getShape(level, pos);
		return !leaf.isEmpty() && leaf.bounds().move(pos).inflate(AHEAD, 0, AHEAD).intersects(player.getBoundingBox());
	}

	/** How far a swinging door is open, 0 to 1, or -1 if none swings there. */
	public static float opened(BlockPos pos) {
		Swing swing = SWINGS.get(pos);
		return swing == null ? -1 : swing.open(ticks);
	}

	/** Where the handle is, on the side of someone, or null. */
	static Vec3 handle(BlockPos door, Vec3 seenFrom, float partialTick) {
		Swing swing = SWINGS.get(door);
		if (swing == null) {
			return null;
		}
		Vec3 along = swing.leaf.yRot(swing.turn * swing.open(ticks + partialTick));
		Vec3 out = new Vec3(-along.z, 0, along.x);
		Vec3 hinge = Vec3.atLowerCornerOf(door).add(swing.hinge.x, 0, swing.hinge.z);
		Vec3 handle = hinge.add(along.scale(HANDLE)).add(0, 1, 0);
		return handle.add(out.scale(seenFrom.subtract(hinge).dot(out) > 0 ? 0.17 : -0.17));
	}

	public static void submit(PoseStack poses, Vec3 camera, SubmitNodeCollector collector) {
		Minecraft client = Minecraft.getInstance();
		if (SWINGS.isEmpty() || client.level == null) {
			return;
		}
		float now = ticks + client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		SWINGS.forEach((pos, swing) -> {
			if (now - swing.since > swing.length() + OVERLAP) {
				return;
			}
			poses.pushPose();
			poses.translate(pos.getX() - camera.x + swing.hinge.x, pos.getY() - camera.y, pos.getZ() - camera.z + swing.hinge.z);
			poses.mulPose(new Quaternionf().rotateY(swing.turn * swing.open(now)));
			poses.translate(-swing.hinge.x, 0, -swing.hinge.z);
			collector.submitBlockModel(poses, Sheets.cutoutBlockSheet(), client.getBlockRenderer().getBlockModel(swing.closed), 1, 1, 1, LevelRenderer.getLightColor(client.level, pos), OverlayTexture.NO_OVERLAY, 0);
			poses.popPose();
		});
	}
}
