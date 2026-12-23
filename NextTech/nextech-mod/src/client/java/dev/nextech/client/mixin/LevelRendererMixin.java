package dev.nextech.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nextech.client.CableRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.state.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws the hidden cables ({@link CableRenderer}) along with the block entities: a cable cell has no block that could. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	@Inject(method = "submitBlockEntities", at = @At("TAIL"))
	private void nextech$cables(PoseStack pose, LevelRenderState state, SubmitNodeStorage out, CallbackInfo info) {
		CableRenderer.submit(pose, state.cameraRenderState.pos, out);
	}
}
