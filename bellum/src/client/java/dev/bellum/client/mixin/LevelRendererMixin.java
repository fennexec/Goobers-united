package dev.bellum.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bellum.client.effect.Effects;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.state.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	@Inject(method = "submitBlockEntities", at = @At("TAIL"))
	private void bellum$effects(PoseStack poses, LevelRenderState state, SubmitNodeStorage collector, CallbackInfo info) {
		Effects.submit(poses, state.cameraRenderState.pos, collector);
	}
}
