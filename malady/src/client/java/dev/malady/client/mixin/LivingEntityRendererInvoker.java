package dev.malady.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LivingEntityRenderer.class)
public interface LivingEntityRendererInvoker {
	@Invoker("setupRotations")
	void malady$setupRotations(LivingEntityRenderState state, PoseStack poses, float bodyRot, float scale);

	@Invoker("scale")
	void malady$scale(LivingEntityRenderState state, PoseStack poses);
}
