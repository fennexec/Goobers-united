package dev.grimm.tides.client.vfx;

import com.geckolib.animatable.GeoAnimatable;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.RawAnimation;
import com.geckolib.util.GeckoLibUtil;
import dev.grimm.tides.vfx.VfxDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/** One model of one running effect, with its own animation state. */
final class VfxActor implements GeoAnimatable {

	final VfxDefinition.Actor definition;
	private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this, false);
	/** Where it was last drawn, for sounds and particles written into the animation. */
	Vec3 position = Vec3.ZERO;
	float alpha;
	/** Set if drawing it failed, so that one bad asset does not fail every frame. */
	boolean broken;

	VfxActor(VfxDefinition.Actor definition) {
		this.definition = definition;
	}

	@Override
	public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
		definition.animation().filter(_ -> definition.animations().isPresent()).ifPresent(name -> {
			RawAnimation animation = RawAnimation.begin().thenPlayAndHold(name);
			controllers.add(new AnimationController<VfxActor>("vfx", 0, test -> test.setAndContinue(animation))
					// Sound keyframes: the effect name is a sound ID.
					.setSoundKeyframeHandler(event -> VfxManager.playSound(
							Identifier.parse(event.keyframeData().getSound()), position, 1, 1))
					// Particle keyframes: the effect name is a particle ID, spawned at the model.
					.setParticleKeyframeHandler(event -> {
						var particle = VfxManager.particle(Identifier.parse(event.keyframeData().getEffect()));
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
}
