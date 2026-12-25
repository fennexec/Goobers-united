package dev.malady.client.mixin;

import dev.malady.client.agility.AgilityClient;
import dev.malady.client.agility.AgilityPose;
import dev.malady.client.agility.DoorHands;
import dev.malady.client.agility.Hanging;
import dev.malady.client.agility.Running;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.client.DrinkingClient;
import dev.malady.client.climate.ClimateClient;
import dev.malady.client.TraumaPose;
import dev.malady.client.TreatingClient;
import dev.malady.client.dressing.DressingLayer;
import dev.malady.client.dressing.WoundLook;
import dev.malady.client.hearth.WorkClient;
import dev.malady.client.herbs.MortarWork;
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
		TreatingClient.Pose tending = avatar instanceof Player player ? TreatingClient.pose(player, partialTick) : null;
		AvatarRenderer<?> self = (AvatarRenderer<?>) (Object) this;
		if (work != null && MortarWork.at(work)) {
			work = MortarWork.stepUp(self, state, work, avatar.getPosition(partialTick));
		}
		state.setData(WorkClient.KEY, work);
		TreatingClient.Offered offered = avatar instanceof Player player && !Trauma.collapsed(player) ? TreatingClient.offered(player, partialTick) : null;
		state.setData(Reaching.OFFER, offered == null ? null : new Reaching.Offer(Wound.inModel(self, state, offered.to()), offered.arm() == BodyPart.RIGHT_ARM, offered.weight()));
		if (tending != null && tending.place() != null) { // turns to the wound, not where the eyes happened to be
			float yaw = (float) Math.toDegrees(Math.atan2(state.x - tending.place().x, tending.place().z - state.z));
			state.bodyRot = Mth.rotLerp(tending.weight(), state.bodyRot, yaw);
			state.yRot *= 1 - tending.weight();
			tending = tending.inModel(Wound.inModel(self, state, tending.place()), tending.handPlace() == null ? null : Wound.inModel(self, state, tending.handPlace()));
		}
		state.setData(TreatingClient.POSE, tending);
		Holding.Pose held = avatar instanceof Player player && offered == null && work == null && AgilityClient.over(player, partialTick) == null && Hanging.of(player, partialTick) == null && !state.isFallFlying && state.swimAmount == 0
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
		Hanging.Pose hanging = avatar instanceof Player player && !Trauma.collapsed(player) ? Hanging.of(player, partialTick) : null;
		if (hanging != null) { // to the wall, or away from it; the head looks where it likes
			float head = state.bodyRot + state.yRot;
			if (hanging.leap() >= 0) {
				state.bodyRot = Mth.rotLerp((float) Mth.smoothstep(Mth.clamp((11 - hanging.leap()) / 4, 0, 1)), state.bodyRot,
						hanging.yaw() + 180 * (float) Mth.smoothstep(Mth.clamp(hanging.leap() / 6, 0, 1)));
			} else {
				state.bodyRot = Mth.rotLerp(hanging.weight(), state.bodyRot, hanging.yaw());
			}
			state.yRot = Mth.clamp(Mth.wrapDegrees(head - state.bodyRot), -75, 75);
		}
		state.setData(Hanging.KEY, hanging == null ? null : new Hanging.InModel(hanging, state.ageInTicks, Wound.inModel(self, state, hanging.left()), Wound.inModel(self, state, hanging.right())));
		DoorHands.Pose door = avatar instanceof Player player && state.swimAmount == 0 && work == null && tending == null ? DoorHands.of(player, partialTick) : null;
		state.setData(DoorHands.KEY, door == null ? null : new DoorHands.InModel(door, door.handle() == null ? null : Wound.inModel(self, state, door.handle())));
		if (door != null) { // the hand goes to the handle, it does not hit it
			state.attackTime = 0;
		}
		AgilityClient.Over over = avatar instanceof Player player && !Trauma.collapsed(player) ? AgilityClient.over(player, partialTick) : null;
		if (over != null) { // the body goes where the way goes, the head stays
			float head = state.bodyRot + state.yRot;
			state.bodyRot = Mth.rotLerp(over.weight(), state.bodyRot, over.move().yaw());
			state.yRot = Mth.clamp(Mth.wrapDegrees(head - state.bodyRot), -75, 75);
		}
		state.setData(AgilityClient.OVER, over == null ? null : new AgilityPose.Hold(over, Wound.inModel(self, state, over.move().hand(over.ticks(), -0.27f)), Wound.inModel(self, state, over.move().hand(over.ticks(), 0.27f))));
		AgilityClient.Crawl crawl = avatar instanceof Player player && !Trauma.collapsed(player) ? AgilityClient.crawl(player, partialTick) : null;
		state.setData(AgilityClient.CRAWL, crawl);
		Running.Pose running = avatar instanceof Player player && !Trauma.collapsed(player) ? Running.of(player, partialTick) : null;
		if (running != null && running.slide() > 0) {
			float head = state.bodyRot + state.yRot;
			state.bodyRot = Mth.rotLerp(running.slide(), state.bodyRot, running.yaw());
			state.yRot = Mth.clamp(Mth.wrapDegrees(head - state.bodyRot), -75, 75);
		}
		if (crawl != null || avatar instanceof Player player && Running.hidesSwimming(player)) { // not Minecraft's swimming
			state.isCrouching = false;
			state.swimAmount = 0;
			state.isVisuallySwimming = false;
			state.pose = Pose.STANDING;
		}
		TraumaPose pose = avatar instanceof Player player ? TraumaPose.of(player, partialTick) : TraumaPose.NONE;
		// Who limps does not run, and the other movements have legs of their own
		state.setData(Running.KEY, running == null || pose.limp() != null || over != null || hanging != null || crawl != null ? running == null || running.slide() == 0 ? null
				: running.onlySlide() : running);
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
