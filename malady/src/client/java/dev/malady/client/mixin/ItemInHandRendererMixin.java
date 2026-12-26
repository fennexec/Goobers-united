package dev.malady.client.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.malady.client.agility.DoorHands;
import dev.malady.client.agility.FirstPersonAgility;
import dev.malady.client.agility.HandSwing;
import dev.malady.injury.Trauma;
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
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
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
	private void malady$agility(float partialTick, PoseStack poses, SubmitNodeCollector collector, LocalPlayer player, int light, CallbackInfo info) {
		if (!player.isInvisible() && !Trauma.onBack(player)) {
			FirstPersonAgility.inView(poses, player, partialTick, (arm, placed) -> renderPlayerArm(placed, collector, light, 0, 0, arm));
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

	/** Hands swing with the steps. The other one is seen as well while running, though Minecraft shows it only if it holds something. */
	@WrapMethod(method = "renderArmWithItem")
	private void malady$swing(AbstractClientPlayer player, float partialTick, float pitch, InteractionHand hand, float swing, ItemStack stack, float equip, PoseStack poses,
			SubmitNodeCollector collector, int light, Operation<Void> original) {
		if (!(player instanceof LocalPlayer self) || stack.has(DataComponents.MAP_ID)) {
			original.call(player, partialTick, pitch, hand, swing, stack, equip, poses, collector, light);
			return;
		}
		if (DoorHands.of(player, partialTick) != null) { // what the other hand holds stays still
			swing = 0;
		}
		HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
		boolean right = arm == HumanoidArm.RIGHT;
		DrinkingClient.Pose drinks = DrinkingClient.pose(player, partialTick);
		boolean main = hand == InteractionHand.MAIN_HAND;
		if (stack.isEmpty() && (!main || swing == 0) && drinks == null && HandSwing.runs(self, main, partialTick) > (main && HandSwing.stillUp() ? 0.5f : 0.02f) && malady$isFree(self, arm, partialTick)) {
			poses.pushPose();
			HandSwing.place(poses, self, right, main, partialTick);
			renderPlayerArm(poses, collector, light, 0, 0, arm);
			poses.popPose();
			return;
		}
		if (stack.isEmpty() && !main) {
			return;
		}
		poses.pushPose();
		HandSwing.apply(poses, self, right, stack.isEmpty(), swing > 0 ? 1 : drinks == null ? 0 : drinks.weight(), partialTick);
		original.call(player, partialTick, pitch, hand, swing, stack, equip, poses, collector, light);
		poses.popPose();
	}

	/** Whether the other hand has nothing to do, for itself or with what the main hand holds. */
	@Unique
	private static boolean malady$isFree(LocalPlayer player, HumanoidArm arm, float partialTick) {
		ItemStack main = player.getMainHandItem();
		Holding.Pose held = Holding.pose(player, main, partialTick);
		return !player.isInvisible() && !player.isScoping() && !player.isUsingItem() && !main.has(DataComponents.MAP_ID) && !main.has(DataComponents.CHARGED_PROJECTILES) && (held == null || !held.bothArms())
				&& !FirstPersonAgility.busy(player, arm, partialTick) && WorkClient.pose(player, partialTick) == null && TreatingClient.pose(player, partialTick) == null
				&& TreatingClient.offered(player, partialTick) == null;
	}

	/** The hands are busy. */
	@Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
	private void malady$busy(AbstractClientPlayer player, float partialTick, float pitch, InteractionHand hand, float swing, ItemStack stack, float equip,
			PoseStack poses, SubmitNodeCollector collector, int light, CallbackInfo info) {
		if (Trauma.onBack(player) && !player.isUsingItem() && DrinkingClient.pose(player, partialTick) == null) { // lies there, the arms beside the body
			info.cancel();
			return;
		}
		TreatingClient.Offered offered = TreatingClient.offered(player, partialTick);
		HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
		if (player instanceof LocalPlayer self && FirstPersonAgility.busy(self, arm, partialTick) || WorkClient.pose(player, partialTick) != null || TreatingClient.pose(player, partialTick) != null || offered != null && offered.arm() == (arm == HumanoidArm.RIGHT ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM)) {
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
