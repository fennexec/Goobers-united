package dev.malady.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.client.TreatingClient;
import dev.malady.client.animation.Holding;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Moves what a player holds against the hand. */
@Mixin(ItemInHandLayer.class)
abstract class ItemInHandLayerMixin {
	@Inject(method = "submitArmWithItem", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"))
	private void malady$move(ArmedEntityRenderState state, ItemStackRenderState item, HumanoidArm arm, PoseStack poses, SubmitNodeCollector collector, int light, CallbackInfo info) {
		boolean right = arm == HumanoidArm.RIGHT;
		TreatingClient.Pose tending = state.getData(TreatingClient.POSE);
		if (tending != null) {
			poses.mulPose(Holding.atWork(tending.item(), right));
			return;
		}
		Holding.Pose held = state.getData(Holding.KEY);
		if (held != null && held.right() == right && ((RenderLayer<?, ?>) (Object) this).getParentModel() instanceof HumanoidModel<?> model) {
			Holding.moveItem(poses, held, right ? model.rightArm : model.leftArm);
		}
	}
}
