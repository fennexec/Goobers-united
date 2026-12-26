package dev.bellum.client.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.bellum.client.bench.BenchClient;
import dev.bellum.client.gun.GunClient;
import dev.bellum.client.gun.GunView;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A gun is drawn with both hands, all at once. After Malady's mixins, so that nothing swings what is not there. */
@Mixin(value = ItemInHandRenderer.class, priority = 1500)
abstract class ItemInHandRendererMixin {
	@Inject(method = "renderHandsWithItems", at = @At("HEAD"))
	private void bellum$gun(float partialTick, PoseStack poses, SubmitNodeCollector collector, LocalPlayer player, int light, CallbackInfo info) {
		if (BenchClient.works()) {
			return; // the hands are at the bench
		}
		GunView.submit(poses, collector, player, partialTick, light);
	}

	@WrapMethod(method = "renderArmWithItem")
	private void bellum$noArm(AbstractClientPlayer player, float partialTick, float pitch, InteractionHand hand, float swing, ItemStack stack, float equip, PoseStack poses,
			SubmitNodeCollector collector, int light, Operation<Void> original) {
		if (!GunClient.holds(player) && !BenchClient.works()) {
			original.call(player, partialTick, pitch, hand, swing, stack, equip, poses, collector, light);
		}
	}
}
