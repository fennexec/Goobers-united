package dev.grimm.tides.vfx;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * A mark where a projectile ability lands, laid on the real surface instead of a flat disc through the
 * terrain: it spreads across the face that was hit, wraps over edges and up walls and into corners, and
 * stops where the obstacles stop it. It is drawn as dust on the exposed block faces, so nothing of it is
 * inside the ground.
 */
public final class SurfaceMark {

	/** A face of a solid block that borders open air. */
	public record Face(BlockPos pos, Direction side) {}

	private record Active(ServerLevel level, List<Vec3> fill, List<Vec3> rim, DustParticleOptions dust,
			DustParticleOptions edge, long until) {}

	private static final List<Active> ACTIVE = new ArrayList<>();
	private static final int MAX_FACES = 500;

	private SurfaceMark() {}

	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			for (Iterator<Active> it = ACTIVE.iterator(); it.hasNext();) {
				Active mark = it.next();
				long now = mark.level().getGameTime();
				if (now >= mark.until()) {
					it.remove();
					continue;
				}
				if (now % 2 != 0) {
					continue;
				}
				// It thins out as it fades.
				long left = mark.until() - now;
				int keep = left > 10 ? 1 : 2;
				int i = 0;
				for (Vec3 p : mark.fill()) {
					if (i++ % keep == 0) {
						mark.level().sendParticles(mark.dust(), p.x, p.y, p.z, 1, 0, 0, 0, 0);
					}
				}
				for (Vec3 p : mark.rim()) {
					mark.level().sendParticles(mark.edge(), p.x, p.y, p.z, 1, 0, 0, 0, 0);
				}
			}
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> ACTIVE.clear());
	}

	/**
	 * Lay a mark of this radius where something landed at {@code point}. {@code approach} is the way it was
	 * travelling (so that a wall it hit is found before the floor); null means find the floor below.
	 */
	public static void mark(ServerLevel level, Vec3 point, Vec3 approach, double radius, int colour, int ticks) {
		Face start = surfaceAt(level, point, approach);
		if (start == null) {
			return;
		}
		List<Vec3> fill = new ArrayList<>();
		List<Vec3> rim = new ArrayList<>();
		for (Face face : spread(level, start, point, radius)) {
			Vec3 normal = Vec3.atLowerCornerOf(face.side().getUnitVec3i());
			Vec3 centre = Vec3.atCenterOf(face.pos()).add(normal.scale(0.52));
			// Four points on every face, kept inside the radius so that the shape stays round.
			Direction[] axes = tangents(face.side());
			for (int a = -1; a <= 1; a += 2) {
				for (int b = -1; b <= 1; b += 2) {
					Vec3 p = centre.add(Vec3.atLowerCornerOf(axes[0].getUnitVec3i()).scale(a * 0.25))
							.add(Vec3.atLowerCornerOf(axes[1].getUnitVec3i()).scale(b * 0.25));
					double d = p.distanceTo(point);
					if (d <= radius) {
						(d >= radius - 0.45 ? rim : fill).add(p);
					}
				}
			}
		}
		int light = ARGB.color(255, Math.min(255, ((colour >> 16 & 255) + 255) / 2), Math.min(255, ((colour >> 8 & 255) + 255) / 2),
				Math.min(255, ((colour & 255) + 255) / 2));
		ACTIVE.add(new Active(level, fill, rim, new DustParticleOptions(colour, 0.8F), new DustParticleOptions(light & 0xFFFFFF, 1.1F),
				level.getGameTime() + ticks));
	}

	/** The face of the ground or wall that a landing at this point belongs to, or null. */
	public static Face surfaceAt(ServerLevel level, Vec3 point, Vec3 approach) {
		if (approach != null && approach.lengthSqr() > 1.0E-4) {
			Vec3 dir = approach.normalize();
			var hit = level.clip(new ClipContext(point.subtract(dir.scale(0.6)), point.add(dir.scale(0.8)),
					ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty()));
			if (hit != null && hit.getType() == HitResult.Type.BLOCK) {
				return new Face(hit.getBlockPos(), hit.getDirection());
			}
		}
		var down = level.clip(new ClipContext(point.add(0, 0.3, 0), point.add(0, -5, 0), ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty()));
		return down != null && down.getType() == HitResult.Type.BLOCK ? new Face(down.getBlockPos(), down.getDirection()) : null;
	}

	private static boolean solid(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		return state.isCollisionShapeFullBlock(level, pos);
	}

	private static Direction[] tangents(Direction side) {
		return switch (side.getAxis()) {
			case X -> new Direction[] {Direction.UP, Direction.SOUTH};
			case Y -> new Direction[] {Direction.EAST, Direction.SOUTH};
			case Z -> new Direction[] {Direction.UP, Direction.EAST};
		};
	}

	/**
	 * Every exposed face reachable from the start across edges and corners within the radius of the point. A
	 * neighbour across an edge is the flat face next to it, the side of this block if the ground drops away,
	 * or the wall if the ground rises.
	 */
	public static List<Face> spread(ServerLevel level, Face start, Vec3 point, double radius) {
		List<Face> faces = new ArrayList<>();
		Set<Face> seen = new HashSet<>();
		ArrayDeque<Face> queue = new ArrayDeque<>();
		queue.add(start);
		seen.add(start);
		while (!queue.isEmpty() && faces.size() < MAX_FACES) {
			Face face = queue.poll();
			faces.add(face);
			Direction side = face.side();
			for (Direction tangent : Direction.values()) {
				if (tangent.getAxis() == side.getAxis()) {
					continue;
				}
				BlockPos air = face.pos().relative(side);
				Face next;
				if (solid(level, air.relative(tangent))) {
					// The ground rises into a wall.
					next = new Face(air.relative(tangent), tangent.getOpposite());
				} else if (solid(level, face.pos().relative(tangent))) {
					// The same flat surface carries on.
					next = new Face(face.pos().relative(tangent), side);
				} else {
					// The ground drops away: the mark wraps over the edge onto the side of this block.
					next = new Face(face.pos(), tangent);
				}
				if (!seen.contains(next) && Vec3.atCenterOf(next.pos()).add(Vec3.atLowerCornerOf(next.side().getUnitVec3i()).scale(0.5))
						.distanceTo(point) <= radius + 0.6 && exposed(level, next)) {
					seen.add(next);
					queue.add(next);
				}
			}
		}
		return faces;
	}

	/** A face is exposed if its block is solid and the cell in front of it is not. */
	public static boolean exposed(ServerLevel level, Face face) {
		return solid(level, face.pos()) && !solid(level, face.pos().relative(face.side()));
	}
}
