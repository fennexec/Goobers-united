package dev.malady.client.hunting;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.malady.Malady;
import dev.malady.hunting.Hunting;
import dev.malady.hunting.Trail;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/** Blood that drips from the wounded and stays on the ground for a while. Only here on the client, and no more than a fixed number. */
public final class Blood {
	private static final ResourceLocation SHEET = Malady.id("textures/entity/blood.png");
	private static final int CELLS = 4;
	/** The cells of the sheet: three splashes, a small drop, a pool, spray with bubbles, bits of food; and one that is plain. */
	private static final int DROP = 3;
	private static final int POOL = 4;
	private static final int FROTH = 5;
	private static final int BITS = 6;
	private static final int PLAIN = 7;

	private static final int MOST_STAINS = 700;
	private static final int MOST_DROPS = 120;
	/** So long it can be followed, in ticks; rain washes it away sooner. */
	private static final int STAYS = 8000;
	private static final int RAIN = 12;
	private static final int DRIES = 2400;
	private static final double SEEN = 48;
	private static final double SEEN_DROPS = 24;
	private static final double GRAVITY = 0.045;

	private static final class Stain {
		final Vec3 at;
		final Direction side;
		/** Half of its sides when it is as large as it gets, and what it looks towards. */
		final Vector3f a;
		final Vector3f b;
		final Vector3f out;
		final int cell;
		final int colour;
		int age;
		int light;

		Stain(Vec3 at, Direction side, float size, float turn, int cell, int colour, int light) {
			this.at = at;
			this.side = side;
			boolean flat = side.getAxis() == Direction.Axis.Y;
			this.out = side.step();
			this.a = new Vector3f(flat ? 1 : 0, flat ? 0 : 1, 0).rotateAxis(turn, out.x, out.y, out.z);
			this.b = new Vector3f(out).cross(a).mul(size);
			this.a.mul(size);
			this.cell = cell;
			this.colour = colour;
			this.light = light;
		}
	}

	private static final class Drop {
		Vec3 before;
		Vec3 at;
		Vec3 speed;
		final Trail.Kind kind;
		final float size;
		int age;

		Drop(Vec3 at, Vec3 speed, Trail.Kind kind, float size) {
			this.before = at;
			this.at = at;
			this.speed = speed;
			this.kind = kind;
			this.size = size;
		}
	}

	private static final Deque<Stain> STAINS = new ArrayDeque<>();
	private static final List<Drop> DROPS = new ArrayList<>();
	private static final RandomSource RANDOM = RandomSource.create();
	/** Dead animals that have their pool already. */
	private static final Set<Entity> LAY = Collections.newSetFromMap(new WeakHashMap<>());
	private static ClientLevel level;

	private Blood() {
	}

	static void tick(Minecraft client) {
		if (client.level != level) {
			level = client.level;
			STAINS.clear();
			DROPS.clear();
			LAY.clear();
		}
		if (level == null || client.isPaused()) {
			return;
		}
		for (Entity entity : level.entitiesForRendering()) {
			Trail trail = entity instanceof LivingEntity ? Hunting.trail(entity) : null;
			if (trail != null && trail.strength() > 0 && !entity.isInvisible()) {
				bleed(entity, trail);
			}
			if (entity instanceof LivingEntity body && body.deathTime >= 20 && Hunting.carcass(body) != null && LAY.add(body)) {
				pool(body);
			}
		}
		DROPS.removeIf(Blood::fall);
		long now = level.getGameTime();
		if (now % 20 == 0) {
			age(20);
		}
	}

	/** The faster the blood comes, the more often; who stands still leaves pools, and an artery spurts with the heart. */
	private static void bleed(Entity body, Trail trail) {
		boolean spurts = trail.kind() == Trail.Kind.ARTERY && body.tickCount % 14 < 3;
		if (!spurts && RANDOM.nextFloat() > trail.strength() * 0.045f || DROPS.size() >= MOST_DROPS) {
			return;
		}
		double wide = body.getBbWidth() * 0.4;
		double angle = RANDOM.nextFloat() * Mth.TWO_PI;
		Vec3 out = new Vec3(Math.cos(angle), 0, Math.sin(angle));
		Vec3 from = body.position().add(out.x * wide, body.getBbHeight() * (0.4 + 0.2 * RANDOM.nextFloat()), out.z * wide);
		double push = spurts ? 0.14 : trail.kind() == Trail.Kind.LUNG ? 0.05 : 0.015;
		Vec3 moved = body.position().subtract(body.xOld, body.yOld, body.zOld);
		DROPS.add(new Drop(from, out.scale(push * (0.5 + RANDOM.nextFloat())).add(moved.scale(0.5)).add(0, spurts ? 0.08 : 0, 0), trail.kind(), 0.6f + 0.09f * trail.strength() + 0.4f * RANDOM.nextFloat()));
	}

	/** Under a dead animal, seen when it has been taken away. */
	private static void pool(LivingEntity body) {
		for (int i = 0; i < 5; i++) {
			double wide = body.getBbWidth() * 0.3;
			Vec3 from = body.position().add((RANDOM.nextFloat() * 2 - 1) * wide, 0.3, (RANDOM.nextFloat() * 2 - 1) * wide);
			BlockHitResult hit = level.clip(new ClipContext(from, from.add(0, -1, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, CollisionContext.empty()));
			if (hit.getType() != HitResult.Type.MISS && hit.getDirection() == Direction.UP && level.getFluidState(hit.getBlockPos()).isEmpty()) {
				add(hit.getLocation(), Direction.UP, (0.2f + 0.15f * RANDOM.nextFloat()) * Math.min(1.3f, body.getBbWidth()), i == 0 ? POOL : RANDOM.nextInt(3), Trail.Kind.MUSCLE.colour());
			}
		}
	}

	/** @return whether it is gone */
	private static boolean fall(Drop drop) {
		drop.before = drop.at;
		drop.speed = drop.speed.scale(0.98).add(0, -GRAVITY, 0);
		Vec3 to = drop.at.add(drop.speed);
		BlockHitResult hit = level.clip(new ClipContext(drop.at, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, CollisionContext.empty()));
		if (hit.getType() == HitResult.Type.MISS) {
			drop.at = to;
			return ++drop.age > 60;
		}
		if (level.getFluidState(hit.getBlockPos()).isEmpty()) {
			Vec3 at = hit.getLocation();
			BlockPos over = BlockPos.containing(at.add(0, 0.01, 0));
			BlockState cover = level.getBlockState(over);
			if (cover.getBlock() instanceof SnowLayerBlock) { // whose lowest layer lets everything through
				at = new Vec3(at.x, Math.max(at.y, over.getY() + cover.getValue(SnowLayerBlock.LAYERS) / 8.0), at.z);
			}
			stain(at, hit.getDirection(), drop);
		}
		return true;
	}

	private static void stain(Vec3 at, Direction side, Drop drop) {
		int cell = drop.kind == Trail.Kind.LUNG && RANDOM.nextFloat() < 0.6f ? FROTH : drop.kind == Trail.Kind.GUTS && RANDOM.nextFloat() < 0.6f ? BITS : RANDOM.nextFloat() < 0.35f ? DROP : RANDOM.nextInt(3);
		float size = (cell == DROP ? 0.09f : 0.16f) * drop.size;
		if (side == Direction.UP) { // where much has fallen already it runs together
			int near = 0;
			for (Iterator<Stain> last = STAINS.descendingIterator(); last.hasNext() && near < 4; ) {
				Stain other = last.next();
				if (other.age > 400) {
					break;
				}
				near += other.at.distanceToSqr(at) < 0.12 ? 1 : 0;
			}
			if (near == 4) {
				if (RANDOM.nextFloat() < 0.7f) {
					return;
				}
				cell = POOL;
				size = 0.3f + 0.15f * RANDOM.nextFloat();
			}
		}
		add(at, side, size, cell, drop.kind.colour());
	}

	private static void add(Vec3 at, Direction side, float size, int cell, int colour) {
		if (STAINS.size() >= MOST_STAINS) {
			STAINS.removeFirst();
		}
		Vec3 out = Vec3.atLowerCornerOf(side.getUnitVec3i());
		at = at.add(out.scale(0.004 + 0.006 * RANDOM.nextFloat())); // not all in one plane
		STAINS.addLast(new Stain(at, side, size, RANDOM.nextFloat() * Mth.TWO_PI, cell, colour, light(at, out)));
	}

	private static int light(Vec3 at, Vec3 out) {
		return LevelRenderer.getLightColor(level, BlockPos.containing(at.add(out.scale(0.1))));
	}

	private static void age(int ticks) {
		boolean rains = level.isRaining();
		for (Iterator<Stain> all = STAINS.iterator(); all.hasNext(); ) {
			Stain stain = all.next();
			Vec3 out = Vec3.atLowerCornerOf(stain.side.getUnitVec3i());
			BlockPos under = BlockPos.containing(stain.at.subtract(out.scale(0.05)));
			stain.age += rains && level.isRainingAt(BlockPos.containing(stain.at.add(out.scale(0.1)))) ? ticks * RAIN : ticks;
			if (stain.age > STAYS || level.isLoaded(under) && level.getBlockState(under).isAir()) {
				all.remove();
			} else {
				stain.light = light(stain.at, out);
			}
		}
	}

	/** With the world. Every frame, so nothing is made anew for each stain. */
	public static void submit(PoseStack poses, Vec3 camera, SubmitNodeCollector collector) {
		if (level == null || STAINS.isEmpty() && DROPS.isEmpty()) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		Quaternionf eyes = new Quaternionf(client.gameRenderer.getMainCamera().rotation());
		// Before all else: a body that one looks through would hide it
		collector.order(-1).submitCustomGeometry(poses, RenderType.entityTranslucent(SHEET), (pose, buffer) -> {
			Vector3f ahead = eyes.transform(new Vector3f(0, 0, -1));
			for (Stain stain : STAINS) {
				float x = (float) (stain.at.x - camera.x);
				float y = (float) (stain.at.y - camera.y);
				float z = (float) (stain.at.z - camera.z);
				if (x * x + y * y + z * z < SEEN * SEEN && x * ahead.x + y * ahead.y + z * ahead.z > -1) {
					stain(pose, buffer, stain, x, y, z);
				}
			}
			for (Drop drop : DROPS) {
				if (drop.at.distanceToSqr(camera) < SEEN_DROPS * SEEN_DROPS) {
					drop(pose, buffer, drop, camera, eyes, partialTick);
				}
			}
		});
	}

	private static void stain(PoseStack.Pose pose, VertexConsumer buffer, Stain stain, float x, float y, float z) {
		// Grows where it falls, gets dark when it dries, and fades
		float grown = Math.min(1, 0.6f + stain.age / 100f);
		float dry = 1 - 0.45f * Math.min(1, stain.age / (float) DRIES);
		int alpha = Mth.clamp((STAYS - stain.age) / 6, 0, 235);
		quad(pose, buffer, x, y, z, stain.a, stain.b, grown, stain.out, stain.cell, alpha << 24 | darker(stain.colour, dry), stain.light);
	}

	private static void drop(PoseStack.Pose pose, VertexConsumer buffer, Drop drop, Vec3 camera, Quaternionf eyes, float partialTick) {
		Vec3 at = drop.before.lerp(drop.at, partialTick).subtract(camera);
		float size = 0.018f * drop.size;
		float longer = 1 + 3 * (float) Math.min(1, Math.abs(drop.speed.y)); // stretched by its fall
		quad(pose, buffer, (float) at.x, (float) at.y, (float) at.z, eyes.transform(new Vector3f(size, 0, 0)), eyes.transform(new Vector3f(0, size * longer, 0)), 1, new Vector3f(0, 1, 0), PLAIN, 0xFF000000 | drop.kind.colour(),
				LevelRenderer.getLightColor(level, BlockPos.containing(drop.at)));
	}

	private static int darker(int colour, float by) {
		return (int) ((colour >> 16 & 255) * by) << 16 | (int) ((colour >> 8 & 255) * by) << 8 | (int) ((colour & 255) * by);
	}

	/** @param a half of one side, and b of the other, before they are scaled */
	private static void quad(PoseStack.Pose pose, VertexConsumer buffer, float x, float y, float z, Vector3f a, Vector3f b, float scale, Vector3f out, int cell, int colour, int light) {
		float u = cell % CELLS / (float) CELLS;
		float v = cell / CELLS / 2f;
		corner(pose, buffer, x, y, z, a, b, -scale, scale, out, u, v, colour, light);
		corner(pose, buffer, x, y, z, a, b, -scale, -scale, out, u, v + 0.5f, colour, light);
		corner(pose, buffer, x, y, z, a, b, scale, -scale, out, u + 1f / CELLS, v + 0.5f, colour, light);
		corner(pose, buffer, x, y, z, a, b, scale, scale, out, u + 1f / CELLS, v, colour, light);
	}

	private static void corner(PoseStack.Pose pose, VertexConsumer buffer, float x, float y, float z, Vector3f a, Vector3f b, float s, float t, Vector3f out, float u, float v, int colour, int light) {
		buffer.addVertex(pose, x + a.x * s + b.x * t, y + a.y * s + b.y * t, z + a.z * s + b.z * t).setColor(colour).setUv(u, v)
				.setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, out.x, out.y, out.z);
	}

	/** For tests. */
	public static int stains() {
		return STAINS.size();
	}
}
