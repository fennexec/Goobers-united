package dev.malady.client.mixin;

import dev.malady.client.agility.AgilityClient;
import dev.malady.client.agility.AgilityPose;
import dev.malady.client.agility.DoorHands;
import dev.malady.client.agility.Hanging;
import dev.malady.client.agility.Running;
import dev.malady.client.DrinkingClient;
import dev.malady.client.TraumaPose;
import dev.malady.client.TreatingClient;
import dev.malady.client.animation.Holding;
import dev.malady.client.animation.PlayerAnimations;
import dev.malady.client.animation.Reaching;
import dev.malady.client.hearth.WorkClient;
import dev.malady.injury.BodyPart;
import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.animation.KeyframeAnimation;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.Map;

/** Plays Malady's animations on players and on the armor they wear, which has models of its own. */
@Mixin(HumanoidModel.class)
abstract class HumanoidModelMixin extends EntityModel<HumanoidRenderState> {
	@Unique
	private final Map<AnimationDefinition, KeyframeAnimation> malady$tending = new HashMap<>();
	@Unique
	private KeyframeAnimation malady$drink;
	@Unique
	private KeyframeAnimation malady$collapse;
	@Unique
	private KeyframeAnimation malady$limpRight;
	@Unique
	private KeyframeAnimation malady$limpLeft;

	private HumanoidModelMixin(ModelPart root) {
		super(root);
	}

	@Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V", at = @At("TAIL"))
	private void malady$animate(HumanoidRenderState state, CallbackInfo info) {
		Running.Pose running = state.getData(Running.KEY);
		if (running != null) { // everything else goes on top of it
			AgilityPose.run((HumanoidModel<?>) (Object) this, running, state);
			AgilityPose.jump((HumanoidModel<?>) (Object) this, running, state);
		}
		DrinkingClient.Pose pose = state.getData(DrinkingClient.POSE);
		if (pose != null) {
			if (malady$drink == null) {
				malady$drink = PlayerAnimations.DRINK.bake(root());
			}
			malady$drink.apply((long) (pose.ticks() * 50), pose.weight());
		}
		TreatingClient.Pose tending = state.getData(TreatingClient.POSE);
		if (tending != null) {
			AnimationDefinition work = tending.wraps() ? tending.rightWorks() ? PlayerAnimations.WRAP_RIGHT : PlayerAnimations.WRAP_LEFT
					: tending.rightWorks() ? PlayerAnimations.SEW_RIGHT : PlayerAnimations.SEW_LEFT;
			malady$tend(tending.stance().animation(), tending);
			if (tending.wound() == null) {
				malady$tend(work, tending);
				Reaching.tendOwn((HumanoidModel<?>) (Object) this, tending);
			} else {
				Reaching.tend((HumanoidModel<?>) (Object) this, tending);
			}
		}
		WorkClient.Pose work = state.getData(WorkClient.KEY);
		if (work != null) {
			if (WorkClient.kneels(work)) {
				malady$tending.computeIfAbsent(PlayerAnimations.TEND_LYING, definition -> definition.bake(root())).apply((long) (work.ticks() * 50), work.weight());
			}
			WorkClient.apply((HumanoidModel<?>) (Object) this, work);
		}
		Holding.Pose held = state.getData(Holding.KEY);
		if (held != null) { // a blow is seen through it
			Holding.hold((HumanoidModel<?>) (Object) this, held, held.weight() * (1 - Mth.sin(state.attackTime * Mth.PI)));
		}
		Reaching.Offer offer = state.getData(Reaching.OFFER);
		if (offer != null) {
			Reaching.offer((HumanoidModel<?>) (Object) this, offer);
		}
		if (running != null) {
			AgilityPose.slide((HumanoidModel<?>) (Object) this, running, state);
		}
		DoorHands.InModel door = state.getData(DoorHands.KEY);
		if (door != null) {
			DoorHands.apply((HumanoidModel<?>) (Object) this, door);
		}
		Hanging.InModel hanging = state.getData(Hanging.KEY);
		if (hanging != null) {
			AgilityPose.hang((HumanoidModel<?>) (Object) this, hanging);
		}
		AgilityPose.Hold over = state.getData(AgilityClient.OVER);
		if (over != null) {
			AgilityPose.apply((HumanoidModel<?>) (Object) this, over);
		}
		AgilityClient.Crawl crawl = state.getData(AgilityClient.CRAWL);
		if (crawl != null) {
			AgilityPose.crawl((HumanoidModel<?>) (Object) this, crawl, state);
		}
		TraumaPose trauma = state.getData(TraumaPose.KEY);
		if (trauma == null || trauma == TraumaPose.NONE) {
			return;
		}
		if (malady$collapse == null) {
			malady$collapse = PlayerAnimations.COLLAPSE.bake(root());
			malady$limpRight = PlayerAnimations.LIMP_RIGHT.bake(root());
			malady$limpLeft = PlayerAnimations.LIMP_LEFT.bake(root());
		}
		if (trauma.fallen() >= 0) {
			malady$collapse.apply((long) (trauma.fallen() * 50), 1);
		} else if (!state.isPassenger && state.swimAmount == 0 && crawl == null && over == null && hanging == null) {
			// One step cycle of Minecraft's legs, 2 pi / 0.6662, is the second the animation lasts
			(trauma.limp() == BodyPart.RIGHT_LEG ? malady$limpRight : malady$limpLeft)
					.applyWalk(state.walkAnimationPos, state.walkAnimationSpeed, 2.12f, 2);
		}
	}

	@Unique
	private void malady$tend(AnimationDefinition animation, TreatingClient.Pose pose) {
		malady$tending.computeIfAbsent(animation, definition -> definition.bake(root())).apply((long) (pose.ticks() * 50), pose.weight());
	}
}
