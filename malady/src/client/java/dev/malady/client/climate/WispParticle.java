package dev.malady.client.climate;

import dev.malady.climate.ClimateEffects;
import net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.util.Mth;

/** Something thin in the air that grows and fades: breath, blown sand and snow. */
final class WispParticle extends SingleQuadParticle {
	private final SpriteSet sprites;
	private final float size;
	private final float growth;
	private final float strongest;

	private WispParticle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, int colour, float size, float growth, float strongest, int lifetime, float friction) {
		super(level, x, y, z, sprites.first());
		this.sprites = sprites;
		this.size = size * (0.8f + 0.4f * random.nextFloat());
		this.growth = growth;
		this.strongest = strongest;
		this.lifetime = lifetime + random.nextInt(lifetime / 3);
		this.friction = friction;
		xd = dx;
		yd = dy;
		zd = dz;
		hasPhysics = false;
		alpha = 0;
		rCol = (colour >> 16 & 255) / 255f;
		gCol = (colour >> 8 & 255) / 255f;
		bCol = (colour & 255) / 255f;
		setSpriteFromAge(sprites);
	}

	static void register() {
		var registry = ParticleFactoryRegistry.getInstance();
		registry.register(ClimateEffects.BREATH, sprites -> (type, level, x, y, z, dx, dy, dz, random) ->
				new WispParticle(level, x, y, z, dx, dy + 0.004, dz, sprites, 0xEEF4FC, 0.11f, 2.2f, 0.75f, 26, 0.9f));
		registry.register(ClimateEffects.BLOWN_SAND, sprites -> (type, level, x, y, z, dx, dy, dz, random) ->
				new WispParticle(level, x, y, z, dx, dy, dz, sprites, 0xC4A968, 0.5f, 0.6f, 0.7f, 30, 1));
		registry.register(ClimateEffects.BLOWN_SNOW, sprites -> (type, level, x, y, z, dx, dy, dz, random) ->
				new WispParticle(level, x, y, z, dx, dy, dz, sprites, 0xCFDDF0, 0.45f, 0.6f, 0.8f, 30, 1));
	}

	@Override
	public Layer getLayer() {
		return Layer.TRANSLUCENT;
	}

	@Override
	public float getQuadSize(float partialTick) {
		return size * (1 + growth * Mth.clamp((age + partialTick) / lifetime, 0, 1));
	}

	@Override
	public void tick() {
		super.tick();
		if (!removed) {
			setSpriteFromAge(sprites);
			float life = age / (float) lifetime;
			alpha = strongest * Math.min(1, life * 6) * (1 - life);
		}
	}
}
