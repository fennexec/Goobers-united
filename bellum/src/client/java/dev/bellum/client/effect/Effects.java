package dev.bellum.client.effect;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.bellum.Bellum;
import dev.bellum.ballistics.Material;
import dev.bellum.client.gun.GunClient;
import dev.bellum.client.gun.HandlingClient;
import dev.bellum.client.model.Geometry;
import dev.bellum.client.model.Models;
import dev.bellum.gun.BellumSounds;
import dev.bellum.gun.Cartridge;
import dev.bellum.net.ImpactS2C;
import dev.bellum.net.ShotS2C;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** What shots leave to be seen and heard: flame, streaks, cases, holes and dust. None of it is known to the server, and each kind has a limit. */
public final class Effects {
	private static final ResourceLocation STREAK = Bellum.id("textures/effect/streak.png");
	private static final int MOST_HOLES = 200;
	private static final int MOST_CASES = 120;
	private static final int HOLE_TICKS = 1200;
	private static final int CASE_TICKS = 700;
	private static final double SEEN = 64;
	/** Blocks a tick. */
	private static final double SOUND = 343 / 20.0;

	private static final class Streak {
		private Vec3 at;
		private Vec3 before;
		private Vec3 speed;
		private final float drag;
		private final boolean others;
		private int age;
		private boolean heard;
		private boolean ends;

		private Streak(Vec3 at, Vec3 speed, float drag, boolean others) {
			this.at = this.before = at;
			this.speed = speed;
			this.drag = drag;
			this.others = others;
		}
	}

	private static final class Case {
		private Vec3 at;
		private Vec3 before;
		private Vec3 speed;
		private final Vector3f turn = new Vector3f();
		private final Vector3f turnBefore = new Vector3f();
		private final Vector3f spin;
		private int age;
		private int bounces;

		private Case(Vec3 at, Vec3 speed, Vector3f spin) {
			this.at = this.before = at;
			this.speed = speed;
			this.spin = spin;
		}
	}

	private static final class Hole {
		private final Vec3 at;
		private final Vec3 out;
		private final BlockPos pos;
		private final BlockState state;
		private final float turn;
		private final int cell;
		private final float size;
		private final int colour;
		private int age;

		private Hole(Vec3 at, Vec3 out, BlockPos pos, BlockState state, float turn, int cell, float size, int colour) {
			this.at = at;
			this.out = out;
			this.pos = pos;
			this.state = state;
			this.turn = turn;
			this.cell = cell;
			this.size = size;
			this.colour = colour;
		}
	}

	private record Flame(Player shooter, Vec3 at, int tick) {
	}

	private static final List<Streak> STREAKS = new ArrayList<>();
	private static final Deque<Case> CASES = new ArrayDeque<>();
	private static final Deque<Hole> HOLES = new ArrayDeque<>();
	private static final List<Flame> FLAMES = new ArrayList<>();
	/** Where one's own gun was drawn last, in the world: the muzzle and the opening for the cases, and where that looks. */
	private static Vec3 ownMuzzle;
	private static Vec3 ownPort;
	private static Vec3 ownAside;
	/** A barrel that has just fired smokes on for so many ticks. */
	private static int smokes;
	private static ClientLevel level;

	private Effects() {
	}

	// ------------------------------------------------------------------ shots

	/** From the gun before one's eyes. */
	public static void ownGun(Vec3 muzzle, Vec3 port, Vec3 aside) {
		ownMuzzle = muzzle;
		ownPort = port;
		ownAside = aside;
	}

	public static void ownShot(Player player, Cartridge cartridge, Vec3 way, boolean stuck) {
		boolean own = Minecraft.getInstance().options.getCameraType().isFirstPerson() && ownMuzzle != null;
		Vec3 muzzle = own ? ownMuzzle : muzzle(player, way);
		STREAKS.add(new Streak(muzzle.add(way.scale(1.5)), way.scale(cartridge.speed()), cartridge.drag(), false));
		if (!own) { // else the gun draws its own flame
			FLAMES.add(new Flame(player, muzzle, player.tickCount));
		}
		smoke(player, muzzle, way);
		smokes = 26;
		if (!stuck) {
			eject(player, way, own);
		}
	}

	/** One that was stuck, at last. */
	public static void caseOut(Player player) {
		boolean own = player == Minecraft.getInstance().player && Minecraft.getInstance().options.getCameraType().isFirstPerson() && ownPort != null;
		eject(player, player.getLookAngle(), own);
	}

	public static void othersShot(ShotS2C shot) {
		Minecraft client = Minecraft.getInstance();
		if (client.level == null || client.player == null) {
			return;
		}
		Vec3 way = shot.speed().normalize();
		double far = client.gameRenderer.getMainCamera().getPosition().distanceTo(shot.from());
		int late = (int) (far / SOUND);
		if (far < 80) {
			hear(BellumSounds.SHOT, shot.from(), 1.5f, late);
		}
		if (far > 28) { // one goes over into the other
			hear(BellumSounds.SHOT_FAR, shot.from(), (float) Mth.clamp((far - 28) / 40, 0.15, 1) * (float) Mth.clamp(1.4 - far / 200, 0.2, 1), late);
		}
		STREAKS.add(new Streak(shot.from().add(way.scale(1.5)), shot.speed(), shot.cartridge().drag(), true));
		if (client.level.getEntity(shot.shooter()) instanceof Player shooter) {
			HandlingClient.shot(shooter);
			if (far < SEEN) {
				Vec3 muzzle = muzzle(shooter, way);
				FLAMES.add(new Flame(shooter, muzzle, shooter.tickCount));
				smoke(shooter, muzzle, way);
				if (!shot.stuck()) {
					eject(shooter, way, false);
				}
			}
		}
	}

	private static Vec3 beside(Player player, Vec3 way) {
		Vec3 right = way.cross(new Vec3(0, 1, 0));
		right = right.lengthSqr() < 1.0E-4 ? Vec3.ZERO : right.normalize();
		return player.getMainArm() == HumanoidArm.RIGHT ? right : right.scale(-1);
	}

	/** Where the muzzle is, about. */
	private static Vec3 muzzle(Player player, Vec3 way) {
		return player.getEyePosition().add(way.scale(0.95)).add(beside(player, way).scale(GunClient.aims(player) ? 0.04 : 0.13)).add(0, -0.03, 0);
	}

	/** Gas shoots out ahead, stops in the air and drifts away; some grains still burn. */
	private static void smoke(Player player, Vec3 muzzle, Vec3 way) {
		ClientLevel level = level();
		RandomSource random = player.getRandom();
		Vec3 moves = new Vec3(player.getX() - player.xo, 0, player.getZ() - player.zo).scale(0.6);
		for (int i = Particles.count(6); i > 0; i--) {
			Particles.add(level, Particles.SMOKE, 8, muzzle.add(way.scale(0.06 + 0.05 * i)), way.scale(0.05 + 0.05 * i).add(Particles.scatter(random, 0.012)).add(moves))
					.life(13 + random.nextInt(12)).size(0.03 + 0.008 * i, 0.13 + 0.10 * random.nextDouble()).turn(random.nextInt(360), random.nextFloat() * 6 - 3).falls(-0.0012, 0.74).colour(0xD9D6D0, 0.34f);
		}
		for (int i = Particles.count(4); i > 0; i--) {
			Particles.add(level, Particles.SPARK, 1, muzzle, way.scale(0.45 + 0.35 * random.nextDouble()).add(Particles.scatter(random, 0.07))).life(2 + random.nextInt(3)).size(0.012, 0.004).falls(0.02, 0.8).stretched().glows();
		}
	}

	/** The case leaves the opening upwards and to the side, turning over and over, with a little smoke of its own. */
	private static void eject(Player player, Vec3 way, boolean own) {
		RandomSource random = player.getRandom();
		Vec3 side = own ? ownAside : beside(player, way);
		Vec3 from = own ? ownPort : player.getEyePosition().add(way.scale(0.55)).add(side.scale(0.13)).add(0, GunClient.aims(player) ? -0.05 : -0.3, 0);
		Vec3 speed = side.scale(0.085 + 0.04 * random.nextDouble()).add(0, 0.155 + 0.05 * random.nextDouble(), 0).add(way.scale(-0.012 + 0.02 * random.nextGaussian())).add(player.getX() - player.xo, 0, player.getZ() - player.zo);
		if (CASES.size() >= MOST_CASES) {
			CASES.removeFirst();
		}
		Case one = new Case(from, speed, new Vector3f(34 + random.nextFloat() * 26, random.nextFloat() * 50 - 25, 0));
		one.turn.set(-way.y > 0.99 ? 0 : 10, 180 - player.getYRot(), 0);
		one.turnBefore.set(one.turn);
		CASES.add(one);
		for (int i = Particles.count(2); i > 0; i--) {
			Particles.add(level(), Particles.SMOKE, 8, from, speed.scale(0.35).add(Particles.scatter(random, 0.008))).life(9 + random.nextInt(6)).size(0.015, 0.07).turn(random.nextInt(360), 4).falls(-0.001, 0.8).colour(0xD9D6D0, 0.26f);
		}
	}

	private static void hear(SoundEvent sound, Vec3 at, float volume, int late) {
		var instance = new SimpleSoundInstance(sound, SoundSource.PLAYERS, volume, 0.95f + 0.1f * level().getRandom().nextFloat(), RandomSource.create(level().getRandom().nextLong()), at.x, at.y, at.z);
		if (late > 0) {
			Minecraft.getInstance().getSoundManager().playDelayed(instance, late);
		} else {
			Minecraft.getInstance().getSoundManager().play(instance);
		}
	}

	private static ClientLevel level() {
		return Minecraft.getInstance().level;
	}

	// ------------------------------------------------------------------ hits

	public static void impact(ImpactS2C impact) {
		ClientLevel level = level();
		if (level == null) {
			return;
		}
		RandomSource random = level.getRandom();
		Vec3 at = impact.place();
		Vec3 out = impact.out();
		switch (impact.kind()) {
			case FLESH -> {
				for (int i = Particles.count(9); i > 0; i--) {
					Particles.add(level, Particles.DROP + random.nextInt(2), 1, at, out.scale(0.05 + 0.13 * random.nextDouble()).add(Particles.scatter(random, 0.045)).add(0, 0.05, 0)).life(40).size(0.016 + 0.014 * random.nextDouble(), 0.014).falls(0.035, 0.97)
							.colour(0x8E0E10, 1).lands(hit -> stain(hit, random));
				}
				for (int i = Particles.count(3); i > 0; i--) {
					Particles.add(level, Particles.DUST, 8, at.add(out.scale(0.04)), out.scale(0.05).add(Particles.scatter(random, 0.012))).life(6 + random.nextInt(4)).size(0.03, 0.12).turn(random.nextInt(360), 3).falls(0.004, 0.8).colour(0x7C0D0F, 0.55f);
				}
				hear(BellumSounds.HIT_FLESH, at, 0.9f, 0);
			}
			case ARMOR -> {
				for (int i = Particles.count(6); i > 0; i--) {
					Particles.add(level, Particles.SPARK, 1, at, out.scale(0.1 + 0.2 * random.nextDouble()).add(Particles.scatter(random, 0.09))).life(4 + random.nextInt(5)).size(0.016, 0.004).falls(0.03, 0.94).colour(0xFFD08A, 1);
				}
				hear(BellumSounds.HIT_METAL, at, 0.9f, 0);
			}
			case SPLASH -> {
				int water = blend(BiomeColors.getAverageWaterColor(level, BlockPos.containing(at)), 0xFFFFFF, 0.62f);
				Vec3 top = at.add(0, 0.02, 0);
				for (int i = Particles.count(14); i > 0; i--) { // a column, and a crown around it
					boolean middle = i % 3 == 0;
					Particles.add(level, Particles.DROP + random.nextInt(2), 1, top, Particles.scatter(random, middle ? 0.012 : 0.05).multiply(1, 0, 1).add(0, middle ? 0.24 + 0.14 * random.nextDouble() : 0.12 + 0.09 * random.nextDouble(), 0)).life(18 + random.nextInt(8))
							.size(0.02 + 0.02 * random.nextDouble(), 0.012).falls(0.035, 0.97).colour(water, 0.9f);
				}
				for (int i = 0; i < 2; i++) {
					Particles.add(level, Particles.RING, 1, top.add(0, 0.004 * i, 0), Vec3.ZERO).life(12 + 9 * i).size(0.04, 0.34 + 0.24 * i).flat().falls(0, 1).colour(water, 0.7f);
				}
				for (int i = Particles.count(3); i > 0; i--) {
					Particles.add(level, Particles.SMOKE, 8, top, new Vec3(0, 0.05 + 0.04 * random.nextDouble(), 0).add(Particles.scatter(random, 0.012))).life(10).size(0.04, 0.16).turn(random.nextInt(360), 2).falls(0.004, 0.86).colour(water, 0.4f);
				}
				level.playLocalSound(at.x, at.y, at.z, net.minecraft.sounds.SoundEvents.GENERIC_SPLASH, SoundSource.BLOCKS, 0.25f, 1.6f, false);
			}
			default -> block(level, impact, random);
		}
	}

	/** Every material breaks in its own way. */
	private static void block(ClientLevel level, ImpactS2C impact, RandomSource random) {
		Vec3 at = impact.place();
		Vec3 out = impact.out();
		BlockState state = Block.stateById(impact.state());
		Material material = Material.of(state);
		boolean flies = impact.kind() == ImpactS2C.Kind.RICOCHET;
		int own = state.getMapColor(level, impact.pos()).col;
		int cell = 33;
		switch (material) {
			case WOOD -> {
				Chips.burst(level, state, impact.pos(), at, out, 11, 0.13, 0.05f, 1, 0.035f, 0xFFFFFF);
				dust(level, at, out, 3, 0.16, blend(own, 0xE8CFA2, 0.55f), 0.42f, random);
				cell = 32;
			}
			case EARTH -> {
				Chips.burst(level, state, impact.pos(), at, out, 13, 0.15, 0.034f, 0, 0.04f, 0xFFFFFF);
				dust(level, at, out, 5, 0.30, blend(own, 0x8B6B4A, 0.6f), 0.6f, random);
				cell = 35;
			}
			case CLOTH -> {
				Chips.burst(level, state, impact.pos(), at, out, 8, 0.07, 0.03f, 0.8f, 0.008f, 0xFFFFFF);
				dust(level, at, out, 2, 0.14, blend(own, 0xFFFFFF, 0.3f), 0.35f, random);
				cell = 35;
			}
			case LEAVES -> Chips.burst(level, state, impact.pos(), at, out, 10, 0.08, 0.045f, 1, 0.006f, Minecraft.getInstance().getBlockColors().getColor(state, level, impact.pos(), 0) & 0xFFFFFF);
			case GLASS -> {
				for (int i = Particles.count(26); i > 0; i--) {
					Particles.add(level, Particles.SHARD + random.nextInt(2), 1, at.add(Particles.scatter(random, 0.16)), out.scale(0.10 * random.nextDouble()).add(Particles.scatter(random, 0.06)).add(0, 0.03, 0)).life(30 + random.nextInt(30)).size(0.022 + 0.03 * random.nextDouble(), 0.03)
							.turn(random.nextInt(360), random.nextFloat() * 50 - 25).falls(0.035, 0.98).bounces(0.3).colour(0xF4FBFF, 0.9f);
				}
				dust(level, at, out, 2, 0.12, 0xF0F6F8, 0.3f, random);
			}
			case METAL -> {
				sparks(level, at, out, 13, random);
				dust(level, at, out, 1, 0.10, 0x9A9A9A, 0.3f, random);
				cell = 34;
			}
			case STONE -> {
				Chips.burst(level, state, impact.pos(), at, out, 10, 0.17, 0.032f, 0, 0.042f, 0xFFFFFF);
				dust(level, at, out, 5, 0.27, blend(own, 0xD8D4CC, 0.6f), 0.55f, random);
				sparks(level, at, out, flies ? 6 : 2, random);
			}
		}
		if (impact.kind() != ImpactS2C.Kind.EXIT) {
			hear(flies ? BellumSounds.RICOCHET : material.sound(), at, 0.9f, 0);
		}
		if (material != Material.GLASS && material != Material.LEAVES) {
			boolean leaves = impact.kind() == ImpactS2C.Kind.EXIT;
			// Wood splits along its grain, a crater is lit from above
			mark(new Hole(at.add(out.scale(0.004)), out, impact.pos(), state, cell == 34 || cell == 35 ? random.nextInt(4) * 90 : 0, cell, leaves ? 0.15f : material == Material.METAL ? 0.085f : 0.115f, 0xFFFFFF));
		}
	}

	private static void mark(Hole hole) {
		if (HOLES.size() >= MOST_HOLES) {
			HOLES.removeFirst();
		}
		HOLES.add(hole);
	}

	private static void stain(BlockHitResult hit, RandomSource random) {
		if (level != null) {
			Vec3 out = hit.getDirection().getUnitVec3();
			mark(new Hole(hit.getLocation().add(out.scale(0.003 + 0.002 * random.nextDouble())), out, hit.getBlockPos(), level.getBlockState(hit.getBlockPos()), random.nextInt(4) * 90, Particles.SPLAT + random.nextInt(3), 0.05f + 0.06f * random.nextFloat(), 0x6E0B0D));
		}
	}

	/** What a file or drill takes off. @param scale blocks for a millimetre */
	public static void filings(Vec3 at, int many, int colour, float scale) {
		ClientLevel level = level();
		for (int i = Particles.count(many); level != null && i > 0; i--) {
			RandomSource random = level.random;
			Particles.add(level, Particles.SHARD + random.nextInt(2), 1, at.add(Particles.scatter(random, 5 * scale)), Particles.scatter(random, 0.008).add(0, 0.022, 0))
					.size(3.2 * scale, 2.4 * scale).turn(random.nextInt(360), random.nextInt(60) - 30).colour(colour, 1).falls(0.007, 0.95).bounces(0.2).life(14 + random.nextInt(14));
		}
	}

	/** A drop lands. */
	public static void oil(Vec3 at, float scale) {
		ClientLevel level = level();
		if (level != null) {
			Particles.add(level, Particles.DROP, 1, at.add(0, 8 * scale, 0), new Vec3(0, -0.008, 0)).size(3 * scale, 3 * scale).colour(0xC79A2E, 0.9f).falls(0.002, 0.98).life(5);
			Particles.add(level, Particles.SPLAT, 1, at.add(0, scale, 0), Vec3.ZERO).flat().size(2 * scale, 8 * scale).colour(0xC79A2E, 0.55f).life(50);
		}
	}

	/** Steel that is worked too fast smokes. */
	public static void hot(Vec3 at) {
		ClientLevel level = level();
		if (level != null) {
			Particles.add(level, Particles.SMOKE, 8, at, new Vec3(0, 0.02, 0).add(Particles.scatter(level.random, 0.003))).size(0.03, 0.12).turn(level.random.nextInt(360), 2).colour(0xB8B8BC, 0.35f).life(22);
		}
	}

	private static void dust(ClientLevel level, Vec3 at, Vec3 out, int many, double size, int colour, float alpha, RandomSource random) {
		for (int i = Particles.count(many); i > 0; i--) {
			Particles.add(level, Particles.DUST, 8, at.add(out.scale(0.06)), out.scale(0.03 + 0.045 * i).add(Particles.scatter(random, 0.016))).life(14 + random.nextInt(14)).size(size * 0.25, size * (0.7 + 0.5 * random.nextDouble()))
					.turn(random.nextInt(360), random.nextFloat() * 4 - 2).falls(0.0015, 0.8).colour(colour, alpha);
		}
	}

	private static void sparks(ClientLevel level, Vec3 at, Vec3 out, int many, RandomSource random) {
		for (int i = Particles.count(many); i > 0; i--) {
			Particles.add(level, Particles.SPARK, 1, at.add(out.scale(0.02)), out.scale(0.12 + 0.2 * random.nextDouble()).add(Particles.scatter(random, 0.13))).life(6 + random.nextInt(9)).size(0.014, 0.005).falls(0.03, 0.93).bounces(0.45).stretched().glows();
		}
		Particles.add(level, Particles.GLOW, 1, at.add(out.scale(0.03)), Vec3.ZERO).life(3).size(0.16, 0.08).glows();
	}

	private static int blend(int a, int b, float by) {
		int red = (int) Mth.lerp(by, a >> 16 & 255, b >> 16 & 255);
		int green = (int) Mth.lerp(by, a >> 8 & 255, b >> 8 & 255);
		int blue = (int) Mth.lerp(by, a & 255, b & 255);
		return red << 16 | green << 8 | blue;
	}

	// ------------------------------------------------------------------ time

	public static void tick(Minecraft client) {
		if (client.level != level) {
			level = client.level;
			STREAKS.clear();
			CASES.clear();
			HOLES.clear();
			FLAMES.clear();
			Particles.clear();
			Chips.clear();
			ownMuzzle = null;
			smokes = 0;
		}
		if (level == null || client.isPaused()) {
			return;
		}
		Vec3 ears = client.gameRenderer.getMainCamera().getPosition();
		Particles.tick(level);
		Chips.tick(level);
		if (smokes > 0 && --smokes % 2 == 0 && ownMuzzle != null && client.player != null && GunClient.holds(client.player) && client.options.getCameraType().isFirstPerson() && Particles.count(3) > 1) { // a thin thread
			Particles.add(level, Particles.SMOKE, 8, ownMuzzle, new Vec3(0, 0.012, 0).add(Particles.scatter(level.getRandom(), 0.0025))).life(16).size(0.012, 0.055).turn(smokes * 40, 5).falls(-0.0012, 0.93).colour(0xDEDBD6, 0.012f * smokes);
		}
		STREAKS.removeIf(streak -> fly(streak, ears));
		CASES.removeIf(Effects::fall);
		HOLES.removeIf(hole -> ++hole.age > HOLE_TICKS || level.getBlockState(hole.pos) != hole.state);
		FLAMES.removeIf(flame -> flame.shooter.tickCount - flame.tick > 1);
	}

	/** @return whether it is over */
	private static boolean fly(Streak streak, Vec3 ears) {
		if (streak.ends || ++streak.age > 30) {
			return true;
		}
		streak.before = streak.at;
		Vec3 to = streak.at.add(streak.speed);
		BlockHitResult wall = level.clip(new ClipContext(streak.at, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
		if (wall.getType() != HitResult.Type.MISS) {
			to = wall.getLocation();
			streak.ends = true;
		}
		if (streak.others && !streak.heard) { // it snaps past the ears
			Vec3 way = to.subtract(streak.before);
			double along = way.lengthSqr() < 1.0E-6 ? -1 : ears.subtract(streak.before).dot(way) / way.lengthSqr();
			if (along > 0 && along < 1) {
				Vec3 near = streak.before.add(way.scale(along));
				if (near.distanceToSqr(ears) < 16) {
					hear(BellumSounds.WHIZZ, near, 0.9f, 0);
				}
				streak.heard = true;
			}
		}
		streak.at = to;
		streak.speed = streak.speed.scale(Math.exp(-streak.drag * streak.speed.length())).add(0, -9.81 / 400, 0);
		return false;
	}

	private static boolean fall(Case one) {
		one.before = one.at;
		one.turnBefore.set(one.turn);
		if (one.bounces < 6) {
			one.speed = one.speed.scale(0.98).add(0, -0.04, 0);
			one.turn.add(one.spin);
			Vec3 to = one.at.add(one.speed);
			BlockHitResult hit = level.clip(new ClipContext(one.at, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
			if (hit.getType() != HitResult.Type.MISS) {
				Vec3 out = Vec3.atLowerCornerOf(hit.getDirection().getUnitVec3i());
				if (one.bounces++ < 2) {
					hear(BellumSounds.CASE, hit.getLocation(), 0.5f / one.bounces, 0);
				}
				one.speed = one.speed.subtract(out.scale(1.38 * one.speed.dot(out))).scale(0.62);
				one.spin.mul(-0.55f, 0.7f, 0.55f);
				to = hit.getLocation().add(out.scale(0.012));
				if (out.y > 0 && one.speed.length() < 0.06 || one.bounces == 6) { // lies on its side
					one.bounces = 6;
					one.turn.set(0, one.turn.y, 0);
				}
			}
			one.at = to;
		} else if (level.getBlockState(BlockPos.containing(one.at.subtract(0, 0.05, 0))).getCollisionShape(level, BlockPos.containing(one.at.subtract(0, 0.05, 0))).isEmpty()) {
			one.bounces = 1; // the ground is gone
			one.speed = Vec3.ZERO;
		}
		return ++one.age > CASE_TICKS;
	}

	// ------------------------------------------------------------------ drawing

	/** With the world. */
	public static void submit(PoseStack poses, Vec3 camera, SubmitNodeCollector collector) {
		if (level == null || STREAKS.isEmpty() && CASES.isEmpty() && HOLES.isEmpty() && Chips.isEmpty()) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		if (!HOLES.isEmpty()) {
			List<Hole> near = HOLES.stream().filter(hole -> hole.at.distanceToSqr(camera) < SEEN * SEEN).toList();
			poses.pushPose();
			poses.translate(-camera.x, -camera.y, -camera.z);
			collector.submitCustomGeometry(poses, RenderType.entityTranslucent(Particles.SHEET), (pose, consumer) -> near.forEach(hole -> hole(pose, consumer, hole)));
			poses.popPose();
		}
		if (!STREAKS.isEmpty()) {
			List<Streak> flying = List.copyOf(STREAKS);
			poses.pushPose();
			collector.submitCustomGeometry(poses, RenderType.entityTranslucentEmissive(STREAK), (pose, consumer) -> flying.forEach(streak -> streak(pose, consumer, streak, camera, partialTick)));
			poses.popPose();
		}
		Chips.submit(poses, collector, camera, partialTick);
		Geometry model = CASES.isEmpty() ? null : Models.geometry("case_9mm");
		Geometry simple = CASES.isEmpty() ? null : Models.geometry("case_far");
		if (model != null && simple != null) {
			for (Case one : CASES) {
				Vec3 at = one.before.lerp(one.at, partialTick);
				if (at.distanceToSqr(camera) > 24 * 24) {
					continue;
				}
				poses.pushPose();
				poses.translate(at.x - camera.x, at.y - camera.y, at.z - camera.z);
				poses.mulPose(Axis.YP.rotationDegrees(Mth.lerp(partialTick, one.turnBefore.y, one.turn.y)));
				poses.mulPose(Axis.XP.rotationDegrees(Mth.lerp(partialTick, one.turnBefore.x, one.turn.x)));
				poses.scale(1 / 300f, 1 / 300f, 1 / 300f);
				(at.distanceToSqr(camera) < 9 ? model : simple).submit(poses, collector, LevelRenderer.getLightColor(level, BlockPos.containing(at)));
				poses.popPose();
			}
		}
	}

	/** What shines through, after the water, or that would cover it. */
	public static void submitLate(PoseStack poses, Vec3 camera, SubmitNodeCollector collector) {
		if (level == null || FLAMES.isEmpty() && Particles.isEmpty()) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		Camera eyes = client.gameRenderer.getMainCamera();
		for (Flame flame : FLAMES) {
			poses.pushPose();
			poses.translate(flame.at.x - camera.x, flame.at.y - camera.y, flame.at.z - camera.z);
			poses.mulPose(eyes.rotation());
			flash(poses, collector, 0.24f, flame.tick, false);
			poses.popPose();
		}
		Particles.submit(poses, collector, camera, eyes.rotation(), partialTick);
	}

	/**
	 * A flame that faces the viewer, half as wide as size.
	 *
	 * @param ahead whether -z is where the barrel points, so that it also reaches out there
	 */
	public static void flash(PoseStack poses, SubmitNodeCollector collector, float size, int seed, boolean ahead) {
		collector.submitCustomGeometry(poses, RenderType.entityTranslucentEmissive(Particles.SHEET), (pose, consumer) -> {
			float turn = seed * 77 % 360 * Mth.DEG_TO_RAD;
			Vector3f right = new Vector3f(Mth.cos(turn), Mth.sin(turn), 0);
			Vector3f up = new Vector3f(-right.y, right.x, 0);
			Particles.quad(pose, consumer, 0, 0, 0, new Vector3f(right).mul(size * 1.5f), new Vector3f(up).mul(size * 1.5f), Particles.GLOW, 0xFFFFFF, 200);
			if (ahead) {
				for (int i = 0; i < 2; i++) { // two that cross each other
					Particles.quad(pose, consumer, 0, 0, -size * 0.8f, new Vector3f(0, 0, -size * 0.9f), new Vector3f(i == 0 ? right : up).mul(size * 0.5f), Particles.TONGUE + (seed + i & 1), 0xFFFFFF, 255);
				}
			}
			Particles.quad(pose, consumer, 0, 0, 0, right.mul(size), up.mul(size), Particles.STAR + (seed & 3), 0xFFFFFF, 255);
		});
	}

	private static void corner(PoseStack.Pose pose, VertexConsumer consumer, float x, float y, float z, float u, float v, int alpha) {
		consumer.addVertex(pose, x, y, z).setColor(255, 255, 255, alpha).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
	}

	private static void streak(PoseStack.Pose pose, VertexConsumer consumer, Streak streak, Vec3 camera, float partialTick) {
		Vec3 head = streak.before.lerp(streak.at, partialTick).subtract(camera);
		Vec3 way = streak.at.subtract(streak.before);
		if (way.lengthSqr() < 1.0E-6) {
			return;
		}
		Vec3 tail = head.subtract(way.normalize().scale(Math.min(3.2, way.length() * partialTick)));
		Vec3 wide = way.cross(head).normalize().scale(0.008 + 0.0009 * head.length());
		int alpha = streak.others ? 210 : 120;
		corner(pose, consumer, (float) (tail.x + wide.x), (float) (tail.y + wide.y), (float) (tail.z + wide.z), 0, 0, alpha);
		corner(pose, consumer, (float) (tail.x - wide.x), (float) (tail.y - wide.y), (float) (tail.z - wide.z), 0, 1, alpha);
		corner(pose, consumer, (float) (head.x - wide.x), (float) (head.y - wide.y), (float) (head.z - wide.z), 1, 1, alpha);
		corner(pose, consumer, (float) (head.x + wide.x), (float) (head.y + wide.y), (float) (head.z + wide.z), 1, 0, alpha);
	}

	private static void hole(PoseStack.Pose pose, VertexConsumer consumer, Hole hole) {
		Vec3 up = Math.abs(hole.out.y) > 0.9 ? new Vec3(0, 0, 1) : new Vec3(0, 1, 0);
		Vec3 right = up.cross(hole.out).normalize();
		up = hole.out.cross(right).normalize();
		double turn = Math.toRadians(hole.turn);
		Vec3 a = right.scale(Math.cos(turn)).add(up.scale(Math.sin(turn))).scale(hole.size);
		Vec3 b = hole.out.cross(a);
		int alpha = Mth.clamp((HOLE_TICKS - hole.age) * 4, 0, 255);
		int light = LevelRenderer.getLightColor(level(), BlockPos.containing(hole.at.add(hole.out.scale(0.1))));
		float u = hole.cell % 8 / 8f;
		float v = hole.cell / 8 / 8f;
		float[][] corners = {{-1, 1, 0, 0}, {-1, -1, 0, 0.125f}, {1, -1, 0.125f, 0.125f}, {1, 1, 0.125f, 0}};
		for (float[] c : corners) {
			Vec3 at = hole.at.add(a.scale(c[0])).add(b.scale(c[1]));
			consumer.addVertex(pose, (float) at.x, (float) at.y, (float) at.z).setColor(alpha << 24 | hole.colour).setUv(u + c[2], v + c[3]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
					.setNormal(pose, (float) hole.out.x, (float) hole.out.y, (float) hole.out.z);
		}
	}
}
