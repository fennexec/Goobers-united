package dev.bellum.client.mixin;

import dev.bellum.client.bench.BenchArms;
import dev.bellum.client.bench.BenchClient;
import dev.bellum.client.gun.GunPose;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Both arms at the gun. After Malady's mixin, which lets them swing with the steps. */
@Mixin(value = HumanoidModel.class, priority = 1500)
abstract class HumanoidModelMixin {
	@Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V", at = @At("TAIL"))
	private void bellum$gun(HumanoidRenderState state, CallbackInfo info) {
		BenchClient.Reach reach = state.getData(BenchClient.KEY);
		if (reach != null) {
			BenchArms.apply(reach, (HumanoidModel<?>) (Object) this, state);
			return;
		}
		GunPose pose = state.getData(GunPose.KEY);
		if (pose != null) {
			pose.apply((HumanoidModel<?>) (Object) this, state);
		}
	}
}
