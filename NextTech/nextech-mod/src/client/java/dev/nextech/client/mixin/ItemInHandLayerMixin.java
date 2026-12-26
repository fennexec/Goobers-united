package dev.nextech.client.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.nextech.client.Assembling;
import dev.nextech.client.HandLaptop;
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

/** Draws a laptop where its player carries it ({@link HandLaptop}), not at the end of the arm, and the tool of a player who builds a machine ({@link Assembling}). */
@Mixin(ItemInHandLayer.class)
abstract class ItemInHandLayerMixin {
	@WrapMethod(method = "submitArmWithItem")
	private void nextech$laptop(ArmedEntityRenderState state, ItemStackRenderState item, HumanoidArm arm, PoseStack pose, SubmitNodeCollector out,
			int light, Operation<Void> original) {
		HandLaptop.Hold hold = state.getData(HandLaptop.HOLD);
		if (hold != null && hold.right() == (arm == HumanoidArm.RIGHT) && ((RenderLayer<?, ?>) (Object) this).getParentModel() instanceof HumanoidModel<?> model) {
			HandLaptop.onBody(model, hold, pose, out, light);
			return;
		}
		original.call(state, item, arm, pose, out, light);
	}

	/** The hands of a player at work are empty, and for empty hands the method above is not asked. */
	@Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/ArmedEntityRenderState;FF)V", at = @At("TAIL"))
	private void nextech$tool(PoseStack pose, SubmitNodeCollector out, int light, ArmedEntityRenderState state, float yaw, float pitch, CallbackInfo info) {
		Assembling.Pose work = state.getData(Assembling.POSE);
		if (work != null && ((RenderLayer<?, ?>) (Object) this).getParentModel() instanceof HumanoidModel<?> model) {
			Assembling.tool(model, work, pose, out, light);
		}
	}
}
