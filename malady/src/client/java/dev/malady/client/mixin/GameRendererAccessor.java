package dev.malady.client.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** For blurred sight, and hands that are at a place in the world. */
@Mixin(GameRenderer.class)
public interface GameRendererAccessor {
	@Invoker("setPostEffect")
	void malady$setPostEffect(ResourceLocation effect);

	@Invoker("getFov")
	float malady$getFov(Camera camera, float partialTick, boolean changing);
}
