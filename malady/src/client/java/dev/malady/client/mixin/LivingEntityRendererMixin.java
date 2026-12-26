package dev.malady.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.client.hunting.HuntingClient;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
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
