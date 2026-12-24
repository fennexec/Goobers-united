package dev.malady.client.hearth;

import dev.malady.hearth.Hearths;
import net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.util.Mth;

/** A glowing bit that dances up from a fire, and cools from yellow to dark red. */
final class SparkParticle extends SingleQuadParticle {
	private final float phase;

	private SparkParticle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites) {
		super(level, x, y, z, sprites.first());
		xd = dx;
		yd = dy;
		zd = dz;
		friction = 0.97f;
		gravity = -0.015f;
		lifetime = 14 + random.nextInt(26);
		quadSize = 0.05f + 0.05f * random.nextFloat();
		phase = random.nextFloat() * Mth.TWO_PI;
		cool();
	}

	static void register() {
		ParticleFactoryRegistry.getInstance().register(Hearths.SPARK, sprites -> (type, level, x, y, z, dx, dy, dz, random) -> new SparkParticle(level, x, y, z, dx, dy, dz, sprites));
	}

	private void cool() {
		float life = age / (float) lifetime;
		setColor(1, 0.85f - 0.6f * life, 0.42f * (1 - life) * (1 - life));
	}

	@Override
	public void tick() {
		super.tick();
		xd += 0.0025 * Mth.sin(age * 0.5f + phase);
		zd += 0.0025 * Mth.cos(age * 0.4f + phase);
		cool();
	}

	@Override
	public float getQuadSize(float partialTick) {
		float life = Mth.clamp((age + partialTick) / lifetime, 0, 1);
		return quadSize * (1 - life * life) * (0.8f + 0.2f * Mth.sin(age * 1.9f + phase));
	}

	@Override
	protected int getLightColor(float partialTick) {
		return LightTexture.FULL_BRIGHT;
	}

	@Override
	public Layer getLayer() {
		return Layer.OPAQUE;
	}
}
