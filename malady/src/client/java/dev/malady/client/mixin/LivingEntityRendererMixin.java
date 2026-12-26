package dev.malady.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.llamalad7.mixinextras.sugar.Local;
import dev.malady.client.hunting.CarcassView;
import dev.malady.client.hunting.HuntingClient;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Animals that lie: on their legs when they cannot get up, and dead on the ground instead of half in it. */
@Mixin(LivingEntityRenderer.class)
abstract class LivingEntityRendererMixin {
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V", at = @At("TAIL"))
	private void malady$lies(LivingEntity body, LivingEntityRenderState state, float partialTick, CallbackInfo info) {
		HuntingClient.Lying lying = HuntingClient.lying(body, partialTick);
		state.setData(HuntingClient.KEY, lying);
		if (lying != null && state.deathTime > 0) {
			state.hasRedOverlay = false;
		}
		float glass = CarcassView.into(body, partialTick);
		state.setData(HuntingClient.GLASS, glass);
		if (glass > 0) { // drawn as Minecraft draws the invisible for those who may see them
			state.isInvisible = true;
			state.isInvisibleToPlayer = false;
		}
	}

	@ModifyConstant(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V", constant = @Constant(intValue = 654311423))
	private int malady$glass(int faint, @Local(argsOnly = true) LivingEntityRenderState state) {
		Float glass = state.getData(HuntingClient.GLASS);
		return glass == null || glass == 0 ? faint : Mth.lerpInt(glass, 255, 40) << 24 | 0xFFFFFF;
	}

	@Inject(method = "setupRotations", at = @At("HEAD"))
	private void malady$lie(LivingEntityRenderState state, PoseStack poses, float turned, float scale, CallbackInfo info) {
		HuntingClient.Lying lying = state.getData(HuntingClient.KEY);
		if (lying != null) {
			float yaw = turned * Mth.DEG_TO_RAD;
			poses.translate(-lying.aside() * Mth.cos(yaw), lying.up(), -lying.aside() * Mth.sin(yaw));
		}
	}
}
