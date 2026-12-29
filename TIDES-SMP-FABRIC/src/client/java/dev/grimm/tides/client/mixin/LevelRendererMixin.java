package dev.grimm.tides.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.grimm.tides.client.vfx.VfxRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.state.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds the models of the running effects to what the level draws. Fabric API has no event for it on 1.21.9. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
	@Inject(method = "submitBlockEntities", at = @At("TAIL"))
	private void tides$submitEffects(PoseStack poses, LevelRenderState level, SubmitNodeStorage collector, CallbackInfo ci) {
		VfxRenderer.render(poses, collector, level.cameraRenderState);
	}
}
