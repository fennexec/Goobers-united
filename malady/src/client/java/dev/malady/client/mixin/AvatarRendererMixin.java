package dev.malady.client.mixin;

import dev.malady.client.DrinkingClient;
import dev.malady.client.TraumaPose;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells the model what a player is doing. */
@Mixin(AvatarRenderer.class)
abstract class AvatarRendererMixin {
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("TAIL"))
	private void malady$pose(Avatar avatar, AvatarRenderState state, float partialTick, CallbackInfo info) {
		state.setData(DrinkingClient.POSE, avatar instanceof Player player ? DrinkingClient.pose(player, partialTick) : null);
		TraumaPose pose = avatar instanceof Player player ? TraumaPose.of(player, partialTick) : TraumaPose.NONE;
		state.setData(TraumaPose.KEY, pose);
		if (pose.fallen() >= 0) { // the animation lays the body down, not Minecraft's swimming
			state.swimAmount = 0;
			state.isVisuallySwimming = false;
			state.pose = Pose.STANDING;
			state.xRot = 0;
			state.yRot = 0;
		}
	}
}
