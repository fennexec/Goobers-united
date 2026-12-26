package dev.nextech.client.mixin;

import dev.nextech.client.Assembling;
import dev.nextech.client.HandLaptop;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The arms of a player who holds a laptop ({@link HandLaptop}) or builds a machine ({@link Assembling}); the armour's models are posed by the same method. */
@Mixin(HumanoidModel.class)
abstract class HumanoidModelMixin {
	@Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V", at = @At("TAIL"))
	private void nextech$laptop(HumanoidRenderState state, CallbackInfo info) {
		Assembling.Pose work = state.getData(Assembling.POSE);
		if (work != null) {
			Assembling.pose((HumanoidModel<?>) (Object) this, work);
			return;
		}
		HandLaptop.Hold hold = state.getData(HandLaptop.HOLD);
		if (hold != null) {
			HandLaptop.pose((HumanoidModel<?>) (Object) this, state, hold);
		}
	}
}
