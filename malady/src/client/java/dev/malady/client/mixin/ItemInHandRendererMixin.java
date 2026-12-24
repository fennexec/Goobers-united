package dev.malady.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.client.DrinkingClient;
import dev.malady.client.animation.FirstPersonSip;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Moves one's own arm in first person: down into the water, then up to the mouth. */
@Mixin(ItemInHandRenderer.class)
abstract class ItemInHandRendererMixin {
	@Inject(method = "renderArmWithItem", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderPlayerArm(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;IFFLnet/minecraft/world/entity/HumanoidArm;)V"))
	private void malady$drink(AbstractClientPlayer player, float partialTick, float pitch, InteractionHand hand, float swing, ItemStack stack, float equip,
			PoseStack poses, SubmitNodeCollector collector, int light, CallbackInfo info) {
		DrinkingClient.Pose pose = DrinkingClient.pose(player, partialTick);
		if (pose == null) {
			return;
		}
		FirstPersonSip.apply(poses, pose, player.getMainArm() == HumanoidArm.RIGHT);
	}
}
