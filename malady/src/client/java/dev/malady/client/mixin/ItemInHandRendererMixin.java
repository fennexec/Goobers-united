package dev.malady.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.client.DrinkingClient;
import dev.malady.client.TreatingClient;
import dev.malady.client.animation.FirstPersonSip;
import dev.malady.client.animation.FirstPersonTend;
import dev.malady.client.animation.Holding;
import dev.malady.client.hearth.WorkClient;
import dev.malady.client.screen.TreatmentScreen;
import dev.malady.injury.BodyPart;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** One's own arms in first person: down into the water and up to the mouth, both at a wound, or holding one of Malady's items. */
@Mixin(ItemInHandRenderer.class)
abstract class ItemInHandRendererMixin {
	@Shadow
	private void renderPlayerArm(PoseStack poses, SubmitNodeCollector collector, int light, float equip, float swing, HumanoidArm arm) {
		throw new AssertionError();
	}

	@Shadow
	public abstract void renderItem(LivingEntity entity, ItemStack stack, ItemDisplayContext context, PoseStack poses, SubmitNodeCollector collector, int light);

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

	@Inject(method = "renderHandsWithItems", at = @At("HEAD"))
	private void malady$work(float partialTick, PoseStack poses, SubmitNodeCollector collector, LocalPlayer player, int light, CallbackInfo info) {
		WorkClient.Pose work = WorkClient.pose(player, partialTick);
		if (work != null && !player.isInvisible()) {
			WorkClient.inView(poses, work, player.getMainHandItem(), (arm, placed) -> renderPlayerArm(placed, collector, light, 0, 0, arm),
					placed -> renderItem(player, player.getMainHandItem(), ItemDisplayContext.NONE, placed, collector, light));
		}
	}

	@Inject(method = "renderHandsWithItems", at = @At("HEAD"))
	private void malady$tend(float partialTick, PoseStack poses, SubmitNodeCollector collector, LocalPlayer player, int light, CallbackInfo info) {
		TreatingClient.Pose pose = TreatingClient.pose(player, partialTick);
		TreatingClient.Offered offered = pose == null ? TreatingClient.offered(player, partialTick) : null;
		if (offered != null) {
			boolean right = offered.arm() == BodyPart.RIGHT_ARM;
			poses.pushPose();
			FirstPersonTend.placeOffered(poses, offered.weight(), right);
			renderPlayerArm(poses, collector, light, 0, 0, right ? HumanoidArm.RIGHT : HumanoidArm.LEFT);
			poses.popPose();
		}
		if (pose == null || Minecraft.getInstance().screen instanceof TreatmentScreen) { // which shows them from near
			return;
		}
		for (HumanoidArm arm : HumanoidArm.values()) {
			poses.pushPose();
			FirstPersonTend.placeArm(poses, pose, arm == HumanoidArm.RIGHT);
			renderPlayerArm(poses, collector, light, 0, 0, arm);
			poses.popPose();
		}
		if (!pose.item().isEmpty()) {
			poses.pushPose();
			FirstPersonTend.placeItem(poses, pose);
			renderItem(player, pose.item(), ItemDisplayContext.NONE, poses, collector, light);
			poses.popPose();
		}
	}

	/** The hands are busy. */
	@Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
	private void malady$busy(AbstractClientPlayer player, float partialTick, float pitch, InteractionHand hand, float swing, ItemStack stack, float equip,
			PoseStack poses, SubmitNodeCollector collector, int light, CallbackInfo info) {
		TreatingClient.Offered offered = TreatingClient.offered(player, partialTick);
		HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
		if (WorkClient.pose(player, partialTick) != null || TreatingClient.pose(player, partialTick) != null || offered != null && offered.arm() == (arm == HumanoidArm.RIGHT ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM)) {
			info.cancel();
			return;
		}
		Holding.Pose held = hand == InteractionHand.MAIN_HAND && !player.isScoping() ? Holding.pose(player, stack, partialTick) : null;
		if (held == null) {
			return;
		}
		info.cancel();
		for (int i = 0; i < (held.bothArms() && offered == null ? 2 : 1) && !player.isInvisible(); i++) {
			poses.pushPose();
			Holding.placeArm(poses, held, i == 0, equip, swing);
			renderPlayerArm(poses, collector, light, 0, 0, i == 0 ? arm : arm.getOpposite());
			poses.popPose();
		}
		poses.pushPose();
		Holding.placeItem(poses, held, equip, swing);
		renderItem(player, stack, ItemDisplayContext.NONE, poses, collector, light);
		poses.popPose();
		if (!held.pill().isEmpty()) {
			poses.pushPose();
			Holding.placePill(poses, held, equip);
			renderItem(player, held.pill(), ItemDisplayContext.NONE, poses, collector, light);
			poses.popPose();
		}
	}
}
