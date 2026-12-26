package dev.bellum.ballistics;

import dev.bellum.Bellum;
import dev.bellum.gun.Cartridge;
import dev.bellum.net.ImpactS2C;
import dev.bellum.wound.BulletWounds;
import dev.malady.anatomy.Anatomy;
import dev.malady.anatomy.Passage;
import dev.malady.api.Health;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One bullet on its way. It is no entity: each tick its whole way is followed from one thing it meets to the next. */
final class Bullet {
	/** 9.81 m/s² in blocks a tick². */
	private static final double GRAVITY = 9.81 / 400;
	private static final int LIVES = 60;
	/** With fewer joules it falls down. */
	private static final double SPENT = 25;
	/** The part of its speed that water takes on each block. */
	private static final double IN_WATER = 1.6;
	private static final int MOST_HITS_A_TICK = 24;
	/** How far heads, arms and whoever lies reach out of the box that Minecraft gives them. */
	private static final double REACH = 1.3;
	/** A body fills about so much of its box. */
	private static final double BOX_IS_BODY = 0.5;
	/** Kills a player, whatever softens it, unless the world has no damage at all. */
	private static final float DEADLY = 900;

	private final ServerLevel level;
	private final ServerPlayer shooter;
	private final Cartridge cartridge;
	private final Map<Entity, Vec3> behind;
	private final double search;
	private final Set<Entity> met = new HashSet<>();
	private Vec3 at;
	private Vec3 speed;
	private int age;
	private int ricochets;
	private boolean wet;

	/** @param behind how far from their real places those stand that the shooter sees */
	Bullet(ServerPlayer shooter, Cartridge cartridge, Vec3 at, Vec3 speed, Map<Entity, Vec3> behind) {
		this.level = shooter.level();
		this.shooter = shooter;
		this.cartridge = cartridge;
		this.at = at;
		this.speed = speed;
		this.behind = behind;
		this.search = 1.5 + behind.values().stream().mapToDouble(Vec3::length).max().orElse(0);
		this.wet = level.getFluidState(BlockPos.containing(at)).is(FluidTags.WATER);
	}

	private double energy() {
		return cartridge.energy(speed.length());
	}

	private void energy(double joules) {
		speed = speed.normalize().scale(cartridge.speed(joules));
	}

	/** @return whether it flies on */
	boolean tick() {
		double left = 1; // of this tick
		for (int i = 0; i < MOST_HITS_A_TICK && left > 1.0E-4; i++) {
			if (energy() < SPENT) {
				return false;
			}
			Vec3 to = at.add(speed.scale(left));
			if (wet) { // slows down so fast that it goes in short steps
				to = at.add(speed.normalize().scale(Math.min(0.25, speed.length() * left)));
			}
			if (!level.isInWorldBounds(BlockPos.containing(at)) && speed.y < 0 || !level.hasChunkAt(BlockPos.containing(to))) { // below the world is no reason to stop: there is ground before it
				return false;
			}
			BlockHitResult block = level.clip(new ClipContext(at, to, ClipContext.Block.COLLIDER, wet ? ClipContext.Fluid.NONE : ClipContext.Fluid.WATER, CollisionContext.empty()));
			Vec3 end = block.getType() == HitResult.Type.MISS ? to : block.getLocation();
			Target target = first(at, end);
			Vec3 stop = target != null ? target.in : end;
			double far = at.distanceTo(stop);
			double fast = speed.length();
			left -= far / fast;
			speed = speed.scale(Math.exp(-(wet ? IN_WATER : cartridge.drag()) * far));
			at = stop;
			if (target != null) {
				if (!through(target)) {
					return false;
				}
			} else if (block.getType() != HitResult.Type.MISS) {
				if (!into(block)) {
					return false;
				}
			} else if (wet) {
				wet = level.getFluidState(BlockPos.containing(at)).is(FluidTags.WATER);
			}
		}
		speed = speed.add(0, -GRAVITY, 0);
		return ++age < LIVES;
	}

	// ------------------------------------------------------------------ bodies

	/** @param passage what lies on its way, or null if nothing is known about such a body */
	private record Target(Entity entity, Vec3 in, Vec3 out, AABB box, Passage passage) {
	}

	private Target first(Vec3 from, Vec3 to) {
		Target first = null;
		double nearest = Double.MAX_VALUE;
		Vec3 way = to.subtract(from).normalize();
		for (Entity entity : level.getEntities(shooter, new AABB(from, to).inflate(search), entity -> !entity.isSpectator() && entity.isPickable() && !met.contains(entity))) {
			AABB box = entity.getBoundingBox().move(behind.getOrDefault(entity, Vec3.ZERO));
			if (entity instanceof LivingEntity living && box.inflate(REACH).clip(from, to).isEmpty() && !box.inflate(REACH).contains(from)) {
				continue;
			}
			if (entity instanceof LivingEntity living) { // its real shape, with nothing hit beside a neck or between two legs
				Vec3 moved = box.getMinPosition().subtract(entity.getBoundingBox().getMinPosition());
				Passage passage = Anatomy.passage(living, from.subtract(moved), way);
				if (passage != null) {
					double far = passage.in();
					if (!passage.missed() && far <= from.distanceTo(to) && far * far < nearest) {
						nearest = far * far;
						first = new Target(entity, from.add(way.scale(far)), from.add(way.scale(passage.out())), box, passage);
					}
					continue;
				}
			}
			Vec3 in = box.contains(from) ? from : box.clip(from, to).orElse(null);
			if (in == null || in.distanceToSqr(from) >= nearest) {
				continue;
			}
			nearest = in.distanceToSqr(from);
			first = new Target(entity, in, box.clip(in.add(way.scale(20)), in).orElse(in), box, null);
		}
		return first;
	}

	private boolean through(Target target) {
		met.add(target.entity);
		if (target.passage != null) {
			return through((LivingEntity) target.entity, target);
		}
		double before = energy();
		double thick = Math.max(0.1, target.in.distanceTo(target.out)) * BOX_IS_BODY;
		double after = before - thick * cartridge.inBody();
		double given = before - Math.max(0, after);
		if (after < SPENT) {
			after = 0;
			given = before;
		}
		float damage = (float) given / Bullets.JOULES_PER_DAMAGE;
		if (target.entity instanceof LivingEntity living) {
			double height = (target.in.y - target.box.minY) / target.box.getYsize();
			boolean head = height > living.getEyeHeight() / living.getBbHeight() - 0.12 && living.getBbHeight() > 1;
			if (head) {
				damage *= Bullets.HEAD;
			}
		}
		target.entity.hurtServer(level, new BulletSource(level, shooter, target.in, cartridge, null), damage);
		send(ImpactS2C.Kind.FLESH, target.in, speed.normalize().scale(-1), BlockPos.containing(target.in), null);
		if (after <= 0) {
			return false;
		}
		at = target.out;
		energy(after);
		return true;
	}

	/** A body of which it is known what is where. */
	private boolean through(LivingEntity body, Target target) {
		Track track = Track.of(body, target.passage, cartridge, energy(), SPENT, level.getRandom());
		float damage = (float) (track.given() + track.blow()) / Bullets.JOULES_PER_DAMAGE;
		Vec3 way = speed.normalize();
		if (!(body instanceof ServerPlayer player)) {
			if (!track.parts().isEmpty()) {
				Vec3 moved = target.box.getMinPosition().subtract(body.getBoundingBox().getMinPosition()); // since the shooter saw it
				damage = Health.struck(body, shooter, track.passage(), target.in.subtract(way.scale(target.passage.in())).subtract(moved), way, damage);
			}
		} else if (Health.deadly(player, track.passage())) {
			damage = DEADLY;
		}
		body.hurtServer(level, new BulletSource(level, shooter, target.in, cartridge, track), damage);
		send(track.stopped() == null || !track.parts().isEmpty() ? ImpactS2C.Kind.FLESH : ImpactS2C.Kind.ARMOR, target.in, way.scale(-1), BlockPos.containing(target.in), null);
		if (track.after() <= 0) {
			return false;
		}
		send(ImpactS2C.Kind.FLESH, target.out, way, BlockPos.containing(target.out), null);
		at = target.out;
		energy(track.after());
		if (track.parts().stream().anyMatch(hole -> !hole.broken().isEmpty())) { // bones turn it aside
			RandomSource random = level.getRandom();
			speed = way.add(new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).scale(0.06)).normalize().scale(speed.length());
		}
		return true;
	}

	// ------------------------------------------------------------------ blocks

	private boolean into(BlockHitResult hit) {
		BlockPos pos = hit.getBlockPos();
		BlockState state = level.getBlockState(pos);
		Vec3 way = speed.normalize();
		Vec3 out = Vec3.atLowerCornerOf(hit.getDirection().getUnitVec3i());
		VoxelShape shape = state.getCollisionShape(level, pos);
		BlockHitResult solid = shape.isEmpty() ? null : shape.clip(at.subtract(way.scale(0.01)), at.add(way.scale(0.01)), pos);
		if (solid == null && state.getFluidState().is(FluidTags.WATER)) {
			send(ImpactS2C.Kind.SPLASH, at, out, pos, state);
			wet = true;
			at = at.add(way.scale(0.01));
			return true;
		}
		Material material = Material.of(state);
		RandomSource random = level.getRandom();
		double flat = Math.toDegrees(Math.asin(Mth.clamp(-way.dot(out), 0, 1)));
		if (flat < material.ricochet() && ricochets < 3 && random.nextDouble() > flat / material.ricochet() * 0.7) {
			ricochets++;
			send(ImpactS2C.Kind.RICOCHET, at, out, pos, state);
			Vec3 away = way.subtract(out.scale(2 * way.dot(out))).add(new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).scale(0.05));
			if (away.dot(out) < 0.02) {
				away = away.add(out.scale(0.05));
			}
			speed = away.normalize().scale(speed.length() * 0.78);
			at = at.add(out.scale(0.01));
			met.clear();
			return true;
		}
		send(ImpactS2C.Kind.HIT, at, out, pos, state);
		if (material == Material.STONE || material == Material.METAL || material == Material.WOOD) {
			BulletWounds.splinters(level, at.add(out.scale(0.1)), (float) (energy() / cartridge.energy(cartridge.speed())));
		}
		if (material == Material.GLASS && level.getGameRules().getBoolean(Bellum.SHOTS_BREAK_GLASS) && shooter.mayInteract(level, pos)) {
			// As destroyBlock does, but without Minecraft's particles: players see shards instead
			level.setBlock(pos, level.getFluidState(pos).createLegacyBlock(), net.minecraft.world.level.block.Block.UPDATE_ALL);
			level.gameEvent(net.minecraft.world.level.gameevent.GameEvent.BLOCK_DESTROY, pos, net.minecraft.world.level.gameevent.GameEvent.Context.of(shooter, state));
			level.playSound(null, pos, state.getSoundType().getBreakSound(), net.minecraft.sounds.SoundSource.BLOCKS, 1, state.getSoundType().getPitch() * 0.8F);
			energy(energy() - 30);
			at = at.add(way.scale(0.01));
			return true;
		}
		// Straight on through the shape, however many parts it has
		double thick = 0;
		Vec3 inside = at;
		Vec3 exit = at;
		for (AABB part : inWay(shape, pos, inside, way)) {
			Vec3 a = part.contains(inside.add(way.scale(0.001))) ? inside : part.clip(inside, inside.add(way.scale(2))).orElse(null);
			Vec3 b = part.clip(inside.add(way.scale(3)), inside).orElse(null);
			if (a != null && b != null) {
				thick += a.distanceTo(b);
				exit = b.distanceToSqr(inside) > exit.distanceToSqr(inside) ? b : exit;
			}
		}
		double after = energy() - Math.max(0.02, thick) * material.resistance() * cartridge.inWalls();
		if (after < SPENT) {
			return false;
		}
		energy(after);
		at = exit.add(speed.normalize().scale(0.002));
		send(ImpactS2C.Kind.EXIT, exit, nearestSide(exit, pos, way), pos, state);
		return true;
	}

	private static List<AABB> inWay(VoxelShape shape, BlockPos pos, Vec3 from, Vec3 way) {
		List<AABB> parts = new ArrayList<>();
		for (AABB part : shape.toAabbs()) {
			AABB there = part.move(pos);
			if (there.inflate(1.0E-4).clip(from.subtract(way.scale(0.01)), from.add(way.scale(3))).isPresent()) {
				parts.add(there);
			}
		}
		return parts;
	}

	/** Out of which side it came: the one it flies through most straightly. */
	private static Vec3 nearestSide(Vec3 exit, BlockPos pos, Vec3 way) {
		Vec3 best = way;
		double least = Double.MAX_VALUE;
		for (Direction side : Direction.values()) {
			Vec3 out = Vec3.atLowerCornerOf(side.getUnitVec3i());
			if (out.dot(way) <= 0) {
				continue;
			}
			double in = side.getAxis().choose(exit.x, exit.y, exit.z) * 16;
			double off = Math.abs(in - Math.round(in)) - out.dot(way) * 1.0E-3; // it lies on a sixteenth
			if (off < least) {
				least = off;
				best = out;
			}
		}
		return best;
	}

	private void send(ImpactS2C.Kind kind, Vec3 place, Vec3 out, BlockPos pos, BlockState state) {
		Bullets.tell(level, new ImpactS2C(kind, place, out, pos, state == null ? 0 : net.minecraft.world.level.block.Block.getId(state)));
	}
}
