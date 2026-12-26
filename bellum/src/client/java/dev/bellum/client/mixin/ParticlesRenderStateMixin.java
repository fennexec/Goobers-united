package dev.bellum.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bellum.client.effect.Effects;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.state.ParticlesRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Smoke and flames come when Minecraft draws its own particles. */
@Mixin(ParticlesRenderState.class)
abstract class ParticlesRenderStateMixin {
	@Inject(method = "submit", at = @At("TAIL"))
	private void bellum$effects(SubmitNodeStorage collector, CameraRenderState camera, CallbackInfo info) {
		Effects.submitLate(new PoseStack(), camera.pos, collector);
	}
}
