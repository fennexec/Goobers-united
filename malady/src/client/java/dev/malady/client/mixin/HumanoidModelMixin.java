package dev.malady.client.mixin;

import dev.malady.client.DrinkingClient;
import dev.malady.client.TraumaPose;
import dev.malady.client.animation.PlayerAnimations;
import dev.malady.injury.BodyPart;
import net.minecraft.client.animation.KeyframeAnimation;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Plays Malady's animations on players and on the armor they wear, which has models of its own. */
@Mixin(HumanoidModel.class)
abstract class HumanoidModelMixin extends EntityModel<HumanoidRenderState> {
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
		DrinkingClient.Pose pose = state.getData(DrinkingClient.POSE);
		if (pose != null) {
			if (malady$drink == null) {
				malady$drink = PlayerAnimations.DRINK.bake(root());
			}
			malady$drink.apply((long) (pose.ticks() * 50), pose.weight());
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
		} else if (!state.isPassenger && state.swimAmount == 0) {
			// One step cycle of Minecraft's legs, 2 pi / 0.6662, is the second the animation lasts
			(trauma.limp() == BodyPart.RIGHT_LEG ? malady$limpRight : malady$limpLeft)
					.applyWalk(state.walkAnimationPos, state.walkAnimationSpeed, 2.12f, 2);
		}
	}
}
