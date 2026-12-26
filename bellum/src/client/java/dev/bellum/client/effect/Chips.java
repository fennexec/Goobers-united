package dev.bellum.client.effect;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/** Pieces that a bullet knocks out of a block: small solid bodies with the block's own texture, which tumble, bounce and lie there for a while. */
final class Chips {
	private static final int MOST = 220;
	private static final double SEEN = 28;
	private static final float[][] CORNERS = {{-1, -1, -1}, {1, -1, -1}, {1, 1, -1}, {-1, 1, -1}, {-1, -1, 1}, {1, -1, 1}, {1, 1, 1}, {-1, 1, 1}};
	/** Against the clock from outside, and where the side looks. */
	private static final int[][] SIDES = {{3, 2, 1, 0, 0, 0, -1}, {4, 5, 6, 7, 0, 0, 1}, {0, 4, 7, 3, -1, 0, 0}, {5, 1, 2, 6, 1, 0, 0}, {7, 6, 2, 3, 0, 1, 0}, {0, 1, 5, 4, 0, -1, 0}};

	private static final class Chip {
		private Vec3 at;
		private Vec3 before;
		private Vec3 speed;
		private final Vector3f size;
		private final Quaternionf turn;
		private final Quaternionf turnBefore;
		private final Vector3f spin;
		private final float u;
		private final float v;
		private final float wide;
		private final float high;
		private final int colour;
		private final float falls;
		private final int life;
		private int age;
		private int light;
		private boolean lies;

		private Chip(Vec3 at, Vec3 speed, Vector3f size, Vector3f spin, TextureAtlasSprite sprite, int colour, float falls, RandomSource random) {
			this.at = this.before = at;
			this.speed = speed;
			this.size = size;
			this.spin = spin;
			this.turn = new Quaternionf().rotationXYZ(random.nextFloat() * 6, random.nextFloat() * 6, random.nextFloat() * 6);
			this.turnBefore = new Quaternionf(turn);
			this.wide = (sprite.getU1() - sprite.getU0()) / 8;
			this.high = (sprite.getV1() - sprite.getV0()) / 8;
			this.u = sprite.getU0() + random.nextInt(7) * wide;
			this.v = sprite.getV0() + random.nextInt(7) * high;
			this.colour = colour;
			this.falls = falls;
			this.life = 50 + random.nextInt(50);
		}

		private boolean tick(ClientLevel level) {
			before = at;
			turnBefore.set(turn);
			if (age % 5 == 0) {
				light = LevelRenderer.getLightColor(level, BlockPos.containing(at));
			}
			if (++age >= life) {
				return true;
			}
			if (lies) {
				return false;
			}
			speed = speed.scale(falls < 0.02f ? 0.86 : 0.97).add(0, -falls, 0);
			turn.rotateXYZ(spin.x, spin.y, spin.z);
			Vec3 to = at.add(speed);
			BlockHitResult hit = level.clip(new ClipContext(at, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
			if (hit.getType() != HitResult.Type.MISS) {
				Vec3 out = hit.getDirection().getUnitVec3();
				speed = speed.subtract(out.scale(1.35 * speed.dot(out))).scale(0.55);
				spin.mul(-0.6f);
				to = hit.getLocation().add(out.scale(Math.min(size.x, Math.min(size.y, size.z)) + 0.002));
				lies = out.y > 0 && speed.lengthSqr() < 0.0016;
			}
			at = to;
			return false;
		}
	}

	private static final Deque<Chip> ALL = new ArrayDeque<>();

	private Chips() {
	}

	/**
	 * Throws some out of a block.
	 *
	 * @param size  of the greatest, half of its length in blocks
	 * @param thin  0 for lumps, 1 for splinters and leaves
	 * @param falls blocks a tick, each tick
	 */
	static void burst(ClientLevel level, BlockState state, BlockPos pos, Vec3 at, Vec3 out, int many, double fast, float size, float thin, float falls, int colour) {
		RandomSource random = level.getRandom();
		TextureAtlasSprite sprite = Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getParticleIcon(state);
		for (int i = Particles.count(many); i > 0; i--) {
			if (ALL.size() >= MOST) {
				ALL.removeFirst();
			}
			float big = size * (0.35f + 0.65f * random.nextFloat());
			Vector3f shape = new Vector3f(big, big * Mth.lerp(thin, 0.55f + 0.4f * random.nextFloat(), 0.18f), big * Mth.lerp(thin, 0.6f + 0.4f * random.nextFloat(), 0.3f));
			Vec3 speed = out.scale(fast * (0.35 + 0.9 * random.nextDouble())).add(Particles.scatter(random, fast * 0.42)).add(0, fast * 0.3, 0);
			ALL.add(new Chip(at.add(out.scale(0.05)), speed, shape, new Vector3f(random.nextFloat() - 0.5f, random.nextFloat() - 0.5f, random.nextFloat() - 0.5f).mul(1.7f), sprite, colour, falls, random));
		}
	}

	static void clear() {
		ALL.clear();
	}

	static boolean isEmpty() {
		return ALL.isEmpty();
	}

	static void tick(ClientLevel level) {
		ALL.removeIf(chip -> chip.tick(level));
	}

	static void submit(PoseStack poses, SubmitNodeCollector collector, Vec3 camera, float partialTick) {
		if (ALL.isEmpty()) {
			return;
		}
		List<Chip> seen = ALL.stream().filter(chip -> chip.at.distanceToSqr(camera) < SEEN * SEEN).toList();
		collector.submitCustomGeometry(poses, RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS), (pose, consumer) -> {
			Vector3f[] corners = new Vector3f[8];
			for (int i = 0; i < 8; i++) {
				corners[i] = new Vector3f();
			}
			Quaternionf turn = new Quaternionf();
			Vector3f normal = new Vector3f();
			for (Chip chip : seen) {
				draw(pose, consumer, chip, camera, partialTick, corners, turn, normal);
			}
		});
	}

	private static void draw(PoseStack.Pose pose, VertexConsumer consumer, Chip chip, Vec3 camera, float partialTick, Vector3f[] corners, Quaternionf turn, Vector3f normal) {
		float shrinks = Math.min(1, (chip.life - chip.age - partialTick) / 8);
		if (shrinks <= 0) {
			return;
		}
		chip.turnBefore.nlerp(chip.turn, partialTick, turn);
		Vec3 at = chip.before.lerp(chip.at, partialTick).subtract(camera);
		for (int i = 0; i < 8; i++) {
			turn.transform(corners[i].set(CORNERS[i]).mul(chip.size).mul(shrinks)).add((float) at.x, (float) at.y, (float) at.z);
		}
		for (int[] side : SIDES) {
			turn.transform(normal.set(side[4], side[5], side[6]));
			for (int i = 0; i < 4; i++) {
				Vector3f corner = corners[side[i]];
				consumer.addVertex(pose, corner.x, corner.y, corner.z).setColor(0xFF000000 | chip.colour).setUv(chip.u + (i == 1 || i == 2 ? chip.wide : 0), chip.v + (i > 1 ? chip.high : 0))
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(chip.light).setNormal(pose, normal.x, normal.y, normal.z);
			}
		}
	}
}
