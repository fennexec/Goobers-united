package dev.malady.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.client.agility.DoorSwings;
import dev.malady.client.anatomy.AnatomyView;
import dev.malady.client.device.HiddenDuctRenderer;
import dev.malady.client.hearth.FallingTrees;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.state.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hidden ducts, falling trees and swinging doors have no block that could draw them. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	@Inject(method = "submitBlockEntities", at = @At("TAIL"))
	private void malady$ducts(PoseStack poses, LevelRenderState state, SubmitNodeStorage collector, CallbackInfo info) {
		HiddenDuctRenderer.submit(poses, state.cameraRenderState.pos, collector);
		FallingTrees.submit(poses, state.cameraRenderState.pos, collector);
		DoorSwings.submit(poses, state.cameraRenderState.pos, collector);
		AnatomyView.submit(poses, state.cameraRenderState.pos, collector);
	}
}
