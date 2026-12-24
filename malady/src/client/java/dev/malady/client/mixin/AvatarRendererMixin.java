package dev.malady.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.client.DrinkingClient;
import dev.malady.client.climate.ClimateClient;
import dev.malady.client.TraumaPose;
import dev.malady.client.TreatingClient;
import dev.malady.client.dressing.DressingLayer;
import dev.malady.client.dressing.WoundLook;
import dev.malady.client.hearth.WorkClient;
import dev.malady.client.wear.WearLayer;
import dev.malady.client.animation.Holding;
import dev.malady.client.animation.Reaching;
import dev.malady.client.animation.Wound;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Trauma;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells the model what a player is doing. */
@Mixin(AvatarRenderer.class)
abstract class AvatarRendererMixin {
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("TAIL"))
	private void malady$pose(Avatar avatar, AvatarRenderState state, float partialTick, CallbackInfo info) {
		state.isFullyFrozen |= avatar instanceof Player player && ClimateClient.shivers(player);
		state.setData(DrinkingClient.POSE, avatar instanceof Player player ? DrinkingClient.pose(player, partialTick) : null);
		WoundLook look = avatar instanceof Player player ? WoundLook.of(player, partialTick) : WoundLook.NONE;
		state.setData(WoundLook.KEY, look);
		state.setData(WearLayer.KEY, avatar instanceof Player player ? WearLayer.look(player, partialTick, false) : null);
		state.arrowCount = Math.max(0, state.arrowCount - look.stuck().size()); // those are seen in their wounds
		WorkClient.Pose work = avatar instanceof Player player ? WorkClient.pose(player, partialTick) : null;
		state.setData(WorkClient.KEY, work);
		TreatingClient.Pose tending = avatar instanceof Player player ? TreatingClient.pose(player, partialTick) : null;
		AvatarRenderer<?> self = (AvatarRenderer<?>) (Object) this;
		TreatingClient.Offered offered = avatar instanceof Player player && !Trauma.collapsed(player) ? TreatingClient.offered(player, partialTick) : null;
		state.setData(Reaching.OFFER, offered == null ? null : new Reaching.Offer(Wound.inModel(self, state, offered.to()), offered.arm() == BodyPart.RIGHT_ARM, offered.weight()));
		if (tending != null && tending.place() != null) { // turns to the wound, not where the eyes happened to be
			float yaw = (float) Math.toDegrees(Math.atan2(state.x - tending.place().x, tending.place().z - state.z));
			state.bodyRot = Mth.rotLerp(tending.weight(), state.bodyRot, yaw);
			state.yRot *= 1 - tending.weight();
			tending = tending.inModel(Wound.inModel(self, state, tending.place()), tending.handPlace() == null ? null : Wound.inModel(self, state, tending.handPlace()));
		}
		state.setData(TreatingClient.POSE, tending);
		Holding.Pose held = avatar instanceof Player player && offered == null && work == null && !state.isFallFlying && state.swimAmount == 0
				? Holding.pose(player, player.getMainHandItem(), partialTick) : null;
		state.setData(Holding.KEY, held);
		if (held != null && !held.pill().isEmpty()) {
			Minecraft.getInstance().getItemModelResolver().updateForLiving(held.right() ? state.leftHandItem : state.rightHandItem, held.pill(),
					held.right() ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, avatar);
		}
		if (tending != null) { // the hands hold what they work with, not what is chosen in the hotbar
			state.rightHandItem.clear();
			state.leftHandItem.clear();
			state.rightArmPose = HumanoidModel.ArmPose.EMPTY;
			state.leftArmPose = HumanoidModel.ArmPose.EMPTY;
			if (!tending.item().isEmpty()) {
				Minecraft.getInstance().getItemModelResolver().updateForLiving(tending.rightWorks() ? state.rightHandItem : state.leftHandItem, tending.item(),
						tending.rightWorks() ? ItemDisplayContext.THIRD_PERSON_RIGHT_HAND : ItemDisplayContext.THIRD_PERSON_LEFT_HAND, avatar);
			}
		}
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

	@Inject(method = "renderRightHand", at = @At("TAIL"))
	private void malady$rightDressing(PoseStack poses, SubmitNodeCollector collector, int light, ResourceLocation skin, boolean sleeve, CallbackInfo info) {
		DressingLayer.submitOwnArm(poses, collector, light, true);
		WearLayer.submitOwnArm(poses, collector, light, true);
	}

	@Inject(method = "renderLeftHand", at = @At("TAIL"))
	private void malady$leftDressing(PoseStack poses, SubmitNodeCollector collector, int light, ResourceLocation skin, boolean sleeve, CallbackInfo info) {
		DressingLayer.submitOwnArm(poses, collector, light, false);
		WearLayer.submitOwnArm(poses, collector, light, false);
	}
}
