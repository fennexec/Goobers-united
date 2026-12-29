package dev.grimm.tides.client.vfx;

import dev.grimm.tides.vfx.VfxDefinition;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/** One model of one running effect, with its own animation state. */
final class VfxActor implements GeoAnimatable {

	final VfxDefinition.Actor definition;
	private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this, false);
	/** Where it was last drawn, for sounds and particles written into the animation. */
	Vec3 position = Vec3.ZERO;
	float alpha;
	/** The actor's own time in ticks, which its animation follows. */
	double time;
	/** Set if drawing it failed, so that one bad asset does not fail every frame. */
	boolean broken;

	VfxActor(VfxDefinition.Actor definition) {
		this.definition = definition;
	}

	@Override
	public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
		definition.animation().filter(name -> definition.animations().isPresent()).ifPresent(name -> {
			RawAnimation animation = RawAnimation.begin().thenPlayAndHold(name);
			controllers.add(new AnimationController<VfxActor>(this, "vfx", 0, state -> state.setAndContinue(animation))
					// Sound keyframes: the effect name is a sound ID.
					.setSoundKeyframeHandler(event -> VfxManager.playSound(
							ResourceLocation.parse(event.getKeyframeData().getSound()), position, 1, 1))
					// Particle keyframes: the effect name is a particle ID, spawned at the model.
					.setParticleKeyframeHandler(event -> {
						var particle = VfxManager.particle(ResourceLocation.parse(event.getKeyframeData().getEffect()));
						var level = net.minecraft.client.Minecraft.getInstance().level;
						if (particle != null && level != null) {
							level.addParticle(particle, position.x, position.y, position.z, 0, 0, 0);
						}
					}));
		});
	}

	@Override
	public AnimatableInstanceCache getAnimatableInstanceCache() {
		return cache;
	}

	@Override
	public double getTick(Object object) {
		return time;
	}
}
