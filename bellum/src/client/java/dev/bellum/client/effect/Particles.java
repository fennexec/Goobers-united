package dev.bellum.client.effect;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.bellum.Bellum;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

/** Bellum's own smoke, dust, sparks and drops. All are drawn at once from one picture, which tools/corvus.py paints, and there are never more than a fixed number. */
final class Particles {
	static final ResourceLocation SHEET = Bellum.id("textures/effect/effects.png");
	/** Cells of the picture, eight in a row. Smoke and dust fall apart over a whole row. */
	static final int SMOKE = 0;
	static final int DUST = 8;
	static final int STAR = 16;
	static final int TONGUE = 20;
	static final int RING = 22;
	static final int GLOW = 23;
	static final int DROP = 24;
	static final int SPARK = 26;
	static final int SHARD = 27;
	static final int SPLAT = 29;
	private static final int MOST = 500;
	private static final double SEEN = 48;

	static final class Particle {
		private Vec3 at;
		private Vec3 before;
		private Vec3 speed;
		private final int cell;
		private final int frames;
		private int life = 20;
		private int age;
		private float size = 0.1f;
		private float grown = 0.1f;
		private float turn;
		private float spin;
		private int colour = 0xFFFFFF;
		private float alpha = 1;
		private float gravity;
		private float drag = 0.9f;
		private boolean glows;
		private boolean stretched;
		private boolean flat;
		private float bounces = -1;
		private Consumer<BlockHitResult> lands;
		private float lit;

		private Particle(int cell, int frames, Vec3 at, Vec3 speed) {
			this.cell = cell;
			this.frames = frames;
			this.at = this.before = at;
			this.speed = speed;
		}

		Particle life(int ticks) {
			life = Math.max(1, ticks);
			return this;
		}

		/** Half as wide as that, in blocks, at first and in the end. */
		Particle size(double first, double last) {
			size = (float) first;
			grown = (float) last;
			return this;
		}

		Particle turn(float degrees, float each) {
			turn = degrees;
			spin = each;
			return this;
		}

		Particle colour(int rgb, float alpha) {
			this.colour = rgb;
			this.alpha = alpha;
			return this;
		}

		/** Blocks a tick, each tick; and how much of its speed it keeps. */
		Particle falls(double gravity, double keeps) {
			this.gravity = (float) gravity;
			this.drag = (float) keeps;
			return this;
		}

		Particle glows() {
			glows = true;
			return this;
		}

		/** Long in the direction it flies. */
		Particle stretched() {
			stretched = true;
			return this;
		}

		/** Lies on the ground or on water. */
		Particle flat() {
			flat = true;
			return this;
		}

		/** Keeps so much of its speed when it meets a block. */
		Particle bounces(double keeps) {
			bounces = (float) keeps;
			return this;
		}

		/** Ends at the first block, and that happens there. */
		Particle lands(Consumer<BlockHitResult> then) {
			lands = then;
			return this;
		}

		private boolean tick(ClientLevel level) {
			before = at;
			if (++age >= life) {
				return true;
			}
			speed = speed.scale(drag).add(0, -gravity, 0);
			Vec3 to = at.add(speed);
			if (bounces >= 0 || lands != null) {
				BlockHitResult hit = level.clip(new ClipContext(at, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
				if (hit.getType() != HitResult.Type.MISS) {
					if (lands != null) {
						lands.accept(hit);
						return true;
					}
					Vec3 out = hit.getDirection().getUnitVec3();
					speed = speed.subtract(out.scale(2 * speed.dot(out))).scale(bounces);
					to = hit.getLocation().add(out.scale(0.01));
				}
			}
			at = to;
			turn += spin;
			if (!glows && age % 8 == 0) {
				lit = light(level, at);
			}
			return false;
		}
	}

	private static final Deque<Particle> ALL = new ArrayDeque<>();

	private Particles() {
	}

	/** Null leaves out what the settings do not want. */
	static Particle add(ClientLevel level, int cell, int frames, Vec3 at, Vec3 speed) {
		Particle particle = new Particle(cell, frames, at, speed);
		particle.lit = light(level, at);
		if (ALL.size() >= MOST) {
			ALL.removeFirst();
		}
		ALL.add(particle);
		return particle;
	}

	/** How many of so many, as the player has set it. */
	static int count(int wanted) {
		return switch (Minecraft.getInstance().options.particles().get()) {
			case ALL -> wanted;
			case DECREASED -> (wanted + 1) / 2;
			case MINIMAL -> (wanted + 3) / 5;
		};
	}

	static Vec3 scatter(RandomSource random, double by) {
		return new Vec3(random.nextGaussian() * by, random.nextGaussian() * by, random.nextGaussian() * by);
	}

	/** 0 to 1, about as bright as Minecraft draws a block there. */
	private static float light(ClientLevel level, Vec3 at) {
		int light = LevelRenderer.getLightColor(level, BlockPos.containing(at));
		float most = Math.max(LightTexture.block(light) / 15f, LightTexture.sky(light) / 15f * level.getSkyDarken(1));
		return 0.12f + 0.88f * most * (0.6f + 0.4f * most);
	}

	static void clear() {
		ALL.clear();
	}

	static boolean isEmpty() {
		return ALL.isEmpty();
	}

	static void tick(ClientLevel level) {
		ALL.removeIf(particle -> particle.tick(level));
	}

	static void submit(PoseStack poses, SubmitNodeCollector collector, Vec3 camera, Quaternionf eyes, float partialTick) {
		if (ALL.isEmpty()) {
			return;
		}
		// The far ones first, as they shine through the near ones
		List<Particle> seen = ALL.stream().filter(particle -> particle.at.distanceToSqr(camera) < SEEN * SEEN)
				.sorted(Comparator.comparingDouble((Particle particle) -> -particle.at.distanceToSqr(camera))).toList();
		collector.submitCustomGeometry(poses, RenderType.entityTranslucentEmissive(SHEET), (pose, consumer) -> {
			Vector3f right = new Vector3f();
			Vector3f up = new Vector3f();
			for (Particle particle : seen) {
				draw(pose, consumer, particle, camera, eyes, partialTick, right, up);
			}
		});
	}

	private static void draw(PoseStack.Pose pose, VertexConsumer consumer, Particle particle, Vec3 camera, Quaternionf eyes, float partialTick, Vector3f right, Vector3f up) {
		float over = Mth.clamp((particle.age + partialTick) / particle.life, 0, 1);
		float x = (float) (Mth.lerp(partialTick, particle.before.x, particle.at.x) - camera.x);
		float y = (float) (Mth.lerp(partialTick, particle.before.y, particle.at.y) - camera.y);
		float z = (float) (Mth.lerp(partialTick, particle.before.z, particle.at.z) - camera.z);
		float size = Mth.lerp(1 - (1 - over) * (1 - over), particle.size, particle.grown); // grows fast at first
		if (particle.stretched) {
			right.set((float) particle.speed.x, (float) particle.speed.y, (float) particle.speed.z);
			float fast = right.length();
			if (fast < 1.0E-4f) {
				return;
			}
			right.div(fast);
			right.cross(x, y, z, up);
			if (up.lengthSquared() < 1.0E-8f) {
				return;
			}
			up.normalize(size);
			right.mul(Math.max(size * 1.2f, fast * 0.55f));
		} else {
			float turn = (particle.turn + particle.spin * partialTick) * Mth.DEG_TO_RAD;
			float cos = Mth.cos(turn) * size;
			float sin = Mth.sin(turn) * size;
			if (particle.flat) {
				right.set(cos, 0, sin);
				up.set(sin, 0, -cos);
			} else {
				eyes.transform(right.set(cos, sin, 0));
				eyes.transform(up.set(-sin, cos, 0));
			}
		}
		float lit = particle.glows ? 1 : particle.lit;
		int red = (int) ((particle.colour >> 16 & 255) * lit);
		int green = (int) ((particle.colour >> 8 & 255) * lit);
		int blue = (int) ((particle.colour & 255) * lit);
		int alpha = (int) (255 * particle.alpha * Math.min(1, (1 - over) * 2.2f));
		int cell = particle.cell + Math.min(particle.frames - 1, (int) (over * particle.frames));
		quad(pose, consumer, x, y, z, right, up, cell, red << 16 | green << 8 | blue, alpha);
	}

	/** One cell of the picture; right and up are half of its sides. */
	static void quad(PoseStack.Pose pose, VertexConsumer consumer, float x, float y, float z, Vector3f right, Vector3f up, int cell, int rgb, int alpha) {
		float u = cell % 8 / 8f;
		float v = cell / 8 / 8f;
		int colour = alpha << 24 | rgb;
		corner(pose, consumer, x - right.x + up.x, y - right.y + up.y, z - right.z + up.z, colour, u, v);
		corner(pose, consumer, x - right.x - up.x, y - right.y - up.y, z - right.z - up.z, colour, u, v + 0.125f);
		corner(pose, consumer, x + right.x - up.x, y + right.y - up.y, z + right.z - up.z, colour, u + 0.125f, v + 0.125f);
		corner(pose, consumer, x + right.x + up.x, y + right.y + up.y, z + right.z + up.z, colour, u + 0.125f, v);
	}

	private static void corner(PoseStack.Pose pose, VertexConsumer consumer, float x, float y, float z, int colour, float u, float v) {
		consumer.addVertex(pose, x, y, z).setColor(colour).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0, 1, 0);
	}
}
