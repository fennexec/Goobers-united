package dev.nextech.client.mixin;

import dev.nextech.client.Assembling;
import dev.nextech.client.HandLaptop;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Notes how a player holds a laptop ({@link HandLaptop}) and builds a machine ({@link Assembling}) with what is drawn of them. */
@Mixin(AvatarRenderer.class)
abstract class AvatarRendererMixin {
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("TAIL"))
	private void nextech$laptop(Avatar avatar, AvatarRenderState state, float partial, CallbackInfo info) {
		state.setData(HandLaptop.HOLD, HandLaptop.hold(avatar, partial));
		Assembling.extract(avatar, state, partial);
	}
}
