package dev.bellum.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.bellum.client.bench.BenchClient;
import dev.bellum.client.bench.BenchScreen;
import dev.bellum.client.gun.GunClient;
import dev.bellum.client.gun.GunView;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Whoever aims looks closer and keeps the head still; and a gun moves with the steps in its own way. */
@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
	@ModifyReturnValue(method = "getFov", at = @At("RETURN"))
	private float bellum$aim(float fov, Camera camera, float partialTick, boolean world) {
		if (world && BenchClient.works()) {
			return BenchScreen.FOV;
		}
		float seen = world ? fov * GunClient.zoom(partialTick) : fov;
		GunView.fov(world, seen);
		return seen;
	}

	@ModifyExpressionValue(method = "bobView", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/entity/ClientAvatarState;getInterpolatedBob(F)F"))
	private float bellum$steady(float bob) {
		var player = Minecraft.getInstance().player;
		return player == null ? bob : BenchClient.works() ? 0 : bob * GunClient.bobs(player);
	}

	@WrapOperation(method = "renderItemInHand", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;bobView(Lcom/mojang/blaze3d/vertex/PoseStack;F)V"))
	private void bellum$ownSteps(GameRenderer renderer, PoseStack poses, float partialTick, Operation<Void> original) {
		var player = Minecraft.getInstance().player;
		if (player == null || !GunClient.holds(player)) {
			original.call(renderer, poses, partialTick);
		}
	}

	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;bobHurt(Lcom/mojang/blaze3d/vertex/PoseStack;F)V"))
	private void bellum$look(GameRenderer renderer, PoseStack poses, float partialTick, Operation<Void> original) {
		original.call(renderer, poses, partialTick);
		if (!BenchClient.works()) {
			GunView.look(poses, partialTick);
		}
	}
}
