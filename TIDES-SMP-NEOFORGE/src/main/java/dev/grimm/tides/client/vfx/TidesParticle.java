package dev.grimm.tides.client.vfx;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.util.Mth;

/**
 * One of the mod's pixel-art particles. All six share this class and differ in a {@link Behaviour}:
 * how long they live, how they move, how their size and brightness change, and how their frames run.
 */
final class TidesParticle extends TextureSheetParticle {

	/** How a kind of particle lives. Times are ticks, sizes blocks. */
	record Behaviour(int minLife, int maxLife, float gravity, float friction, float rise, float sway, float startSize,
			float endSize, float fadeFrom, Frames frames, boolean bright, float spin, float opacity) {}

	enum Frames {
		/** The frames run once from birth to death. */
		LIFETIME,
		/** The frames repeat, one every few ticks. */
		LOOP,
		/** One frame chosen at birth. */
		FIXED
	}

	private final SpriteSet sprites;
	private final Behaviour behaviour;
	private final float swayPhase;
	private final float swayRate;

	TidesParticle(ClientLevel level, double x, double y, double z, double vx, double vy, double vz,
			ColorParticleOption colour, SpriteSet sprites, Behaviour behaviour) {
		super(level, x, y, z, vx, vy, vz);
		this.sprites = sprites;
		this.behaviour = behaviour;
		this.xd = vx;
		this.yd = vy;
		this.zd = vz;
		this.lifetime = behaviour.minLife + random.nextInt(Math.max(1, behaviour.maxLife - behaviour.minLife + 1));
		this.gravity = behaviour.gravity;
		this.friction = behaviour.friction;
		this.hasPhysics = false;
		this.rCol = colour.getRed();
		this.gCol = colour.getGreen();
		this.bCol = colour.getBlue();
		this.quadSize = behaviour.startSize;
		this.roll = this.oRoll = random.nextFloat() * Mth.TWO_PI * (behaviour.spin == 0 ? 0 : 1);
		this.swayPhase = random.nextFloat() * Mth.TWO_PI;
		this.swayRate = 0.18F + random.nextFloat() * 0.12F;
		if (behaviour.frames == Frames.FIXED) {
			pickSprite(sprites);
		} else {
			setSpriteFromAge(sprites);
		}
	}

	@Override
	public void tick() {
		xo = x;
		yo = y;
		zo = z;
		oRoll = roll;
		if (age++ >= lifetime) {
			remove();
			return;
		}
		yd += behaviour.rise * 0.01;
		yd -= 0.04 * gravity;
		if (behaviour.sway != 0) {
			double wave = Math.sin(age * swayRate + swayPhase) * behaviour.sway * 0.01;
			xd += wave;
			zd += Math.cos(age * swayRate + swayPhase) * behaviour.sway * 0.01;
		}
		move(xd, yd, zd);
		xd *= friction;
		yd *= friction;
		zd *= friction;
		roll += behaviour.spin * (age % 2 == 0 ? 1 : 0.6F);
		float progress = (float) age / lifetime;
		quadSize = Mth.lerp(progress, behaviour.startSize, behaviour.endSize);
		switch (behaviour.frames) {
			case LIFETIME -> setSpriteFromAge(sprites);
			case LOOP -> setSprite(sprites.get((age / 2) % 6, 6));
			case FIXED -> { }
		}
		alpha = behaviour.opacity * (progress < behaviour.fadeFrom ? 1 : Mth.clamp(1 - (progress - behaviour.fadeFrom) / (1 - behaviour.fadeFrom), 0, 1));
	}

	@Override
	protected int getLightColor(float partialTick) {
		return behaviour.bright ? 0xF000F0 : super.getLightColor(partialTick);
	}

	@Override
	public ParticleRenderType getRenderType() {
		return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
	}
}
